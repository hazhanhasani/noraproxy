using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace NoraProxy.Windows.Core;

internal sealed record LocationCountry(string Code, string Name)
{
    private static readonly Regex Tokens = new(
        @"(?<![^\s|\[\]()_–—-])[A-Z]{2}(?![^\s|\[\]()_–—-])",
        RegexOptions.CultureInvariant);
    // Whole labels only: a normal route called "GB London" or "GB" is not quota metadata.
    private static readonly Regex ProviderCounter = new(
        @"^(?:(?:GB|Days)\s+[0-9]+(?:[.,][0-9]+)?|[0-9]+(?:[.,][0-9]+)?\s+(?:GB|Days))$",
        RegexOptions.CultureInvariant | RegexOptions.IgnoreCase);

    internal static bool IsProviderCounter(string label) =>
        label.Length <= 80 && ProviderCounter.IsMatch(label.Trim());

    private static readonly Dictionary<string, string> LocalNames = new()
    {
        ["FR"] = "فرانسه", ["DE"] = "آلمان", ["GB"] = "بریتانیا", ["US"] = "ایالات متحده",
        ["NL"] = "هلند", ["TR"] = "ترکیه", ["IR"] = "ایران", ["CA"] = "کانادا",
        ["AE"] = "امارات", ["FI"] = "فنلاند", ["SE"] = "سوئد", ["JP"] = "ژاپن",
        ["CH"] = "سوئیس", ["IT"] = "ایتالیا", ["ES"] = "اسپانیا", ["XK"] = "کوزوو"
    };

    private static LocationCountry? FromCode(string code)
    {
        if (code == "XK") return new(code, LocalNames[code]);
        try
        {
            var region = new RegionInfo(code);
            if (!string.Equals(code, region.TwoLetterISORegionName, StringComparison.Ordinal))
                return null;
            return new(code, LocalNames.GetValueOrDefault(code, region.EnglishName));
        }
        catch (ArgumentException) { return null; }
    }

    private static readonly Lazy<IReadOnlyDictionary<string, LocationCountry>> ExplicitNames = new(() =>
    {
        // Match a complete country name only, not fragments of an arbitrary server title.
        var names = new Dictionary<string, List<LocationCountry>>(StringComparer.OrdinalIgnoreCase);
        void Add(string label, LocationCountry region)
        {
            if (!names.TryGetValue(label, out var values)) names.Add(label, values = []);
            if (!values.Any(item => item.Code == region.Code)) values.Add(region);
        }
        for (char first = 'A'; first <= 'Z'; first++)
        for (char second = 'A'; second <= 'Z'; second++)
        {
            string code = $"{first}{second}";
            var region = FromCode(code);
            if (region is null) continue;
            Add(region.Name, region);
            if (code != "XK") Add(new RegionInfo(code).EnglishName, region);
        }
        return names.Where(pair => pair.Value.Count == 1)
            .ToDictionary(pair => pair.Key, pair => pair.Value[0], StringComparer.OrdinalIgnoreCase);
    });

    public static LocationCountry? Identify(string label)
    {
        if (string.IsNullOrWhiteSpace(label) || label.Length > 512 || label.Contains("://", StringComparison.Ordinal) ||
            IsProviderCounter(label))
            return null;
        const int regionalIndicator = 0x1F1E6;
        LocationCountry? flag = null;
        var previous = -1;
        foreach (var rune in label.EnumerateRunes())
        {
            var current = rune.Value - regionalIndicator;
            if (current is < 0 or > 25) { previous = -1; continue; }
            if (previous < 0) { previous = current; continue; }
            var pair = $"{(char)('A' + previous)}{(char)('A' + current)}";
            var candidate = FromCode(pair);
            if (flag is not null && candidate is not null && candidate.Code != flag.Code) return null;
            flag ??= candidate;
            previous = -1;
        }
        if (flag is not null) return flag;

        LocationCountry? token = null;
        foreach (Match match in Tokens.Matches(label))
        {
            var candidate = FromCode(match.Value);
            if (candidate is null) continue;
            if (token is not null && token.Code != candidate.Code) return null;
            token = candidate;
        }
        return token ?? ExplicitNames.Value.GetValueOrDefault(label.Trim());
    }
}
