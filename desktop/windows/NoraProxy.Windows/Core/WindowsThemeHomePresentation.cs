namespace NoraProxy.Windows.Core;

// Injected test/foreground data only. No app-owned location source or persisted history.
internal readonly struct ThemeHomeForegroundSample(ThemeForegroundFix fix, ThemeSameFixArea? sameFixArea = null)
{
    internal ThemeForegroundFix Fix { get; } = fix;
    internal ThemeSameFixArea? SameFixArea { get; } = sameFixArea;
}

internal readonly record struct ThemeHomeMoon(int IlluminatedPercent, bool Waxing);
internal readonly record struct ThemeHomeArtworkState(DynamicThemeScene Scene, string SceneId, ThemeHomeMoon? Moon);

internal static class WindowsThemeHomePresentation
{
    internal static ThemeHomeArtworkState? Resolve(DateTimeOffset instant, TimeZoneInfo? zone,
        bool foreground, bool highContrast, Func<DateTimeOffset, ThemeHomeForegroundSample?>? readForeground)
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
        return new ThemeHomeArtworkState(resolved.Presentation, resolved.Location.SceneId, moon);
    }
}
