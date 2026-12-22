using NoraProxy.Windows.Core;
using System.Globalization;

internal static class WindowsThemeSkyTests
{
    internal static void Run()
    {
        var ny = CoarseThemeLocation.FromCoordinates(40.75, -74);
        var rasht = CoarseThemeLocation.FromCoordinates(37.2794, 49.5832);
        Require(rasht is { Latitude: 37.25, Longitude: 49.5 }, "rounded cell");
        var dateLine = CoarseThemeLocation.FromCoordinates(-0.02, 179.99);
        Require(dateLine is { Latitude: 0, Longitude: -180 } &&
            BitConverter.DoubleToInt64Bits(dateLine.Value.Latitude) == 0, "normalized antimeridian and signed zero");
        Require(CoarseThemeLocation.FromCoordinates(0.125, -0.125) is { Latitude: .25, Longitude: 0 },
            "JavaScript-compatible quarter-degree ties");
        foreach (var (lat, lon) in new (double, double)[]
        {
            (91, 20), (0, -180.01), (double.PositiveInfinity, 0), (0, double.NaN)
        })
            Require(CoarseThemeLocation.FromCoordinates(lat, lon) is null, "bad location fallback");

        TimeZoneInfo Zone(string name) => TimeZoneInfo.FindSystemTimeZoneById(name);
        var east = Zone("America/New_York");
        var nyTimes = WindowsThemeSky.SolarForCivilDay(new(2026, 3, 20), east, ny);
        Require(nyTimes is { Mode: ThemeSolarMode.Normal, SunriseLocalMinute: 421, NoonLocalMinute: 784, SunsetLocalMinute: 1147 } &&
            nyTimes.SunriseUtc?.ToUnixTimeMilliseconds() == 1774004460000L &&
            nyTimes.NoonUtc?.ToUnixTimeMilliseconds() == 1774026240000L &&
            nyTimes.SunsetUtc?.ToUnixTimeMilliseconds() == 1774048020000L, "exact New York equinox reference");

        var marchDst = WindowsThemeSky.SolarForCivilDay(new(2026, 3, 8), east, ny);
        var fixedEast = TimeZoneInfo.CreateCustomTimeZone("fixture-fixed-east", TimeSpan.FromHours(-5), "Fixed", "Fixed");
        var marchFixed = WindowsThemeSky.SolarForCivilDay(new(2026, 3, 8), fixedEast, ny);
        Require(marchDst is { Mode: ThemeSolarMode.Normal, SunriseLocalMinute: 441, NoonLocalMinute: 787, SunsetLocalMinute: 1133 } &&
            marchFixed is { Mode: ThemeSolarMode.Normal, SunriseLocalMinute: 381, NoonLocalMinute: 727, SunsetLocalMinute: 1073 } &&
            marchDst.SunriseUtc == marchFixed.SunriseUtc &&
            marchDst.SunriseUtc?.ToUnixTimeMilliseconds() == 1772968860000L, "same UTC instant across DST");

        var kiritimati = WindowsThemeSky.SolarForCivilDay("2026-03-20", "Pacific/Kiritimati",
            CoarseThemeLocation.FromCoordinates(2, -157.5));
        Require(kiritimati is { Mode: ThemeSolarMode.Normal, SunriseLocalMinute: 395, NoonLocalMinute: 758, SunsetLocalMinute: 1121 } &&
            kiritimati.SunriseUtc?.ToUnixTimeMilliseconds() == 1773938100000L, "prior UTC date at antimeridian");

        var tromso = CoarseThemeLocation.FromCoordinates(69.75, 19);
        var summer = WindowsThemeSky.SolarForCivilDay("2026-06-21", "Europe/Oslo", tromso);
        var winter = WindowsThemeSky.SolarForCivilDay("2026-12-21", "Europe/Oslo", tromso);
        Require(summer.Mode == ThemeSolarMode.PolarDay && summer.SunriseUtc is null &&
            winter.Mode == ThemeSolarMode.PolarNight && winter.SunsetUtc is null, "polar status without invented crossings");
        var fallback = WindowsThemeSky.SolarForCivilDay("2026-02-30", "UTC", ny);
        Require(fallback.Mode == ThemeSolarMode.ClockFallback, "invalid Gregorian date");
        Require(WindowsThemeSky.SolarForCivilDay("2026-03-20", "not-a-zone", ny).Mode == ThemeSolarMode.ClockFallback,
            "unknown timezone");
        Require(WindowsThemeSky.SolarForCivilDay("2026-03-20", "UTC", null).Mode == ThemeSolarMode.ClockFallback,
            "no location");
        var apia = CoarseThemeLocation.FromCoordinates(-13.75, -171.75);
        Require(WindowsThemeSky.SolarForCivilDay("2011-12-30", "Pacific/Apia", apia).Mode == ThemeSolarMode.ClockFallback,
            "Apia missing civil date via IANA ID");
        // Deliberately emulate OS rules that do not encode the historical skip. Both IDs still
        // reject just the missing date, not any instant or date in Samoa or a fixed UTC+14 zone.
        foreach (var alias in new[] { "Pacific/Apia", "Samoa Standard Time" })
        {
            var uncorrectedZone = TimeZoneInfo.CreateCustomTimeZone(alias, TimeSpan.FromHours(14), alias, alias);
            Require(WindowsThemeSky.SolarForCivilDay(new(2011, 12, 30), uncorrectedZone, apia) is
                { Mode: ThemeSolarMode.ClockFallback, SunriseUtc: null, SunsetUtc: null },
                "Apia missing civil day even when OS admits it: " + alias);
            Require(WindowsThemeSky.SolarForCivilDay(new(2011, 12, 31), uncorrectedZone, apia).Mode == ThemeSolarMode.Normal,
                "Apia adjacent civil day remains valid: " + alias);
        }
        var otherZone = TimeZoneInfo.CreateCustomTimeZone("test-utc-plus-14", TimeSpan.FromHours(14), "Other", "Other");
        Require(WindowsThemeSky.SolarForCivilDay(new(2011, 12, 30), otherZone, apia).Mode == ThemeSolarMode.Normal,
            "no global blanket skip for a real civil day in another zone");

        var rise = nyTimes.SunriseUtc!.Value;
        var noon = nyTimes.NoonUtc!.Value;
        var dusk = nyTimes.SunsetUtc!.Value;
        var dayparts = new (DateTimeOffset, DynamicDaypart)[]
        {
            (rise.AddMinutes(-61), DynamicDaypart.Midnight),
            (rise.AddMinutes(-60), DynamicDaypart.Dawn),
            (rise, DynamicDaypart.Sunrise),
            (rise.AddMinutes(65), DynamicDaypart.Morning),
            (noon, DynamicDaypart.Noon),
            (noon.AddMinutes(75), DynamicDaypart.Afternoon),
            (dusk, DynamicDaypart.Sunset),
            (dusk.AddMinutes(30), DynamicDaypart.Evening),
            (dusk.AddMinutes(180), DynamicDaypart.Midnight)
        };
        foreach (var (utc, expected) in dayparts)
            Require(WindowsThemeSky.SolarDaypart(utc, nyTimes) == expected, "solar daypart boundary: " + expected);
        Require(WindowsThemeSky.SolarDaypart(rise, fallback) is null &&
            WindowsThemeSky.SolarDaypart(rise, summer) is null, "polar/fallback use the caller's clock");
        var transition = Instant("2026-03-20T11:01:00Z");
        Require(WindowsThemeSky.ResolveScene(transition, east, ny).Daypart == DynamicDaypart.Sunrise &&
            WindowsThemeSky.ResolveScene(transition, east, null).Daypart == DynamicDaypart.Morning,
            "injected location changes only actual solar phase; no location uses wall time");

        var epoch = Instant("2000-01-06T18:14:00Z");
        var full = Instant("2000-01-21T04:40:00Z");
        var moonNow = Instant("2026-12-22T14:00:00Z");
        Require(WindowsThemeSky.LunarPhase(epoch) is { Phase: ThemeLunarPhase.New, Illuminated: 0, Waxing: true }, "lunar epoch");
        Require(WindowsThemeSky.LunarPhase(full) is { Phase: ThemeLunarPhase.Full, Illuminated: > .99 } &&
            WindowsThemeSky.LunarPhase(moonNow) is { Phase: ThemeLunarPhase.Full, Illuminated: > .97 } &&
            WindowsThemeSky.LunarPhase(moonNow) == WindowsThemeSky.LunarPhase(moonNow.ToOffset(TimeSpan.FromHours(14))),
            "UTC lunar phase and illumination reference");
        Require(WindowsThemeSky.LunarPhase(Instant("1900-12-31T23:59:59Z")) is null &&
            WindowsThemeSky.LunarPhase(Instant("2100-01-01T00:00:00Z")) is null, "lunar date range");
        Console.WriteLine("Nora Dynamic Themes: native solar/lunar and civil-time fixtures passed.");
    }

    private static DateTimeOffset Instant(string text) => DateTimeOffset.Parse(text, CultureInfo.InvariantCulture);

    private static void Require(bool check, string scenario)
    {
        if (!check) throw new InvalidOperationException("Windows dynamic sky fixture: " + scenario);
    }
}
