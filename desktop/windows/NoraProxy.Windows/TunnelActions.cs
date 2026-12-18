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

    private void SelectProfile(SubscriptionEntry? profile)
    {
        if (profile is { IsVisible: false }) profile = null;
        _selected = profile;
        RefreshLocations();
        SelectedTitle.Text = profile?.DisplayName ?? "بدون لوکیشن";
        SelectedKind.Text = profile?.Kind ?? "مسیر انتخاب‌نشده";
        HomeProtocol.Text = profile?.Kind.ToUpperInvariant() ?? "شبکهٔ دستگاه";
        RefreshUsageCard();

        Present("خاموش", profile?.Kind switch {
            "ssh" => "VPN با SSH · نیازمند بستهٔ ترکیبی نورا و مجوز ویندوز",
            "wireguard" => "نیازمند WireGuard رسمی ویندوز، سرویس مدیر و دسترسی مدیر",
            _ when profile?.CanUseXray == true => "Xray · تونل ویندوز با تأیید مسیر و ترافیک",
            _ => "پروفایل انتخاب کنید."
        });
    }

    private void Choose_Click(object sender, RoutedEventArgs args)
    {
        if (sender is not Button { Tag: SubscriptionEntry { CanTunnel: true } entry } || !CanChangeProfile()) return;
        RememberLocation(entry);
        SelectProfile(entry);
        ShowPage(HomePage);
    }

    private void RefreshHomeAction()
    {
        var visible = Entries.Where(entry => entry.IsVisible).ToArray();
        ConnectButton.Content = _session is not null ? TunnelState.Text switch {
            "در حال اتصال" or "بازیابی اتصال" => "لغو اتصال",
            "در حال قطع" => "در حال قطع",
            _ => "قطع اتصال"
        } : _selected is not null ? "اتصال" :
            visible.Length == 0 ? "افزودن اشتراک" : visible.All(e => e.Kind == "subscription") ?
            "دریافت کانفیگ‌های اشتراک" : "انتخاب لوکیشن";
        System.Windows.Automation.AutomationProperties.SetName(ConnectButton, ConnectButton.Content.ToString()!);
    }

    private void HomeAction_Click(object sender, RoutedEventArgs e)
    {
        if (_session is not null || _selected is not null) { Toggle_Click(sender, e); return; }
        var visible = Entries.Where(entry => entry.IsVisible).ToArray();
        if (visible.Length == 0) OpenImportDialog();
        else ShowPage(visible.All(e => e.Kind == "subscription") ? SubscriptionsPage : LocationsPage);
    }

    private void StopTunnel()
    {
        if (_session == null) return;
        ConnectButton.IsEnabled = false;
        Present("در حال قطع", "در انتظار توقف موتور اتصال");
        _session.Cancel();
    }

    private async void Toggle_Click(object sender, RoutedEventArgs args)
    {
        if (_session != null) { StopTunnel(); return; }
        if (_selected is not { CanTunnel: true } entry) return;
        var warning = entry.Kind switch {
            "ssh" => SshWarning(entry),
            "wireguard" => "یک سرویس موقت WireGuard نصب می‌شود و مسیرها و DNS سیستم ممکن است تغییر کنند.",
            _ => "برای اجرای موتور Xray و تغییر مسیرهای IPv4 و IPv6، ویندوز مجوز می‌خواهد. نورا برای تأیید اتصال، یک درخواست رمزگذاری‌شده برای example.com از طریق تونل به DNS کلادفلر می‌فرستد و هر ۴۵ ثانیه بررسی می‌کند."
        };
        if (warning == null || MessageBox.Show(this, warning, "تأیید اتصال", MessageBoxButton.OKCancel,
            MessageBoxImage.Warning) != MessageBoxResult.OK) return;
        using var session = new CancellationTokenSource();
        _session = session;
        Present("در حال اتصال", entry.DisplayName);
        try
        {
            await Task.Run(() => WindowsTunnel.RunAsync(entry, (title, text) =>
                Dispatcher.Invoke(() => { if (!session.IsCancellationRequested) Present(title, text); }), session.Token));
            Present("خاموش", "اتصال قطع شد.");
        }
        catch (TunnelError error) { TrackWindowsError(error.Code); Present("نیاز به بررسی", error.Message); }
        catch (Exception) when (session.IsCancellationRequested) { Present("خاموش", "اتصال قطع شد."); }
        catch (Exception) { TrackWindowsError("native_start_failed"); Present("خطای اتصال", "دسترسی، تنظیمات، نصب موتور و وضعیت شبکه را بررسی کنید."); }
        finally
        {
            _session = null;
            ConnectButton.IsEnabled = true;
            RefreshHomeAction();
            if (_closeAfterStop) Close();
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
        var dialog = new OpenFileDialog { Filter = "VPN|*.conf;*.txt|All|*.*" };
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
        if (sender is not Button { Tag: SubscriptionEntry { IsVisible: true } entry }) return;
        if (MessageBox.Show(this, "فایل خروجی شامل کلید و رمز عبور خوانا است. فقط در محل امن ذخیره کنید.",
            "خروجی محرمانه", MessageBoxButton.OKCancel, MessageBoxImage.Warning) != MessageBoxResult.OK) return;
        var extension = entry.Kind == "wireguard" ? ".conf" : ".txt";
        var dialog = new SaveFileDialog { FileName = "Nora" + extension, DefaultExt = extension };
        if (dialog.ShowDialog(this) != true) return;
        try { await File.WriteAllTextAsync(dialog.FileName, entry.Value, new UTF8Encoding(false)); }
        catch (Exception) { SubscriptionFeedback.Text = "ذخیره فایل انجام نشد."; }
    }

    private void Edit_Click(object sender, RoutedEventArgs args)
    {
        if (!_storageAvailable || sender is not Button { Tag: SubscriptionEntry { IsVisible: true } entry } || !CanChangeProfile()) return;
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
