"""Debug/instrumented builds must never place a paid-ad request; release unchanged."""
from pathlib import Path
import tempfile
import unittest
from scripts import prepare_native_vpn as overlay

class DebugAdsTest(unittest.TestCase):
    def test_debug_overrides_only_its_own_ids_and_enabled_flag(self):
        with tempfile.TemporaryDirectory() as work:
            gradle = Path(work) / "build.gradle.kts"
            default = '''    defaultConfig {
        manifestPlaceholders["TapsellMediationAppKey"] = "release-id"
        buildConfigField("boolean", "NORA_TAPSELL_ENABLED", "true")
        buildConfigField("String", "NORA_TAPSELL_INTERSTITIAL_ZONE_ID", "\\"release-zone\\"")
    }
'''
            release = "        release {\n            isMinifyEnabled = false\n        }\n"
            gradle.write_text("android {\n" + default + "    buildTypes {\n" + release + "    }\n}\n")
            self.assertTrue(hasattr(overlay, "configure_nora_debug_build"))
            overlay.configure_nora_debug_build(gradle)
            result = gradle.read_text()
            self.assertIn(default, result)
            self.assertIn(release, result)
            debug = result.split("        debug {", 1)[1].split("        release {", 1)[0]
            self.assertIn('versionNameSuffix = "-dev"', debug)
            self.assertIn('manifestPlaceholders["TapsellMediationAppKey"] = "00000000-0000-0000-0000-000000000000"', debug)
            self.assertIn('buildConfigField("boolean", "NORA_TAPSELL_ENABLED", "false")', debug)
            self.assertIn('buildConfigField("String", "NORA_TAPSELL_INTERSTITIAL_ZONE_ID", ' + ' "\\"\\""'.strip() + ')', debug)
            self.assertNotIn("release-id", debug)
            self.assertNotIn("release-zone", debug)

if __name__ == "__main__":
    unittest.main()
