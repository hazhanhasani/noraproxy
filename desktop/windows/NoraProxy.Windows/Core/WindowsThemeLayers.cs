using System.Globalization;
using System.IO;
using System.IO.Compression;

namespace NoraProxy.Windows.Core;

internal sealed record ThemeLayer(string Scene = "nora", string? Light = null, string? Dark = null,
    string Effect = "auto", int Intensity = 36, bool Weather = true, string? Asset = null, string? Id = null)
{
    internal static readonly ThemeLayer Default = new();
    internal bool IsLandscape => Scene is "sanandaj" or "rasht" or "tehran" or "isfahan" or
        "shiraz" or "tabriz" or "caspian" or "gulf" or "desert";
}

internal static class WindowsThemeLayers
{
    private static Stream Resource(string name) =>
        typeof(WindowsThemeLayers).Assembly.GetManifestResourceStream("Nora." + name)
            ?? throw new InvalidDataException("Theme resource unavailable");

    private sealed class Event(string[] f)
    {
        public readonly string Calendar = f[1];
        public readonly int Month = int.Parse(f[2]), First = int.Parse(f[3]), Last = int.Parse(f[4]),
            Start = int.Parse(f[5]), End = int.Parse(f[6]), Priority = int.Parse(f[8]);
        public readonly string[] Audience = f[7].Split(',');
        public readonly ThemeLayer Layer = new(f[9], f[10], f[11], f[12], int.Parse(f[13]), Id: f[0]);
    }

    private static readonly Lazy<Event[]> Rules = new(() =>
    {
        using var reader = new StreamReader(Resource("events.txt"));
        return reader.ReadToEnd().Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .Where(s => !s.StartsWith('#')).Select(s => new Event(s.Split(' ')))
            .OrderByDescending(e => e.Priority).ThenBy(e => e.Layer.Id, StringComparer.Ordinal).ToArray();
    });

    internal static ThemeLayer Resolve(DateTimeOffset now, DateTime local, WindowsRegionalTheme geo,
        WindowsThemeManifest? manifest, int persianMonth, int persianDay, int lastDay)
    {
        var elapsed = DateOnly.FromDateTime(local).DayNumber - DateOnly.FromDateTime(DateTime.UnixEpoch).DayNumber + 492148;
        var year = (30 * elapsed + 10646) / 10631;
        var day = elapsed - 354 * (year - 1) - (3 + 11 * year) / 30 + 1;
        var month = 1;
        while (month < 12 && day > 29 + month % 2) { day -= 29 + month % 2; month++; }
        var minutes = local.Hour * 60 + local.Minute;
        var match = ThemeLayer.Default;
        var priority = -1;
        foreach (var ev in Rules.Value)
        {
            if (minutes < ev.Start || minutes >= ev.End) continue;
            var (m, d) = ev.Calendar switch
            {
                "p" or "t" => (persianMonth, persianDay),
                "h" => (month, day),
                _ => (local.Month, local.Day)
            };
            if (m != ev.Month || d < ev.First || d > ev.Last) continue;
            if (ev.Calendar == "t" && !(local.DayOfWeek == DayOfWeek.Tuesday && lastDay - d is >= 1 and <= 7)) continue;
            if (!ev.Audience.Contains("*") && !ev.Audience.Contains(geo.Country) &&
                (geo.Region is null || !ev.Audience.Contains(geo.Country + "/" + geo.Region))) continue;
            match = ev.Layer;
            priority = ev.Priority;
            break;
        }
        if (manifest is not null && now >= manifest.IssuedAt && now < manifest.ExpiresAt)
        {
            var rule = manifest.Rules.Where(r => r.StartsAt <= now && now < r.EndsAt &&
                WindowsThemeLocation.MatchesTarget(geo, r.Country, r.Region, r.City))
                .OrderByDescending(r => r.Priority).ThenBy(r => r.Id, StringComparer.Ordinal).FirstOrDefault();
            if (rule is not null && rule.Priority >= priority) return rule.Layer;
        }
        return match;
    }

