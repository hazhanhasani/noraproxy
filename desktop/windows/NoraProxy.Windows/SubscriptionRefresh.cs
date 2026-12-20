using System.IO;
using System.Windows;
using System.Windows.Controls;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly CancellationTokenSource _subscriptionLifetime = new();
    private CancellationTokenSource? _refresh;

    private void EditSubscription_Click(object sender, RoutedEventArgs e)
    {
        if (!_storageAvailable || _refresh != null ||
            sender is not Button { Tag: SubscriptionEntry { CanRefresh: true } source } || !CanChangeProfile())
            return;

        var name = new TextBox { Text = source.DisplayName, MaxLength = 60, Margin = new Thickness(8) };
        var url = new TextBox { Text = source.Value, MaxLength = 8192, IsUndoEnabled = false,
            Margin = new Thickness(8), FlowDirection = FlowDirection.LeftToRight };
        var save = new Button { Content = "ذخیره", Margin = new Thickness(8) };
        var feedback = new TextBlock { TextWrapping = TextWrapping.Wrap, Margin = new Thickness(8) };
        var panel = new StackPanel();
        panel.Children.Add(new Label { Content = "نام اشتراک", Target = name });
        panel.Children.Add(name);
        panel.Children.Add(new Expander { Header = "نمایش و تغییر نشانی محرمانهٔ اشتراک", Content = url });
        panel.Children.Add(feedback);
        panel.Children.Add(save);
        var dialog = new Window { Owner = this, Title = "ویرایش اشتراک", Content = panel,
            FlowDirection = FlowDirection.RightToLeft, Width = 480, SizeToContent = SizeToContent.Height,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, Background = Background, Foreground = Foreground };
        using var lifetime = CancellationTokenSource.CreateLinkedTokenSource(_subscriptionLifetime.Token);
        dialog.Closed += (_, _) => lifetime.Cancel();
        save.Click += async (_, _) =>
        {
            if (_refresh != null || _session != null) return;
            var token = lifetime.Token;
            var title = name.Text.Trim();
            var link = url.Text.Trim();
            if (string.IsNullOrWhiteSpace(title) || title.Any(char.IsControl) ||
                Entries.Any(item => item.Id != source.Id && item.Kind == "subscription" && item.Value == link))
            {
                feedback.Text = "نام اشتراک و تکراری نبودن نشانی را بررسی کنید.";
                return;
            }
            save.IsEnabled = false;
            name.IsEnabled = url.IsEnabled = false;
            try
            {
                ParsedSubscription? fresh = null;
                if (link != source.Value)
                {
                    feedback.Text = "در حال بررسی و دریافت کانفیگ‌های نشانی جدید…";
                    fresh = await RemoteSubscription.DownloadAsync(link, token);
                }
                token.ThrowIfCancellationRequested();
                if (_refresh != null || _session != null)
                    throw new InvalidDataException("وضعیت اتصال یا اشتراک تغییر کرد.");
                var updated = RemoteSubscription.ReplaceSource(Entries, source, title, link, fresh);
                CommitSubscription(source, updated);
                SubscriptionFeedback.Text = "اشتراک به‌روزرسانی شد.";
                dialog.Close();
            }
            catch (OperationCanceledException) when (token.IsCancellationRequested) { }
            catch (Exception ex) when (ex is ArgumentException or InvalidDataException)
            {
                feedback.Text = ex.Message + " اطلاعات قبلی محفوظ است.";
            }
            catch (Exception)
            {
                feedback.Text = "دریافت یا ذخیره انجام نشد. اطلاعات قبلی محفوظ است.";
            }
            finally
            {
                save.IsEnabled = true;
                name.IsEnabled = url.IsEnabled = true;
            }
        };
        dialog.ShowDialog();
        url.Clear();
    }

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

    private void CommitSubscription(SubscriptionEntry source, IReadOnlyList<SubscriptionEntry> updated)
    {
        _store.Save(updated);
        Entries[Entries.IndexOf(source)] = updated.Single(e => e.Id == source.Id);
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
            CommitSubscription(stillSaved, updated);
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
