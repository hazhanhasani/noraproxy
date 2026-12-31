"""Offline sequencing tests for the signed Android emulator acceptance helper."""
import importlib.util
import os
from pathlib import Path
import sys
import tempfile
import types
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
SEED_CTA = "افزودن اشتراک"
LOCATION = "انتخاب لوکیشن"


def fixture():
    labels = [SEED_CTA]
    actions = []
    imported = []
    helper = types.ModuleType("nora_ui_smoke")
    helper.APP = "app.noraproxy"
    helper.adb = lambda *args: ""
    helper.decline_reports = lambda: None
    helper.screen = lambda: [(label, None) for label in labels]

    def find(label, tap=False):
        if label not in labels:
            raise AssertionError("Missing control: " + label)
        actions.append((label, tap))
        return helper.screen()

    helper.find = find
    spec = importlib.util.spec_from_file_location("signed_pause_qa", ROOT / "scripts/nora_signed_pause_ui.py")
    mod = importlib.util.module_from_spec(spec)
    with patch.dict(sys.modules, {"nora_ui_smoke": helper}), patch.dict(os.environ, {
        "RUNNER_ENVIRONMENT": "github-hosted", "ANDROID_SERIAL": "emulator-5554",
    }):
        spec.loader.exec_module(mod)

    def simulate_import(payload):
        imported.append(payload)
        labels[:] = [LOCATION, "SSH · "]
        if len(imported) == 2:
            labels.append("OpenVPN · abcdef")

    mod.profile = lambda: "synthetic paused profile"
    mod.share = simulate_import
    return mod, labels, actions, imported


class SignedPauseUiTest(unittest.TestCase):
    def test_seed_waits_for_real_empty_home_then_checks_profiles(self):
        mod, _, actions, imported = fixture()
        with patch.object(sys, "argv", ["fixture", "seed"]):
            mod.run()
        self.assertEqual(actions[0], (SEED_CTA, False))
        self.assertEqual(len(imported), 2)
        self.assertEqual(actions.count((LOCATION, False)), 2)
        self.assertIn((LOCATION, True), actions)

    def test_verify_requires_a_retained_enabled_profile(self):
        mod, labels, _, _ = fixture()
        labels[:] = [LOCATION]
        with patch.object(sys, "argv", ["fixture", "verify"]):
            with self.assertRaisesRegex(AssertionError, "SSH"):
                mod.run()


class SignedUpgradeCertificateTest(unittest.TestCase):
    def setUp(self):
        helper = types.ModuleType("nora_ui_smoke")
        helper.APP = "app.noraproxy"
        helper.adb = helper.find = helper.screen_tree = None
        spec = importlib.util.spec_from_file_location(
            "signed_current", ROOT / "scripts/nora_signed_current_upgrade.py")
        self.module = importlib.util.module_from_spec(spec)
        with patch.dict(sys.modules, {"nora_ui_smoke": helper, "nora_signed_pause_ui": fixture()[0]}):
            spec.loader.exec_module(self.module)

    def test_digest_formats_and_signer_identity(self):
        digest = "248e68eda1329080c3d05252392c585996b014280c4a380411b0cb3e88ee9a8a"
        separated = ":".join(digest[i:i + 2].upper() for i in range(0, 64, 2))
        count = "Number of signers: 1\n"
        modern = "Signer (minSdkVersion=28, maxSdkVersion=35) certificate SHA-256 digest: " + separated
        old = "Signer #1 certificate SHA-256 digest: " + digest
        public = "V2 Signer: certificate SHA-256 digest: " + digest
        for line in (public, modern, old):
            self.assertEqual(self.module.signer_digest(count + line), digest)
        for invalid in ("", count, old, "Number of signers: 2\n" + old,
                        count + old + "\n" + modern, count + old[:-1], count + old[:-1] + "b",
                        count + old.replace("certificate", "public key"), count + public + "\n" + old,
                        count + old.replace("Signer #1", "Source Stamp Signer")):
            with self.assertRaises(AssertionError):
                self.module.signer_digest(invalid)

    def public_lite_signer_lanes(self):
        # Historical predecessors plus the newest public stable/beta: no redundant downloads.
        return tuple(dict.fromkeys(lane for target in ("0.3.4", "0.3.5", "0.3.6", "0.3.7", "0.3.8", "0.3.9")
                                   for lane in self.module.predecessor_lanes(target) if not lane.full))

    def test_public_signer_fixture_covers_legacy_stable_and_beta_lite(self):
        names = [entry.filename for entry in self.public_lite_signer_lanes()]
        self.assertEqual(names, ["NoraLite-0.3.3-x86_64.apk",
                                 "NoraLite-0.3.4-x86_64.apk",
                                 "NoraLite-0.3.5-beta.1-x86_64.apk",
                                 "NoraLite-0.3.5-x86_64.apk",
                                 "NoraLite-0.3.6-x86_64.apk",
                                 "NoraLite-0.3.7-x86_64.apk",
                                 "NoraLite-0.3.8-x86_64.apk"])

    @unittest.skipUnless(os.environ.get("GITHUB_EVENT_NAME") == "pull_request" and
                         os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted" and
                         os.environ.get("ANDROID_SERIAL") == "emulator-5554",
                         "Requires the read-only hosted Android acceptance workflow")
    def test_public_lite_with_real_android_signer(self):
        import subprocess
        root = Path(os.environ["ANDROID_HOME"])
        tool = root / "build-tools/37.0.0/apksigner"
        if not tool.is_file():
            subprocess.run([root / "cmdline-tools/latest/bin/sdkmanager", "--install",
                            "build-tools;37.0.0"], check=True, timeout=180)
        with tempfile.TemporaryDirectory() as work:
            for lane in self.public_lite_signer_lanes():
                with self.subTest(apk=lane.filename):
                    path = Path(work) / lane.filename
                    self.module.download_public(path, lane)
                    self.assertEqual(self.module.native_abis(path), lane.abis)
                    self.assertEqual(self.module.signer(tool, path), self.module.EXPECTED_CERT)



if __name__ == "__main__":
    unittest.main()
