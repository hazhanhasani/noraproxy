using System.Net;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace NoraProxy.Windows.Core;

/// <summary>Builds one supported outbound without accepting arbitrary executable or routing settings.</summary>
internal static partial class WindowsXrayProfile
{
    internal const string CoreVersion = "26.11.9";

    // Private broker request, never a profile import. Only a loopback TCP port and DNS IP
    // crosses the authenticated pipe. SSH keys remain in the unprivileged client.
    internal const string SshPrefix = "nora-ssh-tun:";
    internal static string BrokerConfig(string request)
    {
        if (!request.StartsWith(SshPrefix, StringComparison.Ordinal)) return BuildTun(request);
        var parts = request[SshPrefix.Length..].Split('/');
        if (parts.Length != 2 || !IPAddress.TryParse(parts[1], out var resolver) ||
            resolver.ToString() != parts[1] || parts[1].Contains('%')) throw Invalid();
        var value = parts[0];
        if (value.Length is < 4 or > 5 || !value.All(char.IsAsciiDigit) || value[0] == '0' ||
            !ushort.TryParse(value, out var port) || port < 1024) throw Invalid();
        var socks = new {
            protocol = "socks", tag = "vpn",
            settings = new { servers = new[] { new { address = "127.0.0.1", port } } }
        };
        var config = JsonNode.Parse(BuildConfig(JsonSerializer.SerializeToNode(socks)!.AsObject()))!.AsObject();
        // The sole socket opened by Xray goes to loopback, never the physical NIC.
        config["inbounds"]![0]!["settings"]!["autoOutboundsInterface"] = "";
        var outbounds = config["outbounds"]!.AsArray();
        outbounds.Add(JsonSerializer.SerializeToNode(new {
            protocol = "dns", tag = "dns-via-ssh",
            // Forward the original DNS message over TCP through the SSH outbound.
            settings = new { rewriteNetwork = "tcp", rewriteAddress = resolver.ToString(),
                rewritePort = 53, rules = new[] { new { action = "direct" } } },
            streamSettings = new { sockopt = new { dialerProxy = "vpn" } }
        }));
        outbounds.Add(JsonSerializer.SerializeToNode(new { protocol = "blackhole", tag = "deny-udp" }));
        config["routing"] = new JsonObject { ["rules"] = new JsonArray(
            JsonSerializer.SerializeToNode(new { type = "field", network = "udp", port = "53", outboundTag = "dns-via-ssh" }),
            JsonSerializer.SerializeToNode(new { type = "field", network = "udp", outboundTag = "deny-udp" })
        ) };
        return config.ToJsonString();
    }

    internal static string BuildTun(string shareLink)
    {
        if (string.IsNullOrEmpty(shareLink) || shareLink.Length > 8192 || shareLink.Any(char.IsControl)) throw Invalid();
        if (shareLink.StartsWith("vmess://", StringComparison.OrdinalIgnoreCase))
            return BuildConfig(BuildVMess(shareLink[8..]));
        if (shareLink.StartsWith("ss://", StringComparison.OrdinalIgnoreCase))
            return BuildConfig(BuildShadowsocks(shareLink[5..]));
        return BuildConfig(BuildTlsOutbound(shareLink));
    }

