namespace NoraProxy.Windows.Core;

/// <summary>Device pixels, relative to the monitor work area at the saved DPI.</summary>
internal sealed record WindowPlacementData(int Version, string Monitor, int OffsetX, int OffsetY,
    int Width, int Height, int Dpi);

internal readonly record struct WindowPlacementBounds(int X, int Y, int Width, int Height);

internal static class WindowPlacementPolicy
{
    internal const int SchemaVersion = 1;
    private const int CoordinateLimit = 100_000;

    internal static bool IsValid(WindowPlacementData? saved) =>
        saved is { Version: SchemaVersion, Monitor.Length: > 0 and <= 32,
            OffsetX: >= -CoordinateLimit and <= CoordinateLimit,
            OffsetY: >= -CoordinateLimit and <= CoordinateLimit,
            Width: > 0 and <= CoordinateLimit, Height: > 0 and <= CoordinateLimit,
            Dpi: >= 48 and <= 768 } && !saved.Monitor.Any(char.IsControl);

    /// <summary>Translate size and work-area offsets to the selected display's current pixel units.</summary>
    internal static bool TryRestore(WindowPlacementData saved, WindowPlacementBounds work, int dpi,
        double minimumWidthDip, double minimumHeightDip, out WindowPlacementBounds result)
    {
        result = default;
        if (!IsValid(saved) || dpi is < 48 or > 768 ||
            work.X is < -CoordinateLimit or > CoordinateLimit ||
            work.Y is < -CoordinateLimit or > CoordinateLimit ||
            work.Width is <= 0 or > CoordinateLimit || work.Height is <= 0 or > CoordinateLimit ||
            !double.IsFinite(minimumWidthDip) || minimumWidthDip is <= 0 or > CoordinateLimit ||
            !double.IsFinite(minimumHeightDip) || minimumHeightDip is <= 0 or > CoordinateLimit)
            return false;

        int ConvertSaved(int pixels) =>
            (int)Math.Round((double)pixels * dpi / saved.Dpi, MidpointRounding.AwayFromZero);
        int Minimum(double dip, int available) =>
            Math.Clamp((int)Math.Ceiling(dip * dpi / 96d), 1, available);

        var width = Math.Clamp(ConvertSaved(saved.Width), Minimum(minimumWidthDip, work.Width), work.Width);
        var height = Math.Clamp(ConvertSaved(saved.Height), Minimum(minimumHeightDip, work.Height), work.Height);
        result = new(work.X + Math.Clamp(ConvertSaved(saved.OffsetX), 0, work.Width - width),
            work.Y + Math.Clamp(ConvertSaved(saved.OffsetY), 0, work.Height - height), width, height);
        return true;
    }
}
