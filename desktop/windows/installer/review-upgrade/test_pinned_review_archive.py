import hashlib
import pathlib
import tempfile
import unittest
import zipfile

from pinned_review_archive import extract_verified, SETUP, MANIFEST


class PriorReviewArchive(unittest.TestCase):
    def archive(self, root, items):
        path = root / "prior.zip"
        with zipfile.ZipFile(path, "w") as archive:
            for name, body in items:
                archive.writestr(name, body)
        return path, hashlib.sha256(path.read_bytes()).hexdigest()

    def fixture(self):
        installer = b"synthetic prior installer bytes"
        line = f"{hashlib.sha256(installer).hexdigest()}  {SETUP}\n".encode()
        return installer, line

    def test_exact_pins_extract_single_expected_executable_and_manifest(self):
        with tempfile.TemporaryDirectory() as work:
            root = pathlib.Path(work)
            installer, line = self.fixture()
            path, expected = self.archive(root, [(SETUP, installer), (MANIFEST, line)])
            actual = extract_verified(path, expected, root / "verified")
            self.assertEqual(actual.read_bytes(), installer)

    def test_wrong_archive_hash_refuses_without_output(self):
        with tempfile.TemporaryDirectory() as work:
            root = pathlib.Path(work)
            installer, line = self.fixture()
            path, _ = self.archive(root, [(SETUP, installer), (MANIFEST, line)])
            with self.assertRaises(ValueError):
                extract_verified(path, "0" * 64, root / "verified")
            self.assertFalse((root / "verified").exists())

    def test_extra_or_non_exact_payload_rejected(self):
        with tempfile.TemporaryDirectory() as work:
            root = pathlib.Path(work)
            installer, line = self.fixture()
            path, expected = self.archive(root, [(SETUP, installer), (MANIFEST, line), ("../unsafe.exe", b"no")])
            with self.assertRaises(ValueError):
                extract_verified(path, expected, root / "verified")
            path, expected = self.archive(root, [(SETUP, b"wrong"), (MANIFEST, line)])
            with self.assertRaises(ValueError):
                extract_verified(path, expected, root / "verified")
            self.assertFalse((root / "verified").exists())


if __name__ == "__main__":
    unittest.main()
