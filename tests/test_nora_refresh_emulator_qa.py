"""Host tests for the time-sensitive emulator assertion sequence."""
import importlib.util
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
APP = "app.noraproxy"


class RefreshEmulatorSequenceTest(unittest.TestCase):
    def setUp(self):
        # The real smoke helper is guarded to run only on a disposable Actions
        # emulator. These host tests substitute a fake ADB/UI hierarchy solely
        # to verify the driver sequence; the CI lane still runs the real APK.
        stub = types.ModuleType("nora_ui_smoke")
        stub.APP = APP
        for name in ("adb", "decline_reports", "find", "find_any", "install", "launch", "screen", "screen_tree"):
            setattr(stub, name, Mock())
        from scripts import nora_refresh_fixture
        spec = importlib.util.spec_from_file_location("nora_refresh_driver_test", ROOT / "scripts/nora_refresh_emulator_qa.py")
        self.driver = importlib.util.module_from_spec(spec)
        with patch.dict(sys.modules, {"nora_ui_smoke": stub, "nora_refresh_fixture": nora_refresh_fixture}):
            spec.loader.exec_module(self.driver)

    def test_cancel_consumes_same_visible_hierarchy_without_second_read(self):
        tree = ElementTree.fromstring(f"""
            <hierarchy><node package="{APP}" text="۱۵۶" enabled="true"/>
            <node package="{APP}" text="کشور نامشخص" enabled="true"/>
            <node package="{APP}" text="پینگ" enabled="false" clickable="true"/>
            <node package="{APP}" text="لغو به‌روزرسانی" enabled="true" clickable="true" bounds="[10,20][30,40]"/>
            </hierarchy>""")
        self.driver.screen_tree.side_effect = [tree]
        fixture = Mock(counts=(1, 0))
        fixture.wait_for_aborts.return_value = True
        self.driver.cancel_live_refresh(fixture, 1, self.driver.cached_locations(require_refresh=True))
        self.driver.screen_tree.assert_called_once()
        self.driver.adb.assert_called_once_with("shell", "input", "tap", "20", "30")
        fixture.wait_for_aborts.assert_called_once_with(1, timeout=5)

    def test_already_closed_socket_cannot_count_as_manual_cancel(self):
        fixture = Mock(counts=(1, 1))
        with self.assertRaisesRegex(AssertionError, "before cancellation"):
            self.driver.cancel_live_refresh(fixture, 1, "[10,20][30,40]")
        self.driver.adb.assert_not_called()
        fixture.wait_for_aborts.assert_not_called()

    def test_timeout_status_cannot_count_as_cancellation(self):
        self.driver.find.return_value = [("۱۵۶ کانفیگ", "[0,0][1,1]"), ("دریافت اشتراک ناموفق یا پاسخ خالی بود", "[0,0][1,1]")]
        with self.assertRaisesRegex(AssertionError, "failed instead of cancelling"):
            self.driver.cached_subscription_after_cancel()


if __name__ == "__main__":
    unittest.main()
