using System.Net;
using System.Net.Http;
using System.Text;
using System.Windows;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private static readonly Uri WindowsReportsEndpoint =
        new("https://noraproxy-reports.hazhanhasani4268.workers.dev/v1/bug-reports");
    private static readonly HttpClient ReportsClient = new(new HttpClientHandler
    {
        AllowAutoRedirect = false,
        UseDefaultCredentials = false,
        UseCookies = false
    }) { Timeout = TimeSpan.FromSeconds(12) };
    private CancellationTokenSource? _sendingWindowsReport;
    private readonly WindowsReportBatch _reports = new();


    private readonly WindowsLocalDiagnostics _localDiagnostics = new(System.IO.Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "local-diagnostics.json"));
    private bool _syncLocalMode;
    private static readonly WindowsDiagnosticMode[] LocalModes =
        [WindowsDiagnosticMode.Off, WindowsDiagnosticMode.Launch, WindowsDiagnosticMode.Always];

    private void RecordLocalDiagnostic(string code)
    {
        if (!_localDiagnostics.Record(code, DateTimeOffset.UtcNow) && LocalDiagnosticsFeedback is not null)
            LocalDiagnosticsFeedback.Text = "ذخیرهٔ گزارش محلی انجام نشد؛ رخداد در حافظهٔ این اجرا باقی ماند.";
        if (_localDiagnostics.Mode != WindowsDiagnosticMode.Off) RefreshLocalDiagnostics();
    }

    private IReadOnlyList<WindowsDiagnosticEvent> VisibleLocalDiagnostics() =>
        _localDiagnostics.Snapshot(DateTimeOffset.UtcNow,
            LocalDiagnosticsLevel?.SelectedIndex is > 0 and <= 4
                ? (WindowsDiagnosticLevel)(LocalDiagnosticsLevel.SelectedIndex - 1) : null,
            LocalDiagnosticsSearch?.Text.Trim());

    private void RefreshLocalDiagnostics()
    {
        if (LocalDiagnosticsMode is null || LocalDiagnosticsEntries is null || LocalDiagnosticsSummary is null ||
            ExportLocalDiagnostics is null || CopyLocalDiagnostics is null || ClearLocalDiagnostics is null) return;
        try
        {
            _syncLocalMode = true;
            LocalDiagnosticsMode.SelectedIndex = Array.IndexOf(LocalModes, _localDiagnostics.Mode);
        }
        finally { _syncLocalMode = false; }
        var entries = VisibleLocalDiagnostics();
        LocalDiagnosticsEntries.ItemsSource = entries.Select(e => WindowsLocalDiagnostics.FormatLine(e, local: true)).ToArray();
        LocalDiagnosticsSummary.Text = _localDiagnostics.Mode == WindowsDiagnosticMode.Off
            ? "ثبت محلی خاموش است" : PersianCount(entries.Count) + " رخداد در این نما";
        ExportLocalDiagnostics.IsEnabled = CopyLocalDiagnostics.IsEnabled = entries.Count > 0;
        ClearLocalDiagnostics.IsEnabled = _localDiagnostics.Mode != WindowsDiagnosticMode.Off;
    }

    private void LocalDiagnosticsMode_Changed(object sender, System.Windows.Controls.SelectionChangedEventArgs e)
    {
        if (_syncLocalMode || LocalDiagnosticsFeedback is null ||
            LocalDiagnosticsMode?.SelectedIndex is not (>= 0 and < 3)) return;
        LocalDiagnosticsFeedback.Text = _localDiagnostics.TrySetMode(
            LocalModes[LocalDiagnosticsMode.SelectedIndex], DateTimeOffset.UtcNow)
            ? "" : "تغییر حالت ثبت محلی ذخیره نشد.";
        RefreshLocalDiagnostics();
    }

    private void LocalDiagnosticsFilter_Changed(object sender, RoutedEventArgs e) => RefreshLocalDiagnostics();

    private string LocalDiagnosticsText() => string.Join(Environment.NewLine,
        VisibleLocalDiagnostics().Select(e => WindowsLocalDiagnostics.FormatLine(e, local: false)));

    private void CopyLocalDiagnostics_Click(object sender, RoutedEventArgs e)
    {
        string content = LocalDiagnosticsText();
        if (content.Length == 0) return;
        try
        {
            Clipboard.SetText(content);
            LocalDiagnosticsFeedback.Text = "رخدادهای قابل‌مشاهده کپی شدند.";
        }
        catch (System.Runtime.InteropServices.ExternalException)
        {
            LocalDiagnosticsFeedback.Text = "کپی در کلیپ‌بورد انجام نشد.";
        }
    }

    private async void ExportLocalDiagnostics_Click(object sender, RoutedEventArgs e)
    {
        string content = LocalDiagnosticsText();
        if (content.Length == 0) return;
        var dialog = new Microsoft.Win32.SaveFileDialog
        {
            FileName = "nora-local-diagnostics.txt", DefaultExt = ".txt", Filter = "Text (*.txt)|*.txt",
            OverwritePrompt = true
        };
        if (dialog.ShowDialog(this) != true) return;
        try
        {
            await System.IO.File.WriteAllTextAsync(dialog.FileName, content, new UTF8Encoding(false));
            LocalDiagnosticsFeedback.Text = "رخدادهای قابل‌مشاهده در فایل ذخیره شدند.";
        }
        catch (Exception ex) when (ex is System.IO.IOException or UnauthorizedAccessException)
        {
            LocalDiagnosticsFeedback.Text = "ذخیرهٔ فایل انجام نشد.";
        }
    }

    private void ClearLocalDiagnostics_Click(object sender, RoutedEventArgs e)
    {
        if (MessageBox.Show(this, "همهٔ رخدادهای محلی پاک شوند؟ این کار آمار ارسال اختیاری را تغییر نمی‌دهد.",
            "پاک کردن گزارش محلی", MessageBoxButton.OKCancel, MessageBoxImage.Question) != MessageBoxResult.OK) return;
        LocalDiagnosticsFeedback.Text = _localDiagnostics.TryClear()
            ? "همهٔ رخدادهای محلی پاک شدند." : "پاک کردن گزارش محلی انجام نشد.";
        RefreshLocalDiagnostics();
    }

    private void TrackWindowsError(string code)
    {
        RecordLocalDiagnostic(code);
        if (!_reports.Consented) return;
        _reports.Record(code);
        RefreshReportCenter();
    }

    private void RefreshReportCenter()
    {
        RefreshLocalDiagnostics();
        if (ReportConsent is null || ReportCount is null || SendReport is null || ClearReports is null) return;
        ConsentHeading.Text = _reports.Consented ? "آمار ارسال اختیاری در این اجرا فعال است" : "گزارش‌دهی خاموش است";
        ReportSummary.Text = !_reports.Consented ? "گزارش‌دهی خاموش است" :
            _reports.Count == 0 ? "خطایی ثبت نشده" : PersianCount(_reports.Count) + " رخداد در انتظار ارسال";
        ReportCount.Text = _reports.Count == 0 ? ReportSummary.Text : _reports.Summary();
        SendReport.IsEnabled = ClearReports.IsEnabled =
            _reports.Consented && _reports.Count > 0 && _sendingWindowsReport is null;
        SendReport.Content = _sendingWindowsReport is null ? "بازبینی و ارسال گزارش" : "در حال ارسال";
    }

    private void ReportConsent_Changed(object sender, RoutedEventArgs e)
    {
        bool enabled = ReportConsent?.IsChecked == true;
        if (!enabled) _sendingWindowsReport?.Cancel();
        _reports.SetConsent(enabled);
        if (ReportFeedback is not null) ReportFeedback.Text = "";
        RefreshReportCenter();
    }

    private void ClearReports_Click(object sender, RoutedEventArgs e)
    {
        if (_sendingWindowsReport is not null) return;
        _reports.Clear();
        ReportFeedback.Text = "گزارش‌های ارسال‌نشده پاک شدند.";
        RefreshReportCenter();
    }

    private async void SendReport_Click(object sender, RoutedEventArgs e)
    {
        if (!_reports.Consented || _sendingWindowsReport is not null || _reports.Count == 0) return;
        var version = WindowsUpdateService.CurrentVersion;
        string payload = _reports.Prepare(version);
        var answer = MessageBox.Show(this,
            "ویندوز · نسخهٔ " + version + "\n\n" + _reports.Summary(pending: true) +
            "\n\nفقط شمار خطاها، نسخه، پلتفرم و شناسهٔ تصادفی همین گزارش برای نورا ارسال می‌شود. " +
            "کانفیگ، آدرس سرور، کلید، رمز و متن خطا ارسال نمی‌شوند.",
            "تأیید ارسال گزارش ویندوز", MessageBoxButton.OKCancel, MessageBoxImage.Information);
        if (answer != MessageBoxResult.OK || !_reports.Consented) return;
        using var cancellation = CancellationTokenSource.CreateLinkedTokenSource(_updateCancellation.Token);
        _sendingWindowsReport = cancellation;
        ReportFeedback.Text = "";
        RefreshReportCenter();
        try
        {
            using var request = new HttpRequestMessage(HttpMethod.Post, WindowsReportsEndpoint)
            {
                Content = new StringContent(payload, Encoding.UTF8, "application/json")
            };
            using var response = await ReportsClient.SendAsync(
                request, HttpCompletionOption.ResponseHeadersRead, cancellation.Token);
            cancellation.Token.ThrowIfCancellationRequested();
            if (response.StatusCode == HttpStatusCode.Accepted)
            {
                _reports.Acknowledge();
                ReportFeedback.Text = "دریافت گزارش تأیید شد.";
            }
            else if ((int)response.StatusCode == 429) ReportFeedback.Text = "کمی بعد دوباره تلاش کنید. گزارش حفظ شد.";
            else ReportFeedback.Text = "دریافت تأیید نشد. برای تلاش دوباره، ارسال را بزنید.";
        }
        catch (OperationCanceledException) when (cancellation.IsCancellationRequested) { }
        catch (Exception ex) when (ex is HttpRequestException or OperationCanceledException)
        {
            ReportFeedback.Text = "ارتباط با مرکز گزارش‌ها برقرار نشد. گزارش حفظ شد.";
        }
        finally
        {
            _sendingWindowsReport = null;
            RefreshReportCenter();
        }
    }
}
