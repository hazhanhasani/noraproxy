using System.Text.Json;
using System.Text.RegularExpressions;

namespace NoraProxy.Windows.Core;

// Deliberately not a record: no generated string representation or public serializable data.
internal readonly struct ThemeForegroundFix(double latitude, double longitude, double accuracyMeters)
{
    internal double Latitude { get; } = latitude;
    internal double Longitude { get; } = longitude;
    internal double AccuracyMeters { get; } = accuracyMeters;
}

// Only verified local boundary context for this exact fix; never VPN, IP, locale, or previous context.
internal readonly record struct ThemeSameFixArea(string? Country, string? Region = null);
internal enum ThemeRegionScope { None, Country, Region, City }
internal enum ThemeHemisphere { North, South }
internal readonly record struct WindowsRegionalTheme(ThemeRegionScope Scope, string? Country, string? Region,
    string? City, string SceneId, ThemeHemisphere? Hemisphere);
internal readonly record struct WindowsLocatedTheme(DynamicThemeScene Presentation, WindowsRegionalTheme Location);

/// <summary>Permissionless catalog policy. No fix acquisition, egress, storage, logs, or activity hooks.</summary>
internal static class WindowsThemeLocation
{
    private const double EarthKm = 6371.0088, Rad = Math.PI / 180, Step = .01;
    private const double RoundingMarginKm = EarthKm * Rad * Step;
    private const string CatalogResource = "NoraProxy.Windows.ThemeLocationCatalog.json";
    private static readonly Regex SlugPattern = new(@"\A[a-z][a-z0-9]*(?:-[a-z0-9]+)*\z",
        RegexOptions.CultureInvariant | RegexOptions.NonBacktracking);
    private static readonly Lazy<Catalog> Authored = new(ReadBundledCatalog);
    private static readonly WindowsRegionalTheme None = new(ThemeRegionScope.None, null, null, null, "nora", null);

    internal static WindowsRegionalTheme ResolveRegionalTheme(ThemeForegroundFix? fix, ThemeSameFixArea? sameFixArea = null)
    {
        if (!ValidFix(fix, out var actual)) return None;
        var latitude = RoundCoordinate(actual.Latitude);
        var longitude = RoundCoordinate(actual.Longitude);
        var uncertaintyKm = actual.AccuracyMeters / 1000 + RoundingMarginKm;
        ThemeHemisphere? hemisphere = Math.Abs(latitude) * Rad * EarthKm > uncertaintyKm
            ? latitude < 0 ? ThemeHemisphere.South : ThemeHemisphere.North
            : null;
        var country = CountryCode(sameFixArea?.Country) ? sameFixArea?.Country : null;
        var region = country is not null && Slug(sameFixArea?.Region) ? sameFixArea?.Region : null;

        var catalog = Authored.Value;
        City? candidate = null;
        var candidates = 0;
        double distanceFromCandidate = 0;
        foreach (var city in catalog.Cities)
        {
            var distance = DistanceKm(latitude, longitude, city.Latitude, city.Longitude);
            if (distance - uncertaintyKm > city.RadiusKm) continue;
            candidates++;
            if (candidates != 1) break;
            candidate = city;
            distanceFromCandidate = distance;
        }
        if (candidates == 1 && candidate is { } only && distanceFromCandidate + uncertaintyKm < only.RadiusKm &&
            (country is null || country == only.Country) && (region is null || region == only.Region))
            return new(ThemeRegionScope.City, only.Country, only.Region, only.Id, only.Id, hemisphere);

        if (country is not null && region is not null)
            return new(ThemeRegionScope.Region, country, region, null,
                catalog.Regions.GetValueOrDefault((country, region)) ?? "nora", hemisphere);
        if (country is not null)
            return new(ThemeRegionScope.Country, country, null, null, "nora", hemisphere);
        return None with { Hemisphere = hemisphere };
    }

    // Call with schema-validated target properties. A typed null represents an absent target, not a JSON null value.
    internal static bool MatchesTarget(WindowsRegionalTheme location, string? country, string? region, string? city)
    {
        if ((country is not null && !CountryCode(country)) || (region is not null && !Slug(region)) ||
            (city is not null && !Slug(city)) || ((region is not null || city is not null) && country is null))
            return false;
        return (country is null || country == location.Country) && (region is null || region == location.Region) &&
            (city is null || city == location.City);
    }

