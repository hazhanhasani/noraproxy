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

class WindowsCompactDesktopTest(unittest.TestCase):
    def test_default_window_is_wider_than_the_old_mobile_shell_and_shorter(self):
        root = ET.parse(BASE / "MainWindow.xaml").getroot()
        self.assertGreaterEqual(float(root.get("Width")), 600)
        self.assertLessEqual(float(root.get("Height")), 680)
        ns = "{http://schemas.microsoft.com/winfx/2006/xaml/presentation}"
        xaml = "{http://schemas.microsoft.com/winfx/2006/xaml}"
        viewers = {e.get(xaml + "Name"): e for e in root.iter(ns + "ScrollViewer")}
        self.assertEqual(viewers["HomePage"].get("VerticalScrollBarVisibility"), "Auto")
        self.assertEqual(viewers["HomePage"].get("HorizontalScrollBarVisibility"), "Disabled")
        actions = {e.get("AutomationProperties.AutomationId"): e for e in root.iter(ns + "Button")}
        self.assertEqual(actions["ConnectButton"].get("Click"), "HomeAction_Click")
        self.assertEqual(actions["HomeSubscriptionSummary"].get("Click"), "Subscriptions_Click")

    def test_vertical_scrollbar_preserves_the_native_track_and_page_commands(self):
        root = ET.parse(BASE / "MainWindow.xaml").getroot()
        ns = "{http://schemas.microsoft.com/winfx/2006/xaml/presentation}"
        xaml = "{http://schemas.microsoft.com/winfx/2006/xaml}"
        template = next(e for e in root.iter(ns + "ControlTemplate") if
                        e.get(xaml + "Key") == "NoraVerticalScrollTemplate")
        track = template.find(".//" + ns + "Track")
        self.assertEqual(track.get(xaml + "Name"), "PART_Track")
        self.assertEqual(track.get("IsDirectionReversed"), "True")
        self.assertEqual({e.get("Command") for e in template.iter(ns + "RepeatButton")},
                         {"ScrollBar.PageUpCommand", "ScrollBar.PageDownCommand"})
        self.assertIn("TemplateBinding ViewportSize", track.get("ViewportSize"))

if __name__ == "__main__":
    unittest.main()
