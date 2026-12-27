from copy import deepcopy
from io import BytesIO
import hashlib
import unittest

from scripts import nora_windows_stable_migration_preflight as check


def baseline_listing():
    assets = []
    for route in check.BASELINES.values():
        for pin in (route.setup, route.checksum):
            assets.append({"id": pin.id, "size": pin.size, "name": pin.name, "state": "uploaded",
                           "digest": "sha256:" + pin.sha256,
                           "browser_download_url": check.RELEASE_URL + pin.name})
    return {"id": 490295839, "tag_name": "windows-preview-v0.2.5", "draft": False,
            "prerelease": True, "assets": assets}


class PreflightTests(unittest.TestCase):
    def test_exact_published_listing(self):
        check.verify_baseline_listing(baseline_listing())
        self.assertEqual(len(check.BASELINES), 2)
        self.assertEqual(check.BASELINES["desktop"].setup.id, 912020833)
        self.assertEqual(check.BASELINES["combined"].setup.id, 912020830)

    def test_draft_stable_wrong_preview_or_extra_never_accepted(self):
        good = baseline_listing()
        for bad in (dict(good, draft=True), dict(good, prerelease=False), dict(good, id=1),
                    dict(good, tag_name="windows-preview-v0.2.4"),
                    dict(good, assets=good["assets"][:3]), dict(good, assets=good["assets"] + [good["assets"][0]])):
            with self.assertRaises(check.MigrationPreflightError):
                check.verify_baseline_listing(bad)

    def test_wrong_asset_name_digest_state_size_id_or_url(self):
        for key, value in (("id", 1), ("size", 1), ("digest", "sha256:" + "0" * 64),
                           ("name", "replacement.exe"), ("state", "open"),
                           ("browser_download_url", "https://example.invalid/replacement.exe")):
            current = baseline_listing()
            current["assets"][0][key] = value
            with self.assertRaises(check.MigrationPreflightError):
                check.verify_baseline_listing(current)

    def test_duplicate_identity_rejected_at_same_asset_count(self):
        release = baseline_listing()
        release["assets"][-1] = deepcopy(release["assets"][0])
        with self.assertRaises(check.MigrationPreflightError):
            check.verify_baseline_listing(release)

    def test_stable_name_matches_main_app_and_site(self):
        tag = "windows-v0.2.6"
        expected = "NoraProxy-Setup-0.2.6-win-x64.msi"
        check.verify_candidate_names(tag, expected, expected + ".sha256")
        for alias in ("NoraProxy-Windows-Setup-0.2.6-win-x64.msi", "NoraProxy-Setup-0.2.6-win-x64.exe",
                      expected.lower(), "../" + expected):
            with self.assertRaises(check.MigrationPreflightError):
                check.verify_candidate_names(tag, alias, alias + ".sha256")
        with self.assertRaises(check.MigrationPreflightError):
            check.verify_candidate_names(tag, expected, expected + ".SHA256")

    def test_stable_must_be_strictly_newer_and_msi_compatible(self):
        for tag in ("windows-v0.2.5", "windows-v0.2.4", "windows-preview-v0.2.6", "windows-v0.2.6-beta.1",
                    "Windows-v0.2.6", "windows-v0.02.6", "windows-v256.0.0", "windows-v0.256.0",
                    "windows-v0.3.65536", "v0.3.0"):
            with self.assertRaises(check.MigrationPreflightError):
                check.canonical_candidate_names(tag)
        self.assertEqual(check.canonical_candidate_names("windows-v255.255.65535")[0],
                         "NoraProxy-Setup-255.255.65535-win-x64.msi")

    def test_exact_stream_size_hash_fail_closed(self):
        expected = b"synthetic unsigned baseline data, never executed"
        pin = check.Pin("baseline.exe", 1, len(expected), hashlib.sha256(expected).hexdigest())
        check.verify_stream(BytesIO(expected), pin)
        for data in (expected[:-1], expected + b"\x00", expected[::-1]):
            with self.assertRaises(check.MigrationPreflightError):
                check.verify_stream(BytesIO(data), pin)


if __name__ == "__main__":
    unittest.main()
