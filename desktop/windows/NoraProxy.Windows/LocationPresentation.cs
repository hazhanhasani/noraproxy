using System.IO;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private string _locationSection = "all";
    private string _subscriptionSection = "subscriptions";
    private readonly HashSet<Guid> _favoriteLocations = [];
    private readonly List<Guid> _recentLocations = [];
    private static readonly string LocationPreferencesPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "locations-ui.json");

    private sealed record LocationPreferences(Guid[] Favorites, Guid[] Recent);
    private sealed record LocationCard(SubscriptionEntry Entry, bool IsSelected, bool IsFavorite)
    {
        private LocationCountry? Country { get; } = LocationCountry.Identify(Entry.DisplayName);
        public System.Windows.Media.ImageSource? Flag => Country is { } country ? CountryFlagArt.Load(country.Code) : null;
        public string Star => IsFavorite ? "★" : "☆";
        public string FavoriteLabel => IsFavorite ? "حذف از علاقه‌مندی‌ها" : "افزودن به علاقه‌مندی‌ها";
        public string Caption
        {
            get
            {
                var status = IsSelected ? "انتخاب شده" : Entry.CanTunnel
                    ? "مسیر ذخیره‌شده" : "تنظیمات این مسیر در ویندوز پشتیبانی نمی‌شود";
                return Country is { } country ? country.Name + " · " + status : status;
            }
        }
    }

    private void LoadLocationPreferences()
    {
        try
        {
            var path = new FileInfo(LocationPreferencesPath);
            if (!path.Exists || path.Length is <= 0 or > 65_536) return;
            var saved = JsonSerializer.Deserialize<LocationPreferences>(File.ReadAllText(path.FullName));
            if (saved?.Favorites is null || saved.Recent is null) return;
            _favoriteLocations.UnionWith(saved.Favorites.Where(id => id != Guid.Empty).Take(500));
            _recentLocations.AddRange(saved.Recent.Where(id => id != Guid.Empty).Distinct().Take(30));
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException) { }
    }

    private void SaveLocationPreferences()
    {
        string? temp = null;
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(LocationPreferencesPath)!);
            var known = Entries.Where(e => e.Kind != "subscription").Select(e => e.Id).ToHashSet();
            temp = LocationPreferencesPath + "." + Guid.NewGuid().ToString("N") + ".tmp";
            File.WriteAllText(temp, JsonSerializer.Serialize(new LocationPreferences(
                _favoriteLocations.Where(known.Contains).Take(500).ToArray(),
                _recentLocations.Where(known.Contains).Take(30).ToArray())));
            File.Move(temp, LocationPreferencesPath, true);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
        finally { if (temp is not null) try { File.Delete(temp); } catch (IOException) { } catch (UnauthorizedAccessException) { } }
    }

    private void RememberLocation(SubscriptionEntry entry)
    {
        _recentLocations.Remove(entry.Id);
        _recentLocations.Insert(0, entry.Id);
        if (_recentLocations.Count > 30) _recentLocations.RemoveAt(30);
        SaveLocationPreferences();
    }

    private async void MeasureLocation_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not Button { Tag: SubscriptionEntry { CanUseXray: true } entry } button) return;
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(_subscriptionLifetime.Token);
        deadline.CancelAfter(TimeSpan.FromSeconds(6));
        button.IsEnabled = false;
        button.Content = "…";
        try
        {
            var (host, port) = WindowsXrayProfile.Endpoint(entry.Value);
            var timer = System.Diagnostics.Stopwatch.StartNew();
            using var stream = await RemoteSubscription.ConnectEndpointAsync(host, port, deadline.Token);
            button.Content = PersianCount((int)timer.ElapsedMilliseconds) + " ms";
        }
        catch (OperationCanceledException) { button.Content = "مهلت تمام شد"; }
        catch (Exception) { button.Content = "ناموفق"; }
        finally { button.IsEnabled = true; }
    }

    private void FavoriteLocation_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not Button { Tag: SubscriptionEntry { Kind: not "subscription" } entry }) return;
        if (!_favoriteLocations.Remove(entry.Id))
        {
            if (_favoriteLocations.Count >= 500) return;
            _favoriteLocations.Add(entry.Id);
        }
        SaveLocationPreferences();
        RefreshLocations();
        e.Handled = true;
    }

    private void LocationSection_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton { Tag: string section }) _locationSection = section;
        RefreshLocations();
    }

    private void ClearLocationFilters_Click(object sender, RoutedEventArgs e)
    {
        LocationSearch.Clear();
        LocationAllProtocols.IsChecked = true;
        LocationAllSection.IsChecked = true;
        RefreshLocations();
    }

    private void SubscriptionSection_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton { Tag: string section }) _subscriptionSection = section;
        RefreshSubscriptions();
    }

    private void PasteImport_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            if (!Clipboard.ContainsText()) { ImportFeedback.Text = "متنی در کلیپ‌بورد نیست."; return; }
            string input = Clipboard.GetText();
            if (input.Length > ImportInput.MaxLength) { ImportFeedback.Text = "متن کلیپ‌بورد بیش از حد طولانی است."; return; }
            ImportInput.Text = input;
            ImportInput.Focus();
        }
        catch (System.Runtime.InteropServices.ExternalException) { ImportFeedback.Text = "خواندن کلیپ‌بورد ممکن نشد."; }
    }

    private void ClearImport_Click(object sender, RoutedEventArgs e)
    {
        ImportInput.Clear();
        ImportFeedback.Text = "";
        ImportInput.Focus();
    }

    private static string PersianCount(int number) =>
        string.Concat(number.ToString(System.Globalization.CultureInfo.InvariantCulture).Select(c => (char)('۰' + c - '0')));
}
