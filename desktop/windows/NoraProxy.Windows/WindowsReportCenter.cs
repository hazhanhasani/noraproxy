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

    private void TrackWindowsError(string code)
    {
        if (!_reports.Consented) return;
        _reports.Record(code);
        RefreshReportCenter();
    }

    private void RefreshReportCenter()
    {
        if (ReportConsent is null || ReportCount is null || SendReport is null || ClearReports is null) return;
        ConsentHeading.Text = _reports.Consented ? "ثبت خطا در این اجرا فعال است" : "گزارش‌دهی خاموش است";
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
