"""Host tests for the disposable native instrumentation driver."""
import importlib.util
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

ROOT = Path(__file__).resolve().parents[1]
APP = "app.noraproxy"


class RefreshEmulatorSequenceTest(unittest.TestCase):
    def setUp(self):
        stub = types.ModuleType("nora_ui_smoke")
        stub.APP = APP
        for name in ("adb", "decline_reports", "find", "install", "launch", "screen"):
            setattr(stub, name, Mock())
        from scripts import nora_refresh_fixture
        spec = importlib.util.spec_from_file_location("nora_refresh_driver_test", ROOT / "scripts/nora_refresh_emulator_qa.py")
        self.driver = importlib.util.module_from_spec(spec)
        # Match the actual script's real helper import without connecting ADB.
        stub.find_any = Mock()
        stub.screen_tree = Mock()
        with patch.dict(sys.modules, {"nora_ui_smoke": stub, "nora_refresh_fixture": nora_refresh_fixture}):
            spec.loader.exec_module(self.driver)

    def test_native_instrumentation_failure_is_never_ignored(self):
        self.driver.adb.return_value = "FAILURES!!! Tests run: 1, Failures: 1"
        with self.assertRaisesRegex(AssertionError, "exerciseLiveRefresh"):
            self.driver.run_instrumentation("test/runner", "exerciseLiveRefresh", 39081)

    def test_driver_requires_both_actual_closed_requests(self):
        for counts in ((1, 1), (2, 1), (3, 2)):
            with self.subTest(counts=counts), self.assertRaises(AssertionError):
                self.driver.verify_completed_fixture(Mock(counts=counts))
        with self.assertRaisesRegex(AssertionError, "ping"):
            self.driver.verify_completed_fixture(Mock(counts=(2, 2), ping_connections=0))
        self.driver.verify_completed_fixture(Mock(counts=(2, 2), ping_connections=1))

    def test_driver_runs_a_fresh_native_ui_instrumentation_after_seed(self):
        self.driver.adb.return_value = "OK (1 test)"
        self.driver.run_instrumentation("test/runner", "exerciseLiveRefresh", 39081)
        argv = self.driver.adb.call_args.args
        self.assertIn("com.v2ray.ang.ui.main.NoraRefreshFixtureTest#exerciseLiveRefresh", argv)
        self.assertIn("39081", argv)
        self.assertIn("-w", argv)


if __name__ == "__main__":
    unittest.main()
