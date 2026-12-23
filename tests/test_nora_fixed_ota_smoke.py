"""Pure failure-mode contracts for the hosted fixed-source Android OTA test."""
import importlib.util
import os
from pathlib import Path
import sys
import types
import unittest
from unittest.mock import patch


class FixedOtaTest(unittest.TestCase):
    def setUp(self):
        spec = importlib.util.spec_from_file_location("fixed", Path(__file__).resolve().parents[1] /
                                                     "scripts/nora_fixed_ota_smoke.py")
        self.module = importlib.util.module_from_spec(spec)
        live = types.ModuleType("nora_live_update_smoke")
        live.BASELINE = "b" * 64
        signer = types.ModuleType("nora_signed_current_upgrade")
        with patch.dict(sys.modules, {"nora_live_update_smoke": live, "nora_signed_current_upgrade": signer}):
            spec.loader.exec_module(self.module)

    def test_exact_fresh_fixture_is_not_public_or_arbitrary(self):
        token = "a" * 40
        self.module.verify_fixture_identity("0.3.4-dev", 4000253, "c" * 64, "c" * 64, token, token)
        for args in (
            ("0.3.4", 4000254, "c" * 64, "c" * 64, token, token),
            ("0.3.4-dev", 4000253, "b" * 64, "b" * 64, token, token),
            ("0.3.4-dev", 4000253, "c" * 64, "d" * 64, token, token),
            ("0.3.4-dev", 4000253, "c" * 64, "c" * 64, token, "e" * 40),
        ):
            with self.assertRaises(AssertionError):
                self.module.verify_fixture_identity(*args)

    def test_pending_requires_foreground_continue_not_unsolicited_os_dialog(self):
        hidden = object()
        visible = object()
        with patch.object(self.module.live, "update_confirmation",
                          lambda obj: obj if obj is hidden else None, create=True), patch.object(
            self.module.live, "update_control", lambda obj, label: obj if obj is visible else None, create=True
        ):
            with self.assertRaisesRegex(AssertionError, "unsolicited_os_confirmation"):
                self.module.continue_button(hidden)
            self.assertIs(self.module.continue_button(visible), visible)
            self.assertIsNone(self.module.continue_button(object()))
