using System.Globalization;
using System.Net;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace NoraProxy.Windows.Core;

/// <summary>
/// Verify-only translation for the pinned upstream sing-box schema. This does not grant
/// connection eligibility and is intentionally not called by the app or privileged broker.
/// </summary>
internal static class WindowsSingBoxHysteria2Check
{
    internal const string Version = "1.14.10";
    internal const string UpstreamRevision = "b6687472371b340a3eb800beeba34d899c5df659";
    internal const string WindowsX64ArchiveSha256 = "d7511909646e200c4e37ca518755d9c111d890eb41db7314e88c92c5f8005a77";
    internal const string LinuxX64ArchiveSha256 = "735c69efe07748af75f29ab5cb6c75b233980cc8591cb8439b037e2d1d1d00ef";

    internal static string BuildCheckConfig(string link)
    {
        if (link.Length is < 1 or > 8192 || Encoding.UTF8.GetByteCount(link) > 8192 ||
            link.Any(c => char.IsControl(c) || char.IsWhiteSpace(c))) throw Invalid();

        var body = link.Split('#', 2)[0]; // A share's display label is not engine configuration.
        var schemeEnd = body.IndexOf("://", StringComparison.Ordinal);
        if (schemeEnd < 0 ||
            !(body[..schemeEnd].Equals("hysteria2", StringComparison.OrdinalIgnoreCase) ||
              body[..schemeEnd].Equals("hy2", StringComparison.OrdinalIgnoreCase))) throw Invalid();
        var tail = body[(schemeEnd + 3)..];
        var queryAt = tail.IndexOf('?');
        var authorityAndPath = queryAt < 0 ? tail : tail[..queryAt];
        var slash = authorityAndPath.IndexOf('/');
        if (slash >= 0 && slash != authorityAndPath.Length - 1) throw Invalid();
        var authority = authorityAndPath.TrimEnd('/');
        var authEnd = authority.IndexOf('@');
        if (authEnd <= 0 || authEnd != authority.LastIndexOf('@')) throw Invalid();
        // Parse the raw URI components without normalisation that could silently
        // change a routing, certificate, or authentication option.
        var password = DecodeAscii(authority[..authEnd], 512);
        if (password.Length == 0) throw Invalid();

        var (host, port) = ParseEndpoint(authority[(authEnd + 1)..]);

        var options = new Dictionary<string, string>(StringComparer.Ordinal);
        if (queryAt >= 0 && queryAt + 1 < tail.Length)
        {
            foreach (var item in tail[(queryAt + 1)..].Split('&'))
            {
                var parts = item.Split('=', 2);
                if (parts.Length != 2 || parts[0] is not ("sni" or "insecure" or "obfs" or "obfs-password") ||
                    !options.TryAdd(parts[0], DecodeAscii(parts[1], 512))) throw Invalid();
            }
        }
        if (options.TryGetValue("insecure", out var insecure) && insecure is not ("0" or "false"))
            throw Invalid();

        // Never reinterpret a Hysteria certificate pin as sing-box's public-key pin. The
        // narrow allowlist above rejects pins, trust overrides and unsupported options.
        var sni = options.GetValueOrDefault("sni", host);
        if (!DnsName(sni)) throw Invalid();

        var outbound = new JsonObject
        {
            ["type"] = "hysteria2",
            ["tag"] = "nora-hy2-check",
            ["server"] = host,
            ["server_port"] = port,
            ["password"] = password,
            ["tls"] = new JsonObject
            {
                ["enabled"] = true,
                ["server_name"] = sni,
                ["insecure"] = false
            }
        };
        bool obfs = options.TryGetValue("obfs", out var type);
        bool hasObfsPassword = options.TryGetValue("obfs-password", out var obfsPassword);
        if (obfs || hasObfsPassword)
        {
            if (type != "salamander" || string.IsNullOrEmpty(obfsPassword)) throw Invalid();
            outbound["obfs"] = new JsonObject { ["type"] = "salamander", ["password"] = obfsPassword };
        }
        return new JsonObject
        {
            ["log"] = new JsonObject { ["disabled"] = true },
            ["outbounds"] = new JsonArray(outbound)
        }.ToJsonString();
    }

    // A single ASCII DNS/IPv4/IPv6 endpoint only, never implicit port hopping.
    private static (string Host, int Port) ParseEndpoint(string endpoint)
    {
        if (endpoint.Length == 0 || endpoint.IndexOfAny(['%', ',', '\\']) >= 0) throw Invalid();
        string host;
        string suffix;
        if (endpoint[0] == '[')
        {
            int close = endpoint.IndexOf(']');
            if (close < 2) throw Invalid();
            host = endpoint[1..close];
            suffix = endpoint[(close + 1)..];
            if (!IPAddress.TryParse(host, out var ip) ||
                ip.AddressFamily != System.Net.Sockets.AddressFamily.InterNetworkV6) throw Invalid();
            host = ip.ToString();
        }
        else
        {
            int colon = endpoint.IndexOf(':');
            host = colon < 0 ? endpoint : endpoint[..colon];
            suffix = colon < 0 ? "" : endpoint[colon..];
            if (IPAddress.TryParse(host, out var ip))
            {
                if (ip.AddressFamily != System.Net.Sockets.AddressFamily.InterNetwork || ip.ToString() != host)
                    throw Invalid();
            }
            else if (!DnsName(host)) throw Invalid();
        }
        if (suffix.Length == 0) return (host, 443);
        if (suffix[0] != ':' || suffix.Length is < 2 or > 6 ||
            !suffix[1..].All(char.IsAsciiDigit) ||
            !ushort.TryParse(suffix.AsSpan(1), NumberStyles.None, CultureInfo.InvariantCulture, out var port) ||
            port == 0) throw Invalid();
        return (host, port);
    }

    private static bool DnsName(string name) =>
        name.Length is > 0 and <= 253 && !IPAddress.TryParse(name, out _) &&
        name.Split('.').All(label => label.Length is > 0 and <= 63 &&
            char.IsAsciiLetterOrDigit(label[0]) && char.IsAsciiLetterOrDigit(label[^1]) &&
            label.All(c => char.IsAsciiLetterOrDigit(c) || c == '-'));

    private static string DecodeAscii(string escaped, int maximum)
    {
        var result = new StringBuilder(Math.Min(escaped.Length, maximum));
        for (int i = 0; i < escaped.Length; i++)
        {
            int value = escaped[i];
            if (value == '%')
            {
                if (i + 2 >= escaped.Length ||
                    !byte.TryParse(escaped.AsSpan(i + 1, 2), NumberStyles.AllowHexSpecifier,
                        CultureInfo.InvariantCulture, out byte decoded)) throw Invalid();
                value = decoded;
                i += 2;
            }
            if (value is < 32 or > 126 || result.Length >= maximum) throw Invalid();
            result.Append((char)value);
        }
        return result.ToString();
    }

    private static ArgumentException Invalid() =>
        new("کانفیگ Hysteria2 خارج از قالب قابل‌اعتبارسنجی ویندوز است.");
}
