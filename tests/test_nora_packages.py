import json
import tempfile
import unittest
import zipfile
from hashlib import sha256
from pathlib import Path

from scripts.nora_packages import ABIS, stage, check_openvpn
from scripts.prepare_native_vpn import bundle_release_notes


class ReleaseTests(unittest.TestCase):
    def test_signed_bytes_metadata_and_legacy_selection(self):
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp)
            out = src / "signed"
            out.mkdir()
            for abi in ("universal", *ABIS):
                with zipfile.ZipFile(src / f"NoraProxy_0.2.45_{abi}.apk", "w") as apk:
                    for notice in ("COPYRIGHT.AGPLV3", "LICENSE.rst", "OpenSSL.txt", "ASIO.txt", "SOURCES.txt"):
                        apk.writestr(f"assets/licenses/openvpn3/{notice}", "test")
                    for arch in ABIS if abi == "universal" else [abi]:
                        bits, machine = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40),
                                         "x86_64": (2, 62), "x86": (1, 3)}[arch]
                        elf = b"\x7fELF" + bytes([bits, 1]) + bytes(12) + machine.to_bytes(2, "little")
                        apk.writestr(f"lib/{arch}/libnoraopenvpn.so", elf)
            stage(src, out, "0.2.45")
            self.assertEqual(list(out.glob("NoraProxy-*.apk")), [])
            for abi in ABIS:
                target = out / f"NoraLite-0.2.45-{abi}.apk"
                data = (src / f"NoraProxy_0.2.45_{abi}.apk").read_bytes()
                self.assertEqual(target.read_bytes(), data)
                self.assertEqual(target.with_suffix(".apk.sha256").read_text(),
                                 f"{sha256(data).hexdigest()}  {target.name}\n")
            (src / "NoraProxy_0.2.45_x86.apk").unlink()
            with self.assertRaises(ValueError):
                stage(src, out, "0.2.45")

    def test_rejects_missing_or_wrong_openvpn_runtime(self):
        with tempfile.TemporaryDirectory() as tmp:
            with zipfile.ZipFile(Path(tmp) / "fake.apk", "w") as apk:
                with self.assertRaisesRegex(ValueError, "one embedded"):
                    check_openvpn(apk, {"arm64-v8a"})
                apk.writestr("lib/arm64-v8a/libnoraopenvpn.so", b"\x7fELF" + bytes(16))
                with self.assertRaisesRegex(ValueError, "architecture"):
                    check_openvpn(apk, {"arm64-v8a"})

    def test_bundle_includes_complete_current_notes(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            out = source / "assets/nora_changes.json"
            text = "• جزئیات\n" * 800 + "آخرین مورد"
            (source / "v0.2.45.fa.txt").write_text(text, encoding="utf-8")
            bundle_release_notes(source, out, "0.2.45")
            self.assertEqual(json.loads(out.read_text())["0.2.45"], text)
            with self.assertRaises(SystemExit):
                bundle_release_notes(source, out, "0.2.46")

    def test_curated_beta_history_survives_stable_promotion(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            out = source / "notes.json"
            for version in ("0.3.5", "0.3.5-beta.1", "0.3.5-beta.0", "0.3.6"):
                (source / f"v{version}.fa.txt").write_text(version, encoding="utf-8")
            bundle_release_notes(source, out, "0.3.6")
            self.assertEqual(set(json.loads(out.read_text())), {"0.3.5", "0.3.5-beta.1", "0.3.6"})
