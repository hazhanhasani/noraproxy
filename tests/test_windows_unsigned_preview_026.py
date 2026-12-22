import hashlib
import io
import unittest
from unittest.mock import patch

from scripts import publish_windows_unsigned_preview_026 as release


class FixtureFile:
    def __init__(self, name, data):
        self.name, self.data = name, data

    def open(self, mode):
        assert mode == "rb"
        return io.BytesIO(self.data)

    def is_file(self):
        return True

    def is_symlink(self):
        return False

    def stat(self):
        return type("Stat", (), {"st_size": len(self.data)})

    def read_bytes(self):
        return self.data


class FixtureDir(dict):
    def iterdir(self):
        return iter(self.values())

    def __truediv__(self, name):
        return self[name]


class UnsignedPreviewTests(unittest.TestCase):
    def test_exact_sha_file_inventory(self):
        files = FixtureDir()
        expected = []
        for name in release.FILES:
            value = name.encode()
            digest = hashlib.sha256(value).hexdigest()
            expected.append(digest)
            files[name] = FixtureFile(name, value)
            files[name + ".sha256"] = FixtureFile(name + ".sha256", f"{digest}  {name}\n".encode())
        release.verify_files(files, expected)
        with self.assertRaises(ValueError):
            release.verify_files(files, list(reversed(expected)))
        files["foreign.exe"] = FixtureFile("foreign.exe", b"no")
        with self.assertRaises(ValueError):
            release.verify_files(files, expected)

    def test_existing_draft_prevents_any_tag_creation(self):
        with patch.object(release, "verify_files"), patch.object(release, "gh",
                return_value='[[{"tag_name":"windows-preview-v0.2.6","draft":true}]]') as gh:
            with self.assertRaises(ValueError):
                release.publish(None, (), "a" * 40)
            self.assertEqual(gh.call_count, 1)

    def test_existing_tag_blocks_draft_even_without_existing_release(self):
        with patch.object(release, "verify_files"), patch.object(release, "validate_releases"), patch.object(release, "gh",
                side_effect=['[]', '[{"ref":"refs/tags/windows-preview-v0.2.6"}]']) as gh:
            with self.assertRaises(ValueError):
                release.publish(None, (), "a" * 40)
            self.assertEqual(gh.call_count, 2)

    def test_dispatch_cannot_default_to_publication(self):
        with patch.dict(release.os.environ, {}, clear=True), patch.object(release, "publish") as publish:
            with self.assertRaises(ValueError):
                release.main()
            publish.assert_not_called()


if __name__ == "__main__":
    unittest.main()
