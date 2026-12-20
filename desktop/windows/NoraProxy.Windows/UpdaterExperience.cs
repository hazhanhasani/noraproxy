using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Windows;
using System.Windows.Automation;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly WindowsBetaUpdatePreference _betaSetting = WindowsBetaUpdatePreference.ForUser();
    private readonly WindowsUpdateNoticePreference _updateNoticeSetting = WindowsUpdateNoticePreference.ForUser();
    private readonly HashSet<string> _acknowledgedVersionNotices = new(StringComparer.Ordinal);
    private WindowsReleaseListing? _canonicalRelease;
    private WindowsUpdate? _previewRelease;
    private string? _noticeTag;
    private bool _betaControlsReady;

    private void InitializeUpdateExperience()
    {
        _updates.IncludeBetaUpdates = _betaSetting.Load();
        IncludeWindowsBeta.IsChecked = _updates.IncludeBetaUpdates;
        _betaControlsReady = true;
        _updates.ReleaseCatalogChanged += RenderReleaseCatalog;
        Closed += (_, _) => _updates.ReleaseCatalogChanged -= RenderReleaseCatalog;
    }

    private async void IncludeWindowsBeta_Changed(object sender, RoutedEventArgs e)
    {
        if (!_betaControlsReady) return;
        var enabled = IncludeWindowsBeta.IsChecked == true;
        try { _betaSetting.Save(enabled); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            _betaControlsReady = false;
            IncludeWindowsBeta.IsChecked = _updates.IncludeBetaUpdates;
            _betaControlsReady = true;
            CanonicalUpdateStatus.Text = "ذخیرهٔ کانال به‌روزرسانی ممکن نشد؛ انتخاب قبلی حفظ شد.";
            CanonicalUpdateStatus.Visibility = Visibility.Visible;
            return;
        }
        _updates.IncludeBetaUpdates = enabled;
        if (!enabled)
        {
            RenderReleaseCatalog(_previewRelease, _canonicalRelease is { IsBeta: false } ? _canonicalRelease : null);
            return;
        }
        CanonicalUpdateStatus.Text = "در حال بررسی نسخه‌های بتا…";
        CanonicalUpdateStatus.Visibility = Visibility.Visible;
        var ct = _updateCancellation.Token;
        try { await _updates.CheckAsync(ct); } // Metadata only; does not invoke download or install.
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { }
        catch (Exception ex) when (ex is HttpRequestException or IOException or TaskCanceledException
            or System.Text.Json.JsonException)
        {
            if (_updates.IncludeBetaUpdates && !ct.IsCancellationRequested)
                CanonicalUpdateStatus.Text = "بررسی نسخه‌های بتا ناموفق بود. دوباره بررسی کن.";
        }
    }

    private void RenderReleaseCatalog(WindowsUpdate? preview, WindowsReleaseListing? listing)
    {
        _previewRelease = preview;
        _canonicalRelease = listing is { IsBeta: true } && !_updates.IncludeBetaUpdates ? null : listing;
        OpenWindowsBetaRelease.Visibility = _canonicalRelease?.ManualBetaPage is not null
            ? Visibility.Visible : Visibility.Collapsed;
        CanonicalUpdateStatus.Visibility = _canonicalRelease is not null || _updates.IncludeBetaUpdates
            ? Visibility.Visible : Visibility.Collapsed;
        CanonicalUpdateStatus.Text = _canonicalRelease switch
        {
            { IsBeta: true } beta => $"بتای {beta.Version} موجود است. این گزینه فقط صفحهٔ انتشار را باز می‌کند؛ فایل نصب درون برنامه اجرا نمی‌شود.",
            { IsBeta: false } stable => $"نسخهٔ پایدار {stable.Version} در فهرست انتشار است؛ نصب از داخل برنامه هنوز تأیید نشده.",
            _ => "نسخهٔ بتای جدید و سازگار پیدا نشد."
        };

        // One small actionable notice per version, without modal popups or repeat announcements.
        var tag = _canonicalRelease?.Tag ?? (preview is not null ? $"windows-preview-v{preview.Version}" : null);
        if (tag == _noticeTag) return;
        _noticeTag = tag;
        if (tag is null || _acknowledgedVersionNotices.Contains(tag) || _updateNoticeSetting.HasSeen(tag))
        {
            WindowsUpdateNotice.Visibility = Visibility.Collapsed;
            return;
        }
        var version = _canonicalRelease?.Version ?? preview!.Version.ToString();
        var label = _canonicalRelease switch
        {
            { IsBeta: true } => $"بتای {version} موجود است",
            { IsBeta: false } => $"نسخهٔ پایدار {version} موجود است",
            _ => $"پیش‌نمایش {version} موجود است"
        };
        WindowsUpdateNotice.Content = label;
        AutomationProperties.SetName(WindowsUpdateNotice, label + "؛ نمایش جزئیات به‌روزرسانی");
        WindowsUpdateNotice.Visibility = Visibility.Visible;
    }

    private void WindowsUpdateNotice_Click(object sender, RoutedEventArgs e)
    {
        if (_noticeTag is { } tag)
        {
            _acknowledgedVersionNotices.Add(tag);
            try { _updateNoticeSetting.Record(tag); }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
        }
        WindowsUpdateNotice.Visibility = Visibility.Collapsed;
        Settings_Click(sender, e);
        ShowSettingsDetail(SettingsUpdatePanel);
    }

    private void OpenWindowsBetaRelease_Click(object sender, RoutedEventArgs e)
    {
        if (!_updates.IncludeBetaUpdates || _canonicalRelease?.ManualBetaPage is not { } page) return;
        try { Process.Start(new ProcessStartInfo(page.AbsoluteUri) { UseShellExecute = true }); }
        catch (Exception ex) when (ex is InvalidOperationException or System.ComponentModel.Win32Exception)
        {
            CanonicalUpdateStatus.Text = "باز کردن صفحهٔ انتشار بتا ممکن نشد.";
        }
    }
}
