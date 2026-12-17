using System.Globalization;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace NoraProxy.Windows.Core;

internal sealed record ParsedSubscription(IReadOnlyList<SubscriptionEntry> Entries, int Skipped)
    : IReadOnlyList<SubscriptionEntry>
{
    public int Count => Entries.Count;
    internal SubscriptionUsage? Usage { get; init; }
    public SubscriptionEntry this[int index] => Entries[index];
    public IEnumerator<SubscriptionEntry> GetEnumerator() => Entries.GetEnumerator();
    System.Collections.IEnumerator System.Collections.IEnumerable.GetEnumerator() => GetEnumerator();
}

/// <summary>Recognizes profile data only. Structured entries are stored as inert, display-only records.</summary>
internal static class SubscriptionFormats
{
    private static readonly UTF8Encoding Utf8 = new(false, true);
    private static readonly HashSet<string> Schemes = new(StringComparer.OrdinalIgnoreCase)
    {
        "vless", "vmess", "trojan", "ss", "ssr", "shadowsocks", "shadowsocksr",
        "hysteria", "hysteria2", "hy2", "tuic", "socks", "socks4", "socks5",
        "socks5h", "http", "http-proxy", "https-proxy", "wireguard", "wg", "openvpn",
        "anytls", "naive", "mieru"
    };

