"""Source contracts for the Nora advanced hub; device navigation still needs QA."""

import re
import unittest
from pathlib import Path


HUB = Path(__file__).resolve().parents[1] / "native-vpn" / "NoraAdvancedHub.kt"


class NoraAdvancedHubTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.hub = HUB.read_text(encoding="utf-8")

    def test_only_supported_native_destinations_are_offered(self):
        routes = re.findall(r"AdvancedDestination\(MainDestination\.(\w+),", self.hub)
        self.assertCountEqual(
            routes,
            ("Subscriptions", "Settings", "Routing", "PerAppProxy", "UserAssets", "BackupRestore", "Logcat", "About"),
        )
        self.assertIn("onNavigate(entry.destination)", self.hub)
        self.assertNotRegex(self.hub, r"startActivity\s*\(")

    def test_profiles_remain_a_separate_navigation_action(self):
        self.assertIn("onOpenProfiles: () -> Unit", self.hub)
        self.assertIn("onClick = onOpenProfiles", self.hub)

    def test_rows_are_accessible_and_text_is_not_truncated(self):
        self.assertIn("role = Role.Button", self.hub)
        self.assertIn("heading()", self.hub)
        self.assertIn("heightIn(min = 70.dp)", self.hub)
        self.assertNotIn("maxLines", self.hub)


if __name__ == "__main__":
    unittest.main()
