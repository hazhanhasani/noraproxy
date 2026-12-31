using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Threading;
using Microsoft.Win32;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly DispatcherTimer _themeClock = new(DispatcherPriority.Background);
    private ThemeHomeArtworkState? _themeHome;
    private readonly Func<DateTimeOffset, ThemeHomeForegroundSample?>? _readThemeForeground;
    private bool _themeClosed;

    private void InitializeDynamicThemes()
    {
        _themeClock.Tick += OnThemeClockTick;
        Activated += OnThemeVisibilityChanged;
        Deactivated += OnThemeVisibilityChanged;
        StateChanged += OnThemeVisibilityChanged;
        HomePage.IsVisibleChanged += OnThemeHomeVisibilityChanged;
        HomePage.ScrollChanged += (_, _) => HomeOrbit.SetRotation(CanAnimateHome && IsHomeOrbitInViewport());
        SystemEvents.TimeChanged += OnThemeTimeChanged;
        SystemParameters.StaticPropertyChanged += OnThemeSystemParametersChanged;
        Closed += OnThemeClosed;
    }

    private bool ThemeIsForeground => IsLoaded && IsVisible && IsActive &&
        WindowState != WindowState.Minimized && HomePage.IsVisible;

    private void OnThemeVisibilityChanged(object? sender, EventArgs e) => UpdateThemeClock();
    private void OnThemeHomeVisibilityChanged(object sender, DependencyPropertyChangedEventArgs e) => UpdateThemeClock();
    private void OnThemeClockTick(object? sender, EventArgs e) => UpdateThemeClock();
    private void OnThemeTimeChanged(object? sender, EventArgs e) => QueueThemeRefresh();
    private void OnThemeSystemParametersChanged(object? sender, System.ComponentModel.PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(SystemParameters.HighContrast) or nameof(SystemParameters.ClientAreaAnimation))
            QueueThemeRefresh();
    }

    private void QueueThemeRefresh()
    {
        if (!Dispatcher.HasShutdownStarted)
            _ = Dispatcher.InvokeAsync(UpdateThemeClock, DispatcherPriority.Background);
    }

    private void OnThemeClosed(object? sender, EventArgs e)
    {
        _themeClosed = true;
        HomeOrbit.SetRotation(false);
        StopThemeWork();
        _themeHome = null;
        HomeThemeArtwork.RenderTheme(null);
        _themeClock.Stop();
        _themeClock.Tick -= OnThemeClockTick;
        SystemEvents.TimeChanged -= OnThemeTimeChanged;
        SystemParameters.StaticPropertyChanged -= OnThemeSystemParametersChanged;
    }

    private void UpdateThemeClock()
    {
        _themeClock.Stop();
        if (_themeClosed) return;
        if (!ThemeIsForeground)
        {
            StopThemeWork();
            StopHomeMotion();
            if (_themeHome is not null)
            {
                _themeHome = null;
                HomeThemeArtwork.RenderTheme(null);
                if (HomePage.IsVisible && WindowState != WindowState.Minimized)
                    AnimateHome(TunnelState.Text, force: true, themeRefresh: true);
            }
            return;
        }
        StartThemeWork();
        var now = DateTimeOffset.Now;
        if (_sampleExpiry <= Environment.TickCount64) _sample = null;
        if (_sample == null || _forecast?.Until <= now) _forecast = null;
        var appearance = WindowsThemeHomePresentation.Resolve(now, TimeZoneInfo.Local, true,
            SystemParameters.HighContrast, _readThemeForeground ?? (_ => _sample), _delivery?.Manifest, _forecast?.Effect);
        ThemeImage.Source = appearance?.Layer?.Asset is { } digest ? _delivery?.Images.GetValueOrDefault(digest) : null;
        ThemeProvider.Visibility = appearance?.Weather != null ? Visibility.Visible : Visibility.Collapsed;
        ThemeParticles.SetScene(appearance, CanAnimateHome);
        HomeOrbit.SetRotation(CanAnimateHome && IsHomeOrbitInViewport());
        if (!CanAnimateHome) StopHomeMotion();
        if (_themeHome != appearance)
        {
            _themeHome = appearance;
            ApplyThemeTint();
            AnimateHome(TunnelState.Text, force: true, themeRefresh: true);
        }
        long remaining = TimeSpan.TicksPerMinute - now.TimeOfDay.Ticks % TimeSpan.TicksPerMinute;
        void Boundary(DateTimeOffset date)
        {
            if (date > now) remaining = Math.Min(remaining,(date-now).Ticks);
        }
        if (_forecast != null) Boundary(_forecast.Until);
        if (_delivery != null)
        {
            Boundary(_delivery.Manifest.ExpiresAt);
            foreach (var r in _delivery.Manifest.Rules) { Boundary(r.StartsAt); Boundary(r.EndsAt); }
        }
        _themeClock.Interval = TimeSpan.FromTicks(Math.Max(remaining,TimeSpan.TicksPerMillisecond*10));
        _themeClock.Start();
    }

    private bool IsHomeOrbitInViewport()
    {
        if (!HomeOrbit.IsLoaded || !HomeOrbit.IsVisible || !HomePage.IsVisible) return false;
        try
        {
            var bounds = HomeOrbit.TransformToAncestor(HomePage).TransformBounds(new Rect(HomeOrbit.RenderSize));
            var viewport = new Rect(0,0,Math.Max(0,HomePage.ActualWidth),Math.Max(0,HomePage.ActualHeight));
            var visible = Rect.Intersect(bounds,viewport);
            return !visible.IsEmpty && visible.Width > 0 && visible.Height > 0;
        }
        catch (InvalidOperationException) { return false; }
    }

    // Windows exposes battery saver directly; a missing power status means conservative motion.
    private bool CanAnimateHome => ThemeIsForeground && SystemParameters.ClientAreaAnimation &&
        !SystemParameters.HighContrast && GetSystemPowerStatus(out var status) && status.SystemStatusFlag == 0;

    [StructLayout(LayoutKind.Sequential)]
    private struct HomePowerStatus
    {
        public byte AcLineStatus, BatteryFlag, BatteryLifePercent, SystemStatusFlag;
        public uint BatteryLifeTime, BatteryFullLifeTime;
    }

    [DllImport("kernel32.dll", ExactSpelling = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetSystemPowerStatus(out HomePowerStatus status);

    private (Color Tint, ThemeHomeArtworkState Artwork)? CurrentThemePresentation()
    {
        if (SystemParameters.HighContrast) return null;
        var artwork = _themeHome ?? WindowsThemeHomePresentation.Resolve(
            DateTimeOffset.Now, TimeZoneInfo.Local, false, false, null);
        if (artwork is not { } current) return null;
        var scene = current.Scene;
        var tint = scene.Occasion switch
        {
            DynamicOccasion.Yalda => Color.FromRgb(133, 48, 83),
            DynamicOccasion.Nowruz => Color.FromRgb(29, 106, 100),
            DynamicOccasion.NewYear => Color.FromRgb(128, 99, 55),
            _ => scene.Season switch
            {
                DynamicSeason.Spring => Color.FromRgb(32, 104, 104),
                DynamicSeason.Summer => Color.FromRgb(96, 85, 98),
                DynamicSeason.Autumn => Color.FromRgb(120, 68, 47),
                _ => Color.FromRgb(44, 81, 139)
            }
        };
        if (current.Layer is { } layer && (_themeLight ? layer.Light : layer.Dark) is { } hex)
            tint = Mix(tint, (Color)ColorConverter.ConvertFromString("#"+hex)!, .28);
        var sky = scene.Daypart switch
        {
            DynamicDaypart.Dawn => Color.FromRgb(55, 59, 112),
            DynamicDaypart.Sunrise => Color.FromRgb(111, 65, 94),
            DynamicDaypart.Morning => Color.FromRgb(37, 91, 142),
            DynamicDaypart.Noon => Color.FromRgb(28, 100, 151),
            DynamicDaypart.Afternoon => Color.FromRgb(46, 90, 136),
            DynamicDaypart.Sunset => Color.FromRgb(121, 59, 97),
            DynamicDaypart.Evening => Color.FromRgb(31, 50, 114),
            _ => Color.FromRgb(13, 28, 73)
        };
        return (Mix(sky, tint, scene.Occasion == DynamicOccasion.None ? .33 : .62), current);
    }

    private static Color Mix(Color a, Color b, double amount) =>
        Color.FromRgb((byte)Math.Round(a.R + (b.R - a.R) * amount),
                      (byte)Math.Round(a.G + (b.G - a.G) * amount),
                      (byte)Math.Round(a.B + (b.B - a.B) * amount));
}
