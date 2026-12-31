using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Animation;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

/// <summary>One low-frequency draw clock, independent from the power indicator and layout.</summary>
public sealed class ThemeParticleField : FrameworkElement
{
    private static readonly DependencyProperty Phase = DependencyProperty.Register("Phase", typeof(double),
        typeof(ThemeParticleField), new FrameworkPropertyMetadata(0d, FrameworkPropertyMetadataOptions.AffectsRender));
    private static readonly Geometry Bolt = Geometry.Parse("M16,13 L12,31 L15,30 L13,46 L20,24 L17,25 Z");
    private string? _effect;
    private int _intensity;
    private bool _animate;

    internal void Stop()
    {
        BeginAnimation(Phase,null);
        _animate = false;
        _effect = null;
        InvalidateVisual();
    }

    internal void SetScene(ThemeHomeArtworkState? art, bool animate)
    {
        if (art is not { } a || a.Layer is not { } layer || layer.Effect == "still" || layer.Intensity == 0)
        {
            Stop();
            return;
        }
        var night = a.Scene.Daypart is DynamicDaypart.Evening or DynamicDaypart.Midnight;
        var effect = a.Weather ?? (a.Scene.Occasion == DynamicOccasion.NewYear ? "celebration" : layer.Effect != "auto" ? layer.Effect : a.Scene.Season switch
        {
            DynamicSeason.Spring => "petals", DynamicSeason.Autumn => "leaves",
            DynamicSeason.Winter => "snow", _ => night ? "stars" : "sunny"
        });
        if (night && effect == "sunny") effect = "stars";
        animate &= effect is not ("stars" or "sunny" or "very-hot" or "very-cold") && (RenderCapability.Tier >> 16) > 0;
        if (_effect == effect && _intensity == layer.Intensity && _animate == animate) return;
        Stop();
        _effect = effect;
        _intensity = layer.Intensity;
        _animate = animate;
        if (!animate) return;
        var scroll = new DoubleAnimation(0,1,TimeSpan.FromSeconds(24)) { RepeatBehavior = RepeatBehavior.Forever };
        Timeline.SetDesiredFrameRate(scroll,15);
        BeginAnimation(Phase,scroll);
    }

    protected override void OnRender(DrawingContext dc)
    {
        var effect = _effect;
        if (effect == null || ActualHeight < 1 || ActualWidth < 1) return;
        var t = (double)GetValue(Phase);
        var wind = effect is "wind" or "storm" or "blizzard";
        var drops = effect is "light-rain" or "rain" or "heavy-rain" or "sleet" or "storm" or "thunder";
        var snowing = effect is "light-snow" or "snow" or "heavy-snow" or "blizzard";
        var count = effect switch {
            "light-rain" or "light-snow" => 24,
            "heavy-rain" or "heavy-snow" or "storm" or "thunder" or "blizzard" => 64,
            "rain" or "sleet" or "snow" or "dust" => 42, "celebration" => 28, _ => 16
        };
        count = Math.Clamp((int)(count*(.55+_intensity/90d)),3,72);
        dc.PushTransform(new ScaleTransform(ActualWidth/100,ActualHeight/100));
        dc.PushOpacity(.78);
        var ink = effect switch {
            "very-hot" or "sparks" or "dust" or "leaves" => Brushes.SandyBrown,
            "celebration" => Brushes.PaleGoldenrod,
            "petals" => Brushes.MistyRose, "seeds" => Brushes.LightCoral, _ => Brushes.AliceBlue
        };
        if (effect is "very-hot" or "very-cold" or "sunny" or "partly-cloudy")
        {
            var glow = new RadialGradientBrush(effect == "very-cold" ? Colors.LightBlue : Colors.Gold,Colors.Transparent);
            dc.DrawEllipse(glow,null,new Point(24,18),29,33);
        }
        if (effect is "partly-cloudy" or "cloudy" or "fog" or "storm" or "thunder")
        {
            dc.PushOpacity(.19);
            for (int i=0;i<(effect=="partly-cloudy"?3:7);i++)
                dc.DrawEllipse(ink,null,new Point(i*16+6+Math.Sin((t+i)*Math.Tau)*5,
                    effect=="fog"?25+i*10:8+i%3*6),22,10);
            dc.Pop();
            if (effect == "thunder") dc.DrawGeometry(Brushes.Gold,null,Bolt);
        }
        if (effect is not ("cloudy" or "partly-cloudy" or "sunny" or "fog" or "very-hot" or "very-cold"))
        {
            var pen = new Pen(ink,.55);
            var soft = new Pen(ink,1.3);
            for (int i=0;i<count;i++)
            {
                double d=.55+i%4*.15;
                double x=(i*.38197+1+Math.Sin((t*2+i)*Math.Tau)*.042+(wind?t*3:0))%1*100;
                double y=(i*.618034+t*((drops?14:wind?5:2)+i%2))%1*100;
                var pt = new Point(x,y);
                if (drops || effect == "wind")
                {
                    var tail = new Point(x+(wind?8:-2)*d,y+(effect=="wind"?-2:effect=="heavy-rain"?15:9)*d);
                    dc.PushOpacity(.23);
                    dc.DrawLine(soft, pt, tail);
                    dc.Pop();
                    dc.DrawLine(pen, pt, tail);
                }
                else if (snowing)
                {
                    var r = d * (i % 7 == 0 ? 2.4 : i % 3 == 0 ? 1.65 : .8);
                    if (i % 7 == 0)
                    {
                        dc.PushOpacity(.18); dc.DrawEllipse(ink,null,pt,r*1.9,r*1.9); dc.Pop();
                        dc.PushOpacity(.42); dc.DrawEllipse(ink,null,pt,r,r); dc.Pop();
                    }
                    else if (i % 3 == 0)
                    {
                        for (var arm=0;arm<3;arm++)
                        {
                            dc.PushTransform(new RotateTransform(arm*60+t*45,x,y));
                            dc.DrawLine(pen,new Point(x-r,y),new Point(x+r,y));
                            dc.Pop();
                        }
                    }
                    else dc.DrawEllipse(ink,null,pt,r,r);
                }
                else if (effect == "celebration")
                {
                    dc.PushOpacity(.16); dc.DrawEllipse(ink,null,pt,2.1*d,2.1*d); dc.Pop();
                    dc.DrawEllipse(ink,null,pt,.65*d,.65*d);
                    if (i % 5 == 0)
                    {
                        dc.DrawLine(pen,new Point(x-2*d,y),new Point(x+2*d,y));
                        dc.DrawLine(pen,new Point(x,y-2*d),new Point(x,y+2*d));
                    }
                }
                else if (effect is "petals" or "seeds" or "leaves")
                {
                    dc.PushTransform(new RotateTransform(i*62+t*360,x,y));
                    dc.DrawEllipse(ink,null,new Point(x,y),1.2*d,2.4*d);
                    dc.Pop();
                }
                else dc.DrawEllipse(ink,null,new Point(x,y),.8*d,.8*d);
            }
        }
        dc.Pop();
        dc.Pop();
    }
}
