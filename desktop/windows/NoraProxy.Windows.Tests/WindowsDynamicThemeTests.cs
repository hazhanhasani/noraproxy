using NoraProxy.Windows.Core;
using System.Globalization;
using System.Text.Json;

internal static class WindowsDynamicThemeTests
{
    internal static void Run()
    {
        VerifySharedFixture();
        var cal = new PersianCalendar();
        var yalda = cal.ToDateTime(1405, 9, 30, 18, 0, 0, 0);
        Equal(DynamicOccasion.None, At(yalda.AddTicks(-1)).Occasion);
        Equal(DynamicOccasion.Yalda, At(yalda).Occasion);
        var dawn = cal.ToDateTime(1405, 10, 1, 6, 0, 0, 0);
        Equal(DynamicOccasion.Yalda, At(dawn.AddTicks(-1)).Occasion);
        Equal(DynamicOccasion.None, At(dawn).Occasion);

        var nowruz = new DateTime(2024, 3, 20);
        Equal(DynamicOccasion.None, At(nowruz.AddTicks(-1)).Occasion);
        Equal(DynamicOccasion.Nowruz, At(nowruz).Occasion);
        Equal(DynamicOccasion.Nowruz, At(nowruz.AddDays(3).AddTicks(-1)).Occasion);
        Equal(DynamicOccasion.None, At(nowruz.AddDays(3)).Occasion);
        var newYear = new DateTime(2027, 1, 1);
        Equal(DynamicOccasion.NewYear, At(newYear).Occasion);
        Equal(DynamicOccasion.NewYear, At(newYear.AddDays(1).AddTicks(-1)).Occasion);
        Equal(DynamicOccasion.None, At(newYear.AddDays(1)).Occasion);
        Equal(DynamicOccasion.None, At(newYear.AddHours(-6).AddTicks(-1)).Occasion);
        Equal(DynamicOccasion.NewYear, At(newYear.AddHours(-6)).Occasion);
        var winter = At(new DateTime(2026, 12, 15, 20, 0, 0));
        var normal = ThemeLayer.Default;
        var festive = winter with { Occasion = DynamicOccasion.NewYear };
        Artwork("snow", WindowsThemeLayers.Atmosphere(winter, normal, "heavy-snow"));
        Artwork("rain", WindowsThemeLayers.Atmosphere(winter, normal, "heavy-rain"));
        Artwork("fog", WindowsThemeLayers.Atmosphere(winter, normal, "fog"));
        Artwork("night", WindowsThemeLayers.Atmosphere(winter, normal, "sunny"));
        Artwork("winter_clear", WindowsThemeLayers.Atmosphere(winter with { Daypart = DynamicDaypart.Noon }, normal, "sunny"));
        Artwork("new_year", WindowsThemeLayers.Atmosphere(festive, normal, "snow"));
        Artwork("yalda", WindowsThemeLayers.Atmosphere(winter with { Occasion = DynamicOccasion.Yalda }, normal, null));
        Artwork("nowruz", WindowsThemeLayers.Atmosphere(winter with { Occasion = DynamicOccasion.Nowruz }, normal, null));
        Artwork(null, WindowsThemeLayers.Atmosphere(festive, normal with { Effect = "still" }, "snow"));
        Artwork(null, WindowsThemeLayers.Atmosphere(festive, normal with { Intensity = 0 }, "snow"));

        var equinoxMonthStart = new DateTime(2026, 3, 1);
        Equal(DynamicSeason.Spring, At(equinoxMonthStart).Season);
        Equal(DynamicSeason.Autumn, At(equinoxMonthStart, -18).Season);
        Equal(DynamicSeason.Spring, At(equinoxMonthStart, double.NaN).Season);
        Equal(DynamicSeason.Spring, At(equinoxMonthStart, -91).Season);
        Equal(DynamicSeason.Winter, At(equinoxMonthStart.AddMonths(-1)).Season);
        Equal(DynamicSeason.Summer, At(equinoxMonthStart.AddMonths(3)).Season);
        Equal(DynamicSeason.Autumn, At(equinoxMonthStart.AddMonths(6)).Season);
        Equal(DynamicSeason.Winter, At(equinoxMonthStart.AddMonths(9)).Season);

        var phases = new (int Start, DynamicDaypart Part)[] {
            (0, DynamicDaypart.Midnight), (5, DynamicDaypart.Dawn), (6, DynamicDaypart.Sunrise),
            (7, DynamicDaypart.Morning), (11, DynamicDaypart.Noon), (14, DynamicDaypart.Afternoon),
            (17, DynamicDaypart.Sunset), (19, DynamicDaypart.Evening), (23, DynamicDaypart.Midnight)
        };
        for (var i = 0; i < phases.Length; i++)
        {
            var (start, part) = phases[i];
            Equal(part, At(equinoxMonthStart.AddHours(start)).Daypart);
            if (i > 0) Equal(phases[i - 1].Part, At(equinoxMonthStart.AddHours(start).AddTicks(-1)).Daypart);
        }
        Equal(DynamicDaypart.Midnight, At(equinoxMonthStart.AddDays(1)).Daypart);
    }

    private static void VerifySharedFixture()
    {
        var fixture = Path.Combine(AppContext.BaseDirectory, "dynamic-theme-offline-cases.json");
        using var source = File.OpenRead(fixture);
        using var json = JsonDocument.Parse(source);
        if (json.RootElement.GetArrayLength() < 12)
            throw new InvalidOperationException("Missing shared offline theme scenarios.");
        foreach (var row in json.RootElement.EnumerateArray())
        {
            var name = row.GetProperty("name").GetString();
            var wall = DateTime.ParseExact(row.GetProperty("wall").GetString()!, "yyyy-MM-dd'T'HH:mm",
                CultureInfo.InvariantCulture, DateTimeStyles.None);
            var latitude = row.GetProperty("latitude");
            var scene = At(wall, latitude.ValueKind == JsonValueKind.Null ? null : latitude.GetDouble());
            var occasion = scene.Occasion switch
            {
                DynamicOccasion.None => null,
                DynamicOccasion.NewYear => "new-year",
                _ => scene.Occasion.ToString().ToLowerInvariant()
            };
            if (row.GetProperty("season").GetString() != scene.Season.ToString().ToLowerInvariant() ||
                row.GetProperty("daypart").GetString() != scene.Daypart.ToString().ToLowerInvariant() ||
                row.GetProperty("occasion").GetString() != occasion)
                throw new InvalidOperationException($"Windows dynamic theme disagrees with shared fixture: {name}.");
        }
        Console.WriteLine($"Nora Dynamic Themes: {json.RootElement.GetArrayLength()} golden scenarios passed.");
    }

    private static DynamicThemeScene At(DateTime local, double? latitude = null) =>
        WindowsDynamicThemePolicy.Resolve(local, latitude);

    private static void Artwork(string? expected, string? actual)
    {
        if (expected != actual) throw new InvalidOperationException($"Atmosphere: expected {expected}, got {actual}.");
    }

    private static void Equal<T>(T expected, T actual) where T : Enum
    {
        if (!EqualityComparer<T>.Default.Equals(expected, actual))
            throw new InvalidOperationException($"Windows dynamic theme: expected {expected}, got {actual}.");
    }
}
