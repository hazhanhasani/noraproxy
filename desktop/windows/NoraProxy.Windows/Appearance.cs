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
    private bool _themeLight;

    private void ApplyThemeTint()
    {
        var tint = CurrentThemePresentation()?.Tint;
        Color Tone(string day, string night, double amount)
        {
            var original = (Color)ColorConverter.ConvertFromString(_themeLight ? day : night)!;
            return tint.HasValue ? Mix(original,tint.Value,amount) : original;
        }
        Resources["CanvasBrush"] = new SolidColorBrush(Tone("#F2F6FB","#08111F",.048));
        Resources["SurfaceBrush"] = new SolidColorBrush(Tone("#FFFFFF","#111E2F",.035));
        Resources["Surface2Brush"] = new SolidColorBrush(Tone("#E4ECF6","#1A2B41",.04));
    }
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
        (_appearanceMode switch {
            "light" => AppearanceLight,
            "dark" => AppearanceDark,
            _ => AppearanceSystem
        }).IsChecked = true;
        _appearanceReady = true;
        ApplyAppearance();
        SystemEvents.UserPreferenceChanged += OnSystemAppearanceChanged;
        Closed += (_, _) => SystemEvents.UserPreferenceChanged -= OnSystemAppearanceChanged;
    }

    private void AppearanceMode_Checked(object sender, RoutedEventArgs e)
    {
        if (!_appearanceReady || sender is not RadioButton { Tag: string mode }) return;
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
        Brush("DangerBrush", "#FFB9B9", "#972A2A");
        Brush("WarningBrush", "#FFC374", "#8B4F00");
        Brush("EdgeBrush", "#283B53", "#CFDBEB");
        Brush("ControlBrush", "#163B58", "#D7E8FC");
        Brush("InputBrush", "#0A1728", "#FFFFFF");
        Resources["HeroBrush"] = new LinearGradientBrush(
            Parse(light ? "#DDEDFC" : "#122E4A"), Parse(light ? "#FFFFFF" : "#111E2F"), 40);
        _themeLight = light;
        ApplyThemeTint();
        if (IsLoaded) AnimateHome(TunnelState.Text, force:true, themeRefresh:true);
        RefreshTabColors();
    }
}