    internal static ParsedSubscription Parse(string body)
    {
        const int max = 512 * 1024;
        if (body.Length > max) throw new InvalidDataException("متن اشتراک بیش از حد بزرگ است.");
        var text = body.Trim().TrimStart('\uFEFF').Trim();
        if (text.Length == 0) throw new InvalidDataException("پاسخ اشتراک خالی است.");
        if (text[0] is not ('{' or '[') && !text.Contains("://", StringComparison.Ordinal))
            text = DecodeBase64(text, max)?.Trim().TrimStart('\uFEFF').Trim() ?? text;

        var entries = new List<SubscriptionEntry>();
        var seen = new HashSet<(string, string)>();
        int skipped = 0;
        void Add(SubscriptionEntry? entry)
        {
            if (entry is null) { skipped++; return; }
            if (!seen.Add((entry.Kind, entry.Value))) return;
            entries.Add(entry);
            if (entries.Count > 500) throw new InvalidDataException("بیش از ۵۰۰ کانفیگ در این اشتراک وجود دارد.");
        }

        if (text.Length <= 65536 && NativeProfile.Detect(text) is "wireguard" or "openvpn")
        {
            Add(ParseNative(text));
        }
        else if (text.Length > 0 && text[0] is '{' or '[')
        {
            try
            {
                using var document = JsonDocument.Parse(text, new JsonDocumentOptions { MaxDepth = 24 });
                var root = document.RootElement;
                if (root.ValueKind == JsonValueKind.Array)
                {
                    foreach (var item in root.EnumerateArray()) Add(ParseJsonEntry(item));
                }
                else
                {
                    bool hasList = false;
                    foreach (var key in new[] { "outbounds", "proxies", "configs", "links" })
                    {
                        if (!root.TryGetProperty(key, out var list) || list.ValueKind != JsonValueKind.Array) continue;
                        hasList = true;
                        foreach (var item in list.EnumerateArray()) Add(ParseJsonEntry(item));
                    }
                    if (!hasList) Add(ParseJsonEntry(root));
                }
            }
            catch (JsonException) { throw new InvalidDataException("ساختار JSON اشتراک معتبر نیست."); }
        }
        else
        {
            foreach (string line in text.Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries))
            {
                if (line.StartsWith('#') || line.StartsWith("//", StringComparison.Ordinal)) continue;
                Add(ParseLink(line));
            }
        }
        if (entries.Count == 0)
            throw new InvalidDataException($"هیچ کانفیگ پشتیبانی‌شده‌ای پیدا نشد؛ {skipped} ورودی خوانده نشد.");
        return new ParsedSubscription(entries, skipped);
    }

    private static SubscriptionEntry? ParseNative(string raw)
    {
        var text = raw.Replace("\r\n", "\n").Trim();
        if (text.Length > 65536 || NativeProfile.Detect(text) is not ("openvpn" or "wireguard")) return null;
        try { return SubscriptionImport.Parse(text).Single(); }
        catch (ArgumentException) { return null; }
    }

    private static SubscriptionEntry? ParseJsonEntry(JsonElement item)
    {
        if (item.ValueKind == JsonValueKind.String) return ParseLink(item.GetString() ?? "");
        if (item.ValueKind != JsonValueKind.Object) return null;
        var protocol = (String(item, "protocol") ?? String(item, "type") ?? "").ToLowerInvariant();
        if (!Schemes.Contains(protocol)) return null;
        var json = item.GetRawText();
        if (json.Length > 32768) return null;
        // A recognized object is deliberately not accepted by any existing or VLESS engine.
        // Only this individual record is retained; no top-level routing, includes, scripts or links are loaded.
        return Create("json-" + Normalize(protocol), json, String(item, "name") ?? String(item, "tag"));
    }

    private static SubscriptionEntry? ParseLink(string line)
    {
        if (line.Contains('\n')) return ParseNative(line);
        if (line.Length > 90000 || line.Any(char.IsControl)) return null;
        foreach (var prefix in new[] { "wg://", "wireguard://", "openvpn://" })
        {
            if (!line.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) continue;
            var decoded = DecodeBase64(line[prefix.Length..].Split('#')[0], 90000);
            if (decoded == null) break;
            var profile = ParseNative(decoded);
            return profile?.Kind == (prefix == "openvpn://" ? "openvpn" : "wireguard") ? profile : null;
        }
        if (line.Length is < 8 or > 8192) return null;
        var split = line.IndexOf("://", StringComparison.Ordinal);
        if (split < 1) return null;
        var scheme = line[..split].ToLowerInvariant();
        var tail = line[(split + 3)..];
        int hash = tail.IndexOf('#');
        string address = hash < 0 ? tail : tail[..hash];
        string? name = hash < 0 ? null : Uri.UnescapeDataString(tail[(hash + 1)..]);
        if (scheme == "ssh")
        {
            try {
                NativeProfile.Validate("ssh", line);
                var profile = NativeProfile.ParseSsh(line);
                return profile.Local == null && profile.Remote == null ? Create("ssh", line, name) : null;
            }
            catch (ArgumentException) { return null; }
        }
        if (!Schemes.Contains(scheme)) return null;
        if (scheme == "vmess" && !address.Contains('@'))
        {
            var decoded = DecodeBase64(address, 8192);
            if (decoded is null) return null;
            try
            {
                using var doc = JsonDocument.Parse(decoded, new JsonDocumentOptions { MaxDepth = 8 });
                var root = doc.RootElement;
                if (root.ValueKind != JsonValueKind.Object || string.IsNullOrWhiteSpace(String(root, "add")) ||
                    string.IsNullOrWhiteSpace(String(root, "id")) || !TryPort(root, "port")) return null;
                return Create("vmess", line, name ?? String(root, "ps"));
            }
            catch (JsonException) { return null; }
        }
        if (scheme is "ss" or "shadowsocks" && !address.Contains('@'))
        {
            var decoded = DecodeBase64(address, 8192);
            if (decoded is null || !decoded.Contains('@') ||
                !Uri.TryCreate("ss://" + decoded, UriKind.Absolute, out var legacy) || !Endpoint(legacy)) return null;
            return Create("ss", line, name);
        }
        if (scheme is "ssr" or "shadowsocksr")
        {
            var decoded = DecodeBase64(address, 8192);
            if (decoded is null || decoded.Split(':').Length < 6) return null;
            return Create("ssr", line, name);
        }
        if (!Uri.TryCreate(line, UriKind.Absolute, out var uri) || !Endpoint(uri)) return null;
        if (scheme == "http" && uri.UserInfo.Length == 0 && name is null) return null; // not an ordinary web URL
        return Create(Normalize(scheme), line, name);
    }

    private static bool Endpoint(Uri uri) => uri.Host.Length > 0 && uri.Port is > 0 and <= 65535;
    private static string? String(JsonElement item, string name) =>
        item.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.String ? value.GetString() : null;
    private static bool TryPort(JsonElement item, string name) =>
        item.TryGetProperty(name, out var p) && (p.ValueKind is JsonValueKind.String or JsonValueKind.Number) &&
        int.TryParse(p.ToString(), NumberStyles.None, CultureInfo.InvariantCulture, out int port) && port is > 0 and <= 65535;

    private static string Normalize(string scheme) => scheme switch
    {
        "hy2" => "hysteria2", "shadowsocks" => "ss", "shadowsocksr" => "ssr",
        "socks" or "socks5h" => "socks5", "wg" or "wireguard" => "wireguard-link",
        "openvpn" => "openvpn-link", "http" or "http-proxy" => "http-proxy", _ => scheme
    };

    private static SubscriptionEntry Create(string kind, string value, string? name)
    {
        name = string.Concat((name ?? "").EnumerateRunes().Where(r => Rune.GetUnicodeCategory(r) is not
            (UnicodeCategory.Control or UnicodeCategory.Format)).Take(60).Select(r => r.ToString())).Trim();
        if (name.Length == 0 || name.Contains("://", StringComparison.Ordinal))
            name = "کانفیگ " + kind.ToUpperInvariant();
        return new SubscriptionEntry(Guid.NewGuid(), kind, name, value, DateTimeOffset.UtcNow);
    }

    private static string? DecodeBase64(string text, int max)
    {
        if (text.Length > max) return null;
        try
        {
            string encoded = string.Concat(text.Where(c => !char.IsWhiteSpace(c))).Replace('-', '+').Replace('_', '/');
            if (encoded.Length % 4 != 0) encoded = encoded.PadRight((encoded.Length + 3) / 4 * 4, '=');
            byte[] decoded = Convert.FromBase64String(encoded);
            try { return Utf8.GetString(decoded); }
            finally { CryptographicOperations.ZeroMemory(decoded); }
        }
        catch (Exception ex) when (ex is FormatException or DecoderFallbackException) { return null; }
    }
}
