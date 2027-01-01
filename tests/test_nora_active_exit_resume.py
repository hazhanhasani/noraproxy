"""Verify HOME/resume sequencing without restarting or masking actual app failures."""
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("resume", Path(__file__).resolve().parents[1] / "scripts/nora_active_exit_resume.py")
try:
    module = importlib.util.module_from_spec(spec); spec.loader.exec_module(module)
except FileNotFoundError:
    module = None

APP = "app.noraproxy/com.v2ray.ang.ui.mobile.main.MainActivity"
HOME = "com.google.android.apps.nexuslauncher/.NexusLauncherActivity"

class ResumeTest(unittest.TestCase):
    def setUp(self):
        self.assertIsNotNone(module, "strict same-process foreground transition helper missing")

    def exercise(self, states, pids=None):
        state = iter(states)
        actions = []
        pids = iter(pids) if pids is not None else None
        def pid():
            return next(pids) if pids is not None else ("101", "102")
        module.resume_existing(lambda: next(state), pid, lambda: actions.append("home"),
                               lambda: actions.append("launch"), lambda: None, pause=lambda: None,
                               observations=3)
        return actions

    def test_waits_until_home_really_visible_before_starting(self):
        self.assertEqual(self.exercise([APP, APP, HOME, HOME, APP]), ["home", "launch"])

    def test_retries_normal_launch_only_before_app_was_visible(self):
        self.assertEqual(self.exercise([APP, HOME, HOME, HOME, HOME, HOME, APP]),
                         ["home", "launch", "launch"])

    def test_never_masks_process_restart_or_foreign_activity(self):
        with self.assertRaisesRegex(AssertionError, "process"):
            self.exercise([APP, HOME], [("101","102"), ("201","102")])
        with self.assertRaisesRegex(AssertionError, "foreground"):
            self.exercise([APP, HOME, HOME, "com.other/.Page"])
