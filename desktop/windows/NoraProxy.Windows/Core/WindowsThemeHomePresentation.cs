namespace NoraProxy.Windows.Core;

// Injected test/foreground data only. No app-owned location source or persisted history.
internal readonly struct ThemeHomeForegroundSample(ThemeForegroundFix fix, ThemeSameFixArea? sameFixArea = null)
{
    internal ThemeForegroundFix Fix { get; } = fix;
    internal ThemeSameFixArea? SameFixArea { get; } = sameFixArea;
}

internal readonly record struct ThemeHomeMoon(int IlluminatedPercent, bool Waxing);
internal readonly record struct ThemeHomeArtworkState(DynamicThemeScene Scene, string SceneId, ThemeHomeMoon? Moon, ThemeLayer? Layer = null, string? Weather = null);

internal static class WindowsThemeHomePresentation
{
    internal static ThemeHomeArtworkState? Resolve(DateTimeOffset instant, TimeZoneInfo? zone,
        bool foreground, bool highContrast, Func<DateTimeOffset, ThemeHomeForegroundSample?>? readForeground,
        WindowsThemeManifest? manifest = null, string? weather = null)
    {
        if (highContrast) return null;
        ThemeHomeForegroundSample? sample = null;
        if (foreground && readForeground is not null)
        {
            try { sample = readForeground(instant); }
            catch (Exception ex) when (ex is UnauthorizedAccessException or InvalidOperationException or
                OperationCanceledException or NotSupportedException)
            {
                // Acquisition failures degrade to clock-only art; they never block WPF or VPN.
            }
        }

        var resolved = WindowsThemeLocation.ResolvePresentation(instant, zone, sample?.Fix, sample?.SameFixArea);
        ThemeHomeMoon? moon = null;
        if (resolved.Presentation.Daypart is DynamicDaypart.Evening or DynamicDaypart.Midnight &&
            WindowsThemeSky.LunarPhase(instant) is { } visual)
            moon = new ThemeHomeMoon((int)Math.Round(visual.Illuminated * 100), visual.Waxing);
        var scene = resolved.Presentation;
        var local = zone is null ? instant.DateTime : TimeZoneInfo.ConvertTime(instant, zone).DateTime;
        var layer = WindowsThemeLayers.Resolve(instant, local, resolved.Location, manifest, scene.PersianMonth, scene.PersianDay, scene.EsfandLength);
        if (layer.Id != null)
        {
            scene = scene with {
                Occasion = layer.Scene switch {
                    "yalda" => DynamicOccasion.Yalda, "nowruz" => DynamicOccasion.Nowruz,
                    "new-year" => DynamicOccasion.NewYear, _ => DynamicOccasion.None
                },
                Season = layer.Scene switch {
                    "spring" => DynamicSeason.Spring, "summer" => DynamicSeason.Summer,
                    "autumn" => DynamicSeason.Autumn, "winter" => DynamicSeason.Winter, _ => scene.Season
                }
            };
        }
        var art = layer.IsLandscape ? layer.Scene : resolved.Location.SceneId;
        return new ThemeHomeArtworkState(scene, art, moon, layer, sample != null && layer.Weather ? weather : null);
    }
}
