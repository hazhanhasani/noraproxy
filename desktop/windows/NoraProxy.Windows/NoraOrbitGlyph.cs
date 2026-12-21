using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace NoraProxy.Windows;

/// <summary>Decorative drawing ported from Android NoraVisuals.NoraOrbit, not measured traffic.</summary>
public sealed class NoraOrbitGlyph : FrameworkElement
{
    public static readonly DependencyProperty ProgressProperty = DependencyProperty.Register(
        nameof(Progress), typeof(double), typeof(NoraOrbitGlyph),
        new FrameworkPropertyMetadata(1d, FrameworkPropertyMetadataOptions.AffectsRender));
    public static readonly DependencyProperty AccentProperty = DependencyProperty.Register(
        nameof(Accent), typeof(Color), typeof(NoraOrbitGlyph),
        new FrameworkPropertyMetadata(Color.FromRgb(98, 227, 255), FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty SeaProperty = DependencyProperty.Register(
        nameof(Sea), typeof(Color), typeof(NoraOrbitGlyph),
        new FrameworkPropertyMetadata(Color.FromRgb(16,69,141), FrameworkPropertyMetadataOptions.AffectsRender));
    public Color Sea { get => (Color)GetValue(SeaProperty); set => SetValue(SeaProperty,value); }
    public double Progress { get => (double)GetValue(ProgressProperty); set => SetValue(ProgressProperty, value); }
    public Color Accent { get => (Color)GetValue(AccentProperty); set => SetValue(AccentProperty, value); }
    private static readonly Point Origin = new(0, 0);
    private static readonly Point[] Nodes = [new(-38, 6), new(-5, -24), new(23, 12), new(-8, 36), new(41, -16)];
    private static readonly Geometry Band = Path("M -48,-9 C -85,32 -43,69 0,29 C 46,-3 85,-66 34,-35");
    private static readonly Geometry Links = Path("M -38,6 Q -30,-22 -5,-24 Q 15,-20 23,12 Q 16,31 -8,36 M -38,6 Q -9,17 23,12 Q 39,2 41,-16");
    private static Geometry Path(string data)
    {
        var path = Geometry.Parse(data);
        path.Freeze();
        return path;
    }
    private static SolidColorBrush Tint(Color color, double alpha = 1) =>
        new(Color.FromArgb((byte)(alpha * 255), color.R, color.G, color.B));

    public void Play(Color accent, bool busy, bool animate)
    {
        Accent = accent;
        BeginAnimation(ProgressProperty, null);
        Progress = 1;
        if (animate && IsVisible && SystemParameters.ClientAreaAnimation)
            BeginAnimation(ProgressProperty, new DoubleAnimation(0, 1,
                TimeSpan.FromMilliseconds(busy ? 1200 : 880)) {
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseInOut },
                FillBehavior = FillBehavior.Stop
            });
    }

    protected override void OnRender(DrawingContext dc)
    {
        var unit = Math.Min(RenderSize.Width, RenderSize.Height) / 140;
        if (unit <= 0) return;
        dc.PushTransform(new TranslateTransform(RenderSize.Width / 2, RenderSize.Height / 2));
        dc.PushTransform(new ScaleTransform(unit, unit));
        var haze = new RadialGradientBrush(Tint(Accent, .38).Color, Colors.Transparent);
        dc.DrawEllipse(haze, null, Origin, 74, 74);
        dc.DrawEllipse(null, new Pen(Tint(Accent, .16), .75), Origin, 63, 63);
        var sea = new RadialGradientBrush {
            GradientOrigin = new Point(.15, .14), Center = new Point(.23, .17),
            GradientStops = new GradientStopCollection {
                new(Tint(Accent, .60).Color, 0), new(Sea, .47),
                new(Color.FromRgb(11, 32, 77), 1)
            }
        };
        dc.DrawEllipse(sea, null, Origin, 49, 49);
        dc.PushTransform(new RotateTransform(-18));
        var grid = new Pen(Tint(Accent, .36), .75);
        for (int i = 1; i <= 3; i++) dc.DrawEllipse(null, grid, Origin, 49 * Math.Sin(i * Math.PI / 8), 49);
        dc.DrawLine(grid, new Point(0, -49), new Point(0, 49));
        for (int i = -3; i <= 3; i++)
        {
            double y = i * 13, x = Math.Sqrt(49 * 49 - y * y);
            dc.DrawLine(grid, new Point(-x, y), new Point(x, y));
        }
        dc.Pop();
        dc.DrawEllipse(null, new Pen(Tint(Accent, .85), 1), Origin, 49, 49);
        dc.DrawGeometry(null, new Pen(Tint(Accent, .70), 1.3), Band);
        dc.DrawGeometry(null, new Pen(Tint(Colors.White, .82), 1.3), Links);
        for (int i = 0; i < Nodes.Length; i++)
        {
            dc.DrawEllipse(Tint(Accent, .26), null, Nodes[i], 7.5, 7.5);
            dc.DrawEllipse(Tint(Accent), null, Nodes[i], 4, 4);
            double dot = i == 2 ? 3.2 : 2;
            dc.DrawEllipse(Brushes.White, null, Nodes[i], dot, dot);
        }
        if (Progress is >= 0 and < .999)
        {
            double angle = (Progress * 300 - 140) * Math.PI / 180;
            var p = new Point(Math.Cos(angle) * 63, Math.Sin(angle) * 63);
            dc.DrawEllipse(Tint(Accent, .24), null, p, 7, 7);
            dc.DrawEllipse(Brushes.White, null, p, 2.4, 2.4);
            double pulse = 8 + 36 * Progress;
            dc.DrawEllipse(null, new Pen(Tint(Accent, .85 * (1 - Progress)), 1.4), Nodes[2], pulse, pulse);
        }
        dc.DrawEllipse(Brushes.White, null, new Point(-51, -37), 2, 2);
        dc.DrawEllipse(Tint(Accent), null, new Point(49, 40), 2, 2);
        dc.Pop();
        dc.Pop();
    }
}
