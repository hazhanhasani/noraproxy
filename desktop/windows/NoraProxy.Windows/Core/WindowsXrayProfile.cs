using System.Net;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace NoraProxy.Windows.Core;

/// <summary>Builds one supported outbound without accepting arbitrary executable or routing settings.</summary>
internal static partial class WindowsXrayProfile
{
    internal const string CoreVersion = "26.11.9";

    // The SSH broker request contains only a loopback TCP port and a DNS IP.
    internal const string SshPrefix = "nora-ssh-tun:";
    // Only the local settings UI may supply these fields. A share link cannot opt into bypass.
    private const string PolicyPrefix = "nora-policy-1:";
    internal static string LocalRequest(string share, bool strict, string sites, string programs)
    {
        _ = BuildTun(share);
        if (!strict && string.IsNullOrWhiteSpace(sites) && string.IsNullOrWhiteSpace(programs)) return share;
        var request = PolicyPrefix + (strict ? "1" : "0") + "\n" + sites.Trim() + "\n" + programs.Trim() + "\n" + share;
        if (sites.Any(char.IsControl) || programs.Any(char.IsControl) ||
            System.Text.Encoding.UTF8.GetByteCount(request) > 8192) throw Invalid();
        _ = BrokerConfig(request);
        return request;
    }

    private static string WithPolicy(string body)
    {
        var fields = body.Split('\n');
        if (fields.Length != 4 || fields[0] is not ("0" or "1") ||
            fields[1].Length > 1024 || fields[2].Length > 1024) throw Invalid();
        var config = JsonNode.Parse(BuildTun(fields[3]))!.AsObject();
        var inbound = config["inbounds"]![0]!;
        if (fields[0] == "1")
        {
            if (fields[1].Length != 0 || fields[2].Length != 0) throw Invalid();
            inbound["settings"]!["autoSystemWfpBlockLeak"] = JsonSerializer.SerializeToNode(new[] { "all" });
            return config.ToJsonString();
        }
        static string[] Names(string text) => text.Length == 0 ? [] :
            text.Split(',', StringSplitOptions.TrimEntries).Distinct(StringComparer.Ordinal).ToArray();
        var domains = Names(fields[1]);
        var programs = Names(fields[2]);
        if (domains.Length + programs.Length is < 1 or > 32) throw Invalid();
        foreach (var name in domains)
        {
            if (name.Length > 253 || !name.Contains('.') || IPAddress.TryParse(name, out _) ||
                name.Split('.').Any(part => part.Length is 0 or > 63 || part[0] == '-' || part[^1] == '-' ||
                    part.Any(c => !char.IsAsciiLetterOrDigit(c) && c != '-'))) throw Invalid();
        }
        foreach (var name in programs)
        {
            if (name.Length is < 5 or > 100 || !name.EndsWith(".exe", StringComparison.Ordinal) ||
                !char.IsAsciiLetterOrDigit(name[0]) ||
                name.Any(c => !char.IsAsciiLetterOrDigit(c) && c is not ('.' or '-' or '_'))) throw Invalid();
        }
        config["outbounds"]!.AsArray().Add(JsonSerializer.SerializeToNode(new { protocol = "freedom", tag = "local-direct" }));
        var rules = new JsonArray();
        // Keep resolver and connectivity evidence inside the tunnel regardless of exclusions.
        rules.Add(JsonSerializer.SerializeToNode(new { type = "field", port = "53,853", outboundTag = "vpn" }));
        rules.Add(JsonSerializer.SerializeToNode(new { type = "field", ip = new[] { "1.1.1.1", "2606:4700:4700::1111" }, outboundTag = "vpn" }));
        if (domains.Length > 0)
        {
            inbound["sniffing"] = JsonSerializer.SerializeToNode(new {
                enabled = true, routeOnly = true, destOverride = new[] { "http", "tls", "quic" }
            });
            rules.Add(JsonSerializer.SerializeToNode(new {
                type = "field", domain = domains.Select(d => "domain:" + d.ToLowerInvariant()).ToArray(), outboundTag = "local-direct"
            }));
        }
        if (programs.Length > 0)
            rules.Add(JsonSerializer.SerializeToNode(new { type = "field", process = programs, outboundTag = "local-direct" }));
        config["routing"] = new JsonObject { ["domainStrategy"] = "AsIs", ["rules"] = rules };
        return config.ToJsonString();
    }