    // Future WPF caller: pass only a current consented foreground sample, drop the raw fix immediately, and
    // render SceneId only when a matching local asset exists. On loss of access, call with null and discard the old result.
    internal static WindowsLocatedTheme ResolvePresentation(DateTimeOffset instant, TimeZoneInfo? zone,
        ThemeForegroundFix? fix, ThemeSameFixArea? sameFixArea = null)
    {
        var location = ResolveRegionalTheme(fix, sameFixArea);
        var local = zone is null ? instant : TimeZoneInfo.ConvertTime(instant, zone);
        var scene = WindowsDynamicThemePolicy.Resolve(local.DateTime,
            location.Hemisphere == ThemeHemisphere.South ? -1 : null);
        if (ValidFix(fix, out var actual))
        {
            var coarse = CoarseThemeLocation.FromCoordinates(actual.Latitude, actual.Longitude);
            var times = WindowsThemeSky.SolarForCivilDay(DateOnly.FromDateTime(local.DateTime), zone, coarse);
            if (WindowsThemeSky.SolarDaypart(instant, times) is { } solarPhase)
                scene = scene with { Daypart = solarPhase };
        }
        return new WindowsLocatedTheme(scene, location);
    }

    private static bool ValidFix(ThemeForegroundFix? fix, out ThemeForegroundFix valid)
    {
        valid = fix.GetValueOrDefault();
        return fix.HasValue && Bounded(valid.Latitude, -90, 90) && Bounded(valid.Longitude, -180, 180) &&
            double.IsFinite(valid.AccuracyMeters) && valid.AccuracyMeters is > 0 and <= 50000;
    }

    private static double RoundCoordinate(double value) => Math.Floor(value / Step + .5) * Step;
    private static bool Bounded(double value, double min, double max) =>
        double.IsFinite(value) && value >= min && value <= max;
    private static bool CountryCode(string? value) => value is { Length: 2 } && value != "ZZ" &&
        value[0] is >= 'A' and <= 'Z' && value[1] is >= 'A' and <= 'Z';
    private static bool Slug(string? value) => value is { Length: >= 1 and <= 48 } && SlugPattern.IsMatch(value);

    private static double DistanceKm(double latA, double lonA, double latB, double lonB)
    {
        var deltaLat = (latB - latA) * Rad;
        var deltaLon = (lonB - lonA) * Rad;
        var halfLat = Math.Sin(deltaLat / 2);
        var halfLon = Math.Sin(deltaLon / 2);
        var h = halfLat * halfLat + Math.Cos(latA * Rad) * Math.Cos(latB * Rad) * halfLon * halfLon;
        return 2 * EarthKm * Math.Asin(Math.Sqrt(Math.Clamp(h, 0, 1)));
    }

    private sealed record City(string Id, string Country, string Region, double Latitude, double Longitude, double RadiusKm);
    private sealed record Catalog(City[] Cities, Dictionary<(string Country, string Region), string> Regions);
    private static readonly Catalog Empty = new([], new());

    private static Catalog ReadBundledCatalog()
    {
        try
        {
            using var stream = typeof(WindowsThemeLocation).Assembly.GetManifestResourceStream(CatalogResource);
            if (stream is null || stream.Length is < 1 or > 32_768) return Empty;
            using var json = JsonDocument.Parse(stream, new JsonDocumentOptions { MaxDepth = 8 });
            var root = json.RootElement;
            if (!root.TryGetProperty("schemaVersion", out var schema) || !schema.TryGetInt32(out var version) || version != 1 ||
                !root.TryGetProperty("cities", out var cities) || cities.ValueKind != JsonValueKind.Array ||
                cities.GetArrayLength() > 256 || !root.TryGetProperty("regions", out var regions) ||
                regions.ValueKind != JsonValueKind.Array || regions.GetArrayLength() > 256)
                return Empty;
            var cityList = new List<City>();
            var cityIds = new HashSet<string>(StringComparer.Ordinal);
            foreach (var row in cities.EnumerateArray())
            {
                var id = row.GetProperty("id").GetString();
                var country = row.GetProperty("country").GetString();
                var region = row.GetProperty("region").GetString();
                var latitude = row.GetProperty("latitude").GetDouble();
                var longitude = row.GetProperty("longitude").GetDouble();
                var radius = row.GetProperty("radiusKm").GetDouble();
                if (!Slug(id) || !cityIds.Add(id!) || !CountryCode(country) || !Slug(region) ||
                    !Bounded(latitude, -90, 90) || !Bounded(longitude, -180, 180) || !Bounded(radius, 1, 50))
                    return Empty;
                cityList.Add(new City(id!, country!, region!, latitude, longitude, radius));
            }

            var regionMap = new Dictionary<(string, string), string>();
            foreach (var row in regions.EnumerateArray())
            {
                var country = row.GetProperty("country").GetString();
                var region = row.GetProperty("region").GetString();
                var scene = row.GetProperty("sceneId").GetString();
                if (!CountryCode(country) || !Slug(region) || !Slug(scene) || !regionMap.TryAdd((country!, region!), scene!))
                    return Empty;
            }
            return new(cityList.ToArray(), regionMap);
        }
        catch (Exception ex) when (ex is System.IO.IOException or JsonException or KeyNotFoundException or
            InvalidOperationException or FormatException or NotSupportedException)
        {
            return Empty;
        }
    }
}
