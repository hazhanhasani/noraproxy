import hashlib
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

from scripts.verify_xray_artifact import verify


class XrayArtifactTests(unittest.TestCase):
    def test_correct_cached_and_downloaded_bytes_can_be_reused(self):
        with tempfile.TemporaryDirectory() as tmp:
            artifact = Path(tmp) / "libv2ray.aar"
            with ZipFile(artifact, "w") as archive:
                archive.writestr("classes.jar", b"fixture")
            self.assertIsNone(verify(artifact, hashlib.sha256(artifact.read_bytes()).hexdigest()))

    def test_valid_zip_with_unexpected_bytes_is_not_accepted(self):
        with tempfile.TemporaryDirectory() as tmp:
            artifact = Path(tmp) / "libv2ray.aar"
            with ZipFile(artifact, "w") as archive:
                archive.writestr("classes.jar", b"changed")
            with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
                verify(artifact, "0" * 64)

    def test_matching_hash_alone_does_not_accept_non_zip(self):
        with tempfile.TemporaryDirectory() as tmp:
            artifact = Path(tmp) / "libv2ray.aar"
            artifact.write_bytes(b"not an archive")
            with self.assertRaises(ValueError):
                verify(artifact, hashlib.sha256(artifact.read_bytes()).hexdigest())


if __name__ == "__main__":
    unittest.main()