    private const string WirePrefix = "nora-wire-1:";
    internal static string WireRequest(string text, bool strict)
    {
        var request = WirePrefix + (strict ? "1" : "0") + "\n" + text;
        if (System.Text.Encoding.UTF8.GetByteCount(request) > 8192) throw Invalid();
        _ = BrokerConfig(request);
        return request;
    }

    private static string WireConfig(string body)
    {
        if (body.Length < 3 || body[0] is not ('0' or '1') || body[1] != '\n') throw Invalid();
        var text = body[2..];
        NativeProfile.Validate("wireguard", text);
        var values = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        int peers = 0;
        foreach (var raw in text.Split('\n'))
        {
            string line = raw.Split('#')[0].Trim();
            if (line.Length == 0) continue;
            if (line.StartsWith('['))
            {
                if (line.Equals("[Peer]", StringComparison.OrdinalIgnoreCase)) peers++;
                continue;
            }
            var parts = line.Split('=', 2, StringSplitOptions.TrimEntries);
            values[parts[0]] = values.TryGetValue(parts[0], out var old) ? old + "," + parts[1] : parts[1];
        }
        // Never widen split routes or reinterpret a listening or multi-peer profile.
        var routes = values["AllowedIPs"].Split(',', StringSplitOptions.TrimEntries);
        var addresses = values["Address"].Split(',', StringSplitOptions.TrimEntries);
        if (peers != 1 || values.ContainsKey("ListenPort") ||
            !routes.Contains("0.0.0.0/0") || routes.Any(r => r is not ("0.0.0.0/0" or "::/0")) ||
            !addresses.Any(a => a.Contains('.')) || addresses.Any(a => a.Contains('%'))) throw Invalid();
        int mtu = values.TryGetValue("MTU", out var m) ? int.Parse(m) : 1420;
        if (mtu is < 1280 or > 1500) throw Invalid();
        var peer = new JsonObject {
            ["publicKey"] = values["PublicKey"], ["endpoint"] = values["Endpoint"],
            ["allowedIPs"] = JsonSerializer.SerializeToNode(routes)
        };
        if (values.TryGetValue("PresharedKey", out var psk)) peer["preSharedKey"] = psk;
        if (values.TryGetValue("PersistentKeepalive", out var interval)) peer["keepAlive"] = int.Parse(interval);
        var outbound = new JsonObject {
            ["protocol"] = "wireguard", ["tag"] = "vpn",
            ["settings"] = new JsonObject {
                ["secretKey"] = values["PrivateKey"], ["noKernelTun"] = true, ["mtu"] = mtu,
                ["address"] = JsonSerializer.SerializeToNode(addresses), ["peers"] = new JsonArray(peer)
            }
        };
        var config = JsonNode.Parse(BuildConfig(outbound))!;
        if (body[0] == '1')
            config["inbounds"]![0]!["settings"]!["autoSystemWfpBlockLeak"] = JsonSerializer.SerializeToNode(new[] { "all" });
        return config.ToJsonString();
    }

    internal static bool SupportsSwitch(string request) =>
        !request.StartsWith(SshPrefix, StringComparison.Ordinal) && !request.StartsWith(WirePrefix, StringComparison.Ordinal);

