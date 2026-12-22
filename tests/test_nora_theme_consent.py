"""Contract: explicit Nora disclosure choice is separate from Android OS permission."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1] / "native-vpn"


class ThemeConsentTest(unittest.TestCase):
    def test_explicit_choice_persisted_and_location_requires_request(self):
        runtime = (ROOT / "NoraThemeRuntime.kt").read_text()
        ambient = (ROOT / "NoraDynamicThemeAndroid.kt").read_text()
        self.assertIn('putBoolean("asked", true).putBoolean("requested", true)', runtime)
        self.assertIn('putBoolean("asked", true).putBoolean("requested", false)', runtime)
        self.assertIn('NoraThemeConsent.restore(', ambient)
        self.assertIn('prefs.getBoolean("requested", false)', ambient)
        self.assertIn('if (!visible || !NoraThemeConsent.mayLocate(consent))', ambient)
        self.assertIn('if (!available()) return null', runtime)
        self.assertIn('context.hasThemePermission()', runtime)
