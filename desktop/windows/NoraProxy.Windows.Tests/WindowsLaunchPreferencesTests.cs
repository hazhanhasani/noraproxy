using NoraProxy.Windows;

internal static class WindowsLaunchPreferencesTests
{
    internal static void Run()
    {
        var root = Path.Combine(Path.GetTempPath(), "nora-launch-fixture-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(root);
        try
        {
            var path = Path.Combine(root, "prefs", "minimized.flag");
            var prefs = new WindowsLaunchPreferences(path);
            if (prefs.StartsMinimized || !prefs.TrySetMinimized(true) ||
                !new WindowsLaunchPreferences(path).StartsMinimized ||
                !prefs.TrySetMinimized(false) || new WindowsLaunchPreferences(path).StartsMinimized ||
                !prefs.TrySetMinimized(false))
                throw new Exception("Opt-in start-minimized preference was not preserved.");
            var file = Path.Combine(root, "not-a-directory");
            File.WriteAllText(file, "fixture");
            if (new WindowsLaunchPreferences(Path.Combine(file, "flag")).TrySetMinimized(true))
                throw new Exception("Invalid launch preference path was accepted.");
        }
        finally { Directory.Delete(root, true); }
    }
}
