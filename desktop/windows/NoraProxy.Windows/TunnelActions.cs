using System.ComponentModel;
using System.IO;
using System.Text;
using System.Windows;
using System.Windows.Controls;
using Microsoft.Win32;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private SubscriptionEntry? _selected;
    private CancellationTokenSource? _session;
    private bool _closeAfterStop;
    private SubscriptionEntry? _pendingDestination;
    private SubscriptionEntry? _liveDestination;
    private WindowsRouteSwitch? _routes;

    private void Present(string state, string detail)
    {
        HeaderStatus.Text = TunnelState.Text = state;
        TunnelInfo.Text = detail;
        UpdateSessionClock(state);
        AnimateHome(state);
        RefreshHomeAction();
    }

    private bool CanChangeProfile()
    {
        if (_session == null) return true;
        MessageBox.Show(this, "برای تغییر پروفایل ابتدا اتصال را قطع کنید.");
        return false;
    }

    private void OnTunnelClosing(object? sender, CancelEventArgs args)
    {
        if (_session == null) return;
        args.Cancel = true;
        _closeAfterStop = true;
        StopTunnel();
    }

    private void SelectProfile(SubscriptionEntry? profile, bool live = false)
    {
        if (profile?.IsArchived == true) return;
        _selected = profile;
        RefreshLocations();
        SelectedTitle.Text = profile?.DisplayName ?? "بدون لوکیشن";
        SelectedKind.Text = profile?.Kind ?? "مسیر انتخاب‌نشده";
        HomeProtocol.Text = profile?.Kind.ToUpperInvariant() ?? "شبکهٔ دستگاه";
        RefreshUsageCard();
        if (live) return;

        Present("خاموش", profile?.Kind switch {
            "ssh" => "VPN با SSH · نیازمند بستهٔ ترکیبی نورا و مجوز ویندوز",
            "wireguard" => "موتور داخلی آزمایشی در حریم خصوصی یا برنامهٔ رسمی WireGuard",
            _ when profile?.CanUseXray == true => "Xray · تونل ویندوز با تأیید مسیر و ترافیک",
            _ => "پروفایل انتخاب کنید."
        });
    }

    private void Choose_Click(object sender, RoutedEventArgs args)
    {
        if (sender is not Button { Tag: SubscriptionEntry { CanTunnel: true } entry } || _closeAfterStop) return;
        if (_session is { } current)
        {
            if (current.IsCancellationRequested || entry.Id == _selected?.Id) { ShowPage(HomePage); return; }
            if (_liveDestination != null) { ShowPage(HomePage); return; }
            if (_routes != null && entry.CanUseXray)
            {
                if (!Entries.Contains(entry) || !_routes.Request(entry)) return;
                _liveDestination = entry;
                ShowPage(HomePage);
                Present("در حال تعویض", "بررسی سرور جدید از داخل موتور اتصال…");
                return;
            }
            // Ask before stopping the working tunnel. The modal dialog can pump dispatcher events.
            if (!ConfirmConnection(entry, true) || _session != current || current.IsCancellationRequested ||
                _closeAfterStop || !Entries.Contains(entry)) return;
            _pendingDestination = entry;
            ShowPage(HomePage);
            Present("در حال تعویض", entry.DisplayName);
            current.Cancel();
            return;
        }
        _quickTest?.Cancel();
        RememberLocation(entry);
        SelectProfile(entry);
        ShowPage(HomePage);
    }

    private void RefreshHomeAction()
    {
        ConnectButton.Content = _session is not null ? TunnelState.Text switch {
            "در حال اتصال" or "بازیابی اتصال" => "لغو اتصال",
            "در حال تعویض" => _liveDestination != null ? "قطع اتصال" : "لغو تعویض",
            "در حال قطع" => "در حال قطع",
            _ => "قطع اتصال"
        } : _selected is not null ? "اتصال" :
            !VisibleEntries.Any() ? "افزودن اشتراک" : VisibleEntries.All(e => e.Kind == "subscription") ?
            "دریافت کانفیگ‌های اشتراک" : "انتخاب لوکیشن";
        System.Windows.Automation.AutomationProperties.SetName(ConnectButton, ConnectButton.Content.ToString()!);
    }

    private void HomeAction_Click(object sender, RoutedEventArgs e)
    {
        if (_session is not null || _selected is not null) { Toggle_Click(sender, e); return; }
        if (!VisibleEntries.Any()) OpenImportDialog();
        else ShowPage(VisibleEntries.All(e => e.Kind == "subscription") ? SubscriptionsPage : LocationsPage);
    }

    private void StopTunnel()
    {
        if (_session == null) return;
        _pendingDestination = null;
        ConnectButton.IsEnabled = false;
        Present("در حال قطع", "در انتظار توقف موتور اتصال");
        _session.Cancel();
    }

    private void Toggle_Click(object sender, RoutedEventArgs args)
    {
        if (_session != null) { StopTunnel(); return; }
        if (_selected is not { CanTunnel: true } entry) return;
        if (ConfirmConnection(entry, false) && !_closeAfterStop && _session == null && _selected == entry &&
            Entries.Contains(entry)) StartConnection(entry);
    }

    private bool ConfirmConnection(SubscriptionEntry entry, bool switching, int quickAttempts = 1)
    {
        var warning = entry.Kind switch {
            "ssh" => SshWarning(entry),
            "wireguard" when EmbeddedWire.IsChecked == true => "موتور داخلی WireGuard از تونل نورا و DNS کلادفلر به‌جای DNS فایل استفاده می‌کند. مسیرهای IPv4 و IPv6 به تونل هدایت می‌شوند. در پروفایل‌های فقط IPv4، ترافیک IPv6 ممکن است در دسترس نباشد. برای تأیید مسیر، example.com از طریق تونل بررسی می‌شود.",
            "wireguard" => "یک سرویس موقت WireGuard نصب می‌شود و مسیرها و DNS سیستم ممکن است تغییر کنند.",
            _ => "برای اجرای موتور Xray و تغییر مسیرهای IPv4 و IPv6، ویندوز مجوز می‌خواهد. نورا برای تأیید اتصال، یک درخواست رمزگذاری‌شده برای example.com از طریق تونل به DNS کلادفلر می‌فرستد و هر ۴۵ ثانیه بررسی می‌کند."
        };
        if (warning == null) return false;
        if (entry.Kind == "wireguard" && EmbeddedWire.IsChecked == true)
        {
            try { _ = RequestFor(entry); }
            catch (ArgumentException)
            {
                MessageBox.Show(this, "فایل با حالت داخلی سازگار نیست. مسیرهای مجاز، تعداد همتاها و MTU را بررسی کنید.");
                return false;
            }
        }
        if (entry.CanUseXray)
        {
            try { _ = RequestFor(entry); }
            catch (ArgumentException)
            {
                MessageBox.Show(this, "فهرست مسیرهای مستقیم را در حریم خصوصی بررسی کنید. محافظ شبکه با استثناها قابل ترکیب نیست.");
                return false;
            }
            if (AutoRecoverRoute.IsChecked == true && entry.SourceSubscriptionId != null)
                warning += "\nدر صورت قطع ارتباط، سرورهای جایگزین همین اشتراک بررسی می‌شوند.";
            if (!string.IsNullOrWhiteSpace(DirectSites.Text) || !string.IsNullOrWhiteSpace(DirectPrograms.Text))
                warning += "\nبرنامه‌ها و دامنه‌های فهرست مستقیم خارج از VPN خواهند بود.";
        }
        if (quickAttempts > 1)
            warning += "\nنتیجهٔ TCP فقط برای مرتب‌سازی است. اگر عبور ترافیک تأیید نشود، پس از بازگشت مسیرها و DNS، نورا حداکثر دو لوکیشن دیگر را امتحان می‌کند. ویندوز ممکن است دوباره مجوز بخواهد.";
        if (switching) warning = $"برای اتصال به {entry.DisplayName}، اتصال قبلی قطع می‌شود. در این فاصله ممکن است ترافیک خارج از تونل عبور کند.\n" + warning;
        return MessageBox.Show(this, warning, "تأیید اتصال", MessageBoxButton.OKCancel,
            MessageBoxImage.Warning) == MessageBoxResult.OK;
    }

    private string? RequestFor(SubscriptionEntry entry) => entry.CanUseXray
        ? WindowsXrayProfile.LocalRequest(entry.Value, GuardTraffic.IsChecked == true, DirectSites.Text, DirectPrograms.Text)
        : entry.Kind == "wireguard" && EmbeddedWire.IsChecked == true
            ? WindowsXrayProfile.WireRequest(entry.Value, GuardTraffic.IsChecked == true) : null;

    private async void StartConnection(SubscriptionEntry entry, IReadOnlyList<SubscriptionEntry>? quickCandidates = null)
    {
        _quickTest?.Cancel();
        bool stopped = false, loggedVerified = false;
        using var session = new CancellationTokenSource();
        _session = session;
        XrayPolicyPanel.IsEnabled = false;
        Present("در حال اتصال", entry.DisplayName);
        RecordLocalDiagnostic("connection_requested");
        try
        {
            if (entry.CanUseXray)
            {
                _routes = new WindowsRouteSwitch(
                    target => Dispatcher.Invoke(() =>
                    {
                        if (session.IsCancellationRequested || !Entries.Contains(target) ||
                            (_liveDestination != null && _liveDestination != target)) return false;
                        _liveDestination = target;
                        Present("در حال تعویض", "سنجش مسیر " + target.DisplayName);
                        return true;
                    }),
                    (target, ok) => Dispatcher.Invoke(() =>
                    {
                        _liveDestination = null;
                        if (!ok || session.IsCancellationRequested) return;
                        RememberLocation(target);
                        SelectProfile(target, live: true);
                    }),
                    AutoRecoverRoute.IsChecked == true
                        ? active => Dispatcher.Invoke(() => Entries.Where(x => x.SourceSubscriptionId == active.SourceSubscriptionId).ToArray())
                        : null);
            }
            Task RunOne(SubscriptionEntry candidate, Action verified, CancellationToken token)
            {
                var request = RequestFor(candidate);
                return Task.Run(() => WindowsTunnel.RunAsync(candidate, (title, text) =>
                    Dispatcher.Invoke(() =>
                    {
                        if (session.IsCancellationRequested || _liveDestination != null) return;
                        if (!loggedVerified && title == "VPN متصل")
                        {
                            loggedVerified = true;
                            RecordLocalDiagnostic("connection_verified");
                        }
                        Present(title, text);
                    }), token, request, _routes, verified));
            }
            if (quickCandidates != null)
            {
                await WindowsQuickConnect.RunAsync(quickCandidates, RunOne, next =>
                {
                    if (_closeAfterStop || !Entries.Contains(next) || !next.CanUseXray) return false;
                    RememberLocation(next);
                    SelectProfile(next, live: true);
                    Present("در حال اتصال", "مسیر قبلی تأیید نشد؛ بررسی " + next.DisplayName);
                    return true;
                }, session.Token);
            }
            else await RunOne(entry, () => { }, session.Token);
            stopped = true;
            Present("خاموش", "اتصال قطع شد.");
        }
        catch (TunnelError error) { TrackWindowsError(error.Code); Present("نیاز به بررسی", error.Message); }
        catch (OperationCanceledException) when (session.IsCancellationRequested) { stopped = true; Present("خاموش", "اتصال قطع شد."); }
        catch (Exception) { TrackWindowsError("native_start_failed"); Present("خطای اتصال", "دسترسی، تنظیمات، نصب موتور و وضعیت شبکه را بررسی کنید."); }
        finally
        {
            if (stopped) RecordLocalDiagnostic("connection_stopped");
            var next = _pendingDestination;
            _pendingDestination = null;
            _routes?.Dispose();
            _routes = null;
            _liveDestination = null;
            _session = null;
            XrayPolicyPanel.IsEnabled = true;
            ConnectButton.IsEnabled = true;
            RefreshHomeAction();
            if (_closeAfterStop) Close();
            else if (stopped && next != null)
            {
                // RunAsync has released session.lock and disposed the engine. A subscription
                // refresh could have replaced the requested entry during shutdown.
                if (Entries.Contains(next) && next.CanTunnel)
                {
                    RememberLocation(next);
                    SelectProfile(next);
                    StartConnection(next);
                }
                else Present("نیاز به بررسی", "فهرست تغییر کرد. لوکیشن را دوباره انتخاب کنید.");
            }
        }
    }

    private static string? SshWarning(SubscriptionEntry entry)
    {
        try
        {
            var profile = NativeProfile.ParseSsh(entry.Value);
            string warning = "ترافیک TCP دستگاه و درخواست‌های DNS از تونل SSH عبور می‌کنند. سایر بسته‌های UDP مسدود می‌شوند. ویندوز برای تغییر مسیرها مجوز می‌خواهد. برای بررسی اتصال، نورا هر ۴۵ ثانیه از طریق تونل از کلادفلر دربارهٔ example.com می‌پرسد. اثر انگشت را از مدیر سرور بگیرید.\nSHA256:" +
                Convert.ToBase64String(profile.Pin).TrimEnd('=');
            if (profile.Local is { } local) warning += $"\nپورت محلی {local.Listen} به {local.Host}:{local.Target}";
            if (profile.Remote is { } remote) warning += $"\nدسترسی راه دور از پورت {remote.Listen} به پورت محلی {remote.Target}";
            return warning;
        }
        catch (Exception) { return null; }
    }

    private async void File_Click(object sender, RoutedEventArgs args)
    {
        var dialog = new OpenFileDialog { Filter = "VPN|*.conf;*.txt;*.json|All|*.*" };
        if (dialog.ShowDialog(this) != true) return;
        try
        {
            await using var stream = File.OpenRead(dialog.FileName);
            if (stream.Length is 0 or > 65536) throw new InvalidDataException();
            var bytes = new byte[stream.Length];
            try
            {
                await stream.ReadExactlyAsync(bytes);
                ImportInput.Text = new UTF8Encoding(false, true).GetString(bytes);
            }
            finally { Array.Clear(bytes); }
        }
        catch (Exception) { ImportFeedback.Text = "فایل متنی خالی، ناخوانا یا بیش از ۶۴ کیلوبایت است."; }
    }

    private async void Export_Click(object sender, RoutedEventArgs args)
    {
        if (sender is not Button { Tag: SubscriptionEntry entry }) return;
        if (MessageBox.Show(this, "فایل خروجی شامل کلید و رمز عبور خوانا است. فقط در محل امن ذخیره کنید.",
            "خروجی محرمانه", MessageBoxButton.OKCancel, MessageBoxImage.Warning) != MessageBoxResult.OK) return;
        var extension = entry.Kind switch { "wireguard" => ".conf", _ => ".txt" };
        var dialog = new SaveFileDialog { FileName = "Nora" + extension, DefaultExt = extension };
        if (dialog.ShowDialog(this) != true) return;
        try { await File.WriteAllTextAsync(dialog.FileName, entry.Value, new UTF8Encoding(false)); }
        catch (Exception) { SubscriptionFeedback.Text = "ذخیره فایل انجام نشد."; }
    }

    private void Edit_Click(object sender, RoutedEventArgs args)
    {
        if (!_storageAvailable || sender is not Button { Tag: SubscriptionEntry entry } || !CanChangeProfile()) return;
        var title = new TextBox { Text = entry.DisplayName, MaxLength = 60, Margin = new Thickness(8) };
        var input = new TextBox { Text = entry.Value, IsUndoEnabled = false, AcceptsReturn = true, Height = 210,
            TextWrapping = TextWrapping.Wrap, VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            FlowDirection = FlowDirection.LeftToRight, Margin = new Thickness(8), MaxLength = 65536 };
        var save = new Button { Content = "ذخیره", Margin = new Thickness(8) };
        var panel = new StackPanel();
        panel.Children.Add(title);
        panel.Children.Add(new Expander { Header = "نمایش و تغییر اطلاعات محرمانه", Content = input });
        panel.Children.Add(save);
        var dialog = new Window { Owner = this, Title = "ویرایش پروفایل", Content = panel,
            FlowDirection = FlowDirection.RightToLeft, Width = 440, SizeToContent = SizeToContent.Height,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, Background = Background, Foreground = Foreground };
        save.Click += (_, _) => {
            try
            {
                var item = SubscriptionImport.Parse(input.Text).Single();
                if (item.Kind != entry.Kind || (entry.CanUseXray && !item.CanUseXray) || string.IsNullOrWhiteSpace(title.Text) ||
                    title.Text.Any(char.IsControl) || Entries.Any(e => e.Id != entry.Id && e.Value == item.Value))
                    throw new InvalidDataException();
                var updated = entry with { DisplayName = title.Text.Trim(), Value = item.Value,
                    Usage = item.Value == entry.Value ? entry.Usage : null };
                _store.Save(Entries.Select(e => e.Id == entry.Id ? updated : e));
                Entries[Entries.IndexOf(entry)] = updated;
                if (_selected?.Id == entry.Id) SelectProfile(updated);
                UpdateCounts();
                dialog.Close();
            }
            catch (Exception) { MessageBox.Show(dialog, "نام، نوع، اعتبار و تکراری نبودن پروفایل را بررسی کنید."); }
        };
        dialog.ShowDialog();
        input.Clear();
    }
}