    // Decorative offline illustration; not a claim about a real location or forecast.
    internal static string? Atmosphere(DynamicThemeScene scene, ThemeLayer layer, string? weather)
    {
        if (layer.Effect == "still" || layer.Intensity == 0) return null;
        if (scene.Occasion == DynamicOccasion.NewYear) return "new_year";
        if (scene.Occasion == DynamicOccasion.Yalda) return "yalda";
        if (scene.Occasion == DynamicOccasion.Nowruz) return "nowruz";
        var night = scene.Daypart is DynamicDaypart.Evening or DynamicDaypart.Midnight;
        var effect = weather ?? (layer.Effect == "auto" ? null : layer.Effect);
        return effect switch {
            "light-snow" or "snow" or "heavy-snow" or "blizzard" => "snow",
            "light-rain" or "rain" or "heavy-rain" or "sleet" or "storm" or "thunder" => "rain",
            "cloudy" or "fog" or "partly-cloudy" => "fog",
            "dust" => "dust", "very-cold" => "winter_clear", "stars" or "sparks" => "night",
            "very-hot" => "sun", "sunny" => night ? "night" : scene.Season == DynamicSeason.Winter ? "winter_clear" : "sun",
            "petals" => "spring", "leaves" => "autumn", "seeds" => "yalda",
            _ => scene.Season switch {
                DynamicSeason.Spring => "spring", DynamicSeason.Autumn => "autumn",
                DynamicSeason.Winter => "snow", _ => night ? "night" : "sun"
            }
        };
    }

    internal static string Cell(double lat, double lon)
    {
        if (!(lat is >= -90 and <= 90 && lon is >= -180 and <= 180)) throw new ArgumentOutOfRangeException();
        int y = (int)Math.Floor(lat * 4 + .5) + 360;
        int x = y is 0 or 720 ? 720 : ((int)Math.Floor(lon * 4 + .5) + 720) % 1440;
        return FormattableString.Invariant($"y{y:000}-x{x:0000}");
    }

    internal static string? Weather(string? condition, string? precipitation, string? wind, string? temperature)
    {
        var rain = precipitation ?? condition;
        if (condition == "thunder") return "thunder";
        if (wind == "storm") return rain?.EndsWith("snow", StringComparison.Ordinal) == true ? "blizzard" : "storm";
        if (rain is "snow" or "light-snow" or "heavy-snow" or "rain" or "light-rain" or "heavy-rain") return rain;
        if (rain is "sleet" or "light-sleet" or "heavy-sleet") return "sleet";
        if (condition is "fog" or "dust") return condition;
        if (temperature is "very-hot" or "very-cold") return temperature;
        if (wind == "wind") return wind;
        return condition is "partly-cloudy" or "cloudy" or "sunny" ? condition : null;
    }

    private sealed class Polygon
    {
        internal readonly string Country;
        internal readonly string? Region;
        private readonly int[][] _rings;
        private readonly int _minX, _maxX, _minY, _maxY;
        internal Polygon(string[] row)
        {
            Country = row[0];
            Region = row[1] == "-" ? null : row[1];
            _rings = row.Skip(2).Select(s => s.Split(',').Select(v => int.Parse(v, CultureInfo.InvariantCulture)).ToArray()).ToArray();
            var pts = _rings[0];
            _minX = _maxX = pts[0];
            _minY = _maxY = pts[1];
            for (var i = 2; i < pts.Length; i += 2)
            {
                _minX = Math.Min(_minX, pts[i]); _maxX = Math.Max(_maxX, pts[i]);
                _minY = Math.Min(_minY, pts[i+1]); _maxY = Math.Max(_maxY, pts[i+1]);
            }
        }
        internal bool Contains(double x, double y)
        {
            if (x < _minX || x > _maxX || y < _minY || y > _maxY) return false;
            var inside = false;
            foreach (var p in _rings)
            {
                int j = p.Length - 2;
                for (int i = 0; i < p.Length; i += 2)
                {
                    if ((p[i+1] > y) != (p[j+1] > y) &&
                        x < (p[j] - p[i]) * (y - p[i+1]) / (p[j+1] - p[i+1]) + p[i]) inside = !inside;
                    j = i;
                }
            }
            return inside;
        }
    }

    private static readonly Lazy<Polygon[]> Polygons = new(() =>
    {
        using var input = new GZipStream(Resource("areas.gz"), CompressionMode.Decompress);
        using var reader = new StreamReader(input);
        return reader.ReadToEnd().Split('\n', StringSplitOptions.RemoveEmptyEntries)
            .Select(s => new Polygon(s.Split(' '))).ToArray();
    });

    internal static ThemeSameFixArea? Locate(double lat, double lon)
    {
        var hits = Polygons.Value.Where(p => p.Contains(lon * 100, lat * 100)).ToArray();
        if (hits.Length == 0 || hits.Any(p => p.Country != hits[0].Country)) return null;
        var regions = hits.Select(p => p.Region).OfType<string>().Distinct().ToArray();
        return new ThemeSameFixArea(hits[0].Country, regions.Length == 1 ? regions[0] : null);
    }
}
