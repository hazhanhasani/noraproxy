using System.IO;
using System.Windows;
using System.Windows.Controls;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly CancellationTokenSource _subscriptionLifetime = new();
    private CancellationTokenSource? _refresh;

    private async void RefreshSubscription_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: SubscriptionEntry { CanRefresh: true } source })
            await RunRefreshAsync([source]);
    }

    private async void RefreshAll_Click(object sender, RoutedEventArgs e)
    {
        if (_refresh != null) { _refresh.Cancel(); return; }
        await RunRefreshAsync(Entries.Where(e => e.CanRefresh).ToArray());
    }

    private async Task RunRefreshAsync(SubscriptionEntry[] sources)
    {
        if (!_storageAvailable || _refresh != null) return;
        if (sources.Length == 0)
        {
            SubscriptionFeedback.Text = "ابتدا یک لینک اشتراک اضافه کنید.";
            return;
        }
        using var request = CancellationTokenSource.CreateLinkedTokenSource(_subscriptionLifetime.Token);
        _refresh = request;
        RefreshAll.Content = "لغو تازه‌سازی";
        int completed = 0, partialCount = 0;
        try
        {
            for (int i = 0; i < sources.Length && !request.IsCancellationRequested; i++)
            {
                var source = sources[i];
                if (!Entries.Any(e => e.Id == source.Id && e.Value == source.Value)) continue;
                SubscriptionFeedback.Text = $"دریافت اشتراک {PersianCount(i + 1)} از {PersianCount(sources.Length)}";
                var result = await RefreshSubscriptionAsync(source, request.Token);
                if (result != null)
                {
                    completed++;
                    if (result.Skipped > 0) partialCount++;
                }
            }
            if (request.IsCancellationRequested || sources.Length > 1)
                SubscriptionFeedback.Text = (request.IsCancellationRequested ? "لغو شد. " : "") +
                    $"{PersianCount(completed)} از {PersianCount(sources.Length)} اشتراک به‌روز شد." +
                    (partialCount == 0 ? "" : $" {PersianCount(partialCount)} پاسخ ناقص بود.") +
                    (completed == sources.Length ? "" : " اشتراک‌های به‌روزنشده تغییر نکردند.");
        }
        finally
        {
            _refresh = null;
            RefreshAll.Content = "تازه‌سازی همهٔ اشتراک‌ها";
        }
    }

    private async Task<ParsedSubscription?> RefreshSubscriptionAsync(SubscriptionEntry source, CancellationToken cancellation)
    {
        bool InUse() => _session is not null && (_selected?.SourceSubscriptionId == source.Id ||
            _liveDestination?.SourceSubscriptionId == source.Id || _pendingDestination?.SourceSubscriptionId == source.Id);
        if (InUse())
        {
            SubscriptionFeedback.Text = "برای تازه‌سازی اشتراکِ در حال اتصال، ابتدا اتصال را قطع کنید.";
            return null;
        }

        try
        {
            var fresh = await RemoteSubscription.DownloadAsync(source.Value, cancellation);
            cancellation.ThrowIfCancellationRequested();
            var stillSaved = Entries.FirstOrDefault(e => e.Id == source.Id);
            if (stillSaved?.Kind != "subscription" || stillSaved.Value != source.Value) return null;
            if (InUse())
            {
                SubscriptionFeedback.Text = "اتصال فعال است؛ این تازه‌سازی اعمال نشد.";
                return null;
            }
            var updated = RemoteSubscription.ReplaceGroup(Entries, source.Id, fresh);
            _store.Save(updated);
            Entries[Entries.IndexOf(stillSaved)] = updated.Single(e => e.Id == source.Id);
            var retained = updated.Select(e => e.Id).ToHashSet();
            foreach (var old in Entries.Where(e => e.SourceSubscriptionId == source.Id &&
                         !retained.Contains(e.Id)).ToArray())
            {
                Entries.Remove(old);
                _favoriteLocations.Remove(old.Id);
                _recentLocations.Remove(old.Id);
                if (_selected?.Id == old.Id) SelectProfile(null);
            }
            var ids = Entries.Select(e => e.Id).ToHashSet();
            foreach (var entry in updated.Where(e => !ids.Contains(e.Id))) Entries.Add(entry);
            SaveLocationPreferences();
            UpdateCounts();
            SubscriptionFeedback.Text = PersianCount(fresh.Count) + " کانفیگ دریافت شد. در «کانفیگ‌ها» و «لوکیشن‌ها» قابل مشاهده‌اند." +
                (fresh.Skipped == 0 ? "" : " " + PersianCount(fresh.Skipped) + " ورودی ناشناخته یا نامعتبر خوانده نشد؛ کانفیگ‌های قبلی حفظ شدند.");
            return fresh;
        }
        catch (OperationCanceledException) when (cancellation.IsCancellationRequested) { }
        catch (OperationCanceledException) { TrackWindowsError("subscription_refresh_failed"); SubscriptionFeedback.Text = "مهلت دریافت تمام شد؛ کانفیگ‌های قبلی حفظ شدند."; }
        catch (InvalidDataException ex) { TrackWindowsError("invalid_configuration"); SubscriptionFeedback.Text = ex.Message + " داده‌های قبلی حفظ شدند."; }
        catch (Exception) { TrackWindowsError("subscription_refresh_failed"); SubscriptionFeedback.Text = "دریافت یا ذخیرهٔ اشتراک ناموفق بود؛ داده‌های قبلی حفظ شدند."; }
        return null;
    }
}
