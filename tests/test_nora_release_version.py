import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

from nora_release_version import next_version, parts, validate_release


class ReleaseVersionTests(unittest.TestCase):
    def test_rollover_and_legacy_migration(self):
        for previous, expected in (
            ("0.1.8", "0.1.9"), ("0.1.9", "0.2.0"), ("0.9.9", "1.0.0"),
            ("8.9.9", "9.0.0"), ("9.9.9", "10.0.0"), ("0.2.44", "0.3.0"),
            ("0.22.2", "1.0.0"),
        ):
            self.assertEqual(next_version(previous), expected)
            self.assertGreater(parts(expected), parts(previous, legacy=True))

    def test_new_candidates_cannot_have_legacy_digits_or_suffix(self):
        for v in ("0.2.44", "0.10.0", "01.1.2", "0.1.2-dev", "0.1.۲", "0.1.2\n"):
            with self.subTest(v=v), self.assertRaises(ValueError):
                parts(v)

    def test_no_downgrade_and_platforms_independent(self):
        validate_release("v0.3.0", "v", ["v0.2.44", "windows-preview-v9.9.9"])
        validate_release("windows-preview-v0.2.1", "windows-preview-v", ["windows-preview-v0.2.0", "v9.9.9"])
        with self.assertRaises(ValueError):
            validate_release("v0.2.5", "v", ["v0.2.44"])
        with self.assertRaises(ValueError):
            validate_release("windows-preview-v0.2.0", "windows-preview-v", ["windows-preview-v0.2.0"])
