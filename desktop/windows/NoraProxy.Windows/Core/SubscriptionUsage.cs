using System.Globalization;

namespace NoraProxy.Windows.Core;

/// Keep only the four verified numeric counters supplied by the provider.
internal sealed record SubscriptionUsage(long? Upload, long? Download, long? Total, long? Expire)
{
    [System.Text.Json.Serialization.JsonInclude]
    internal DateTimeOffset? FetchedAt { get; init; }

    internal static SubscriptionUsage? Parse(IEnumerable<string> headers)
    {
        var fields = new Dictionary<string, long>(StringComparer.OrdinalIgnoreCase);
        int size = 0;
        foreach (var header in headers)
        {
            if ((size += header.Length) > 1024) return null;
            foreach (var part in header.Split([';', ','], StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries))
            {
                var field = part.Split('=', 2, StringSplitOptions.TrimEntries);
                if (field[0].ToLowerInvariant() is not ("upload" or "download" or "total" or "expire")) continue;
                if (field.Length != 2 || !long.TryParse(field[1], NumberStyles.None, CultureInfo.InvariantCulture, out var value)
                    || !fields.TryAdd(field[0], value)) return null;
            }
        }
        long? Get(string key) => fields.TryGetValue(key, out var n) ? n : null;
        return Get("total") == null && Get("expire") == null ? null :
            new(Get("upload"), Get("download"), Get("total"), Get("expire"));
    }

    private long? Used => Upload is long up && Download is long down
        ? up > long.MaxValue - down ? long.MaxValue : up + down : null;
    internal double? Percent => Total is > 0 && Used is long used ?
        Math.Min(100, 100.0 * used / Total.Value) : null;

    internal static string Persian(string value) =>
        string.Concat(value.Select(c => char.IsAsciiDigit(c) ? (char)('۰' + c - '0') : c == '.' ? '٫' : c));

    private static string Bytes(long value)
    {
        string[] units = ["بایت", "کیلوبایت", "مگابایت", "گیگابایت", "ترابایت"];
        double display = value;
        int i = 0;
        while (display >= 1024 && i < units.Length - 1) { display /= 1024; i++; }
        return Persian(display.ToString(i == 0 ? "0" : "0.0", CultureInfo.InvariantCulture)) + " " + units[i];
    }

    private static string OptionalBytes(long? value) => value is long bytes ? Bytes(bytes) : "نامشخص";
    private static string Date(DateTimeOffset value) =>
        Persian(value.ToLocalTime().ToString("yyyy/MM/dd HH:mm", CultureInfo.InvariantCulture));

    internal string Details(string name, int usable)
    {
        var expiry = Expire switch
        {
            null => "نامشخص",
            0 => "نامحدود",
            > 253402300799 => "نامعتبر",
            long t when t > 0 => Date(DateTimeOffset.FromUnixTimeSeconds(t)),
            _ => "نامعتبر"
        };
        return string.Join(Environment.NewLine, name,
            "حجم کل: " + (Total == 0 ? "نامحدود" : OptionalBytes(Total)),
            "مصرف: " + OptionalBytes(Used),
            "بارگیری: " + OptionalBytes(Download),
            "بارگذاری: " + OptionalBytes(Upload),
            "درصد مصرف: " + (Percent is double p ? Persian(p.ToString("0.#", CultureInfo.InvariantCulture)) + "٪" : "نامشخص"),
            "تاریخ انقضا: " + expiry,
            "آخرین دریافت: " + (FetchedAt is DateTimeOffset time ? Date(time) : "نامشخص"),
            "مسیر قابل‌انتخاب: " + Persian(usable.ToString(CultureInfo.InvariantCulture)));
    }

    internal string Traffic()
    {
        if (Total is not long total) return "حجم نامشخص";
        if (total == 0) return "حجم نامحدود";
        if (Used is not long used) return "مصرف نامشخص";
        return Bytes(Math.Max(0, total - used)) + " باقی‌مانده";
    }

    internal string Validity(long now)
    {
        if (Expire is not long expiry) return "اعتبار نامشخص";
        if (expiry == 0) return "اعتبار نامحدود";
        if (expiry <= now) return "منقضی شده";
        long days = 1 + (expiry - now - 1) / 86400;
        return Persian(days.ToString(CultureInfo.InvariantCulture)) + " روز باقی‌مانده";
    }
}
