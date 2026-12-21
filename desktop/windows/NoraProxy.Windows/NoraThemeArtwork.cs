using System.Windows;
using System.Windows.Media;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

/// <summary>Decorative, noninteractive vector layer. Renders only on visual invalidation, never on a frame clock.</summary>
public sealed class NoraThemeArtwork : FrameworkElement
{
    private static readonly Geometry Blossom = Shape(
        "M14,78 Q34,55 57,74 Q74,87 96,79 M30,65 Q32,55 39,45 M51,69 Q56,53 63,52 M76,83 Q83,65 92,60");
    private static readonly Geometry Summer = Shape(
        "M4,79 Q26,64 44,76 Q62,87 96,72 M5,85 Q30,75 52,86 Q67,91 94,81");
    private static readonly Geometry Autumn = Shape(
        "M18,69 Q23,50 43,56 Q42,72 18,69 Z M56,83 Q66,57 87,62 Q86,81 56,83 Z M18,69 L33,59 M56,83 L78,68");
    private static readonly Geometry Winter = Shape(
        "M6,80 L29,59 L41,73 L63,49 L91,78 M21,66 L30,70 L34,64 M53,59 L62,64 L69,58");
    private static readonly Geometry Yalda = Shape(
        "M12,85 C1,74 4,57 16,53 L12,44 L19,48 L23,42 L27,48 L35,44 L31,53 C44,57 48,72 39,82 C33,89 18,90 12,85 Z M48,82 L67,64 L79,75 L92,62");
    private static readonly Geometry NewYear = Shape(
        "M17,31 L17,48 M9,40 L25,40 M74,50 L74,68 M66,59 L82,59 M88,17 L88,28 M83,23 L93,23");
    private static readonly Point[] NightStars = [new(9, 19), new(15, 37), new(86, 20), new(94, 33), new(82, 11)];
    private static readonly Point[] Petals = [new(31, 64), new(40, 44), new(63, 52), new(82, 69), new(93, 60)];
    private static readonly Point[] Snow = [new(14, 26), new(23, 40), new(80, 35), new(89, 43), new(94, 58)];
    private static readonly Point[] Seeds = [new(17, 63), new(29, 65), new(14, 72), new(24, 75), new(34, 73)];
    private ThemeHomeArtworkState? _artwork;

    internal void RenderTheme(ThemeHomeArtworkState? artwork)
    {
        if (_artwork == artwork) return;
        _artwork = artwork;
        InvalidateVisual();
    }

    protected override void OnRender(DrawingContext dc)
    {
        base.OnRender(dc);
        if (_artwork is not { } artwork || RenderSize.Width < 1 || RenderSize.Height < 1) return;
        var scene = artwork.Scene;
        var (geometry, pigment, points) = scene.Occasion switch
        {
            DynamicOccasion.Yalda => (Yalda, Color.FromRgb(255, 204, 144), Seeds),
            DynamicOccasion.Nowruz => (Blossom, Color.FromRgb(163, 250, 210), Petals),
            DynamicOccasion.NewYear => (NewYear, Color.FromRgb(245, 221, 160), NightStars),
            _ => scene.Season switch
            {
                DynamicSeason.Spring => (Blossom, Color.FromRgb(171, 252, 217), Petals),
                DynamicSeason.Summer => (Summer, Color.FromRgb(255, 217, 156), NightStars),
                DynamicSeason.Autumn => (Autumn, Color.FromRgb(253, 176, 116), Petals),
                _ => (Winter, Color.FromRgb(219, 239, 255), Snow)
            }
        };
        dc.PushTransform(new ScaleTransform(RenderSize.Width / 100, RenderSize.Height / 100));
        NoraBundledThemeScenery.Draw(dc, artwork.SceneId, pigment);
        if (artwork.Moon is { } moon) DrawMoon(dc, moon);
        var line = new SolidColorBrush(Color.FromArgb(71, pigment.R, pigment.G, pigment.B));
        var pointBrush = new SolidColorBrush(Color.FromArgb(120, pigment.R, pigment.G, pigment.B));
        dc.DrawGeometry(null, new Pen(line, 1.15), geometry);
        foreach (var point in points) dc.DrawEllipse(pointBrush, null, point, 1.15, 1.15);
        if (scene.Daypart is DynamicDaypart.Evening or DynamicDaypart.Midnight)
            foreach (var star in NightStars) dc.DrawEllipse(Brushes.White, null, star, .55, .55);
        dc.Pop();
    }

    private static void DrawMoon(DrawingContext dc, ThemeHomeMoon moon)
    {
        const double x = 77, y = 24, radius = 4;
        const int steps = 16;
        var center = new Point(x, y);
        var shade = new SolidColorBrush(Color.FromArgb(50, 222, 237, 255));
        var bright = new SolidColorBrush(Color.FromArgb(162, 222, 237, 255));
        dc.DrawEllipse(shade, null, center, radius, radius);
        if (moon.IlluminatedPercent <= 0) return;
        if (moon.IlluminatedPercent >= 100)
        {
            dc.DrawEllipse(bright, null, center, radius, radius);
            return;
        }
        var side = moon.Waxing ? 1 : -1;
        var terminator = 1 - 2 * moon.IlluminatedPercent / 100d;
        var crescent = new StreamGeometry();
        using (var path = crescent.Open())
        {
            path.BeginFigure(new Point(x, y - radius), isFilled: true, isClosed: true);
            for (var i = 1; i <= steps; i++)
            {
                var angle = i * Math.PI / steps;
                path.LineTo(new Point(x + side * radius * Math.Sin(angle), y - radius * Math.Cos(angle)), true, false);
            }
            for (var i = steps - 1; i > 0; i--)
            {
                var angle = i * Math.PI / steps;
                path.LineTo(new Point(x + side * terminator * radius * Math.Sin(angle), y - radius * Math.Cos(angle)), true, false);
            }
        }
        crescent.Freeze();
        dc.DrawGeometry(bright, null, crescent);
    }

    private static Geometry Shape(string data)
    {
        var result = Geometry.Parse(data);
        result.Freeze();
        return result;
    }
}
