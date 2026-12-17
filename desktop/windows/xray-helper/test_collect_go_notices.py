import hashlib
from pathlib import Path
import tempfile
import unittest
import zipfile

from collect_go_notices import inventory, linked_modules


MODULE = "example.com/Library"
VERSION = "v1.2.3"
H1 = "h1:jzQPFTeZLuJqKE1VwcK7V1zRzodZ+KR46KQLHmP/lWo="
BODY = b"Fixture license\n"


class NoticeAuditTest(unittest.TestCase):
    def fixture(self, root, filename="LICENSE.txt", content=BODY):
        cache = root / "cache" / "download" / "example.com" / "!library" / "@v"
        cache.mkdir(parents=True)
        (cache / f"{VERSION}.ziphash").write_text(H1)
        with zipfile.ZipFile(cache / f"{VERSION}.zip", "w") as archive:
            archive.writestr(f"{MODULE}@{VERSION}/{filename}", content)

    def test_exact_cache_copy_and_provenance(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root)
            output = root / "result"
            report = inventory(f"\tdep\t{MODULE}\t{VERSION}\t{H1}", f"{MODULE} {VERSION} {H1}", root, output)
            self.assertFalse(report["failures"])
            note = report["modules"][0]["notices"][0]
            self.assertEqual(note["module_archive_path"], "LICENSE.txt")
            self.assertEqual(note["sha256"], hashlib.sha256(BODY).hexdigest())
            self.assertEqual((output / note["review_only_temporary_file"]).read_bytes(), BODY)

    def test_tampered_archive_and_unproven_pin(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root, content=b"changed")
            binary = f"dep {MODULE} {VERSION} {H1}"
            report = inventory(binary, f"{MODULE} {VERSION} {H1}", root, root / "different")
            self.assertIn("recomputed module archive hash", report["failures"][0]["issue"])
            report = inventory(binary, "", root, root / "unproven")
            self.assertIn("pinned upstream go.sum", report["failures"][0]["issue"])

    def test_replacements_require_explicit_identity(self):
        linked = linked_modules(f"dep example.com/original v0.1.0\n=> {MODULE} {VERSION} {H1}")
        self.assertEqual(linked, [("example.com/original", "v0.1.0", MODULE, VERSION, H1)])
        with self.assertRaises(ValueError):
            linked_modules("dep example.com/original v0.1.0\n=> ../local")


if __name__ == "__main__":
    unittest.main()
