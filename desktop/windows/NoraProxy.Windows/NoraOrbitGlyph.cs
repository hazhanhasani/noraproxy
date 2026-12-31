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
    public static readonly DependencyProperty NightLightingProperty = DependencyProperty.Register(
        nameof(NightLighting), typeof(bool), typeof(NoraOrbitGlyph),
        new FrameworkPropertyMetadata(false, FrameworkPropertyMetadataOptions.AffectsRender));
    public bool NightLighting { get => (bool)GetValue(NightLightingProperty); set => SetValue(NightLightingProperty,value); }
    public Color Sea { get => (Color)GetValue(SeaProperty); set => SetValue(SeaProperty,value); }
    public double Progress { get => (double)GetValue(ProgressProperty); set => SetValue(ProgressProperty, value); }
    public Color Accent { get => (Color)GetValue(AccentProperty); set => SetValue(AccentProperty, value); }
    private static readonly Point Origin = new(0, 0);
    private const double OrbitRadius = 62;
    private const double OrbitTilt = -26;
    private static readonly Lazy<BitmapSource?> Globe = new(() => LoadGlobe("Nora.Globe.png"));
    private static readonly Lazy<BitmapSource?> GlobeSpin = new(() => LoadGlobe("Nora.GlobeSpin.jpg"));
    private static readonly Lazy<BitmapSource?>[] GlobeHD = {
        new(() => LoadGlobe("Nora.GlobeHD.0.jpg")),
        new(() => LoadGlobe("Nora.GlobeHD.1.jpg")),
        new(() => LoadGlobe("Nora.GlobeHD.2.jpg"))
    };
    private static readonly Geometry SphereClip = ClipSphere();
    private static readonly Geometry FrontOrbit = Arc(0);
    private static readonly Geometry BackOrbit = Arc(180);
    private static Point OnOrbit(double angle)
    {
        double radians = angle * Math.PI / 180;
        double tilt = OrbitTilt * Math.PI / 180;
        double x = Math.Cos(radians), y = Math.Sin(radians) * .46;
        return new Point(OrbitRadius*(x*Math.Cos(tilt)-y*Math.Sin(tilt)),
            OrbitRadius*(x*Math.Sin(tilt)+y*Math.Cos(tilt)));
    }
    private static bool IsFront(double angle) => ((angle % 360 + 360) % 360) < 180;
    private static Geometry Arc(int start)
    {
        var geometry = new StreamGeometry();
        using (var context = geometry.Open())
        {
            context.BeginFigure(OnOrbit(start), false, false);
            for (int step=1;step<=36;step++)
                context.LineTo(OnOrbit(start + step*5), true, false);
        }
        geometry.Freeze();
        return geometry;
    }
    private void DrawComet(DrawingContext dc, double head, bool front)
    {
        double boost = Progress is >= 0 and < .999 ? .16*(1-Progress) : 0;
        for (int j=12;j>=1;j--)
        {
            double a=head+(j-1)*4,b=head+j*4;
            if (IsFront((a+b)/2) != front) continue;
            double t=(13-j)/12d;
            double opacity=(.07+.59*t*t+boost)*(front ? 1 : .62);
            var p=OnOrbit(a); var q=OnOrbit(b);
            dc.DrawLine(new Pen(Tint(Accent,opacity*.22),4.3),p,q);
            dc.DrawLine(new Pen(Tint(Accent,opacity),.65+.95*t),p,q);
        }
        if (IsFront(head) == front)
        {
            var pt=OnOrbit(head);
            dc.DrawEllipse(Tint(Accent,.14+boost),null,pt,5,5);
            dc.DrawEllipse(Tint(Accent,.72),null,pt,2.4,2.4);
            dc.DrawEllipse(Tint(Colors.White,.94),null,pt,1.15,1.15);
        }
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
        double cycleFrame = _rotating ? Math.Clamp((double)GetValue(RotationFrameProperty),0,359.999) : 0;
        double head = 32-cycleFrame;
        dc.DrawGeometry(null, new Pen(Tint(Accent, .22), .72), BackOrbit);
        DrawComet(dc, head, false);
        if (_rotating && GlobeSpin.Value is { } atlas)
        {
            int frame = (int)cycleFrame % 180;
            // Use 240-pixel frames only for high-DPI output; the compact
            // atlas remains the fallback if a high-detail resource fails.
            var hd = 98*unit*VisualTreeHelper.GetDpi(this).DpiScaleX >= 180
                ? GlobeHD[frame / 60].Value : null;
            dc.PushClip(SphereClip);
            if (hd is { PixelWidth:1920, PixelHeight:1920 })
            {
                int local=frame%60;
                dc.DrawImage(hd,new Rect(-49-(local%8)*98,-49-(local/8)*98,784,784));
            }
            else dc.DrawImage(atlas,new Rect(-49-(frame%14)*98,-49-(frame/14)*98,1372,1274));
            dc.Pop();
        }
        else if (Globe.Value is { } image)
            dc.DrawImage(image, new Rect(-49,-49,98,98));
        else
            dc.DrawEllipse(new RadialGradientBrush(Sea,Color.FromRgb(11,32,77)),null,Origin,49,49);
        dc.DrawEllipse(Tint(Sea,.04),null,Origin,49,49);
        if (NightLighting) dc.DrawEllipse(Tint(Color.FromRgb(7,21,46), .18),null,Origin,49,49);
        dc.DrawEllipse(null, new Pen(Tint(Accent, .28), .55), Origin, 49, 49);
        dc.DrawGeometry(null, new Pen(Tint(Accent, .38), .80), FrontOrbit);
        DrawComet(dc, head, true);
        dc.Pop();
        dc.Pop();
    }
}
