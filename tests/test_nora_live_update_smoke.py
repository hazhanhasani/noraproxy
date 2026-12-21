"""Exercise the hosted test's public package output parsing without importing ADB side effects."""
import importlib.util
from pathlib import Path
from unittest.mock import patch
from types import SimpleNamespace
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "scripts/nora_live_update_smoke.py"
spec = importlib.util.spec_from_file_location("nora_live_update_smoke", SOURCE)
smoke = importlib.util.module_from_spec(spec)
adb_stub = SimpleNamespace(APP="app.noraproxy", **dict.fromkeys(
    ["adb", "decline_reports", "find", "launch", "reveal_setting", "screen", "screen_tree"]))
with patch.dict("sys.modules", {"nora_ui_smoke": adb_stub}):
    spec.loader.exec_module(smoke)


class PackageIdentityTest(unittest.TestCase):
    def test_api35_dump_needs_no_legacy_userid_field(self):
        dump = """Packages:
          Package [app.noraproxy]:
            appId=10257
            versionName=0.3.4
            User 0: installed=true
              firstInstallTime=2026-12-21 21:40:00
        """
        self.assertEqual(smoke.parse_identity(dump,
            "package:app.noraproxy.themeqa uid:10258\npackage:app.noraproxy uid:10257"),
            ("0.3.4", "2026-12-21 21:40:00", "10257"))

    def test_rejects_missing_or_ambiguous_package_identity(self):
        for packages in (
            "package:app.noraproxy.themeqa uid:10258",
            "package:app.noraproxy uid:10257\npackage:app.noraproxy uid:10258",
        ):
            with self.assertRaisesRegex(AssertionError, "^package_uid_missing_or_ambiguous$"):
                smoke.parse_identity("versionName=0.3.4\nfirstInstallTime=now", packages)
