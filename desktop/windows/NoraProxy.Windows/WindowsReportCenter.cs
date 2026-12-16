using System.Net;
using System.Net.Http;
using System.Net.Http.Json;
using System.Reflection;
using System.Windows;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private static readonly Uri WindowsReportsEndpoint =
        new("https://noraproxy-reports.hazhanhasani4268.workers.dev/v1/bug-reports");
    private static readonly bool WindowsReportsEnabled = typeof(MainWindow).Assembly
        .GetCustomAttributes<AssemblyMetadataAttribute>()
        .Any(x => x.Key == "NoraWindowsReportsEnabled" && x.Value == "true");
    private static readonly HttpClient ReportsClient = new(new HttpClientHandler
    {
        AllowAutoRedirect = false,
        UseDefaultCredentials = false,
        UseCookies = false
    }) { Timeout = TimeSpan.FromSeconds(12) };
    private CancellationTokenSource? _sendingWindowsReport;
    private int _windowsInvalidConfigurations;
    private Guid? _windowsReportNonce;
    private int _windowsPendingCount;

    private void TrackWindowsInvalidConfiguration()
    {
        if (!WindowsReportsEnabled || ReportConsent.IsChecked != true) return;
        _windowsInvalidConfigurations = Math.Min(8, _windowsInvalidConfigurations + 1);
        RefreshReportCenter();
    }

    private void RefreshReportCenter()
    {
        if (ReportConsent is null || ReportCount is null || SendReport is null) return;
        ReportConsent.IsEnabled = WindowsReportsEnabled;
        ReportCount.Text = WindowsReportsEnabled
            ? $"کانفیگ نامعتبر: {_windowsInvalidConfigurations} مورد در این اجرا"
            : "ارسال گزارش ویندوز در این ساخت فعال نشده است.";
        SendReport.IsEnabled = WindowsReportsEnabled && ReportConsent.IsChecked == true &&
            _windowsInvalidConfigurations > 0 && _sendingWindowsReport is null;
    }

    private void ReportConsent_Changed(object sender, RoutedEventArgs e)
    {
        if (ReportConsent?.IsChecked != true)
        {
            _sendingWindowsReport?.Cancel();
            _windowsInvalidConfigurations = 0;
            _windowsReportNonce = null;
            _windowsPendingCount = 0;
            if (ReportFeedback is not null) ReportFeedback.Text = "";
        }
        RefreshReportCenter();
    }

    private async void SendReport_Click(object sender, RoutedEventArgs e)
    {
        if (!WindowsReportsEnabled || ReportConsent.IsChecked != true || _sendingWindowsReport is not null ||
            _windowsInvalidConfigurations == 0) return;
        if (_windowsReportNonce is null)
        {
            _windowsReportNonce = Guid.NewGuid();
            _windowsPendingCount = _windowsInvalidConfigurations;
        }
        var answer = MessageBox.Show(this,
            $"این گزارش شامل نسخهٔ برنامه و شمار کانفیگ‌های نامعتبر است ({_windowsPendingCount} مورد). " +
            "خود کانفیگ، آدرس سرور، کلید، رمز و متن خطا ارسال نمی‌شود.",
            "تأیید ارسال گزارش ویندوز", MessageBoxButton.OKCancel, MessageBoxImage.Information);
        if (answer != MessageBoxResult.OK) return;
        using var cancellation = CancellationTokenSource.CreateLinkedTokenSource(_updateCancellation.Token);
        _sendingWindowsReport = cancellation;
        RefreshReportCenter();
        try
        {
            using var request = new HttpRequestMessage(HttpMethod.Post, WindowsReportsEndpoint)
            {
                Content = JsonContent.Create(new {
                    schema = 2, platform = "windows",
                    app_version = WindowsUpdateService.CurrentVersion.ToString(),
                    batch = _windowsReportNonce!.Value.ToString("N"),
                    events = new Dictionary<string, int> { ["invalid_configuration"] = _windowsPendingCount }
                })
            };
            using var response = await ReportsClient.SendAsync(
                request, HttpCompletionOption.ResponseHeadersRead, cancellation.Token);
            cancellation.Token.ThrowIfCancellationRequested();
            if (response.StatusCode == HttpStatusCode.Accepted)
            {
                _windowsInvalidConfigurations -= _windowsPendingCount;
                _windowsReportNonce = null;
                _windowsPendingCount = 0;
                ReportFeedback.Text = "دریافت گزارش تأیید شد.";
            }
            else ReportFeedback.Text = "دریافت تأیید نشد. برای تلاش دوباره، ارسال را بزن.";
        }
        catch (OperationCanceledException) when (ReportConsent.IsChecked != true || _updateCancellation.IsCancellationRequested) { }
        catch (Exception ex) when (ex is HttpRequestException or OperationCanceledException)
        {
            ReportFeedback.Text = "دریافت تأیید نشد. برای تلاش دوباره، ارسال را بزن.";
        }
        finally
        {
            _sendingWindowsReport = null;
            RefreshReportCenter();
        }
    }
}
