"""Static UI guard; exact release selection is independently tested in Kotlin and emulator."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class ReleaseNoticeScope(unittest.TestCase):
    def test_automatic_notice_has_no_history_navigation_or_search(self):
        source = (ROOT / "native-vpn/NoraReleaseNotes.kt").read_text()
        self.assertIn("NoraReleasePolicy.history(versions, current)", source)
        self.assertIn("NoraReleasePolicy.changes(versions, previous, current)", source)
        self.assertIn("!manual -> loaded.unread", source)
        self.assertIn('if (manual) NoraSearch', source)
        self.assertIn('"تغییرات نسخهٔ جدید"', source)
        self.assertNotIn("همهٔ نسخه‌ها", source)
        self.assertNotIn("allVersions", source)
        close = source.split("val close: (Boolean)", 1)[1].split("val colors", 1)[0]
        self.assertIn("if (!manual) {", close)
        self.assertLess(close.index("if (!manual) {"), close.index(".putString(SEEN, BuildConfig.VERSION_NAME)"))

    def test_emulator_checks_skipped_history_without_removing_manual_access(self):
        smoke = (ROOT / "scripts/nora_ui_smoke.py").read_text()
        self.assertIn("last_acknowledged_version", smoke)
        self.assertIn('headers == ["نسخهٔ " + version]', smoke)
        self.assertIn('reveal_setting("تاریخچهٔ تغییرات")', smoke)
        self.assertIn("history-filtered", smoke)
