using System.Windows;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private CancellationTokenSource? _smartLocationCancellation;

    private async void SmartLocation_Click(object sender, RoutedEventArgs args)
    {
        if (_smartLocationCancellation is { } existing)
        {
            existing.Cancel();
            return;
        }
        if (!CanChangeProfile()) return;
        var original = _selected?.Id;
        var candidates = Entries.Where(entry => entry.CanUseXray).ToArray();
        using var operation = new CancellationTokenSource();
        _smartLocationCancellation = operation;
        SmartLocationButton.Content = "لغو بررسی لوکیشن‌ها";
        SmartLocationStatus.Text = "در حال سنجش تأخیر TCP حداکثر ۴۸ سرور سازگار…";
        try
        {
            var winner = await Task.Run(() => WindowsSmartLocation.MeasureAsync(
                candidates, WindowsSmartLocation.ProbeAsync, operation.Token));
            if (winner is null)
            {
                SmartLocationStatus.Text = "سرور قابل‌دسترسی پیدا نشد. انتخاب قبلی حفظ شد؛ می‌توانی دستی انتخاب کنی.";
                return;
            }
            if (_session is not null || _selected?.Id != original ||
                LocationsPage.Visibility != Visibility.Visible || SmartLocationCard.Visibility != Visibility.Visible ||
                !Entries.Contains(winner.Entry))
            {
                SmartLocationStatus.Text = "انتخاب فعلی دست‌نخورده ماند.";
                return;
            }
            RememberLocation(winner.Entry);
            SelectProfile(winner.Entry);
            TunnelInfo.Text = $"لوکیشن انتخاب شد · تأخیر اتصال TCP: {winner.Milliseconds} ms. برای برقراری تونل «اتصال» را بزن.";
            SmartLocationStatus.Text = "انتخاب انجام شد؛ تونلی شروع نشد.";
            ShowPage(HomePage);
        }
        catch (OperationCanceledException) when (operation.IsCancellationRequested)
        {
            SmartLocationStatus.Text = "بررسی لغو شد؛ انتخاب قبلی حفظ شد.";
        }
        catch
        {
            SmartLocationStatus.Text = "بررسی لوکیشن‌ها کامل نشد؛ می‌توانی دستی انتخاب کنی.";
        }
        finally
        {
            _smartLocationCancellation = null;
            SmartLocationButton.Content = "انتخاب هوشمند لوکیشن";
        }
    }
}
