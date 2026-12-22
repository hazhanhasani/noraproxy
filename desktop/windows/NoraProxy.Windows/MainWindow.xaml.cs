using System.Collections.ObjectModel;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow : Window
{
    private readonly UserSecretStore _store = new();

    private readonly WindowsUpdateService _updates = new();
    private readonly CancellationTokenSource _updateCancellation = new();
    private WindowsUpdate? _availableUpdate;
    private string? _verifiedInstaller;
    private bool _updateBusy;
    private bool _automaticUpdatesStarted;
    private bool _storageAvailable = true;
    public ObservableCollection<SubscriptionEntry> Entries { get; } = new();

    public MainWindow() : this(null) { }

    internal MainWindow(Func<DateTimeOffset, ThemeHomeForegroundSample?>? readThemeForeground)
    {
        _readThemeForeground = readThemeForeground;
        InitializeComponent();
        var workArea = SystemParameters.WorkArea;
        Width = Math.Clamp(Width, MinWidth, Math.Max(MinWidth, workArea.Width - 24));
        Height = Math.Clamp(Height, MinHeight, Math.Max(MinHeight, workArea.Height - 24));
        InitializeWindowPlacement();
        DataContext = this;
        InitializeAppearance();
        InitializeDynamicThemes();
        InitializeGeneralSettings();
        _connectionClock.Tick += (_, _) => RenderSessionClock();
        Closed += (_, _) => _connectionClock.Stop();
        ReportHost.Text = WindowsReportsEndpoint.Host;
        LoadLocationPreferences();
        RefreshReportCenter();
        Closing += OnTunnelClosing;
        CurrentWinVersion.Text = "نسخه نصب‌شده: " + WindowsUpdateService.CurrentVersion;
        InitializeUpdateExperience();
        SetUpdateBusy(false);
        ShowPage(HomePage);
        Loaded += (_, _) =>
        {
            AnimateHome(TunnelState.Text, force: true);
            UpdateThemeClock();
            if (_automaticUpdatesStarted) return;
            _automaticUpdatesStarted = true;
            _ = RunAutomaticUpdatesAsync(_updateCancellation.Token);
        };
        Closed += (_, _) =>
        {
            _subscriptionLifetime.Cancel();
            _subscriptionLifetime.Dispose();
            _updateCancellation.Cancel();
            _updates.Dispose();
            _updateCancellation.Dispose();
        };
        try
        {
            foreach (var entry in _store.Load()) Entries.Add(entry);
        }
        catch (Exception)
        {
            _storageAvailable = false;
            ImportButton.IsEnabled = false;
            SubscriptionFeedback.Text = "خواندن اطلاعات رمزگذاری‌شده ممکن نیست. برای جلوگیری از حذف داده‌ها، ذخیره غیرفعال شد.";
        }
        UpdateCounts();
    }

    private bool _fullScreen;
    private WindowState _previousState;
    private WindowStyle _previousStyle;
    private ResizeMode _previousResizeMode;
    private Rect _previousRestoreBounds;

    private void FullScreen_Click(object sender, RoutedEventArgs e) => SetFullScreen(!_fullScreen);

    private void BrandCaption_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (_fullScreen || e.ButtonState != MouseButtonState.Pressed) return;
        if (e.ClickCount == 2)
            WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
        else if (WindowState == WindowState.Normal)
            DragMove();
        else
            return; // The native title bar handles dragging a maximized window.
        e.Handled = true;
    }

    private void Window_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.F11 && !e.IsRepeat)
        {
            SetFullScreen(!_fullScreen);
            e.Handled = true;
        }
        else if (e.Key == Key.Escape && ImportDialog.Visibility == Visibility.Visible)
        {
            CloseImportDialog();
            e.Handled = true;
        }
        else if (e.Key == Key.Escape && SettingsPage.IsVisible && !SettingsIndex.IsVisible)
        {
            ShowSettingsDetail(null);
            e.Handled = true;
        }
        else if (SettingsPage.IsVisible && ImportDialog.Visibility != Visibility.Visible &&
                 e.Key == Key.F && Keyboard.Modifiers == ModifierKeys.Control)
        {
            if (!SettingsIndex.IsVisible) ShowSettingsDetail(null);
            SettingsSearchBox.BringIntoView();
            Keyboard.Focus(SettingsSearchBox);
            e.Handled = true;
        }
        else if (e.Key == Key.Escape && SettingsPage.IsVisible && SettingsSearchBox.IsKeyboardFocused &&
                 SettingsSearchBox.Text.Length > 0)
        {
            ClearSettingsQuery();
            e.Handled = true;
        }
        else if (e.Key == Key.Escape && _fullScreen)
        {
            SetFullScreen(false);
            e.Handled = true;
        }
    }

    private void SetFullScreen(bool enabled)
    {
        if (enabled == _fullScreen) return;
        if (enabled)
        {
            _previousState = WindowState;
            _previousStyle = WindowStyle;
            _previousResizeMode = ResizeMode;
            _previousRestoreBounds = RestoreBounds;
            WindowState = WindowState.Normal;
            WindowStyle = WindowStyle.None;
            ResizeMode = ResizeMode.NoResize;
            WindowState = WindowState.Maximized;
        }
        else
        {
            WindowState = WindowState.Normal;
            WindowStyle = _previousStyle;
            ResizeMode = _previousResizeMode;
            if (!_previousRestoreBounds.IsEmpty && _previousRestoreBounds.Width > 0 && _previousRestoreBounds.Height > 0)
            {
                Left = _previousRestoreBounds.Left;
                Top = _previousRestoreBounds.Top;
                Width = _previousRestoreBounds.Width;
                Height = _previousRestoreBounds.Height;
            }
            WindowState = _previousState;
        }
        _fullScreen = enabled;
        FullScreenButton.Content = enabled ? "خروج از تمام‌صفحه (Esc)" : "تمام‌صفحه (F11)";
        FullScreenButton.ToolTip = enabled ? "خروج از تمام‌صفحه (Esc)" : "تمام‌صفحه (F11)";
        System.Windows.Automation.AutomationProperties.SetName(FullScreenButton,
            enabled ? "خروج از تمام‌صفحه" : "تمام‌صفحه");
    }

    private void ShowPage(FrameworkElement page)
    {
        HomePage.Visibility = Visibility.Collapsed;
        LocationsPage.Visibility = Visibility.Collapsed;
        SubscriptionsPage.Visibility = Visibility.Collapsed;
        SettingsPage.Visibility = Visibility.Collapsed;
        page.Visibility = Visibility.Visible;
        BrandHeader.Visibility = page == HomePage ? Visibility.Visible : Visibility.Collapsed;
        SectionHeader.Visibility = page == HomePage ? Visibility.Collapsed : Visibility.Visible;
        SectionTitle.Text = page == LocationsPage ? "لوکیشن‌ها" : page == SubscriptionsPage ? "اشتراک" : "تنظیمات";
        if (page == HomePage) AnimateHome(TunnelState.Text, force: true);
        UpdateCounts();
        RefreshTabColors();
        page.BeginAnimation(OpacityProperty, null);
        if (!SystemParameters.ClientAreaAnimation) return;
        var time = TimeSpan.FromMilliseconds(260);
        var slide = new TranslateTransform();
        page.RenderTransform = slide;
        slide.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(12, 0, time)
        {
            EasingFunction = new QuadraticEase { EasingMode = EasingMode.EaseOut },
            FillBehavior = FillBehavior.Stop
        });
        page.BeginAnimation(OpacityProperty, new DoubleAnimation(.35, 1, time) { FillBehavior = FillBehavior.Stop });
    }

    private void RefreshTabColors()
    {
        var tabs = new (Button Button, FrameworkElement Page, Border Pill)[] {
            (HomeNavButton, HomePage, HomeNavPill), (LocationsNavButton, LocationsPage, LocationsNavPill),
            (SubscriptionsNavButton, SubscriptionsPage, SubscriptionsNavPill),
            (SettingsNavButton, SettingsPage, SettingsNavPill)
        };
        foreach (var tab in tabs)
        {
            var selected = tab.Page.Visibility == Visibility.Visible;
            tab.Button.Background = Brushes.Transparent;
            if (tab.Pill is { } pill)
            {
                double width = selected ? 55 : 32, opacity = selected ? .13 : 0;
                double oldWidth = pill.Width, oldOpacity = pill.Opacity;
                pill.BeginAnimation(WidthProperty, null);
                pill.BeginAnimation(OpacityProperty, null);
                pill.Width = width;
                pill.Opacity = opacity;
                if (IsLoaded && SystemParameters.ClientAreaAnimation)
                {
                    var time = TimeSpan.FromMilliseconds(240);
                    pill.BeginAnimation(WidthProperty, new DoubleAnimation(oldWidth, width, time)
                        { FillBehavior = FillBehavior.Stop });
                    pill.BeginAnimation(OpacityProperty, new DoubleAnimation(oldOpacity, opacity, time)
                        { FillBehavior = FillBehavior.Stop });
                }
            }
            tab.Button.Foreground = (Brush)FindResource(selected ? "AccentBrush" : "MutedBrush");
        }

    }

    private void Home_Click(object sender, RoutedEventArgs e) => ShowPage(HomePage);
    private void Locations_Click(object sender, RoutedEventArgs e) => ShowPage(LocationsPage);
    private void Subscriptions_Click(object sender, RoutedEventArgs e) => ShowPage(SubscriptionsPage);
    private void Settings_Click(object sender, RoutedEventArgs e)
    {
        ShowSettingsDetail(null);
        ShowPage(SettingsPage);
    }

    private void HeaderBack_Click(object sender, RoutedEventArgs e)
    {
        if (SettingsPage.IsVisible && !SettingsIndex.IsVisible) ShowSettingsDetail(null);
        else ShowPage(HomePage);
    }
    private void SettingsPrivacy_Click(object sender, RoutedEventArgs e) => ShowSettingsDetail(SettingsPrivacyPanel);
    private void SettingsReports_Click(object sender, RoutedEventArgs e) => ShowSettingsDetail(SettingsReportPanel);
    private void SettingsUpdate_Click(object sender, RoutedEventArgs e) => ShowSettingsDetail(SettingsUpdatePanel);

    private void ShowSettingsDetail(FrameworkElement? detail)
    {
        SectionTitle.Text = detail == SettingsPrivacyPanel ? "حریم خصوصی" :
            detail == SettingsUpdatePanel ? "به‌روزرسانی برنامه" :
            detail == SettingsReportPanel ? "مرکز گزارش‌ها" : "تنظیمات";
        SettingsIndex.Visibility = detail is null ? Visibility.Visible : Visibility.Collapsed;
        SettingsReportPanel.Visibility = detail == SettingsReportPanel ? Visibility.Visible : Visibility.Collapsed;
        SettingsPrivacyPanel.Visibility = detail == SettingsPrivacyPanel ? Visibility.Visible : Visibility.Collapsed;
        SettingsUpdatePanel.Visibility = detail == SettingsUpdatePanel ? Visibility.Visible : Visibility.Collapsed;
        SettingsPage.ScrollToTop();
    }

    private void RefreshSettingsUpdateSummary() =>
        SettingsUpdateSummary.Text = _verifiedInstaller is not null ? "آمادهٔ نصب" :
            _availableUpdate is not null ? "نسخهٔ جدید موجود است" : "نسخهٔ " + WindowsUpdateService.CurrentVersion;

    private void OpenImport_Click(object sender, RoutedEventArgs e) => OpenImportDialog();

    private void OpenImportDialog()
    {
        if (!_storageAvailable) return;
        ShowPage(SubscriptionsPage);
        ImportFeedback.Text = "";
        NoraHeader.IsEnabled = NoraPageContainer.IsEnabled = NoraNavigation.IsEnabled = false;
        ImportDialog.Visibility = Visibility.Visible;
        ImportInput.Focus();
    }

    private void CloseImport_Click(object sender, RoutedEventArgs e) => CloseImportDialog();

    private void CloseImportDialog()
    {
        ImportInput.Clear();
        ImportFeedback.Text = "";
        ImportDialog.Visibility = Visibility.Collapsed;
        NoraHeader.IsEnabled = NoraPageContainer.IsEnabled = NoraNavigation.IsEnabled = true;
        SubscriptionSearch.Focus();
    }

    private void SubscriptionFilter_Changed(object sender, TextChangedEventArgs e) => RefreshSubscriptions();

    private string _configSource = "all";

    private void ConfigSource_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton { Tag: string source }) _configSource = source;
        RefreshSubscriptions();
    }

    private IEnumerable<SubscriptionEntry> VisibleEntries => Entries.Where(entry => !entry.IsArchived);

    private void RefreshSubscriptions()
    {
        if (SubscriptionEntries is null || SubscriptionEmpty is null || GroupCounter is null) return;
        var search = SubscriptionSearch?.Text.Trim() ?? "";
        bool configs = _subscriptionSection == "configs";
        ConfigSources.Visibility = configs ? Visibility.Visible : Visibility.Collapsed;
        var visible = VisibleEntries.Where(entry =>
            (!configs || _configSource == "all" || entry.SourceSubscriptionId.HasValue == (_configSource == "remote")) &&
            (configs ? entry.Kind != "subscription" : entry.Kind == "subscription") &&
            (entry.DisplayName.Contains(search, StringComparison.OrdinalIgnoreCase) ||
             entry.Kind.Contains(search, StringComparison.OrdinalIgnoreCase))).ToArray();
        SubscriptionEntries.ItemsSource = visible;
        GroupCounter.Text = PersianCount(visible.Length) + (configs ? " کانفیگ" : " اشتراک");
        SubscriptionEmpty.Visibility = visible.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
        SubscriptionEmpty.Text = configs && _configSource != "all" ? "کانفیگی با این فیلتر پیدا نشد." : search.Length > 0 ? "موردی با این جست‌وجو پیدا نشد." : configs
            ? "هنوز کانفیگی اضافه نشده. با «افزودن»، کانفیگ یا فایل را وارد کنید."
            : "هنوز اشتراکی اضافه نشده. با «افزودن»، لینک اشتراک را وارد کنید.";
    }

    private async void Import_Click(object sender, RoutedEventArgs e)
    {
        if (!_storageAvailable) return;
        try
        {
            if (NativeProfile.Detect(ImportInput.Text.TrimStart('\uFEFF').Trim()) == "openvpn")
                throw new ArgumentException("این نوع کانفیگ فعلاً در دسترس نیست.");
            var items = SubscriptionImport.Parse(ImportInput.Text);
            if (items.Any(item => item.IsArchived)) throw new ArgumentException("این نوع کانفیگ فعلاً در دسترس نیست.");
            var newItems = items.Where(item => !Entries.Any(existing =>
                existing.Kind == item.Kind && existing.Value == item.Value)).ToList();
            if (newItems.Count == 0)
            {
                ImportFeedback.Text = "این ورودی‌ها قبلاً ذخیره شده‌اند.";
                return;
            }
            var updated = Entries.Concat(newItems).ToList();
            _store.Save(updated); // Disk commit FIRST; never claim an unsaved import.
            foreach (var item in newItems) Entries.Add(item);
            (newItems.All(item => item.Kind != "subscription") ? SubscriptionConfigs : SubscriptionLinks).IsChecked = true;
            AllSources.IsChecked = true;
            SubscriptionSearch.Clear();
            CloseImportDialog();
            SubscriptionFeedback.Text = $"{newItems.Count} مورد رمزگذاری و ذخیره شد.";
            UpdateCounts();
            var sources = newItems.Where(item => item.CanRefresh).ToArray();
            if (sources.Length == 1) await RunRefreshAsync(sources);
            else if (sources.Length > 1) SubscriptionFeedback.Text = "اشتراک‌ها ذخیره شدند؛ «تازه‌سازی همهٔ اشتراک‌ها» را بزنید.";
        }
        catch (ArgumentException ex) { TrackWindowsError("invalid_configuration"); ImportFeedback.Text = ex.Message; }
        catch (Exception)
        {
            ImportFeedback.Text = "ذخیره امن ناموفق بود؛ هیچ تغییری در فهرست ایجاد نشد.";
        }
    }

    private void Remove_Click(object sender, RoutedEventArgs e)
    {
        if (!_storageAvailable || sender is not Button { Tag: SubscriptionEntry target }) return;
        if (!CanChangeProfile()) return;
        var message = target.CanRefresh ? "این اشتراک و کانفیگ‌هایی که از همین اشتراک دریافت شده‌اند حذف شوند؟" :
            "این ورودی از حافظه امن NoraProxy حذف شود؟";
        var choice = MessageBox.Show(this, message,
            "تأیید حذف", MessageBoxButton.YesNo, MessageBoxImage.Question);
        if (choice != MessageBoxResult.Yes) return;
        try
        {
            var removed = Entries.Where(item => item.Id == target.Id ||
                (target.CanRefresh && item.SourceSubscriptionId == target.Id)).ToArray();
            var removedIds = removed.Select(item => item.Id).ToHashSet();
            var remaining = Entries.Where(item => !removedIds.Contains(item.Id)).ToList();
            _store.Save(remaining);
            foreach (var entry in removed) Entries.Remove(entry);
            _favoriteLocations.ExceptWith(removedIds);
            _recentLocations.RemoveAll(removedIds.Contains);
            SaveLocationPreferences();
            if (_selected is { } selected && removedIds.Contains(selected.Id)) SelectProfile(null);
            SubscriptionFeedback.Text = "ورودی انتخاب‌شده حذف شد.";
            UpdateCounts();
        }
        catch (Exception) { SubscriptionFeedback.Text = "حذف امن ناموفق بود؛ اطلاعات حفظ شد."; }
    }

    private void SetUpdateBusy(bool busy)
    {
        _updateBusy = busy;
        RefreshSettingsUpdateSummary();
        bool manual = WindowsUpdateService.IsCombined || _availableUpdate?.ReleasePageOnly == true;
        DownloadUpdateButton.Content = manual ? "مشاهدهٔ نسخهٔ جدید در گیت‌هاب" : "دانلود نسخه جدید";
        InstallUpdateButton.Visibility = manual ? Visibility.Collapsed : Visibility.Visible;
        InstallUpdateInfo.Text = WindowsUpdateService.IsCombined
            ? "ارتقای درجا برای بستهٔ یکپارچه هنوز تأیید نشده است. برای دیدن نوع بسته و روش نصب، توضیحات انتشار را بخوانید."
            : _availableUpdate?.IsBundle == true
                ? "این بستهٔ یکپارچه با دسترسی مدیر جداگانه نصب می‌شود. پس از نصب از منوی Start گزینهٔ NoraProxy with Xray را باز کنید."
                : manual ? "فایل NoraProxy-Setup را از گیت‌هاب بگیرید و پیش از اجرا هش آن را بررسی کنید."
                         : "پیش از نصب، هش و امضای دیجیتال فایل بررسی می‌شود. نصب به تأیید شما نیاز دارد.";
        CheckUpdateButton.IsEnabled = !busy;
        DownloadUpdateButton.IsEnabled = !busy && _availableUpdate is not null
            && _verifiedInstaller is null;
        InstallUpdateButton.IsEnabled = !busy && !manual && _availableUpdate is not null
            && _verifiedInstaller is not null;
    }

    private async Task RunAutomaticUpdatesAsync(CancellationToken ct)
    {
        try
        {
            await CheckForUpdateAsync(ct);
            using var interval = new PeriodicTimer(TimeSpan.FromHours(2));
            while (await interval.WaitForNextTickAsync(ct))
                await CheckForUpdateAsync(ct);
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { }
    }

    private async void CheckUpdate_Click(object sender, RoutedEventArgs e) =>
        await CheckForUpdateAsync(_updateCancellation.Token);

    private async Task CheckForUpdateAsync(CancellationToken ct)
    {
        if (_updateBusy || ct.IsCancellationRequested) return;
        UpdateStatus.Text = "در حال بررسی پیش‌نمایش‌های ویندوز…";
        UpdateProgress.Visibility = Visibility.Collapsed;
        SetUpdateBusy(true);
        try
        {
            var selected = await _updates.CheckAsync(ct);
            if (ct.IsCancellationRequested) return;
            if (_availableUpdate != selected)
                _verifiedInstaller = null;
            _availableUpdate = selected;
            if (selected is { ReleasePageOnly: true })
            {
                _verifiedInstaller = null;
                UpdateStatus.Text = $"نسخهٔ {selected.Version} برای نصب دستی در دسترس است." +
                    (selected.UnsignedPreview ? " این پیش‌نمایش امضای ناشر ندارد." : "");
                return;
            }
            if (selected is null)
                UpdateStatus.Text = "در گیت‌هاب بستهٔ سازگار جدیدتری برای ویندوز پیدا نشد.";
            else if (_verifiedInstaller is null)
                UpdateStatus.Text = $"نسخهٔ {selected.Version} آمادهٔ دانلود است. دانلود و نصب به تأیید شما نیاز دارد.";
            else
                UpdateStatus.Text = "فایل نصب آماده است؛ نصب نیاز به تأیید شما دارد.";
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { }
        catch
        {
            if (!ct.IsCancellationRequested)
                UpdateStatus.Text = "بررسی نسخه جدید ناموفق بود. اینترنت و دسترسی به GitHub را بررسی کنید.";
        }
        finally { if (!ct.IsCancellationRequested) SetUpdateBusy(false); }
    }

    private async void DownloadUpdate_Click(object sender, RoutedEventArgs e)
    {
        if (_updateBusy || _availableUpdate is not { } selected || _verifiedInstaller is not null) return;
        if (WindowsUpdateService.IsCombined || selected.ReleasePageOnly)
        {
            try
            {
                var url = $"https://github.com/hazhanhasani/noraproxy/releases/tag/windows-preview-v{selected.Version}";
                System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(url) { UseShellExecute = true });
            }
            catch (Exception) { UpdateStatus.Text = "باز کردن صفحهٔ انتشار در مرورگر ممکن نشد."; }
            return;
        }
        var ct = _updateCancellation.Token;
        SetUpdateBusy(true);
        try { await DownloadUpdateAsync(selected, ct); }
        finally { if (!ct.IsCancellationRequested) SetUpdateBusy(false); }
    }

    private async Task DownloadUpdateAsync(WindowsUpdate selected, CancellationToken ct)
    {
        UpdateProgress.Value = 0;
        UpdateProgress.Visibility = Visibility.Visible;
        UpdateStatus.Text = "در حال دریافت فایل نصب از انتشار رسمی ویندوز…";
        try
        {
            var progress = new Progress<int>(value =>
            {
                if (ct.IsCancellationRequested || !_updateBusy || _verifiedInstaller is not null) return;
                UpdateProgress.Value = value;
                UpdateStatus.Text = "در حال دانلود و بررسی فایل نصب: " + value + "٪";
            });
            _verifiedInstaller = await _updates.DownloadVerifiedAsync(selected, progress, ct);
            if (!ct.IsCancellationRequested)
                UpdateStatus.Text = "دانلود کامل شد و SHA-256 مطابقت دارد. نصب نیاز به تأیید شما دارد.";
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { }
        catch
        {
            _verifiedInstaller = null;
            if (!ct.IsCancellationRequested)
                UpdateStatus.Text = "دانلود یا بررسی فایل ناموفق بود؛ نصب غیرفعال است.";
        }
    }

    private async void InstallUpdate_Click(object sender, RoutedEventArgs e)
    {
        if (_updateBusy || _availableUpdate is null || _verifiedInstaller is null || !CanChangeProfile()) return;
        var answer = MessageBox.Show(this,
            "نسخه جدید NoraProxy Windows Preview " + _availableUpdate.Version +
            " نصب شود؟\n\nفایل با SHA-256 منتشرشده در GitHub تطبیق داده شده، " +
            "ویندوز هنگام اجرا امضای ناشر را جداگانه بررسی می‌کند.\n" +
            "نصب‌کننده باز می‌شود و داده‌های محلی شما حفظ می‌شوند.",
            "تأیید نصب نسخه جدید", MessageBoxButton.YesNo, MessageBoxImage.Warning);
        if (answer != MessageBoxResult.Yes) return;
        try
        {
            SetUpdateBusy(true);
            ConnectButton.IsEnabled = false;
            await _updates.OpenInstallerAsync(_verifiedInstaller, _availableUpdate, _updateCancellation.Token);
            // Windows must close the old executable before Inno Setup replaces it.
            Application.Current.Shutdown();
        }
        catch (Exception)
        {
            _verifiedInstaller = null;
            SetUpdateBusy(false);
            ConnectButton.IsEnabled = true;
            UpdateStatus.Text = "تأیید فایل، امضای دیجیتال یا اجرای نصب‌کننده ناموفق بود.";
        }
    }

    private string? _locationProtocol;

    private void LocationProtocol_Checked(object sender, RoutedEventArgs e)
    {
        _locationProtocol = (sender as RadioButton)?.Tag as string;
        if (ProtocolSummary != null && sender is RadioButton button)
            ProtocolSummary.Text = "نوع اتصال · " + (string.IsNullOrEmpty(_locationProtocol) ? "همهٔ پروتکل‌ها" : button.Content);
        if (ProtocolPicker != null) ProtocolPicker.IsExpanded = false;
        RefreshLocations();
    }

    private void LocationFilter_Changed(object sender, RoutedEventArgs e) => RefreshLocations();

    private void RefreshLocations()
    {
        if (LocationEntries is null || LocationEmpty is null || LocationCounter is null) return;
        var search = LocationSearch?.Text.Trim() ?? "";
        var kind = _locationProtocol;
        var recentOrder = _recentLocations.Select((id, index) => (id, index)).ToDictionary(p => p.id, p => p.index);
        var matches = VisibleEntries.Where(entry => entry.Kind != "subscription" &&
            (string.IsNullOrEmpty(kind) || entry.Kind == kind ||
             (kind == "supported" && entry.CanTunnel) ||
             (kind == "xray" && entry.Kind is "vless" or "trojan" or "ss" or "vmess")) &&
            (_locationSection != "favorites" || _favoriteLocations.Contains(entry.Id)) &&
            (_locationSection != "recent" || recentOrder.ContainsKey(entry.Id)) &&
            (entry.DisplayName.Contains(search, StringComparison.OrdinalIgnoreCase) ||
             entry.Kind.Contains(search, StringComparison.OrdinalIgnoreCase) ||
             LocationCountry.Identify(entry.DisplayName)?.Name.Contains(search, StringComparison.OrdinalIgnoreCase) == true));

        if (_locationSection == "recent") matches = matches.OrderBy(e => recentOrder[e.Id]);
        var cards = matches.Select(entry => new LocationCard(entry,
            _selected?.Id == entry.Id, _favoriteLocations.Contains(entry.Id))).ToArray();
        LocationEntries.ItemsSource = cards;
        LocationCounter.Text = PersianCount(cards.Length) + " لوکیشن";
        LocationEmpty.Text = (search.Length > 0 || !string.IsNullOrEmpty(kind)) ? "با این فیلترها مسیری پیدا نشد." :
            _locationSection switch {
                "favorites" => "هنوز لوکیشن دلخواهی ذخیره نشده. ستارهٔ کنار مسیر را بزنید.",
                "recent" => "هنوز لوکیشنی انتخاب نشده.",
                _ => "هنوز مسیر قابل انتخابی نیست. از بخش اشتراک، کانفیگ وارد کنید."
            };
        LocationEmpty.Visibility = cards.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
        ClearLocationFilters.Visibility = search.Length > 0 || !string.IsNullOrEmpty(kind) || _locationSection != "all"
            ? Visibility.Visible : Visibility.Collapsed;
    }

    private void UpdateCounts()
    {
        RefreshUsageCard();
        HomeCount.Text = !VisibleEntries.Any() ? "مشاهده و انتخاب گروه" :
            PersianCount(Entries.Count(e => e.Kind == "subscription")) + " اشتراک · " +
            PersianCount(VisibleEntries.Count(e => e.Kind != "subscription")) + " کانفیگ";
        SelectedHeading.Visibility = SelectedCard.Visibility = VisibleEntries.Any(e => e.Kind != "subscription")
            ? Visibility.Visible : Visibility.Collapsed;
        if (_session is null && TunnelState.Text is "شروع با نورا" or "انتخاب سرور" or "خاموش")
        {
            HeaderStatus.Text = _selected != null ? "آماده" : "بدون مسیر";
            if (_selected == null)
            {
                TunnelState.Text = !VisibleEntries.Any() ? "شروع با نورا" : "انتخاب سرور";
                TunnelInfo.Text = !VisibleEntries.Any() ? "لینک یا فایل کانفیگ را وارد کن." : "یک مسیر از فهرست انتخاب کن.";
            }
        }
        RefreshLocations();
        RefreshSubscriptions();
        RefreshHomeAction();
    }
}

