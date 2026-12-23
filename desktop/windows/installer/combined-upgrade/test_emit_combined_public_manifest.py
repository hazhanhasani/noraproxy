import copy
import hashlib
from io import BytesIO
import unittest
from unittest.mock import patch

import emit_combined_public_manifest as adapter


def sample():
    loc = r"C:\Program Files\NoraProxy\TunnelRuntime"
    return {
        "schema": 1, "release": adapter.RELEASE.copy(),
        "registration": {"hive": "HKLM", "view": 64, "appId": adapter.APP_ID,
            "key": adapter.REG_KEY, "values": {"DisplayName": "Hosted fixture",
            "DisplayVersion": "0.2.4", "Publisher": "NoraProxy",
            "InstallLocation": loc + "\\", "UninstallString": f'"{loc}\\unins000.exe"'}},
        "inventory": [
            *[{"path": p, "kind": "directory"} for p in ("Desktop", "TunnelRuntime", "Desktop/empty")],
            *[{"path": p, "kind": "file", "size": 1, "sha256": "a" * 64, "generatedUninstaller": False}
              for p in sorted(adapter.REQUIRED)],
            *[{"path": p, "kind": "file", "size": None, "sha256": None, "generatedUninstaller": True}
              for p in sorted(adapter.GENERATED)],
        ],
    }


class CombinedManifestTest(unittest.TestCase):
    def assert_rejected(self, change):
        left = sample()
        change(left)
        with self.assertRaises(ValueError):
            adapter.header(left, copy.deepcopy(left), "0.2.5")

    def test_exact_combined_shape_and_deterministic_header(self):
        left = sample()
        self.assertEqual(adapter.header(left, sample(), "0.2.5"), adapter.header(sample(), left, "0.2.5"))
        output = adapter.header(left, sample(), "0.2.5")
        self.assertIn(r'L"desktop\\empty"', output)
        self.assertIn(r'L"desktop\\noraproxy.exe"', output)
        self.assertNotIn("unins000", output)
        self.assertIn('L"Hosted fixture"', output)

    def test_independent_evidence_must_agree(self):
        left, right = sample(), sample()
        right["inventory"][3]["sha256"] = "b" * 64
        with self.assertRaises(ValueError):
            adapter.header(left, right, "0.2.5")

    def test_old_same_invalid_release_and_fixture_identity_rejected(self):
        for v in ("0.2.4", "0.2.3", "0.2.5-preview", "0.02.5", "1.65536.0"):
            with self.subTest(v=v), self.assertRaises(ValueError):
                adapter.header(sample(), sample(), v)
        self.assert_rejected(lambda x: x["release"].update(sha256="0" * 64))
        self.assert_rejected(lambda x: x["registration"].update(view=32))
        self.assert_rejected(lambda x: x["registration"]["values"].update(UninstallString="bad.exe"))

    def test_unsafe_incomplete_or_case_colliding_inventory_rejected(self):
        for path in ("../escape", "Desktop/..", "Desktop/con.txt", "Desktop/no:ads", "Desktop/ n", "Desktop/n."):
            with self.subTest(path=path):
                self.assert_rejected(lambda x: x["inventory"].append({"path": path, "kind": "directory"}))
        self.assert_rejected(lambda x: x["inventory"].append({"path": "Desktop/NoRaProxy.Exe", "kind": "directory"}))
        self.assert_rejected(lambda x: x["inventory"].pop(3))
        self.assert_rejected(lambda x: x["inventory"][-1].update(generatedUninstaller=False))
        self.assert_rejected(lambda x: x["inventory"].append({"path": "Desktop/missing/child", "kind": "directory"}))

    def test_pinned_capture_rejects_modified_bytes(self):
        class Snapshot:
            def open(self, mode):
                self.assert_mode = mode
                return BytesIO(b'{}')
        snapshot = Snapshot()
        self.assertEqual(adapter.read(snapshot, hashlib.sha256(b'{}').hexdigest()), {})
        self.assertEqual(snapshot.assert_mode, "rb")
        with self.assertRaises(ValueError):
            adapter.read(snapshot, adapter.PINNED_CAPTURE_SHA256)
        self.assertIn("kCorroboratedPublicCombined = true", adapter.header(sample(), sample(), "0.2.5", pinned=True))
        self.assertIn("kCorroboratedPublicCombined = false", adapter.header(sample(), sample(), "0.2.5"))

    def test_next_public_predecessor_requires_distinct_evidence_and_pin(self):
        left = sample()
        left["release"] = adapter.RELEASE_025.copy()
        left["registration"]["values"]["DisplayVersion"] = "0.2.5"
        output = adapter.header(left, copy.deepcopy(left), "0.2.6")
        self.assertIn('kPreviousReviewVersion = L"0.2.5"', output)
        self.assertIn('kCorroboratedPublicCombined = false', output)
        with patch.dict(adapter.PINNED_CAPTURE_SHA256_BY_VERSION, {"0.2.5": None}), self.assertRaises(ValueError):
            adapter.header(left, copy.deepcopy(left), "0.2.6", pinned=True)
        with self.assertRaises(ValueError):
            adapter.header(left, copy.deepcopy(left), "0.2.5")
        with self.assertRaises(ValueError):
            adapter.header(left, sample(), "0.2.6")
        swapped = copy.deepcopy(left)
        swapped["registration"]["values"]["DisplayVersion"] = "0.2.4"
        with self.assertRaises(ValueError):
            adapter.header(swapped, copy.deepcopy(swapped), "0.2.6")

    def test_026_predecessor_requires_reviewed_capture_before_upgrade(self):
        left = sample()
        left["release"] = adapter.RELEASE_026.copy()
        left["registration"]["values"]["DisplayVersion"] = "0.2.6"
        output = adapter.header(left, copy.deepcopy(left), "0.2.7")
        self.assertIn('kPreviousReviewVersion = L"0.2.6"', output)
        self.assertIn('kCorroboratedPublicCombined = false', output)
        with patch.dict(adapter.PINNED_CAPTURE_SHA256_BY_VERSION, {"0.2.6": None}), self.assertRaises(ValueError):
            adapter.header(left, copy.deepcopy(left), "0.2.7", pinned=True)
        changed = copy.deepcopy(left)
        changed["release"]["sha256"] = "0" * 64
        with self.assertRaises(ValueError):
            adapter.header(changed, copy.deepcopy(changed), "0.2.7")
        with self.assertRaises(ValueError):
            adapter.header(left, sample(), "0.2.7")

    def test_duplicate_json_keys_rejected(self):
        with self.assertRaises(ValueError):
            adapter.strict_dict([("sha256", "a"), ("sha256", "b")])
