using NoraProxy.Windows.Core;
using System.Windows;
using System.Windows.Threading;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly DispatcherTimer _connectionClock = new(DispatcherPriority.Background)
        { Interval = TimeSpan.FromSeconds(1) };
    private long _verifiedAt;
    private readonly WindowsTunnelRate _rates = new();
    private bool _readingRate;
    private int _rateSession;

    private async void RefreshRates()
    {
        if (_readingRate || _session == null || _session.IsCancellationRequested ||
            (_selected?.Kind == "wireguard" && EmbeddedWire.IsChecked != true)) return;
        var generation = _rateSession;
        _readingRate = true;
        try
        {
            var sample = await Task.Run(WindowsTunnelRate.Read);
            if (generation != _rateSession || !_connectionClock.IsEnabled) return;
            if (_rates.Add(sample) is not { } rate)
            {
                SpeedCard.Visibility = Visibility.Collapsed;
                return;
            }
            static string Format(double bytes)
            {
                var value = bytes >= 1048576 ? bytes / 1048576 : bytes / 1024;
                return value.ToString("0.#", System.Globalization.CultureInfo.InvariantCulture) +
                    (bytes >= 1048576 ? " MiB/s" : " KiB/s");
            }
            DownRate.Text = "↓ " + Format(rate.Down);
            UpRate.Text = "↑ " + Format(rate.Up);
            SpeedCard.Visibility = Visibility.Visible;
            double scale = 36 / Math.Max(1024, _rates.History.Max(r => Math.Max(r.Down, r.Up)));
            double step = SpeedPlot.ActualWidth / (WindowsTunnelRate.Capacity - 1);
            int i = WindowsTunnelRate.Capacity - _rates.History.Count;
            var down = new System.Windows.Media.PointCollection();
            var up = new System.Windows.Media.PointCollection();
            foreach (var r in _rates.History)
            {
                down.Add(new Point(i * step, 38 - r.Down * scale));
                up.Add(new Point(i * step, 38 - r.Up * scale));
                i++;
            }
            DownTrace.Points = down;
            UpTrace.Points = up;
        }
        catch (Exception) { SpeedCard.Visibility = Visibility.Collapsed; }
        finally { _readingRate = false; }
    }

    private void HomeBounds_Changed(object sender, SizeChangedEventArgs args)
    {
        // WPF reports the actual content viewport in device-independent units.
        // Keep the primary action visible; long error messages may still scroll.
        if (HeroBody is null || HomeOrbit is null || ConnectButton is null) return;
        var viewport = args.NewSize;
        var tiny = viewport.Height < 290;
        var compact = tiny || viewport.Height < 490 || viewport.Width < 400;
        HeroBody.MinHeight = tiny ? 70 : compact ? 91 : 115;
        HomeOrbit.Height = tiny ? 66 : compact ? 86 : 112;
        HeroBody.Margin = new Thickness(0, 0, 0, tiny ? 4 : 7);
        NoraHero.Padding = tiny ? new Thickness(11, 6, 11, 8) :
            compact ? new Thickness(14, 8, 14, 10) : new Thickness(17, 11, 17, 11);
        ConnectButton.Height = tiny ? 42 : compact ? 45 : 49;
        TunnelState.FontSize = tiny ? 17 : compact ? 20 : 22;
        TunnelInfo.FontSize = tiny ? 11 : 12;
        TunnelInfo.Margin = new Thickness(0, tiny ? 2 : 5, 0, 0);
    }

    private void LocalDiagnostics_Click(object sender, RoutedEventArgs e)
    {
        // Fixed state and protocol labels only. Never include a server, profile title or raw log.
        string kind = _selected?.Kind.ToUpperInvariant() ?? "بدون مسیر";
        var result = new List<string> {
            "نورا ویندوز · " + WindowsUpdateService.CurrentVersion,
            "پروتکل · " + kind,
            "وضعیت · " + TunnelState.Text,
            "پروفایل‌های سازگار · " + PersianCount(VisibleEntries.Count(entry => entry.CanTunnel))
        };
        if (_connectionClock.IsEnabled) result.Add("مدت اتصال تأییدشده · " + ElapsedLabel.Text);
        result.Add(_selected?.Kind switch {
            "ssh" => "نشست SSH، مسیرهای VPN و پاسخ DNS بررسی می‌شوند. انتقال UDP به‌جز DNS پشتیبانی نمی‌شود.",
            "wireguard" when EmbeddedWire.IsChecked == true => "حالت داخلی با مسیرهای سیستم و پاسخ DNS از تونل بررسی می‌شود.",
            "wireguard" => "برای تأیید اتصال، تبادل کلید همهٔ همتاها در سه دقیقهٔ اخیر بررسی می‌شود.",
            _ when _selected?.CanUseXray == true => "وضعیت رابط، مسیرهای IPv4 و IPv6 و پاسخ امن DNS از تونل بررسی می‌شوند.",
            _ => "برای بررسی اتصال ابتدا یک لوکیشن سازگار انتخاب کنید."
        });
        MessageBox.Show(this, string.Join("\n\n", result), "عیب‌یابی روی دستگاه",
            MessageBoxButton.OK, MessageBoxImage.Information, MessageBoxResult.OK,
            MessageBoxOptions.RightAlign | MessageBoxOptions.RtlReading);
    }

    private void UpdateSessionClock(string state)
    {
        if (state is "VPN متصل" or "تونل SSH")
        {
            if (!_connectionClock.IsEnabled) _verifiedAt = Environment.TickCount64;
            RenderSessionClock();
            _connectionClock.Start();
            SessionDuration.Visibility = Visibility.Visible;
        }
        else
        {
            _connectionClock.Stop();
            _rateSession++;
            _rates.Add(null);
            SpeedCard.Visibility = Visibility.Collapsed;
            SessionDuration.Visibility = Visibility.Collapsed;
        }
    }

    private void RenderSessionClock()
    {
        var elapsed = TimeSpan.FromMilliseconds(Math.Max(0, Environment.TickCount64 - _verifiedAt));
        ElapsedLabel.Text = SubscriptionUsage.Persian(FormattableString.Invariant(
            $"{(long)elapsed.TotalHours:00}:{elapsed.Minutes:00}:{elapsed.Seconds:00}"));
        if (elapsed.Seconds == 0) RefreshUsageCard();
        RefreshRates();
    }

    private void RefreshUsageCard()
    {
        var sourceId = _selected?.SourceSubscriptionId;
        var source = sourceId.HasValue ? Entries.FirstOrDefault(e => e.Id == sourceId && e.Kind == "subscription") : null;
        UsageCard.Visibility = source is null ? Visibility.Collapsed : Visibility.Visible;
        if (source is null)
        {
            UsageCard.ToolTip = null;
            System.Windows.Automation.AutomationProperties.SetHelpText(UsageCard, string.Empty);
            return;
        }
        var usage = source.Usage ?? new SubscriptionUsage(null, null, null, null);
        var now = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
        UsageTraffic.Text = usage.Traffic();
        UsageValidity.Text = usage.Validity(now);
        UsageMeter.Visibility = usage.Percent.HasValue ? Visibility.Visible : Visibility.Collapsed;
        UsageMeter.Value = usage.Percent ?? 0;
        UsageMeter.SetResourceReference(System.Windows.Controls.Control.ForegroundProperty,
            usage.Percent >= 90 ? "DangerBrush" : "AccentBrush");
        var details = usage.Details(source.DisplayName,
            Entries.Count(e => e.SourceSubscriptionId == source.Id && e.CanTunnel));
        if (usage.Expire is long expiry && expiry > now && expiry - now <= 3 * 86400)
            details += Environment.NewLine + "اعتبار اشتراک به‌زودی تمام می‌شود.";
        UsageCard.ToolTip = details;
        System.Windows.Automation.AutomationProperties.SetHelpText(UsageCard, details);
    }
}
