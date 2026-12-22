using System.IO;
using System.Windows;
using System.Windows.Media;
using NoraProxy.Windows.Core;
using global::Windows.Devices.Geolocation;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly Lazy<ThemeRemote> _themeRemote = new(() => new ThemeRemote());
    private CancellationTokenSource? _themeWork;
    private ThemeHomeForegroundSample? _sample;
    private ThemeDelivery? _delivery;
    private ThemeForecast? _forecast;
    private long _sampleExpiry;
    private Geolocator? _locator;
    private bool _canLocate;
    private bool _choiceLoaded;
    private static readonly string ThemeChoicePath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "weather-permission.txt");

    private async void ThemePermission_Click(object sender,RoutedEventArgs args)
    {
        ThemeIntro.Visibility = Visibility.Collapsed;
        var ask = sender == ThemeAsk;
        try
        {
            // Call on this foreground dispatcher, from the explicit activation that follows disclosure.
            var result = ask ? Geolocator.RequestAccessAsync() : null;
            await Task.Run(() =>
            {
                Directory.CreateDirectory(Path.GetDirectoryName(ThemeChoicePath)!);
                File.WriteAllText(ThemeChoicePath, ask ? "requested" : "declined");
            });
            if (result != null)
            {
                _canLocate = await result == GeolocationAccessStatus.Allowed;
                if (!_themeClosed && ThemeIsForeground) { StopThemeWork(); UpdateThemeClock(); }
            }
        }
        catch (Exception) { _canLocate = false; }
    }

    private void StartThemeWork()
    {
        if (_themeWork != null || _readThemeForeground != null) return;
        _themeWork = new();
        var token = _themeWork.Token;
        _ = RefreshPublicDataAsync(token);
        _ = RefreshLocalDataAsync(token);
    }

    private void StopThemeWork()
    {
        _themeWork?.Cancel();
        _themeWork?.Dispose();
        _themeWork = null;
        if (_locator != null) _locator.StatusChanged -= OnGeoStatus;
        _locator = null;
        _sample = null;
        _forecast = null;
        ThemeProvider.Visibility = Visibility.Collapsed;
        ThemeImage.Source = null;
        ThemeParticles.Stop();
    }

    private async Task RefreshPublicDataAsync(CancellationToken token)
    {
        try
        {
            bool online = false;
            while (!token.IsCancellationRequested)
            {
                try
                {
                    var data = await Task.Run(() => _themeRemote.Value.LoadAsync(online,token),token);
                    if (token.IsCancellationRequested) return;
                    if (data != null && data.Manifest.Revision >= (_delivery?.Manifest.Revision ?? 0))
                    {
                        _delivery = data;
                        UpdateThemeClock();
                    }
                }
                catch (Exception) { /* Network and disk failures leave the current valid layer in place. */ }
                if (online) await Task.Delay(TimeSpan.FromMinutes(6),token);
                online = true;
            }
        }
        catch (OperationCanceledException) { }
    }

    private void OnGeoStatus(Geolocator sender,StatusChangedEventArgs args)
    {
        if (args.Status is not (PositionStatus.Disabled or PositionStatus.NotAvailable or PositionStatus.NoData)) return;
        if (Dispatcher.HasShutdownStarted) return;
        _ = Dispatcher.InvokeAsync(() => {
            if (_locator != sender || _themeClosed) return;
            _sample = null;
            _forecast = null;
            UpdateThemeClock();
        });
    }

    private async Task RefreshLocalDataAsync(CancellationToken token)
    {
        try
        {
            if (!_choiceLoaded)
            {
                var decision = await Task.Run(() => File.Exists(ThemeChoicePath) && new FileInfo(ThemeChoicePath).Length <= 12
                    ? File.ReadAllText(ThemeChoicePath) : null,token);
                if (token.IsCancellationRequested) return;
                _choiceLoaded = true;
                ThemeIntro.Visibility = decision == null ? Visibility.Visible : Visibility.Collapsed;
                _canLocate = decision == "requested";
            }
            if (!_canLocate || token.IsCancellationRequested) return;
            var geo = _locator = new Geolocator { DesiredAccuracy = PositionAccuracy.Default };
            geo.StatusChanged += OnGeoStatus;
            string? lastCell = null;
            long nextForecast = 0;
            while (!token.IsCancellationRequested)
            {
                try
                {
                    if (geo.LocationStatus is PositionStatus.Disabled or PositionStatus.NotAvailable)
                        throw new UnauthorizedAccessException();
                    var pos = await geo.GetGeopositionAsync(TimeSpan.FromMinutes(1),TimeSpan.FromSeconds(10)).AsTask(token);
                    var c = pos.Coordinate;
                    if (c.PositionSource is not (PositionSource.WiFi or PositionSource.Cellular or PositionSource.Satellite)
                        || c.Accuracy is <= 0 or > 50000 || !double.IsFinite(c.Accuracy)
                        || (DateTimeOffset.UtcNow-c.Timestamp).TotalSeconds is < -5 or > 90)
                        throw new InvalidDataException();
                    var lat = Math.Floor(c.Point.Position.Latitude * 100 + .5)/100;
                    var lon = Math.Floor(c.Point.Position.Longitude * 100 + .5)/100;
                    var fix = new ThemeForegroundFix(lat,lon,c.Accuracy);
                    var area = await Task.Run(()=>WindowsThemeLayers.Locate(lat,lon),token);
                    if (token.IsCancellationRequested) return;
                    if (geo.LocationStatus is PositionStatus.Disabled or PositionStatus.NotAvailable or PositionStatus.NoData)
                        throw new InvalidDataException("Location provider changed while resolving the current area.");
                    _sample = new ThemeHomeForegroundSample(fix,area);
                    _sampleExpiry = Environment.TickCount64 + 490000;
                    var cell = WindowsThemeLayers.Cell(lat,lon);
                    if (lastCell != cell) { _forecast = null; nextForecast = 0; lastCell = cell; }
                    UpdateThemeClock();
                    if (Environment.TickCount64 >= nextForecast)
                    {
                        nextForecast = Environment.TickCount64 + 300000;
                        var requestedSample = _sample;
                        try
                        {
                            var forecast = await Task.Run(()=>_themeRemote.Value.ForecastAsync(cell,token),token);
                            if (token.IsCancellationRequested) return;
                            if (!object.Equals(_sample, requestedSample))
                            {
                                // A provider status change invalidated the position while the request ran.
                                // Do not display its weather; keep polling so the provider can recover.
                                nextForecast = 0;
                            }
                            else
                            {
                                _forecast = forecast;
                                if (forecast != null) nextForecast = Math.Max(nextForecast, Environment.TickCount64 +
                                    (long)(forecast.Until - DateTimeOffset.UtcNow).TotalMilliseconds);
                                UpdateThemeClock();
                            }
                        }
                        catch (Exception) { /* Local art and solar time remain usable. */ }
                    }
                }
                catch (Exception)
                {
                    if (token.IsCancellationRequested) return;
                    _sample = null;
                    _forecast = null;
                    UpdateThemeClock();
                }
                await Task.Delay(TimeSpan.FromMinutes(_sample == null ? 2 : 8),token);
            }
        }
        catch (Exception) { /* Includes disabled system location on older, restricted desktop installations. */ }
    }
}