    internal static string BrokerConfig(string request)
    {
        if (request.StartsWith(WirePrefix, StringComparison.Ordinal)) return WireConfig(request[WirePrefix.Length..]);
        if (request.StartsWith(PolicyPrefix, StringComparison.Ordinal)) return WithPolicy(request[PolicyPrefix.Length..]);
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

    internal static (string Host, int Port) Endpoint(string shareLink)
    {
        using var config = JsonDocument.Parse(BuildTun(shareLink));
        var settings = config.RootElement.GetProperty("outbounds")[0].GetProperty("settings");
        var node = settings.TryGetProperty("vnext", out var peers) ? peers[0] : settings.GetProperty("servers")[0];
        return (node.GetProperty("address").GetString()!, node.GetProperty("port").GetInt32());
    }

    internal static string BuildTun(string shareLink)
    {
        if (System.Text.Encoding.UTF8.GetByteCount(shareLink) > WindowsXrayBrokerProtocol.MaxShare || shareLink.Any(char.IsControl)) throw Invalid();
        if (shareLink.StartsWith("vmess://", StringComparison.OrdinalIgnoreCase))
            return BuildConfig(BuildVMess(shareLink[8..].Split('#', 2)[0]));
        if (shareLink.StartsWith("shadowsocks://", StringComparison.OrdinalIgnoreCase))
            return BuildConfig(BuildShadowsocks(shareLink["shadowsocks://".Length..]));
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
        if (transport == "splithttp") transport = "xhttp";
        if (transport == "websocket") transport = "ws";
        if (Option("encryption", "none") != "none") throw Invalid(XrayCompatibilityIssue.Encryption);
        if (security is not ("tls" or "reality") || (trojan && security != "tls"))
            throw Invalid(XrayCompatibilityIssue.SecurityMode);
        if (transport is not ("tcp" or "raw" or "ws" or "grpc" or "xhttp" or "httpupgrade"))
            throw Invalid(XrayCompatibilityIssue.Transport);
        if ((transport is "ws" or "httpupgrade") && security == "reality")
            throw Invalid(XrayCompatibilityIssue.TransportSecurityPair);
        bool hasPath = transport is "ws" or "xhttp" or "httpupgrade", grpc = transport == "grpc";
        // Accept explicit safe defaults emitted by subscription exporters.
        foreach (var flag in new[] { "allowInsecure", "insecure", "skip-cert-verify" })
            if (Option(flag, "0") is not ("0" or "false")) throw Invalid(XrayCompatibilityIssue.CertificateVerification);
        if (Option("headerType", "none") is not ("" or "none")) throw Invalid(XrayCompatibilityIssue.TransportParameters);
        if (!hasPath && (Option("host").Length != 0 || Option("path").Length != 0))
            throw Invalid(XrayCompatibilityIssue.TransportParameters);
        string flow = Option("flow");
        if (flow.Length != 0 && (flow != "xtls-rprx-vision" || hasPath || grpc || trojan))
            throw Invalid(XrayCompatibilityIssue.TransportSecurityPair);

        string sni = Option("sni");
        // Pinned Xray-core falls back to dest.Address for empty serverName
        // in REALITY as well as TLS. Preserve validation and peer verification.
        if (sni.Length == 0) sni = uri.IdnHost.Trim('[', ']');
        if (!Host(sni)) throw Invalid(XrayCompatibilityIssue.SecurityServerName);
        string fp = Option("fp").ToLowerInvariant();
        if (fp.Length == 0 && security == "reality") fp = "chrome";
        if (!KnownFingerprint(fp))
            throw Invalid(XrayCompatibilityIssue.SecurityFingerprint);
        var securityConfig = new JsonObject { ["serverName"] = sni };
        if (fp.Length > 0) securityConfig["fingerprint"] = fp;
        if (security == "reality")
        {
            string key = Option("pbk"), shortId = Option("sid"), spider = Option("spx", "/");
            if (Option("alpn").Length != 0) throw Invalid(XrayCompatibilityIssue.SecurityAlpn);
            if (key.Length != 43 || key.Any(x => !char.IsAsciiLetterOrDigit(x) && x is not ('-' or '_')))
                throw Invalid(XrayCompatibilityIssue.RealityKey);
            if (shortId.Length > 16 || shortId.Length % 2 != 0 || shortId.Any(x => !Uri.IsHexDigit(x)))
                throw Invalid(XrayCompatibilityIssue.RealityShortId);
            // The core canonicalizes an empty spiderX to "/"; do not reject equivalent share links.
            if (spider.Length == 0) spider = "/";
            if (!spider.StartsWith('/') || spider.Length > 1024)
                throw Invalid(XrayCompatibilityIssue.RealitySpiderPath);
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
                // Xray's raw TLS transport passes the ALPN list to the TLS stack.
                // Some VLESS exporters advertise h3 alongside TCP ALPN choices.
                // Preserve that list without switching transport to QUIC or relaxing TLS.
                bool mixedRawVlessAlpn = !trojan && (transport is "tcp" or "raw") &&
                    values.Contains("h3") && values.Any(x => x is "h2" or "http/1.1") &&
                    values.All(x => x is "h3" or "h2" or "http/1.1");
                if ((!mixedRawVlessAlpn && values.Any(x => x is not ("h2" or "http/1.1"))) ||
                    (grpc && !values.Contains("h2")))
                    throw Invalid(XrayCompatibilityIssue.SecurityAlpn);
                securityConfig["alpn"] = JsonSerializer.SerializeToNode(values);
            }
        }

        var stream = new JsonObject {
            ["network"] = transport == "tcp" ? "raw" : transport, ["security"] = security,
            [security + "Settings"] = securityConfig
        };
        if (query.Remove("fm", out var mask))
        {
            // Only the supported data-only TCP TLS ClientHello fragmentation shape
            // may cross the privileged broker. Other FinalMask types stay unsupported.
            if (trojan || security != "tls" || transport is not ("tcp" or "raw"))
                throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            stream["finalmask"] = ReadBoundedTlsFragmentMask(mask);
        }
        if (hasPath)
        {
            var path = Option("path", "/");
            var host = Option("host");
            if (path.Length == 0) path = "/";
            if (path.Contains('\\') || !path.StartsWith('/') || path.Length > 2048 || (host.Length != 0 && !Host(host)))
                throw Invalid(XrayCompatibilityIssue.TransportParameters);
            var settings = new JsonObject { ["path"] = path };
            if (host.Length > 0) settings["host"] = host;
            if (transport == "xhttp")
            {
                var mode = Option("mode");
                if (mode is not ("" or "auto" or "packet-up" or "stream-up" or "stream-one"))
                    throw Invalid(XrayCompatibilityIssue.TransportParameters);
                settings["mode"] = mode.Length == 0 ? "auto" : mode;
                // Do not import arbitrary nested routing or custom HTTP settings.
                if (Option("extra") is not ("" or "{}")) throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            }
            stream[transport + "Settings"] = settings;
        }
        if (grpc)
        {
            var service = Option("serviceName");
            if (service.Length is < 1 or > 128 ||
                service.Any(c => !char.IsAsciiLetterOrDigit(c) && c is not ('_' or '-' or '.')))
                throw Invalid(XrayCompatibilityIssue.TransportParameters);
            var mode = Option("mode", "gun");
            var authority = Option("authority");
            if (mode is not ("" or "gun" or "multi") || (authority.Length > 0 && !Host(authority)))
                throw Invalid(XrayCompatibilityIssue.TransportParameters);
            var settings = new JsonObject { ["serviceName"] = service, ["multiMode"] = mode == "multi" };
            if (authority.Length > 0) settings["authority"] = authority;
            stream["grpcSettings"] = settings;
        }
        if (query.Count != 0) throw Invalid(XrayCompatibilityIssue.UnsupportedOption);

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

    private static JsonObject ReadBoundedTlsFragmentMask(string mask)
    {
        if (mask.Length is < 1 or > 512) throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
        static bool Exact(JsonElement element, params string[] names) =>
            element.ValueKind == JsonValueKind.Object &&
            element.EnumerateObject().Select(p => p.Name).Order(StringComparer.Ordinal)
                .SequenceEqual(names.Order(StringComparer.Ordinal));
        static bool BoundedRange(string? text, int min, int max)
        {
            if (text is null || text.Length is < 1 or > 9) return false;
            var parts = text.Split('-');
            if (parts.Length is < 1 or > 2 || parts.Any(p => p.Length is < 1 or > 4 || !p.All(char.IsAsciiDigit)))
                return false;
            int first = int.Parse(parts[0]), last = int.Parse(parts[^1]);
            return first >= min && last <= max && first <= last;
        }
        try
        {
            using var doc = JsonDocument.Parse(mask, new JsonDocumentOptions { MaxDepth = 8 });
            var root = doc.RootElement;
            if (!Exact(root, "tcp")) throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            var tcp = root.GetProperty("tcp");
            if (tcp.ValueKind != JsonValueKind.Array || tcp.GetArrayLength() != 1)
                throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            var entry = tcp[0];
            if (!Exact(entry, "type", "settings") || entry.GetProperty("type").ValueKind != JsonValueKind.String ||
                entry.GetProperty("type").GetString() != "fragment")
                throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            var settings = entry.GetProperty("settings");
            if (!Exact(settings, "packets", "length", "delay") ||
                settings.EnumerateObject().Any(p => p.Value.ValueKind != JsonValueKind.String) ||
                settings.GetProperty("packets").GetString() != "tlshello")
                throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            // Bound record sizes and per-fragment delay to avoid pathological work.
            var length = settings.GetProperty("length").GetString();
            var delay = settings.GetProperty("delay").GetString();
            if (!BoundedRange(length, 64, 4096) || !BoundedRange(delay, 0, 5))
                throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            return new JsonObject { ["tcp"] = new JsonArray(new JsonObject {
                ["type"] = "fragment", ["settings"] = new JsonObject {
                    ["packets"] = "tlshello", ["length"] = length, ["delay"] = delay
                }
            }) };
        }
        catch (JsonException) { throw Invalid(XrayCompatibilityIssue.UnsupportedOption); }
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

    // Recommended presets implemented by the pinned Xray core; no unsafe/golang escape hatch.
    // Core acceptance does not guarantee a remote REALITY server will accept that fingerprint.
    private static bool KnownFingerprint(string value) => value is "" or "chrome" or "firefox" or
        "safari" or "ios" or "android" or "edge" or "360" or "qq" or "random" or "randomized" or "randomizednoalpn";

    private static bool Host(string value) =>
        value.Length is > 0 and <= 253 && !value.Any(char.IsWhiteSpace) &&
        (Uri.CheckHostName(value) == UriHostNameType.Dns || IPAddress.TryParse(value, out _));

    private static XrayCompatibilityException Invalid(XrayCompatibilityIssue issue = XrayCompatibilityIssue.Malformed) =>
        new(issue);
}

/// Fixed, local diagnostic categories; a broker exception never embeds profile values.
internal enum XrayCompatibilityIssue
{
    Malformed,
    Transport,
    TransportParameters,
    TransportSecurityPair,
    SecurityMode,
    SecurityParameters,
    SecurityServerName,
    SecurityFingerprint,
    RealityKey,
    RealityShortId,
    RealitySpiderPath,
    SecurityAlpn,
    CertificateVerification,
    Encryption,
    UnsupportedOption,
    Plugin
}

internal sealed class XrayCompatibilityException(XrayCompatibilityIssue issue) : ArgumentException(Describe(issue))
{
    internal XrayCompatibilityIssue Issue { get; } = issue;

    internal static string Describe(XrayCompatibilityIssue issue) => issue switch
    {
        XrayCompatibilityIssue.Transport => "روش انتقال این لینک در مسیر Xray ویندوز پشتیبانی نمی‌شود.",
        XrayCompatibilityIssue.TransportParameters => "پارامترهای روش انتقال با این لینک سازگار نیستند.",
        XrayCompatibilityIssue.TransportSecurityPair => "ترکیب روش انتقال و تنظیم امنیتی در ویندوز پشتیبانی نمی‌شود.",
        XrayCompatibilityIssue.SecurityMode => "حالت امنیتی این لینک در مسیر Xray ویندوز پشتیبانی نمی‌شود.",
        XrayCompatibilityIssue.SecurityParameters => "پارامترهای TLS یا REALITY معتبر یا سازگار نیستند.",
        XrayCompatibilityIssue.SecurityServerName => "نام مقصد امنیتی (SNI) معتبر نیست.",
        XrayCompatibilityIssue.SecurityFingerprint => "اثر انگشت TLS (fp) در موتور ویندوز پشتیبانی نمی‌شود.",
        XrayCompatibilityIssue.RealityKey => "کلید عمومی REALITY (pbk) ناقص یا نامعتبر است.",
        XrayCompatibilityIssue.RealityShortId => "شناسه کوتاه REALITY (sid) معتبر نیست.",
        XrayCompatibilityIssue.RealitySpiderPath => "مسیر REALITY (spx) معتبر نیست.",
        XrayCompatibilityIssue.SecurityAlpn => "مقدار ALPN با روش انتقال یا تنظیمات امنیتی سازگار نیست.",
        XrayCompatibilityIssue.CertificateVerification => "لینک می‌خواهد بررسی گواهی را غیرفعال کند؛ این مجاز نیست.",
        XrayCompatibilityIssue.Encryption => "روش رمزگذاری این لینک در مسیر Xray ویندوز پشتیبانی نمی‌شود.",
        XrayCompatibilityIssue.UnsupportedOption => "لینک گزینه‌ای دارد که نورا نمی‌تواند با حفظ تنظیمات اعمال کند.",
        XrayCompatibilityIssue.Plugin => "افزونه یا پارامتر بیرونی Shadowsocks در ویندوز اجرا نمی‌شود.",
        _ => "ساختار لینک یا اطلاعات ضروری کانفیگ معتبر نیست."
    };
}
