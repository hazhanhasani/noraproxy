"""Offline sequencing tests for the signed Android emulator acceptance helper."""
import importlib.util
import os
from pathlib import Path
import sys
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


if __name__ == "__main__":
    unittest.main()
