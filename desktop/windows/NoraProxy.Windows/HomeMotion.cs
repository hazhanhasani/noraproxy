using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private Color _heroSky = Color.FromRgb(21, 75, 151);
    private string? _animatedStatus;
    private GradientStop? _animatedHeroStop;

    // The hero intentionally stays dark in both themes, as in the Android source.
    private void AnimateHome(string status, bool force = false, bool themeRefresh = false)
    {
        if (!force && status == _animatedStatus) return;
        _animatedStatus = status;
        bool warning = status is "نیاز به بررسی" or "خطای اتصال";
        bool active = status is "VPN متصل" or "تونل SSH";
        bool busy = status is "در حال اتصال" or "در حال قطع" or "بازیابی اتصال" or "در حال تعویض" or "بررسی مسیر";
        var sky = warning ? Color.FromRgb(114, 65, 44) : active ?
            Color.FromRgb(6, 87, 106) : Color.FromRgb(21, 75, 151);
        var theme = CurrentThemePresentation();
        HomeThemeArtwork.RenderTheme(theme?.Artwork);
        HomeOrbit.Sea = theme?.Artwork.Scene.Occasion == Core.DynamicOccasion.Yalda
            ? Color.FromRgb(137,37,72) : Mix(Color.FromRgb(16,69,141),theme?.Tint ?? Color.FromRgb(16,69,141),.4);
        if (!warning && !active && !busy && theme is { } ambience) sky = ambience.Tint;
        var accent = warning ? Color.FromRgb(255, 207, 132) : active ?
            Color.FromRgb(97, 243, 202) : Color.FromRgb(98, 227, 255);
        var stop = new GradientStop(sky, 0);
        _animatedHeroStop?.BeginAnimation(GradientStop.ColorProperty, null);
        _animatedHeroStop = stop;
        NoraHero.Background = new LinearGradientBrush(new GradientStopCollection {
            stop, new(Color.FromRgb(11, 32, 72), .5), new(Color.FromRgb(7, 21, 46), 1)
        }, 32);
        var animate = CanAnimateHome;
        if (animate && sky != _heroSky)
            stop.BeginAnimation(GradientStop.ColorProperty, new ColorAnimation(_heroSky, sky,
                TimeSpan.FromMilliseconds(490)) { FillBehavior = FillBehavior.Stop });
        _heroSky = sky;
        // Match NoraMainScreen's power gradient independently of the desktop theme.
        bool stopping = status == "در حال قطع";
        var left = stopping ? Color.FromRgb(25, 52, 90) :
            active ? Color.FromRgb(102, 240, 200) : Color.FromRgb(89, 222, 255);
        var right = stopping ? Color.FromRgb(44, 78, 114) :
            active ? Color.FromRgb(152, 248, 216) : Color.FromRgb(141, 235, 255);
        ConnectButton.Background = new LinearGradientBrush(left, right, 0);
        ConnectButton.Foreground = new SolidColorBrush(stopping ? Colors.White : Color.FromRgb(5, 36, 64));
        if (!themeRefresh) HomeOrbit.Play(accent, busy, animate);
        TunnelInfo.Foreground = new SolidColorBrush(warning ? accent : Color.FromRgb(201, 220, 247));
    }

    private void StopHomeMotion()
    {
        _animatedHeroStop?.BeginAnimation(GradientStop.ColorProperty, null);
        HomeOrbit.BeginAnimation(NoraOrbitGlyph.ProgressProperty, null);
    }
}