    private static JsonObject BuildTlsOutbound(string shareLink)
    {
        if (!Uri.TryCreate(shareLink, UriKind.Absolute, out var uri) ||
            uri.Scheme is not ("vless" or "trojan") ||
            uri.Port is < 1 or > 65535 || uri.HostNameType == UriHostNameType.Unknown ||
            uri.Host.Length == 0 || uri.AbsolutePath is not ("" or "/"))
            throw Invalid();

        bool trojan = uri.Scheme == "trojan";
        var id = trojan ? Guid.Empty : UserId(uri.UserInfo);
        string password = trojan ? Secret(Uri.UnescapeDataString(uri.UserInfo)) : "";
        var query = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (var item in uri.Query.TrimStart('?').Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            string[] parts = item.Split('=', 2);
            if (parts.Length != 2) throw Invalid();
            var value = Uri.UnescapeDataString(parts[1]);
            if (value.Any(char.IsControl) || !query.TryAdd(parts[0], value)) throw Invalid();
        }
        string Option(string key, string fallback = "") => query.Remove(key, out var value) ? value : fallback;
        string security = Option("security", trojan ? "tls" : ""), transport = Option("type", "tcp");
        // Exporters commonly spell out verification-on. Accept only its exact safe values:
        // neither value is passed to the engine, so the strict TLS defaults remain unchanged.
        if (Option("allowInsecure", "0") is not ("0" or "false"))
            throw Invalid(ProfileIssue.CertificateVerification);
        if (security is not ("tls" or "reality") || (trojan && security != "tls"))
            throw Invalid(ProfileIssue.TransportSecurity);
        if (transport is not ("tcp" or "raw" or "ws" or "grpc") ||
            ((transport is "ws" or "grpc") && security == "reality"))
            throw Invalid(ProfileIssue.Transport);
        if (Option("encryption", "none") != "none") throw Invalid(ProfileIssue.ExtraOptions);
        bool ws = transport == "ws", grpc = transport == "grpc";
        string flow = Option("flow");
        if (flow.Length != 0 && (flow != "xtls-rprx-vision" || ws || grpc || trojan)) throw Invalid(ProfileIssue.Transport);

        string sni = Option("sni", security == "tls" ? uri.IdnHost : "");
        if (!Host(sni)) throw Invalid();
        string fp = Option("fp", security == "reality" ? "chrome" : "");
        if (fp.Length > 0 && fp is not ("chrome" or "firefox" or "safari" or "ios" or "android" or "edge" or "random" or "randomized"))
            throw Invalid();
        var securityConfig = new JsonObject { ["serverName"] = sni };
        if (fp.Length > 0) securityConfig["fingerprint"] = fp;
        if (security == "reality")
        {
            string key = Option("pbk"), shortId = Option("sid"), spider = Option("spx", "/");
            if (key.Length != 43 || key.Any(x => !char.IsAsciiLetterOrDigit(x) && x is not ('-' or '_')) ||
                shortId.Length > 16 || shortId.Length % 2 != 0 || shortId.Any(x => !Uri.IsHexDigit(x)) ||
                !spider.StartsWith('/') || spider.Length > 1024)
                throw Invalid();
            securityConfig["password"] = key;
            securityConfig["shortId"] = shortId;
            securityConfig["spiderX"] = spider;
        }
        else
        {
            var alpn = Option("alpn");
            if (alpn.Length != 0)
            {
                var values = alpn.Split(',');
                if (values.Any(x => x is not ("h2" or "http/1.1")) || (grpc && !values.Contains("h2"))) throw Invalid();
                securityConfig["alpn"] = JsonSerializer.SerializeToNode(values);
            }
        }

        var stream = new JsonObject {
            ["network"] = ws ? "ws" : grpc ? "grpc" : "raw", ["security"] = security,
            [security + "Settings"] = securityConfig
        };
        if (ws)
        {
            var path = Option("path", "/");
            var host = Option("host");
            if (!path.StartsWith('/') || path.Length > 2048 || (host.Length != 0 && !Host(host))) throw Invalid();
            var settings = new JsonObject { ["path"] = path };
            if (host.Length > 0) settings["host"] = host;
            stream["wsSettings"] = settings;
        }
        if (grpc)
        {
            var service = Option("serviceName");
            if (service.Length is < 1 or > 128 ||
                service.Any(c => !char.IsAsciiLetterOrDigit(c) && c is not ('_' or '-' or '.')))
                throw Invalid();
            var mode = Option("mode", "gun");
            if (mode is not ("gun" or "multi")) throw Invalid();
            stream["grpcSettings"] = new JsonObject { ["serviceName"] = service, ["multiMode"] = mode == "multi" };
        }
        if (query.Count != 0) throw Invalid(ProfileIssue.ExtraOptions);

        if (trojan)
            return ServerOutbound("trojan", "password", password, uri, stream);

        var user = new JsonObject { ["id"] = id.ToString("D"), ["encryption"] = "none" };
        if (flow.Length > 0) user["flow"] = flow;
        return new JsonObject {
            ["protocol"] = "vless", ["tag"] = "vpn", ["streamSettings"] = stream,
            ["settings"] = new JsonObject { ["vnext"] = new JsonArray(new JsonObject {
                ["address"] = uri.IdnHost.Trim('[', ']'), ["port"] = uri.Port, ["users"] = new JsonArray(user)
            }) }
        };
    }

