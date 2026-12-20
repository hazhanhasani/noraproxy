using System.IO;
using System.Windows;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private readonly WindowsLaunchPreferences _launchPreferences = new(Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "start-minimized.flag"));
    private bool _syncGeneralSettings;
    private bool _generalSettingsReady;

    private void InitializeGeneralSettings()
    {
        bool minimized = _launchPreferences.StartsMinimized;
        SyncStartMinimized(minimized);
        _generalSettingsReady = true;
        // Placement restores in the earlier Loaded handler; never apply normal
        // geometry to an already minimized native window.
        if (minimized) Loaded += MinimizeOnInitialLoad;
    }

    private void MinimizeOnInitialLoad(object sender, RoutedEventArgs e)
    {
        Loaded -= MinimizeOnInitialLoad;
        WindowState = WindowState.Minimized;
    }

    private void SyncStartMinimized(bool value)
    {
        try
        {
            _syncGeneralSettings = true;
            StartMinimized.IsChecked = value;
        }
        finally { _syncGeneralSettings = false; }
    }

    private void StartMinimized_Changed(object sender, RoutedEventArgs e)
    {
        if (!_generalSettingsReady || _syncGeneralSettings) return;
        bool value = StartMinimized.IsChecked == true;
        if (_launchPreferences.TrySetMinimized(value))
        {
            StartMinimizedFeedback.Text = value
                ? "در اجرای بعدی، نورا در نوار وظیفه شروع می‌شود. اتصال خودکار فعال نمی‌شود."
                : "در اجرای بعدی، پنجرهٔ نورا به‌صورت معمول باز می‌شود.";
            return;
        }
        SyncStartMinimized(_launchPreferences.StartsMinimized);
        StartMinimizedFeedback.Text = "ذخیرهٔ تنظیم شروع برنامه انجام نشد.";
    }
}

internal sealed class WindowsLaunchPreferences(string path)
{
    internal bool StartsMinimized => File.Exists(path);

    internal bool TrySetMinimized(bool enabled)
    {
        try
        {
            if (enabled)
            {
                Directory.CreateDirectory(Path.GetDirectoryName(path)!);
                using var flag = File.Open(path, FileMode.OpenOrCreate, FileAccess.Write, FileShare.Read);
            }
            else
            {
                try { File.Delete(path); }
                catch (DirectoryNotFoundException) { }
            }
            return StartsMinimized == enabled;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            return false;
        }
    }
}
