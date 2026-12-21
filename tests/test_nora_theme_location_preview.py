"""Verify the Android location preview packaging remains debug-only and opt-in."""
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

from scripts.prepare_native_vpn import prepare_nora_location_preview


class NoraThemeLocationPreviewTest(unittest.TestCase):
    def test_normal_overlay_has_no_location_permission_and_disabled_gate(self):
        with tempfile.TemporaryDirectory() as work:
            app = Path(work)
            prepare_nora_location_preview(app, False)
            flag, = app.rglob("NoraThemeLocationQaFlag.kt")
            self.assertIn("NORA_THEME_LOCATION_QA = false", flag.read_text())
            self.assertEqual(list(app.rglob("AndroidManifest.xml")), [])

    def test_explicit_overlay_only_adds_approximate_permission_to_debug(self):
        with tempfile.TemporaryDirectory() as work:
            app = Path(work)
            for _ in range(2):
                prepare_nora_location_preview(app, True)
            flag, = app.rglob("NoraThemeLocationQaFlag.kt")
            self.assertIn("NORA_THEME_LOCATION_QA = true", flag.read_text())
            manifest, = app.rglob("AndroidManifest.xml")
            self.assertEqual(manifest, app / "src/debug/AndroidManifest.xml")
            ns = "{http://schemas.android.com/apk/res/android}"
            permissions = [entry.attrib[ns + "name"] for entry in ET.parse(manifest).getroot().findall("uses-permission")]
            self.assertEqual(permissions, ["android.permission.ACCESS_COARSE_LOCATION"])

    def test_only_debug_build_can_activate_the_preview(self):
        source = (Path(__file__).resolve().parents[1] / "native-vpn/NoraThemeLocationPreview.kt").read_text()
        self.assertIn("if (!BuildConfig.DEBUG || !NORA_THEME_LOCATION_QA) return null", source)


if __name__ == "__main__":
    unittest.main()
