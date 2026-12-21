using NoraProxy.Windows.Core;
using System.Globalization;

internal static class WindowsThemeLocationTests
{
    internal static void Run()
    {
        ThemeForegroundFix Fix(double lat, double lon, double accuracy = 1500) => new(lat, lon, accuracy);
        var none = new WindowsRegionalTheme(ThemeRegionScope.None, null, null, null, "nora", null);
        var authored = new (string City, string Region, double Latitude, double Longitude)[]
        {
            ("sanandaj", "kurdistan", 35.31, 47), ("rasht", "gilan", 37.28, 49.59),
            ("tehran", "tehran", 35.69, 51.42), ("isfahan", "isfahan", 32.65, 51.68),
            ("shiraz", "fars", 29.61, 52.53), ("tabriz", "east-azerbaijan", 38.08, 46.29)
        };
        foreach (var (city, region, latitude, longitude) in authored)
            Require(WindowsThemeLocation.ResolveRegionalTheme(Fix(latitude, longitude)) ==
                new WindowsRegionalTheme(ThemeRegionScope.City, "IR", region, city, city, ThemeHemisphere.North), city);

        var gilan = new ThemeSameFixArea("IR", "gilan");
        Require(WindowsThemeLocation.ResolveRegionalTheme(Fix(37.50, 49.20), gilan) ==
            new WindowsRegionalTheme(ThemeRegionScope.Region, "IR", "gilan", null, "caspian", ThemeHemisphere.North),
            "verified context regional fallback");
        Require(WindowsThemeLocation.ResolveRegionalTheme(Fix(27.51, 55.30), new("IR", "hormozgan")).SceneId == "gulf" &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(32.32, 55.21), new("IR", "yazd")).SceneId == "desert" &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(37.50, 49.20)) == (none with { Hemisphere = ThemeHemisphere.North }) &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(37.50, 49.20), new(null, "gilan")).SceneId == "nora",
            "verified regional categories only");
        var aus = WindowsThemeLocation.ResolveRegionalTheme(Fix(-38, 145), new("AU"));
        Require(aus == new WindowsRegionalTheme(ThemeRegionScope.Country, "AU", null, null, "nora", ThemeHemisphere.South) &&
            WindowsThemeLocation.MatchesTarget(aus, "AU", null, null) &&
            !WindowsThemeLocation.MatchesTarget(aus, "AU", "victoria", null) &&
            !WindowsThemeLocation.MatchesTarget(aus, "IR", null, null), "country-only fallback");

        Require(WindowsThemeLocation.ResolveRegionalTheme(Fix(35.31, 47, 8500)).City is null &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(37.35, 49.59, 3500), gilan).SceneId == "caspian" &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(37.39, 49.68)).City is null &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(35.69, 51.42), new("AF")).City is null &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(35.69, 51.42), new("IR", "alborz")).City is null,
            "no nearest-city guesses for uncertain, outside, or conflicting fixes");

        foreach (var rejected in new ThemeForegroundFix?[]
        {
            null, Fix(double.NaN, 47), Fix(91, 47), Fix(35, 180.1), Fix(35, 47, 0),
            Fix(35, 47, -1), Fix(35, 47, double.PositiveInfinity), Fix(35, 47, 50_001)
        })
            Require(WindowsThemeLocation.ResolveRegionalTheme(rejected, new("IR", "kurdistan")) == none,
                "revoked or invalid input discards even supplied area");
        var uncertain = WindowsThemeLocation.ResolveRegionalTheme(Fix(-0.005, 179.996, 2500), new("KI"));
        Require(uncertain.Hemisphere is null && uncertain.City is null &&
            WindowsThemeLocation.ResolveRegionalTheme(Fix(-0.2, -180)).Hemisphere == ThemeHemisphere.South,
            "hemisphere uses full uncertainty disc");

        var sanandaj = WindowsThemeLocation.ResolveRegionalTheme(Fix(35.31, 47));
        Require(WindowsThemeLocation.MatchesTarget(sanandaj, null, null, null) &&
            WindowsThemeLocation.MatchesTarget(none, null, null, null) &&
            WindowsThemeLocation.MatchesTarget(sanandaj, "IR", "kurdistan", "sanandaj") &&
            WindowsThemeLocation.MatchesTarget(sanandaj, "IR", null, "sanandaj") &&
            !WindowsThemeLocation.MatchesTarget(sanandaj, "IR", "fars", "sanandaj") &&
            !WindowsThemeLocation.MatchesTarget(sanandaj, null, null, "sanandaj") &&
            !WindowsThemeLocation.MatchesTarget(sanandaj, "ir", null, "sanandaj") &&
            !WindowsThemeLocation.MatchesTarget(none, "IR", null, null) &&
            !WindowsThemeLocation.MatchesTarget(sanandaj, "ZZ", null, null),
            "hierarchical target matching is exact and invalid scopes fail closed");

        var now = DateTimeOffset.Parse("2026-06-21T12:00:00Z", CultureInfo.InvariantCulture);
        var south = WindowsThemeLocation.ResolvePresentation(now, TimeZoneInfo.Utc, Fix(-38, 145), new("AU"));
        var ambiguous = WindowsThemeLocation.ResolvePresentation(now, TimeZoneInfo.Utc, Fix(-0.2, 0, 50000));
        var fallback = WindowsThemeLocation.ResolvePresentation(now, TimeZoneInfo.Utc, null, new("AU", "victoria"));
        Require(south.Presentation.Season == DynamicSeason.Winter && south.Location == aus &&
            ambiguous.Presentation.Season == DynamicSeason.Summer && ambiguous.Location.Hemisphere is null &&
            fallback.Presentation.Season == DynamicSeason.Summer && fallback.Location == none,
            "native presentation only changes hemisphere with positive evidence");
        var ny = DateTimeOffset.Parse("2026-03-20T11:01:00Z", CultureInfo.InvariantCulture);
        var nyZone = TimeZoneInfo.FindSystemTimeZoneById("America/New_York");
        Require(WindowsThemeLocation.ResolvePresentation(ny, nyZone, Fix(40.75, -74)).Presentation.Daypart == DynamicDaypart.Sunrise &&
            WindowsThemeLocation.ResolvePresentation(ny, nyZone, null).Presentation.Daypart == DynamicDaypart.Morning,
            "injected fix owns solar evidence without changing clock fallback");
        Console.WriteLine("Nora Dynamic Themes: native offline region and scene fixtures passed.");
    }

    private static void Require(bool check, string scenario)
    {
        if (!check) throw new InvalidOperationException("Windows regional theme contract: " + scenario);
    }
}
