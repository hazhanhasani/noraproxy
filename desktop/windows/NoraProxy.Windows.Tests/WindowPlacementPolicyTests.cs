using NoraProxy.Windows.Core;

internal static class WindowPlacementPolicyTests
{
    internal static void Run()
    {
        var saved = new WindowPlacementData(1, @"\\.\DISPLAY2", 120, 80, 650, 665, 96);
        var originalWork = new WindowPlacementBounds(-1920, -47, 1920, 1040);
        Require(WindowPlacementPolicy.TryRestore(saved, originalWork, 96, 350, 420, out var same) &&
            same == new WindowPlacementBounds(-1800, 33, 650, 665), "negative monitor origin round trip");
        Require(WindowPlacementPolicy.TryRestore(saved, originalWork, 120, 350, 420, out var scaled) &&
            scaled == new WindowPlacementBounds(-1770, 53, 813, 831), "DPI conversion and deterministic rounding");

        var reduced = new WindowPlacementBounds(20, 40, 1000, 710);
        Require(WindowPlacementPolicy.TryRestore(saved with { OffsetX = 3900, OffsetY = -300 },
            reduced, 120, 350, 420, out var clamped) &&
            clamped == new WindowPlacementBounds(207, 40, 813, 710), "work-area shrink and off-screen clamp");
        Require(WindowPlacementPolicy.TryRestore(saved with { Width = 100, Height = 90 },
            new WindowPlacementBounds(0, 0, 1600, 900), 144, 350, 420, out var minimum) &&
            minimum.Width == 525 && minimum.Height == 630, "minimum sizes converted from DIPs");

        foreach (var invalid in new[] {
            saved with { Version = 0 }, saved with { Version = 2 }, saved with { Width = 0 },
            saved with { Height = 100_001 }, saved with { OffsetX = int.MinValue },
            saved with { Dpi = 0 }, saved with { Dpi = 769 },
            saved with { Monitor = "" }, saved with { Monitor = null! }
        })
            Require(!WindowPlacementPolicy.TryRestore(invalid, reduced, 96, 350, 420, out _),
                "old or invalid stored geometry must not be used");
        Require(!WindowPlacementPolicy.TryRestore(saved, new WindowPlacementBounds(0, 0, 0, 800),
            96, 350, 420, out _), "empty operating-system work area refused");
        Require(!WindowPlacementPolicy.TryRestore(saved, reduced, 0, 350, 420, out _),
            "missing OS DPI refused");
        Require(!WindowPlacementPolicy.TryRestore(saved, reduced, 96, double.NaN, 420, out _),
            "non-finite minimum refused");
        Console.WriteLine("Window placement: round trip, negative monitor origin, DPI scaling, work-area clamp, invalid data.");
    }

    private static void Require(bool condition, string name)
    {
        if (!condition) throw new Exception("Window placement regression: " + name);
    }
}
