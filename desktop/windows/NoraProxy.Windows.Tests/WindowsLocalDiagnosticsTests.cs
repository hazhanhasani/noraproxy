using NoraProxy.Windows.Core;

internal static class WindowsLocalDiagnosticsTests
{
    internal static void Run()
    {
        var root = Path.Combine(Path.GetTempPath(), "nora-diag-" + Guid.NewGuid().ToString("N"));
        var path = Path.Combine(root, "local-diagnostics.json");
        var now = DateTimeOffset.UtcNow;
        try
        {
            var log = new WindowsLocalDiagnostics(path);
            Assert(log.Mode == WindowsDiagnosticMode.Off, "Diagnostics must default off.");
            log.Record("invalid_configuration", now);
            Assert(log.Snapshot(now).Count == 0 && !File.Exists(path), "Off mode collected data.");
            Assert(log.TrySetMode(WindowsDiagnosticMode.Launch, now), "Could not enable launch mode.");
            log.Record("ssh://secret@fixture.invalid:22", now);
            log.Record("invalid_configuration", now);
            Assert(log.Snapshot(now).Count == 1 && !File.Exists(path), "Launch mode leaked to disk or accepted raw text.");
            Assert(log.TrySetMode(WindowsDiagnosticMode.Always, now), "Could not enable persistence.");
            log.Record("connection_verified", now);
            log.Record("subscription_refresh_failed", now);
            Assert(File.Exists(path) && !File.ReadAllText(path).Contains("secret"), "Unexpected persisted content.");
            var restored = new WindowsLocalDiagnostics(path);
            Assert(restored.Mode == WindowsDiagnosticMode.Always && restored.Snapshot(now).Count == 3, "Always mode did not reload.");
            Assert(restored.Snapshot(now, WindowsDiagnosticLevel.Info, "connection").Single().Code == "connection_verified",
                "Severity and code filters must intersect.");
            for (var i = 0; i < 270; i++) restored.Record("subscription_refresh_failed", now.AddSeconds(i * 3));
            Assert(restored.Snapshot(now.AddMinutes(15)).Count == 240, "Retention limit not enforced.");
            Assert(restored.Snapshot(now.AddDays(8)).Count == 0, "Expired retained entries surfaced.");
            Assert(restored.TryClear() && new WindowsLocalDiagnostics(path).Snapshot(now).Count == 0,
                "Clearing persistent diagnostics did not survive restart.");
            Assert(restored.TrySetMode(WindowsDiagnosticMode.Off, now) && !File.Exists(path), "Off mode left stored diagnostics behind.");
            File.WriteAllText(path, System.Text.Json.JsonSerializer.Serialize(new { Version = 1,
                Entries = new[] { new { Time = now, Code = "secret://raw" } } }));
            Assert(new WindowsLocalDiagnostics(path).Snapshot(now).Count == 0, "Untrusted persisted codes were exported.");
        }
        finally { if (Directory.Exists(root)) Directory.Delete(root, true); }
        Console.WriteLine("Windows local diagnostics privacy, mode, filtering and retention tests passed.");
    }

    private static void Assert(bool passed, string message)
    {
        if (!passed) throw new Exception(message);
    }
}
