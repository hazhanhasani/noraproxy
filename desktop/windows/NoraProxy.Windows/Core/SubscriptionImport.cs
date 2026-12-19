namespace NoraProxy.Windows.Core;

/// <summary>Strict offline importer: no network or DNS resolution is performed.</summary>
public static class SubscriptionImport
{
    private static readonly HashSet<string> Protocols = new(StringComparer.OrdinalIgnoreCase)
    {
        "vless", "vmess", "trojan", "ss", "hysteria2", "hy2", "tuic"
    };

    // Only unwrap explicit Matelink imports. Ordinary /sub/ links remain unchanged.
    internal static string PanelEndpoint(string link)
    {
        const string invalid = "لینک Matelink معتبر نیست. لینک HTTPS پنل را بررسی کنید.";
        if (!Uri.TryCreate(link, UriKind.Absolute, out var wrapper) || wrapper.Scheme != "matelink")
            throw new ArgumentException(invalid);
        var urls = wrapper.Query.TrimStart('?').Split('&').Where(x => x.StartsWith("url=", StringComparison.Ordinal)).ToArray();
        if (urls.Length != 1 || !Uri.TryCreate(Uri.UnescapeDataString(urls[0][4..]), UriKind.Absolute, out var source) ||
            source.Scheme != "https" || source.UserInfo.Length != 0 || source.IsLoopback ||
            source.Host.Length == 0 || source.Query.Length != 0 || source.Fragment.Length != 0)
            throw new ArgumentException(invalid);
        var parts = source.AbsolutePath.Trim('/').Split('/');
        if (parts.Length < 2 || parts[^2] != "sub" || parts[^1] == "settings" ||
            parts.Any(x => x.Length == 0 || x.Any(c => !char.IsAsciiLetterOrDigit(c) && c is not ('-' or '_' or '.' or '~'))))
            throw new ArgumentException(invalid);
        var prefix = parts.Take(parts.Length - 2).ToList();
        if (prefix.LastOrDefault() == "api") prefix.RemoveAt(prefix.Count - 1);
        prefix.AddRange(["api", "sub", parts[^1], "subscription"]);
        return source.GetLeftPart(UriPartial.Authority) + "/" + string.Join("/", prefix) + "?format=json";
    }

    public static IReadOnlyList<SubscriptionEntry> Parse(string input)
    {
        if (string.IsNullOrWhiteSpace(input))
            throw new ArgumentException("لینک اشتراک یا کانفیگ را وارد کنید.");
        if (input.Length > 65_536)
            throw new ArgumentException("متن ورودی بیش از حد طولانی است.");

        var text = input.TrimStart('\uFEFF').Replace("\r\n", "\n").Trim();
        if (NativeProfile.Detect(text) is { } native)
        {
            NativeProfile.Validate(native, text);
            var id = Guid.NewGuid();
            var title = native switch { "openvpn" => "OpenVPN", "wireguard" => "WireGuard", _ => "SSH" };
            return [new SubscriptionEntry(id, native, title + " · " + id.ToString("N")[..6], text, DateTimeOffset.UtcNow)];
        }

        // Accept an offline subscription export without following embedded URLs.
        if (text.StartsWith('{') || text.StartsWith('[') || !text.Contains("://"))
        {
            try
            {
                var bundle = SubscriptionFormats.Parse(text);
                if (bundle.Skipped != 0)
                    throw new ArgumentException("برخی ورودی‌ها معتبر نیستند. فایل را بررسی کنید.");
                return bundle;
            }
            catch (System.IO.InvalidDataException ex) { throw new ArgumentException(ex.Message); }
        }

        var lines = text.Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
        if (lines.Length > 500)
            throw new ArgumentException("در هر بار حداکثر ۵۰۰ ورودی پشتیبانی می‌شود.");

        var entries = new List<SubscriptionEntry>();
        var unique = new HashSet<string>(StringComparer.Ordinal);
        foreach (var raw in lines)
        {
            var value = raw.TrimEnd('\r').Trim();
            if (value.StartsWith("matelink://", StringComparison.OrdinalIgnoreCase)) value = PanelEndpoint(value);
            if (value.Any(char.IsControl))
                throw new ArgumentException("متن دارای کاراکتر نامعتبر است.");
            // These payloads can contain '/', '+' or '=' in place of a URI authority.
            // Only bypass the generic URI parser if the protocol parser accepts the link.
            if (value.StartsWith("vmess://", StringComparison.OrdinalIgnoreCase) ||
                value.StartsWith("ss://", StringComparison.OrdinalIgnoreCase))
            {
                var protocol = value[..value.IndexOf(':')].ToLowerInvariant();
                var candidate = new SubscriptionEntry(Guid.NewGuid(), protocol,
                    $"کانفیگ {protocol.ToUpperInvariant()} {entries.Count + 1}", value, DateTimeOffset.UtcNow);
                if (candidate.CanUseXray)
                {
                    if (unique.Add(value)) entries.Add(candidate);
                    continue;
                }
            }
            if (!Uri.TryCreate(value, UriKind.Absolute, out var uri))
                throw new ArgumentException("آدرس اشتراک یا کانفیگ معتبر نیست.");

            var scheme = uri.Scheme.ToLowerInvariant();
            var isHttps = scheme == Uri.UriSchemeHttps;
            if (!isHttps && !Protocols.Contains(scheme))
                throw new ArgumentException("فقط اشتراک HTTPS و کانفیگ‌های شناخته‌شده قابل افزودن‌اند.");

            if (isHttps && (string.IsNullOrWhiteSpace(uri.Host) ||
                            !string.IsNullOrEmpty(uri.UserInfo) ||
                            uri.Host.Equals("localhost", StringComparison.OrdinalIgnoreCase) ||
                            uri.Host.EndsWith(".localhost", StringComparison.OrdinalIgnoreCase)))
                throw new ArgumentException("آدرس اشتراک HTTPS معتبر نیست.");

            if (!unique.Add(value)) continue;
            var count = entries.Count + 1;
            var kind = isHttps ? "subscription" : scheme;
            var display = isHttps ? $"اشتراک {count}" : $"کانفیگ {scheme.ToUpperInvariant()} {count}";
            entries.Add(new SubscriptionEntry(Guid.NewGuid(), kind, display, value, DateTimeOffset.UtcNow));
        }
        if (entries.Count == 0) throw new ArgumentException("ورودی قابل افزودن پیدا نشد.");
        return entries;
    }
}

