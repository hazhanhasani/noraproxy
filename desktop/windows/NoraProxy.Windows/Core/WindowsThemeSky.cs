using System.Globalization;

namespace NoraProxy.Windows.Core;

// Coarse device context for decoration only. No network or permission code should be
// able to enter this pure policy, and the resulting scene holds no coordinates.
internal readonly record struct CoarseThemeLocation
{
    internal double Latitude { get; }
    internal double Longitude { get; }
    private CoarseThemeLocation(double latitude, double longitude) =>
        (Latitude, Longitude) = (latitude, longitude);

    internal static CoarseThemeLocation? FromCoordinates(double latitude, double longitude)
    {
        if (!double.IsFinite(latitude) || latitude is < -90 or > 90 ||
            !double.IsFinite(longitude) || longitude is < -180 or > 180) return null;
        var y = Math.Floor(latitude * 4 + .5) / 4;
        var x = Math.Floor(longitude * 4 + .5) / 4;
        return new CoarseThemeLocation(y == 0 ? 0 : y, x == 180 ? -180 : x == 0 ? 0 : x);
    }
}

internal enum ThemeSolarMode { ClockFallback, Normal, PolarDay, PolarNight }

internal readonly record struct ThemeSolarDay(
    ThemeSolarMode Mode, DateTimeOffset? SunriseUtc = null, DateTimeOffset? NoonUtc = null,
    DateTimeOffset? SunsetUtc = null, int? SunriseLocalMinute = null, int? NoonLocalMinute = null,
    int? SunsetLocalMinute = null);

internal enum ThemeLunarPhase
{ New, WaxingCrescent, FirstQuarter, WaxingGibbous, Full, WaningGibbous, LastQuarter, WaningCrescent }

internal readonly record struct ThemeLunarAppearance(ThemeLunarPhase Phase, double Illuminated, bool Waxing);

internal static class WindowsThemeSky
{
    // Same approximate visual policy as design/nora-dynamic-themes/climate-reference.mjs.
    // Outputs are not ephemerides and should not be used for navigation, religious time or weather forecasting.
    private const double Rad = Math.PI / 180;
    private const long Minute = 60_000, Day = 1440 * Minute;
    private const double SynodicDays = 29.530588;
    private static readonly DateTimeOffset MoonEpoch = new(2000, 1, 6, 18, 14, 0, TimeSpan.Zero);
    private static readonly DateTimeOffset MinLunar = new(1901, 1, 1, 0, 0, 0, TimeSpan.Zero);
    private static readonly DateTimeOffset MaxLunar = new(2100, 1, 1, 0, 0, 0, TimeSpan.Zero);

    internal static ThemeLunarAppearance? LunarPhase(DateTimeOffset utc)
    {
        if (utc < MinLunar || utc >= MaxLunar) return null;
        var cycles = (utc.ToUnixTimeMilliseconds() - MoonEpoch.ToUnixTimeMilliseconds()) / (Day * SynodicDays);
        var fraction = cycles - Math.Floor(cycles);
        var phase = (ThemeLunarPhase)(Round(fraction * 8) % 8);
        return new ThemeLunarAppearance(phase, (1 - Math.Cos(2 * Math.PI * fraction)) / 2, fraction < .5);
    }

    internal static ThemeSolarDay SolarForCivilDay(string? civilDate, string? zoneId, CoarseThemeLocation? position)
    {
        if (!DateOnly.TryParseExact(civilDate, "yyyy-MM-dd", CultureInfo.InvariantCulture,
            DateTimeStyles.None, out var date) || string.IsNullOrWhiteSpace(zoneId) || position is null ||
            !TimeZoneInfo.TryFindSystemTimeZoneById(zoneId, out var zone)) return default;
        return SolarForCivilDay(date, zone, position);
    }

    internal static ThemeSolarDay SolarForCivilDay(DateOnly civil, TimeZoneInfo? zone, CoarseThemeLocation? position)
    {
        if (civil.Year is < 1901 or > 2099 || zone is null || position is not { } loc ||
            IsKnownSkippedCivilDate(civil, zone.Id)) return default;
        // An event for the requested civil day need not occur on the same UTC date.
        var nominalUtc = new DateTimeOffset(civil.ToDateTime(TimeOnly.MinValue, DateTimeKind.Utc));
        (UtcSolar Event, int NoonWallMinute)? best = null;
        for (var dayOffset = -2; dayOffset <= 2; dayOffset++)
        {
            var candidate = ComputeSolarDay(nominalUtc.AddDays(dayOffset), loc);
            var shown = TimeZoneInfo.ConvertTime(candidate.Noon, zone);
            if (DateOnly.FromDateTime(shown.DateTime) != civil) continue;
            var candidateMinute = WallMinute(shown);
            if (best is { } currentBest &&
                Math.Abs(candidateMinute - 720) >= Math.Abs(currentBest.NoonWallMinute - 720))
                continue;
            best = (candidate, candidateMinute);
        }

        if (best is not { } result) return default;
        var selected = result.Event;
        if (selected.Mode != ThemeSolarMode.Normal) return new ThemeSolarDay(selected.Mode);
        if (selected.Rise is not { } rise || selected.Set is not { } set || rise == set) return default;
        var localRise = TimeZoneInfo.ConvertTime(rise, zone);
        var localSet = TimeZoneInfo.ConvertTime(set, zone);
        if (DateOnly.FromDateTime(localRise.DateTime) != civil ||
            DateOnly.FromDateTime(localSet.DateTime) != civil) return default;
        return new ThemeSolarDay(ThemeSolarMode.Normal, rise, selected.Noon, set,
            WallMinute(localRise), result.NoonWallMinute, WallMinute(localSet));
    }

