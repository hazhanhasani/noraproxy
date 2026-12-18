"""Static theme contrast checks. Runtime screenshots remain a separate gate."""
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

BASE = Path(__file__).resolve().parents[1] / "desktop/windows/NoraProxy.Windows"

def luminance(rgb):
    channels = [int(rgb[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    linear = [v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4 for v in channels]
    return sum(w * v for w, v in zip((.2126, .7152, .0722), linear))

class WindowsThemeTest(unittest.TestCase):
    def test_dark_light_rows_inputs_and_segments_are_readable(self):
        palette = {k: (dark, light) for k, dark, light in re.findall(
            r'Brush\("([A-Za-z0-9]+)", "(#[0-9A-F]{6})", "(#[0-9A-F]{6})"\);',
            (BASE / "Appearance.cs").read_text(encoding="utf-8")
        )}
        for mode in (0, 1):
            for text, background in [
                ("TextBrush", "SurfaceBrush"), ("TextBrush", "Surface2Brush"),
                ("TextBrush", "ControlBrush"), ("TextBrush", "InputBrush"),
                ("MutedBrush", "SurfaceBrush"), ("DangerBrush", "ControlBrush"),
            ]:
                with self.subTest(mode=mode, text=text, background=background):
                    low, high = sorted(luminance(palette[k][mode]) for k in (text, background))
                    self.assertGreaterEqual((high + .05) / (low + .05), 4.5)

    def test_appearance_is_segmented_and_does_not_use_system_dropdown(self):
        root = ET.parse(BASE / "MainWindow.xaml").getroot()
        ns = "{http://schemas.microsoft.com/winfx/2006/xaml/presentation}"
        tags = {
            radio.get("Tag")
            for radio in root.iter(ns + "RadioButton")
            if radio.get("GroupName") == "Appearance"
        }
        self.assertEqual(tags, {"system", "light", "dark"})
        ET.parse(BASE / "App.xaml")

    def test_beta_update_is_opt_in_and_separate_from_preview_install(self):
        ns = "{http://schemas.microsoft.com/winfx/2006/xaml/presentation}"
        name = "{http://schemas.microsoft.com/winfx/2006/xaml}Name"
        root = ET.parse(BASE / "MainWindow.xaml").getroot()
        panel = next(el for el in root.iter() if el.get(name) == "SettingsUpdatePanel")
        beta = next(el for el in panel.iter(ns + "CheckBox") if el.get(name) == "IncludeBetaUpdates")
        self.assertNotEqual(beta.get("IsChecked"), "True")
        self.assertEqual(beta.get("Checked"), "IncludeBetaUpdates_Changed")
        self.assertEqual(beta.get("Unchecked"), "IncludeBetaUpdates_Changed")
        preview = next(el for el in panel.iter(ns + "Expander") if el.get(name) == "LegacyPreviewUpdates")
        self.assertFalse(any(el.get(name) == "IncludeBetaUpdates" for el in preview.iter()))
        self.assertEqual({el.get("Click") for el in preview.iter(ns + "Button")},
            {"CheckUpdate_Click", "DownloadUpdate_Click", "InstallUpdate_Click"})
        self.assertIn("CheckReleaseCatalog_Click", {el.get("Click") for el in panel.iter(ns + "Button")})

    def test_paused_protocol_is_not_advertised(self):
        for file in ("MainWindow.xaml", "TunnelActions.cs", "HomeSession.cs"):
            with self.subTest(file=file):
                source = (BASE / file).read_text(encoding="utf-8").lower()
                self.assertNotIn("openvpn", source)
                self.assertNotIn(".ovpn", source)

class WindowsNavigationParityTest(unittest.TestCase):
    def test_location_and_subscription_segments_are_actionable(self):
        ns = "{http://schemas.microsoft.com/winfx/2006/xaml/presentation}"
        root = ET.parse(BASE / "MainWindow.xaml").getroot()
        for group, expected, handler in [
            ("LocationSection", {"all", "favorites", "recent"}, "LocationSection_Checked"),
            ("LocationProtocol", {"", "supported", "xray", "ssh", "wireguard"}, "LocationProtocol_Checked"),
            ("ConfigSource", {"all", "local", "remote"}, "ConfigSource_Checked"),
            ("SubscriptionSection", {"subscriptions", "configs"}, "SubscriptionSection_Checked"),
        ]:
            buttons = [b for b in root.iter(ns + "RadioButton") if b.get("GroupName") == group]
            self.assertEqual({b.get("Tag") for b in buttons}, expected)
            self.assertTrue(all(b.get("Checked") == handler for b in buttons))
        handlers = {b.get("Click") for b in root.iter(ns + "Button")}
        self.assertTrue({"FavoriteLocation_Click", "ClearLocationFilters_Click",
                         "PasteImport_Click", "File_Click", "ClearImport_Click"} <= handlers)

if __name__ == "__main__":
    unittest.main()
