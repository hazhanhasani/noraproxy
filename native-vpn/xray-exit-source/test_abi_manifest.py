import json
from pathlib import Path
import struct
import tempfile
import unittest
from zipfile import ZipFile
from abi_manifest import ABIS, manifest, compare


class AbiManifestTest(unittest.TestCase):
    def test_strict_four_abi_and_reproducibility(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            official, candidate, patch, native = (folder / p for p in ("official.aar", "candidate.aar", "patch", "native"))
            patch.write_text("patch"); native.write_text("native")
            with ZipFile(official, "w") as src:
                src.writestr("assets/geosite.dat", b"asset")
            def build(wrong=False):
                with ZipFile(candidate, "w") as dst:
                    dst.writestr("assets/geosite.dat", b"asset")
                    dst.writestr("classes.jar", b"bindings")
                    for abi, (elfclass, machine) in ABIS.items():
                        data = bytearray(64)
                        data[:6] = b"\x7fELF" + bytes((elfclass, 1))
                        struct.pack_into("<H", data, 18, 0 if wrong and abi == "x86" else machine)
                        dst.writestr(f"jni/{abi}/libgojni.so", data)
            build()
            a = manifest(candidate, official, "source", patch, native, "toolchain")
            first, second = folder / "first.json", folder / "second.json"
            first.write_text(json.dumps(a)); second.write_text(json.dumps(a))
            compare(first, second)
            b = json.loads(json.dumps(a))
            b["archive_entries"]["classes.jar"] = "changed"
            second.write_text(json.dumps(b))
            with self.assertRaisesRegex(ValueError, "non-reproducible"):
                compare(first, second)
            build(wrong=True)
            with self.assertRaisesRegex(AssertionError, "Wrong machine x86"):
                manifest(candidate, official, "source", patch, native, "toolchain")


if __name__ == "__main__":
    unittest.main()
