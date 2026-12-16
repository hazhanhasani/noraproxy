using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Win32;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private string _appearanceMode = "system";
    private bool _appearanceReady;
    private static readonly string AppearancePath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "appearance.txt");

    private void InitializeAppearance()
    {
        try
        {
            if (File.Exists(AppearancePath) && new FileInfo(AppearancePath).Length <= 12)
                _appearanceMode = File.ReadAllText(AppearancePath).Trim() switch
                {
                    "light" => "light",
                    "dark" => "dark",
                    _ => "system"
                };
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
        AppearanceMode.SelectedIndex = _appearanceMode switch { "light" => 1, "dark" => 2, _ => 0 };
        _appearanceReady = true;
        ApplyAppearance();
        SystemEvents.UserPreferenceChanged += OnSystemAppearanceChanged;
        Closed += (_, _) => SystemEvents.UserPreferenceChanged -= OnSystemAppearanceChanged;
    }

    private void AppearanceMode_Changed(object sender, SelectionChangedEventArgs e)
    {
        if (!_appearanceReady || AppearanceMode.SelectedItem is not ComboBoxItem { Tag: string mode }) return;
        if (mode is not ("system" or "light" or "dark")) return;
        _appearanceMode = mode;
        ApplyAppearance();
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(AppearancePath)!);
            File.WriteAllText(AppearancePath, mode);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
    }

    private void OnSystemAppearanceChanged(object sender, UserPreferenceChangedEventArgs e)
    {
        if (Dispatcher.HasShutdownStarted) return;
        _ = Dispatcher.InvokeAsync(() =>
        {
            if (_appearanceMode == "system" && IsLoaded) ApplyAppearance();
        });
    }

    private void ApplyAppearance()
    {
        bool light = _appearanceMode == "light";
        if (_appearanceMode == "system")
        {
            const string personalize = @"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize";
            using var key = Registry.CurrentUser.OpenSubKey(personalize);
            light = key?.GetValue("AppsUseLightTheme") is int value && value != 0;
        }

        // These semantic tokens match NoraMainScreen.kt, not the third-party reference app.
        Color Parse(string hex) => (Color)ColorConverter.ConvertFromString(hex)!;
        void Brush(string key, string dark, string day) =>
            Resources[key] = new SolidColorBrush(Parse(light ? day : dark));
        Brush("CanvasBrush", "#08111F", "#F2F6FB");
        Brush("SurfaceBrush", "#111E2F", "#FFFFFF");
        Brush("Surface2Brush", "#1A2B41", "#E4ECF6");
        Brush("AccentBrush", "#82C6FF", "#005BBD");
        Brush("TextBrush", "#F3F8FF", "#0C203D");
        Brush("MutedBrush", "#ADC1D8", "#50627B");
        Brush("VioletBrush", "#56E4BF", "#006C56");
        Brush("WarningBrush", "#FFC374", "#8B4F00");
        Brush("EdgeBrush", "#283B53", "#CFDBEB");
        Brush("ControlBrush", "#163B58", "#D7E8FC");
        Brush("InputBrush", "#0A1728", "#FFFFFF");
        Resources["HeroBrush"] = new LinearGradientBrush(
            Parse(light ? "#DDEDFC" : "#122E4A"), Parse(light ? "#FFFFFF" : "#111E2F"), 40);
        RefreshTabColors();
    }
}
