using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.IO;

namespace NoraProxy.Windows;

/// <summary>Decorative drawing ported from Android NoraVisuals.NoraOrbit, not measured traffic.</summary>
public sealed class NoraOrbitGlyph : FrameworkElement
{
    public static readonly DependencyProperty ProgressProperty = DependencyProperty.Register(
        nameof(Progress), typeof(double), typeof(NoraOrbitGlyph),
        new FrameworkPropertyMetadata(1d, FrameworkPropertyMetadataOptions.AffectsRender));
    private static readonly DependencyProperty RotationFrameProperty = DependencyProperty.Register(
        "RotationFrame", typeof(double), typeof(NoraOrbitGlyph),
        new FrameworkPropertyMetadata(0d, FrameworkPropertyMetadataOptions.AffectsRender));
    private bool _rotating;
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
    private const double OrbitRadius = 60;
    private static readonly Lazy<BitmapSource?> Globe = new(() => LoadGlobe("Nora.Globe.png"));
    private static readonly Lazy<BitmapSource?> GlobeSpin = new(() => LoadGlobe("Nora.GlobeSpin.jpg"));
    private static readonly Geometry SphereClip = ClipSphere();
    private static readonly Geometry UpperArc = Arc(-145, -83);
    private static readonly Geometry LowerArc = Arc(38, 110);
    private static Point OnOrbit(double angle)
    {
        double radians = angle * Math.PI / 180;
        return new Point(OrbitRadius * Math.Cos(radians), OrbitRadius * Math.Sin(radians));
    }
    private static Geometry Arc(double start, double end)
    {
        var geometry = new StreamGeometry();
        using (var context = geometry.Open())
        {
            context.BeginFigure(OnOrbit(start), false, false);
            context.ArcTo(OnOrbit(end), new Size(OrbitRadius,OrbitRadius), 0, false,
                SweepDirection.Clockwise, true, false);
        }
        geometry.Freeze();
        return geometry;
    }
    private static Geometry ClipSphere()
    {
        var geometry = new EllipseGeometry(Origin,49,49);
        geometry.Freeze();
        return geometry;
    }
    private static BitmapSource? LoadGlobe(string resource)
    {
        try
        {
            using var stream = typeof(NoraOrbitGlyph).Assembly.GetManifestResourceStream(resource);
            if (stream == null) return null;
            var image = new BitmapImage();
            image.BeginInit(); image.CacheOption = BitmapCacheOption.OnLoad;
            image.StreamSource = stream; image.EndInit(); image.Freeze();
            return image;
        }
        catch (Exception ex) when (ex is IOException or NotSupportedException or InvalidOperationException or FormatException)
        {
            return null;
        }
    }
    private static SolidColorBrush Tint(Color color, double alpha = 1) =>
        new(Color.FromArgb((byte)(alpha * 255), color.R, color.G, color.B));

    internal void SetRotation(bool enabled)
    {
        enabled = enabled && IsVisible && SystemParameters.ClientAreaAnimation;
        if (enabled == _rotating) return;
        BeginAnimation(RotationFrameProperty, null);
        SetValue(RotationFrameProperty,0d);
        _rotating = enabled && GlobeSpin.Value is { PixelWidth: 2016, PixelHeight: 1872 };
        if (!_rotating) return;
        var spin = new DoubleAnimation(0,360,TimeSpan.FromSeconds(24)) { RepeatBehavior = RepeatBehavior.Forever };
        Timeline.SetDesiredFrameRate(spin,15);
        BeginAnimation(RotationFrameProperty,spin);
    }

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
        var haze = new RadialGradientBrush(Tint(Accent, .17).Color, Colors.Transparent);
        dc.DrawEllipse(haze, null, Origin, 72, 72);
        dc.DrawEllipse(null, new Pen(Tint(Accent, .16), .65), Origin, OrbitRadius, OrbitRadius);
        double cycleFrame = _rotating ? Math.Clamp((double)GetValue(RotationFrameProperty),0,359.999) : 0;
        double orbitAngle = -cycleFrame;
        dc.PushTransform(new RotateTransform(orbitAngle));
        dc.DrawGeometry(null, new Pen(Tint(Accent, .62), 1.05), UpperArc);
        dc.DrawGeometry(null, new Pen(Tint(Accent, .38), .85), LowerArc);
        dc.Pop();
        if (_rotating && GlobeSpin.Value is { } atlas)
        {
            int frame = (int)cycleFrame % 180;
            // Fixed on-screen crop from the shared 14 × 13 projection atlas, no per-frame decoding.
            dc.PushClip(SphereClip);
            dc.DrawImage(atlas,new Rect(-49-(frame%14)*98,-49-(frame/14)*98,1372,1274));
            dc.Pop();
        }
        else if (Globe.Value is { } image)
            dc.DrawImage(image, new Rect(-49,-49,98,98));
        else
            dc.DrawEllipse(new RadialGradientBrush(Sea,Color.FromRgb(11,32,77)),null,Origin,49,49);
        dc.DrawEllipse(Tint(Sea,.04),null,Origin,49,49);
        dc.DrawEllipse(null, new Pen(Tint(Accent, .28), .55), Origin, 49, 49);
        foreach (var angle in new[] {-83d, 110d})
        {
            var pt = OnOrbit(angle + orbitAngle);
            dc.DrawEllipse(Tint(Accent,.13),null,pt,4,4);
            dc.DrawEllipse(Tint(Accent,.92),null,pt,1.65,1.65);
        }
        if (Progress is >= 0 and < .999)
        {
            var point = OnOrbit(-145 + orbitAngle + Progress * 300);
            dc.DrawEllipse(Tint(Accent,.18),null,point,5,5);
            dc.DrawEllipse(Brushes.White,null,point,1.8,1.8);
            double pulse = 49+3+10*Progress;
            dc.DrawEllipse(null,new Pen(Tint(Accent,.35*(1-Progress)),.7),Origin,pulse,pulse);
        }
        dc.Pop();
        dc.Pop();
    }
}
