"""Navigation/retention contracts for the native mobile settings presentation."""
import unittest
from pathlib import Path

SOURCES = Path(__file__).resolve().parents[1] / "native-vpn"
SCREEN = (SOURCES / "NoraMainScreen.kt").read_text()
HUB = (SOURCES / "NoraAdvancedHub.kt").read_text()


class SettingsDetailsTest(unittest.TestCase):
    def details(self, page, next_page):
        return SCREEN.split(f"NoraSettingsPage.{page} -> {{", 1)[1].split(
            f"NoraSettingsPage.{next_page} -> {{", 1)[0]

    def test_smart_groups_and_preserves_every_preference_owner(self):
        smart = self.details("Smart", "History")
        for panel in ("رفتار اتصال", "هدف انتخاب خودکار", "پایش شبکه", "بازیابی مسیر"):
            self.assertIn(f'NoraSettingsPanel("{panel}")', smart)
        for key in ("smart_mode", "auto_recovery", "network_aware", "selection_goal", "failure_threshold", "cooldown_minutes"):
            self.assertIn(f'"{key}"', smart)
        for key in ("active_monitoring", "monitor_rate", "mobile_saver"):
            self.assertNotIn(f'"{key}"', smart)
        self.assertIn("فقط یک بار هنگام ورود", smart)
        self.assertIn("enabled = smartMode && automaticRecovery", smart)

    def test_privacy_discloses_external_destination_and_preserves_opt_in(self):
        privacy = self.details("Privacy", "Smart")
        for panel in ("ویجت", "محافظت در برابر نشت ترافیک", "آزمون بیرونی", "شناسهٔ اشتراک"):
            self.assertIn(f'NoraSettingsPanel("{panel}")', privacy)
        self.assertIn("NoraSubscriptionIdentity.setEnabled(enabled)", privacy)
        self.assertIn("NoraSubscriptionIdentity.reset()", privacy)
        self.assertIn("Settings.ACTION_VPN_SETTINGS", privacy)
        self.assertIn("https://ipleak.net", privacy)

    def test_advanced_landing_has_search_and_nora_intro(self):
        self.assertIn('NoraSettingsBanner("ابزارهای پیشرفتهٔ نورا"', HUB)
        self.assertIn("NoraSettingsSearch.matches", HUB)


if __name__ == "__main__":
    unittest.main()
