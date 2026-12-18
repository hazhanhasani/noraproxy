using System.IO;
using System.Windows;
using System.Windows.Controls;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly CancellationTokenSource _subscriptionLifetime = new();
    private bool _subscriptionFetching;

    private async void RefreshSubscription_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: SubscriptionEntry { CanRefresh: true } source })
            await RefreshSubscriptionAsync(source);
    }

    private async Task RefreshSubscriptionAsync(SubscriptionEntry source)
    {
        if (!_storageAvailable || !source.CanRefresh) return;
        if (_subscriptionFetching)
        {
            SubscriptionFeedback.Text = "یک اشتراک در حال دریافت است؛ پس از پایان دوباره تلاش کنید.";
            return;
        }
        if (_session is not null && _selected?.SourceSubscriptionId == source.Id)
        {
            SubscriptionFeedback.Text = "برای تازه‌سازی اشتراکِ در حال اتصال، ابتدا اتصال را قطع کنید.";
            return;
        }

        var cancellation = _subscriptionLifetime.Token;
        _subscriptionFetching = true;
        SubscriptionFeedback.Text = "در حال دریافت کانفیگ‌های اشتراک…";
        try
        {
            var fresh = await RemoteSubscription.DownloadAsync(source.Value, cancellation);
            cancellation.ThrowIfCancellationRequested();
            var stillSaved = Entries.FirstOrDefault(e => e.Id == source.Id);
            if (stillSaved?.Kind != "subscription" || stillSaved.Value != source.Value) return;
            if (_session is not null && _selected?.SourceSubscriptionId == source.Id)
            {
                SubscriptionFeedback.Text = "اتصال فعال است؛ این تازه‌سازی اعمال نشد.";
                return;
            }
            var updated = RemoteSubscription.ReplaceGroup(Entries, source.Id, fresh);
            _store.Save(updated);
            Entries[Entries.IndexOf(stillSaved)] = updated.Single(e => e.Id == source.Id);
            foreach (var old in Entries.Where(e => e.SourceSubscriptionId == source.Id &&
                         !updated.Any(next => next.Id == e.Id)).ToArray())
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
            var visibleCount = fresh.Count(entry => entry.IsVisible);
            SubscriptionFeedback.Text = (visibleCount == 0 ? "کانفیگ قابل نمایش جدیدی دریافت نشد." :
                PersianCount(visibleCount) + " کانفیگ دریافت شد. در «کانفیگ‌ها» و «لوکیشن‌ها» قابل مشاهده‌اند.") +
                (fresh.Skipped == 0 ? "" : " " + PersianCount(fresh.Skipped) + " ورودی ناشناخته یا نامعتبر خوانده نشد؛ کانفیگ‌های قبلی حفظ شدند.");
        }
        catch (OperationCanceledException) when (cancellation.IsCancellationRequested) { }
        catch (OperationCanceledException) { TrackWindowsError("subscription_refresh_failed"); SubscriptionFeedback.Text = "مهلت دریافت تمام شد؛ کانفیگ‌های قبلی حفظ شدند."; }
        catch (InvalidDataException ex) { TrackWindowsError("invalid_configuration"); SubscriptionFeedback.Text = ex.Message + " داده‌های قبلی حفظ شدند."; }
        catch (Exception) { TrackWindowsError("subscription_refresh_failed"); SubscriptionFeedback.Text = "دریافت یا ذخیرهٔ اشتراک ناموفق بود؛ داده‌های قبلی حفظ شدند."; }
        finally { _subscriptionFetching = false; }
    }
}