    private static string BuildConfig(JsonObject outbound)
    {
        // DNS packets from the Windows adapter are routed through this outbound, not a direct fallback.
        var tun = new {
            tag = "nora-tun", port = 0, protocol = "tun",
            settings = new {
                name = "NoraProxy", desc = "NoraProxy", mtu = 1400,
                gateway = new[] { "169.254.10.1/30", "fd71:6e6f:7261::1/126" },
                dns = new[] { "1.1.1.1", "2606:4700:4700::1111" },
                autoSystemRoutingTable = new[] { "0.0.0.0/0", "::/0" },
                autoOutboundsInterface = "auto", autoSystemWfpBlockLeak = new[] { "dns", "misconfigtun" }
            }
        };
        return new JsonObject {
            ["log"] = JsonSerializer.SerializeToNode(new { loglevel = "none" }),
            ["inbounds"] = new JsonArray(JsonSerializer.SerializeToNode(tun)),
            ["outbounds"] = new JsonArray(outbound)
        }.ToJsonString();
    }

    private static bool Host(string value) =>
        value.Length is > 0 and <= 253 && !value.Any(char.IsWhiteSpace) &&
        (Uri.CheckHostName(value) == UriHostNameType.Dns || IPAddress.TryParse(value, out _));

    private enum ProfileIssue { Invalid, Authentication, CertificateVerification, TransportSecurity, Transport, ExtraOptions, ShadowsocksPlugin }

    // These fixed labels must never contain a host, UUID, password, parameter name or raw profile value.
    private static string Explain(ProfileIssue issue) => issue switch {
        ProfileIssue.Authentication => "احراز هویت این کانفیگ قالب معتبری ندارد.",
        ProfileIssue.CertificateVerification => "این کانفیگ تأیید گواهی را به‌صورت امن مشخص نکرده است.",
        ProfileIssue.TransportSecurity => "این مسیر به TLS یا حالت پشتیبانی‌شدهٔ Reality نیاز دارد.",
        ProfileIssue.Transport => "روش انتقال یا ترکیب امنیت و انتقال این مسیر در ویندوز پشتیبانی نمی‌شود.",
        ProfileIssue.ExtraOptions => "این کانفیگ گزینه‌ها یا فیلدهایی خارج از تنظیمات پشتیبانی‌شده دارد.",
        ProfileIssue.ShadowsocksPlugin => "پارامتر الحاقی یا افزونهٔ این Shadowsocks در ویندوز پشتیبانی نمی‌شود.",
        _ => "قالب یا جزئیات این کانفیگ Xray در ویندوز معتبر نیست."
    };

    private sealed class ProfileValidationException(ProfileIssue issue) : ArgumentException(Explain(issue))
    {
        internal ProfileIssue Issue { get; } = issue;
    }

    private static ArgumentException Invalid(ProfileIssue issue = ProfileIssue.Invalid) =>
        new ProfileValidationException(issue);

    internal static string? CompatibilityIssue(string shareLink)
    {
        try { _ = BuildTun(shareLink); return null; }
        catch (ProfileValidationException error) { return Explain(error.Issue); }
        catch (ArgumentException) { return Explain(ProfileIssue.Invalid); }
        catch (UriFormatException) { return Explain(ProfileIssue.Invalid); }
        catch (JsonException) { return Explain(ProfileIssue.Invalid); }
    }
}
