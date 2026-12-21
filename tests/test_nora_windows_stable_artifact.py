import hashlib
import json
from pathlib import Path
import tempfile
import unittest

from scripts.nora_windows_stable_artifact import (
    Error, UPGRADE_CODE, cabinet_id, release_version, verify,
)


class StableArtifactTests(unittest.TestCase):
    def setUp(self):
        workspace = tempfile.TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        self.dir = Path(workspace.name)
        self.msi = self.dir / "NoraProxy-Windows-Setup-1.3.0-win-x64.msi"
        self.msi.write_bytes(b"inert portable fixture, not an actual MSI")
        self.hash_msi = hashlib.sha256(self.msi.read_bytes()).hexdigest()
        self.checksum = self.dir / (self.msi.name + ".sha256")
        self.checksum.write_text(f"{self.hash_msi}  {self.msi.name}\n", encoding="ascii")
        self.manifest = self.dir / "stable-payload.json"
        self.export = self.dir / "File"
        self.export.mkdir()
        self.payload = {
            "Desktop/NoraProxy.exe": b"demo app",
            "TunnelRuntime/NoraProxy.TunnelBroker.exe": b"demo broker",
            "TunnelRuntime/nora-xray-helper.exe": b"demo helper",
        }
        self.write_manifest()
        for name, raw in self.payload.items():
            (self.export / cabinet_id(name)).write_bytes(raw)

    def write_manifest(self, paths=None):
        paths = paths if paths is not None else self.payload
        body = {"Schema":"noraproxy-windows-stable-payload-v1", "UpgradeCode":UPGRADE_CODE,
                "ProductVersion":"1.3.0", "Files":[{"Path":p, "Bytes":len(raw),
                "Sha256":hashlib.sha256(raw).hexdigest()} for p, raw in sorted(paths.items())]}
        self.manifest.write_text(json.dumps(body), encoding="utf-8")
        self.hash_manifest = hashlib.sha256(self.manifest.read_bytes()).hexdigest()
        (self.export / cabinet_id("TunnelRuntime/stable-payload.json")).write_bytes(self.manifest.read_bytes())

    def check(self, **replacements):
        req=dict(tag="windows-v1.3.0", previous_tag="windows-v1.2.9", first_stable=False,
                 msi=self.msi, checksum=self.checksum, manifest=self.manifest,
                 msi_sha=self.hash_msi, manifest_sha=self.hash_manifest, cabinet=self.export)
        return verify(**(req | replacements))

    def test_correct_portable_identity_and_every_file(self):
        self.assertEqual(self.check()["FileCount"], 3)

    def test_rejects_android_preview_and_version_rollback(self):
        for tag in ("v1.3.0", "windows-preview-v1.3.0", "windows-v1.03.0", "windows-v256.0.1"):
            with self.subTest(tag=tag), self.assertRaises(Error):
                release_version(tag)
        for previous in ("windows-v1.3.0", "windows-v2.0.0", "windows-preview-v1.2.9"):
            with self.subTest(previous=previous), self.assertRaises(Error):
                self.check(previous_tag=previous)
        with self.assertRaises(Error):
            self.check(previous_tag=None, first_stable=False)

    def test_requires_explicit_first_and_pinned_bytes(self):
        self.assertEqual(self.check(previous_tag=None, first_stable=True)["Tag"], "windows-v1.3.0")
        for extras in ({"first_stable":True},{"msi_sha":"1"*64},{"manifest_sha":"a"*64}):
            with self.subTest(extras=extras), self.assertRaises(Error):
                self.check(**extras)

    def test_rejects_noncanonical_asset_checksum(self):
        self.checksum.write_text(f"{self.hash_msi}  wrong.msi\n", encoding="ascii")
        with self.assertRaises(Error):
            self.check()
        with self.assertRaises(Error):
            self.check(msi=self.dir / "NoraProxy-Windows-Setup-1.3.0-win-x64.exe")

    def test_rejects_exchanged_or_unexpected_cabinet_ids(self):
        a, b = [self.export / cabinet_id(x) for x in list(self.payload)[:2]]
        first, second = a.read_bytes(), b.read_bytes()
        a.write_bytes(second)
        b.write_bytes(first)
        with self.assertRaises(Error):
            self.check()
        a.write_bytes(first)
        b.write_bytes(second)
        (self.export / "FEXTRA").write_bytes(b"extra")
        with self.assertRaises(Error):
            self.check()

    def test_rejects_tainted_paths_and_case_aliases(self):
        for bad in ("Desktop/../outside.exe", "Desktop/aux.txt", "Desktop/name.exe:stream", "Desktop/noraproxy.exe"):
            with self.subTest(path=bad):
                self.write_manifest(self.payload | {bad:b"unsafe"})
                with self.assertRaises(Error):
                    self.check(cabinet=None)

    def test_rejects_duplicate_manifest_keys(self):
        self.manifest.write_text('{"Schema":"x","Schema":"y"}', encoding="utf-8")
        self.hash_manifest=hashlib.sha256(self.manifest.read_bytes()).hexdigest()
        with self.assertRaises(Error):
            self.check(cabinet=None)
