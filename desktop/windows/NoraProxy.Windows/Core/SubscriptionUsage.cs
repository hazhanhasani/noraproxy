using System.Globalization;

namespace NoraProxy.Windows.Core;

/// Keep only the four verified numeric counters supplied by the provider.
internal sealed record SubscriptionUsage(long? Upload, long? Download, long? Total, long? Expire)
{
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

    internal string Traffic()
    {
        if (Total is not long total) return "حجم نامشخص";
        if (total == 0) return "حجم نامحدود";
        if (Used is not long used) return "مصرف نامشخص";
        string[] units = ["بایت", "کیلوبایت", "مگابایت", "گیگابایت", "ترابایت"];
        double value = Math.Max(0, total - used);
        int i = 0;
        while (value >= 1024 && i < units.Length - 1) { value /= 1024; i++; }
        return Persian(value.ToString(i == 0 ? "0" : "0.0", CultureInfo.InvariantCulture)) + " " + units[i] + " باقی‌مانده";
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
