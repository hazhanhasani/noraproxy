"""Regression for baseline identity proof without ADB file transfers."""
import unittest
from scripts.nora_themeqa_emulator import snapshot

PATH = "/data/app/~~example==/app.noraproxy-example==/base.apk"
HASH = "a" * 64
DETAILS = "versionCode=4000256\nversionName=0.3.5\ndataDir=/data/user/0/app.noraproxy"


class SnapshotTest(unittest.TestCase):
    def fake_adb(self, digest_output):
        def adb(*args):
            if args[:2] == ("shell", "dumpsys"):
                return DETAILS
            if args[:3] == ("shell", "pm", "path"):
                return "package:" + PATH
            if args == ("shell", "sha256sum", PATH):
                return digest_output
            raise AssertionError(f"Unnecessary or unexpected ADB request: {args}")
        return adb

    def test_hash_installed_bytes_directly_without_adb_pull(self):
        details, digests = snapshot(self.fake_adb(f"{HASH}  {PATH}"), "app.noraproxy")
        self.assertIn("versionName=0.3.5", details)
        self.assertEqual((HASH,), digests)

    def test_fail_closed_on_invalid_or_wrong_path_digest(self):
        for value in ("", "permission denied", f"{HASH}  /wrong.apk", f"bad  {PATH}"):
            with self.subTest(value=value), self.assertRaises(SystemExit):
                snapshot(self.fake_adb(value), "app.noraproxy")
