namespace NoraProxy.Windows.Core;

// Data from one OS fix. No public serializable members or generated coordinate formatting.
internal readonly struct ThemePlatformFix(double latitude, double longitude, double accuracyMeters, DateTimeOffset timestamp)
{
    internal double Latitude { get; } = latitude;
    internal double Longitude { get; } = longitude;
    internal double AccuracyMeters { get; } = accuracyMeters;
    internal DateTimeOffset Timestamp { get; } = timestamp;
}

internal interface IThemeForegroundLocationBackend
{
    Task<bool> RequestAccessAsync(CancellationToken cancellation);
    Task<ThemePlatformFix?> ReadOnceAsync(CancellationToken cancellation);
}

/// <summary>One user-initiated foreground request. Never polls or retains any location.</summary>
internal sealed class WindowsThemeForegroundLocation(IThemeForegroundLocationBackend backend,
    Func<bool> inForeground, Func<DateTimeOffset> clock)
{
    internal const string RationaleFa =
        "نورا فقط هنگام استفاده از برنامه، برای هماهنگی ظاهر با منطقه و زمان روز از سرویس مکان ویندوز استفاده می‌کند. " +
        "ویندوز ممکن است مجوز مکان دستگاه را درخواست کند؛ نورا موقعیت را بلافاصله کم‌دقت می‌کند. " +
        "موقعیت در نورا ذخیره یا ارسال نمی‌شود. رد مجوز روی اتصال یا کارکردهای دیگر اثری ندارد.";
    private int _inFlight;

    // AcceptedRationale refers to the current truthful app introduction, not to OS consent.
    // The WPF caller must pass a lease cancelled on Home visibility/authorization loss.
    // Input is read exactly once and only the quantized result can leave this coordinator.
    internal async Task<ThemeHomeForegroundSample?> AcquireAsync(bool acceptedRationale, CancellationToken lease)
    {
        if (!acceptedRationale || lease.IsCancellationRequested || !inForeground() ||
            Interlocked.CompareExchange(ref _inFlight, 1, 0) != 0) return null;
        try
        {
            if (!await backend.RequestAccessAsync(lease) || lease.IsCancellationRequested || !inForeground())
                return null;
            var raw = await backend.ReadOnceAsync(lease);
            if (lease.IsCancellationRequested || !inForeground() || raw is not { } fix)
                return null;
            var now = clock();
            if (now - fix.Timestamp > TimeSpan.FromSeconds(60) || fix.Timestamp - now > TimeSpan.FromSeconds(5) ||
                QuantizeSnapshot(fix.Latitude, fix.Longitude, fix.AccuracyMeters, fix.Timestamp) is not { } quantized)
                return null;
            // The pure region policy adds its documented rounding uncertainty when matching this grid.
            return new ThemeHomeForegroundSample(new ThemeForegroundFix(quantized.Latitude, quantized.Longitude,
                quantized.AccuracyMeters));
        }
        catch (Exception ex) when (ex is UnauthorizedAccessException or NotSupportedException or TimeoutException or
            OperationCanceledException or InvalidOperationException or System.Runtime.InteropServices.COMException)
        {
            return null;
        }
        finally { Volatile.Write(ref _inFlight, 0); }
    }

    internal static ThemePlatformFix? QuantizeSnapshot(double latitude, double longitude, double accuracy, DateTimeOffset timestamp)
    {
        if (!double.IsFinite(latitude) || latitude is < -90 or > 90 ||
            !double.IsFinite(longitude) || longitude is < -180 or > 180 ||
            !double.IsFinite(accuracy) || accuracy is <= 0 or > 50_000) return null;
        var y = Quantize(latitude);
        var x = Quantize(longitude);
        return new ThemePlatformFix(y, x == 180 ? -180 : x, accuracy, timestamp);
    }

    private static double Quantize(double value)
    {
        var rounded = Math.Floor(value / .01 + .5) * .01;
        return rounded == 0 ? 0 : rounded;
    }
}
