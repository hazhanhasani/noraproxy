using System.Runtime.InteropServices;
using System.Windows.Threading;
using NoraProxy.Windows.Core;
using Windows.Devices.Geolocation;
using Windows.Foundation;

namespace NoraProxy.Windows;

// Compiled only in the opt-in WinRT QA configuration. Do not construct on app startup.
internal sealed class WinRtThemeLocationQa(Dispatcher dispatcher, Func<bool> isHomeActive)
    : IThemeForegroundLocationBackend
{
    private bool CanUse => OperatingSystem.IsWindowsVersionAtLeast(10, 0, 19041) &&
        dispatcher.CheckAccess() && !dispatcher.HasShutdownStarted && isHomeActive();

    public async Task<bool> RequestAccessAsync(CancellationToken cancellation)
    {
        if (!CanUse || cancellation.IsCancellationRequested) return false;
        var request = Geolocator.RequestAccessAsync();
        using var cancel = CancelWhenRequested(request, cancellation);
        var access = await request;
        return access == GeolocationAccessStatus.Allowed && !cancellation.IsCancellationRequested && CanUse;
    }

    public async Task<ThemePlatformFix?> ReadOnceAsync(CancellationToken cancellation)
    {
        if (!CanUse || cancellation.IsCancellationRequested) return null;
        var locator = new Geolocator { DesiredAccuracy = PositionAccuracy.Default };
        // Bounded one-shot. No PositionChanged/StatusChanged subscriptions or tracking.
        var request = locator.GetGeopositionAsync(TimeSpan.Zero, TimeSpan.FromSeconds(8));
        using var cancel = CancelWhenRequested(request, cancellation);
        var position = await request;
        if (!CanUse || cancellation.IsCancellationRequested ||
            locator.LocationStatus is PositionStatus.Disabled or PositionStatus.NotAvailable or PositionStatus.NoData)
            return null;
        var coordinate = position.Coordinate;
        var point = coordinate.Point.Position;
        return WindowsThemeForegroundLocation.QuantizeSnapshot(
            point.Latitude, point.Longitude, coordinate.Accuracy, coordinate.Timestamp);
    }

    private static CancellationTokenRegistration CancelWhenRequested(IAsyncInfo operation, CancellationToken token) =>
        token.Register(() =>
        {
            try { operation.Cancel(); }
            catch (Exception ex) when (ex is COMException or InvalidOperationException or NotSupportedException) { }
        });
}
