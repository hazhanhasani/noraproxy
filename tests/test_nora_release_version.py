import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

from nora_release_version import next_version, parts, validate_release
import nora_release_version as policy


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

    def test_android_beta_is_newer_and_explicitly_channel_matched(self):
        cases = [
            ("v0.4.0-beta.1", "beta", ["v0.3.9", "v0.3.5-beta.1"], True),
            ("v0.4.0-beta.1", "stable", ["v0.3.9"], False),
            ("v0.4.0", "beta", ["v0.3.9"], False),
            ("v0.4.0-beta.1", "beta", ["v0.4.0-beta.2"], False),
            ("v0.4.0-beta.2", "beta", ["v0.4.0"], False),
            ("v0.4.0-beta.10", "beta", ["v0.4.0-beta.9"], True),
            ("v0.4.0-beta.01", "beta", [], False),
            ("v0.4.0", "stable", ["v0.4.0-beta.10"], True),
            ("v0.4.0", "stable", ["v0.4.1-beta.1"], False),
        ]
        for tag, channel, published, valid in cases:
            with self.subTest(tag=tag, channel=channel, published=published):
                if valid:
                    policy.validate_android_release(tag, channel, published)
                else:
                    with self.assertRaises(ValueError):
                        policy.validate_android_release(tag, channel, published)

    def test_native_release_workflow_requires_explicit_beta_channel(self):
        root = Path(__file__).resolve().parents[1]
        workflow = (root / ".github/workflows/native-vpn.yml").read_text(encoding="utf-8")
        signed = (root / ".github/workflows/android-signed-upgrade.yml").read_text(encoding="utf-8")
        self.assertIn("release_channel:", workflow)
        self.assertIn('validate-android "$NORA_TAG" --channel "$RELEASE_CHANNEL"', workflow)
        self.assertIn('release_flags=(--prerelease --latest=false)', workflow)
        self.assertIn("inputs.release_channel == 'stable' && inputs.notify_telegram == true", workflow)
        self.assertIn('(-beta[.][1-9][0-9]{0,8})?', signed)
        self.assertIn("needs: [build-native-vpn, signed-upgrade]", workflow)
