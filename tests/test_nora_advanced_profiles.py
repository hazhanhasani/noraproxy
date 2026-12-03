"""Bridge regression contracts. Native menu rendering is covered by Android QA."""

import unittest
from pathlib import Path


BRIDGE = Path(__file__).resolve().parents[1] / "native-vpn/NoraAdvancedProfiles.kt"


class NoraAdvancedProfilesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = BRIDGE.read_text(encoding="utf-8")

    def test_pinned_native_screen_uses_existing_activity_dependencies(self):
        self.assertIn("ui.mobile.main.component.MainScreen as NativeProfilesScreen", self.source)
        self.assertIn("mainViewModel = mainViewModel", self.source)
        self.assertLess(self.source.index("onNativeAction(action)"), self.source.index("onAction(action)"))
        self.assertNotIn("startActivity(", self.source)
        self.assertNotIn("viewModel()", self.source)

    def test_exit_clears_a_previous_search_and_supports_hardware_back(self):
        self.assertIn("BackHandler(onBack = onBack)", self.source)
        self.assertIn("TextButton(onClick = onBack)", self.source)
        self.assertIn("onDispose", self.source)
        self.assertIn('mainViewModel.onAction(MainAction.Search(""))', self.source)

    def test_native_promotion_cannot_launch_through_the_bridge(self):
        self.assertIn("if (destination != MainDestination.Promotion) onNavigate(destination)", self.source)


if __name__ == "__main__":
    unittest.main()
