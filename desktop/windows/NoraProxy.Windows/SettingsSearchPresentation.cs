using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private void SettingsSearch_TextChanged(object sender, TextChangedEventArgs e)
    {
        // XAML can send TextChanged before the following controls exist.
        if (SettingsSearchBox is null || SettingsSearchEmpty is null || SettingsActionCard is null) return;
        var query = SettingsSearchBox.Text;
        var matches = WindowsSettingsSearch.Find(query).ToHashSet();
        SettingsAppearanceCard.Visibility = ShowSetting(matches.Contains(WindowsSettingSection.Appearance));
        SettingsGeneralCard.Visibility = ShowSetting(matches.Contains(WindowsSettingSection.General));
        FullScreenButton.Visibility = ShowSetting(matches.Contains(WindowsSettingSection.FullScreen));
        SettingsPrivacySearchLink.Visibility = ShowSetting(matches.Contains(WindowsSettingSection.Privacy));
        SettingsReportsSearchLink.Visibility = ShowSetting(matches.Contains(WindowsSettingSection.Reports));
        SettingsUpdateSearchLink.Visibility = ShowSetting(matches.Contains(WindowsSettingSection.Update));
        SettingsActionCard.Visibility = ShowSetting(matches.Any(s =>
            s is not (WindowsSettingSection.Appearance or WindowsSettingSection.General)));
        SettingsSearchEmpty.Visibility = ShowSetting(matches.Count == 0);
        ClearSettingsSearch.IsEnabled = query.Length > 0;
    }

    private static Visibility ShowSetting(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

    private void ClearSettingsSearch_Click(object sender, RoutedEventArgs e) => ClearSettingsQuery();

    private void ClearSettingsQuery()
    {
        SettingsSearchBox.Clear();
        Keyboard.Focus(SettingsSearchBox);
    }

    private void SettingsSearch_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key is Key.Enter or Key.Down)
        {
            // Moving focus never invokes a navigation link or changes a preference.
            foreach (var (card, control) in new (FrameworkElement Card, FrameworkElement Control)[]
            {
                (SettingsAppearanceCard, AppearanceSystem),
                (SettingsGeneralCard, StartMinimized),
                (FullScreenButton, FullScreenButton),
                (SettingsPrivacySearchLink, SettingsPrivacySearchLink),
                (SettingsReportsSearchLink, SettingsReportsSearchLink),
                (SettingsUpdateSearchLink, SettingsUpdateSearchLink)
            })
            {
                if (!card.IsVisible || !control.IsEnabled) continue;
                control.BringIntoView();
                Keyboard.Focus(control);
                e.Handled = true;
                break;
            }
        }
    }
}