    internal static DynamicDaypart? SolarDaypart(DateTimeOffset utc, ThemeSolarDay solar)
    {
        if (solar.Mode != ThemeSolarMode.Normal || solar.SunriseUtc is not { } rise ||
            solar.NoonUtc is not { } noon || solar.SunsetUtc is not { } set || !(rise < noon && noon < set))
            return null;
        double at = utc.ToUnixTimeMilliseconds(), r = rise.ToUnixTimeMilliseconds(),
            n = noon.ToUnixTimeMilliseconds(), s = set.ToUnixTimeMilliseconds();
        var riseLen = Math.Min(60 * Minute, (n - r) / 3);
        var setLen = Math.Min(45 * Minute, (s - n) / 3);
        var noonLen = Math.Min(75 * Minute, Math.Min((n - r) / 4, (s - n) / 4));
        if (at < r - 60 * Minute || at >= s + 180 * Minute) return DynamicDaypart.Midnight;
        if (at < r) return DynamicDaypart.Dawn;
        if (at < r + riseLen) return DynamicDaypart.Sunrise;
        if (at < n - noonLen) return DynamicDaypart.Morning;
        if (at < n + noonLen) return DynamicDaypart.Noon;
        if (at < s - setLen) return DynamicDaypart.Afternoon;
        if (at < s + 30 * Minute) return DynamicDaypart.Sunset;
        return DynamicDaypart.Evening;
    }

    internal static DynamicThemeScene ResolveScene(DateTimeOffset instant, TimeZoneInfo? zone, CoarseThemeLocation? position)
    {
        var local = zone is null ? instant : TimeZoneInfo.ConvertTime(instant, zone);
        var scene = WindowsDynamicThemePolicy.Resolve(local.DateTime, position?.Latitude);
        var solar = SolarForCivilDay(DateOnly.FromDateTime(local.DateTime), zone, position);
        return SolarDaypart(instant, solar) is { } part ? scene with { Daypart = part } : scene;
    }

    // IANA australasia/Pacific/Apia records skipping 2011-12-30 in the dateline transition.
    // Windows' Samoa Standard Time historical base-offset transition is not equivalent
    // (dotnet/runtime#96269); IsInvalidTime alone does not recognize the missing day.
    // Do not let those historical OS rules invent a visual sunrise for this civil date.
    private static bool IsKnownSkippedCivilDate(DateOnly civil, string zoneId) =>
        civil == new DateOnly(2011, 12, 30) &&
        (string.Equals(zoneId, "Pacific/Apia", StringComparison.OrdinalIgnoreCase) ||
         string.Equals(zoneId, "Samoa Standard Time", StringComparison.OrdinalIgnoreCase));

    private static int Round(double value) => (int)Math.Floor(value + .5);
    private static int WallMinute(DateTimeOffset local) => local.Hour * 60 + local.Minute;
    private readonly record struct UtcSolar(
        ThemeSolarMode Mode, DateTimeOffset Noon, DateTimeOffset? Rise = null, DateTimeOffset? Set = null);

    private static UtcSolar ComputeSolarDay(DateTimeOffset utcMidnight, CoarseThemeLocation position)
    {
        var days = DateTime.IsLeapYear(utcMidnight.Year) ? 366 : 365;
        var g = 2 * Math.PI / days * (utcMidnight.DayOfYear - 1);
        var e = 229.18 * (0.000075 + 0.001868 * Math.Cos(g) - 0.032077 * Math.Sin(g) -
            0.014615 * Math.Cos(2 * g) - 0.040849 * Math.Sin(2 * g));
        var d = 0.006918 - 0.399912 * Math.Cos(g) + 0.070257 * Math.Sin(g) - 0.006758 * Math.Cos(2 * g) +
            0.000907 * Math.Sin(2 * g) - 0.002697 * Math.Cos(3 * g) + 0.00148 * Math.Sin(3 * g);
        var phi = position.Latitude * Rad;
        var threshold = Math.Cos(90.833 * Rad);
        var noon = utcMidnight.AddMinutes(Round(720 - 4 * position.Longitude - e));
        var a = Math.Sin(phi) * Math.Sin(d);
        var b = Math.Cos(phi) * Math.Cos(d);
        if (a - b > threshold) return new(ThemeSolarMode.PolarDay, noon);
        if (a + b < threshold) return new(ThemeSolarMode.PolarNight, noon);
        if (b < 1e-12) return new(ThemeSolarMode.ClockFallback, noon);
        var cosH = Math.Clamp((threshold - a) / b, -1, 1);
        var delta = Round(Math.Acos(cosH) / Rad * 4);
        return new(ThemeSolarMode.Normal, noon, noon.AddMinutes(-delta), noon.AddMinutes(delta));
    }
}
