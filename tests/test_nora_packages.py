import json
import tempfile
import unittest
import zipfile
from hashlib import sha256
from pathlib import Path

from scripts.nora_packages import ABIS, stage
from scripts.prepare_native_vpn import bundle_release_notes


class ReleaseTests(unittest.TestCase):
    def test_signed_bytes_metadata_and_legacy_selection(self):
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp)
            out = src / "signed"
            out.mkdir()
            for abi in ("universal", *ABIS):
                with zipfile.ZipFile(src / f"NoraProxy_0.2.44_{abi}.apk", "w") as apk:
                    for arch in ABIS if abi == "universal" else [abi]:
                        apk.writestr(f"lib/{arch}/libtest.so", arch.encode())
            stage(src, out, "0.2.44")
            self.assertEqual(list(out.glob("NoraProxy-*.apk")), [])
            for abi in ABIS:
                target = out / f"NoraLite-0.2.44-{abi}.apk"
                data = (src / f"NoraProxy_0.2.44_{abi}.apk").read_bytes()
                self.assertEqual(target.read_bytes(), data)
                self.assertEqual(target.with_suffix(".apk.sha256").read_text(),
                                 f"{sha256(data).hexdigest()}  {target.name}\n")
            (src / "NoraProxy_0.2.44_x86.apk").unlink()
            with self.assertRaises(ValueError):
                stage(src, out, "0.2.44")

    def test_bundle_includes_complete_current_notes(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            out = source / "assets/nora_changes.json"
            text = "• جزئیات\n" * 800 + "آخرین مورد"
            (source / "v0.2.44.fa.txt").write_text(text, encoding="utf-8")
            bundle_release_notes(source, out, "0.2.44")
            self.assertEqual(json.loads(out.read_text())["0.2.44"], text)
            with self.assertRaises(SystemExit):
                bundle_release_notes(source, out, "0.2.45")
