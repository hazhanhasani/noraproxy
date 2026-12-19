"""Source-level contracts for the Nora advanced profile host, not a device UI test."""

import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
BRIDGE = ROOT / "native-vpn/NoraAdvancedProfiles.kt"
MAIN = ROOT / "native-vpn/NoraMainScreen.kt"
HUB = ROOT / "native-vpn/NoraAdvancedHub.kt"


class NoraAdvancedProfilesChromeTest(unittest.TestCase):
    def test_chrome_has_accessible_context_without_truncating_the_heading(self):
        source = BRIDGE.read_text(encoding="utf-8")
        self.assertIn("NoraAdvancedProfilesHeader(onBack)", source)
        self.assertIn('Text("بازگشت به تنظیمات")', source)
        self.assertIn("پروفایل‌های اتصال", source)
        self.assertIn("جست‌وجو", source)
        self.assertIn("heading()", source)
        self.assertIn("colors.primaryContainer", source)
        self.assertNotIn("TextOverflow.Ellipsis", source)

    def test_settings_entry_keeps_the_native_screen_as_a_bounded_body(self):
        source = BRIDGE.read_text(encoding="utf-8")
        self.assertIn("Box(Modifier.weight(1f).fillMaxWidth())", source)
        self.assertIn("NoraAdvancedProfiles(", MAIN.read_text(encoding="utf-8"))
        self.assertIn("onClick = onOpenProfiles", HUB.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
