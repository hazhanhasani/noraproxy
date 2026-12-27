"""Exercise the hosted test's public package output parsing without importing ADB side effects."""
import importlib.util
from pathlib import Path
from unittest.mock import patch
from types import SimpleNamespace
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "scripts/nora_live_update_smoke.py"
spec = importlib.util.spec_from_file_location("nora_live_update_smoke", SOURCE)
smoke = importlib.util.module_from_spec(spec)
adb_stub = SimpleNamespace(APP="app.noraproxy", **dict.fromkeys(
    ["adb", "decline_reports", "find", "launch", "reveal_setting", "screen", "screen_tree"]))
with patch.dict("sys.modules", {"nora_ui_smoke": adb_stub}):
    spec.loader.exec_module(smoke)


class PackageIdentityTest(unittest.TestCase):
    def test_api35_dump_needs_no_legacy_userid_field(self):
        dump = """Packages:
          Package [app.noraproxy]:
            appId=10257
            versionName=0.3.4
            User 0: installed=true
              firstInstallTime=2026-12-21 21:40:00
        """
        self.assertEqual(smoke.parse_identity(dump,
            "package:app.noraproxy.themeqa uid:10258\npackage:app.noraproxy uid:10257"),
            ("0.3.4", "2026-12-21 21:40:00", "10257"))

    def test_rejects_missing_or_ambiguous_package_identity(self):
        for packages in (
            "package:app.noraproxy.themeqa uid:10258",
            "package:app.noraproxy uid:10257\npackage:app.noraproxy uid:10258",
        ):
            with self.assertRaisesRegex(AssertionError, "^package_uid_missing_or_ambiguous$"):
                smoke.parse_identity("versionName=0.3.4\nfirstInstallTime=now", packages)

    def test_baseline_permission_disposition_does_not_touch_install_permissions(self):
        from xml.etree import ElementTree as ET
        tree = ET.fromstring('''<hierarchy>
          <node package="com.android.permissioncontroller" text="Allow NoraProxy to send you notifications?"/>
          <node package="com.android.permissioncontroller" resource-id="com.android.permissioncontroller:id/permission_deny_button"/>
        </hierarchy>''')
        self.assertIn("permission_deny_button", smoke.first_run_action(tree).get("resource-id"))
        tree.find("node").set("text", "Allow apps to install unknown apps?")
        self.assertIsNone(smoke.first_run_action(tree))
        self.assertEqual(smoke.startup_landmarks(tree), "system_permission")

    def test_compose_merged_settings_label(self):
        from xml.etree import ElementTree as ET
        tree = ET.fromstring('''<hierarchy><node package="app.noraproxy" content-desc="تنظیمات, برگه ۴ از ۴"/></hierarchy>''')
        self.assertIsNotNone(smoke.settings_target(tree))
        self.assertEqual(smoke.startup_landmarks(tree), "app_visible,settings_label")

    def test_digest_hashes_only_the_real_single_android_base_apk(self):
        path = "/data/app/~~abc==/app.noraproxy-QrQR2-456==/base.apk"
        digest = "a" * 64
        with patch.object(smoke, "adb", side_effect=[f"package:{path}", f"{digest}  {path}"]) as adb:
            self.assertEqual(smoke.installed_digest(), digest)
            self.assertEqual(adb.call_args.args, ("exec-out", "sha256sum", path))
        for failure in ("package:/system/base.apk", f"package:{path}\npackage:/data/app/split.apk"):
            with patch.object(smoke, "adb", return_value=failure):
                with self.assertRaisesRegex(AssertionError, "^unexpected_installed_app_path"):
                    smoke.installed_digest()

    def test_signed_app_can_expose_toggle_as_a_merged_row_without_checked_semantics(self):
        from xml.etree import ElementTree as ET
        tree = ET.fromstring('''<hierarchy>
          <node package="app.noraproxy" enabled="true" clickable="true" bounds="[10,40][210,110]"
                content-desc="دریافت نسخههای آزمایشی (بتا), توضیح"/>
        </hierarchy>''')
        self.assertIsNotNone(smoke.beta_switch_ui(tree))
        self.assertFalse(smoke.exact_beta_offer(tree))
        tree.find("node").set("text", "نسخهٔ آزمایشی نورا منتشر شد: ۰٫۳٫۵-beta٫۱")
        self.assertTrue(smoke.exact_beta_offer(tree))

    def test_updater_control_normalizes_persian_and_chooses_app_scroller(self):
        from xml.etree import ElementTree as ET
        tree = ET.fromstring('''<hierarchy>
          <node package="app.noraproxy" bounds="[0,0][440,880]"/>
          <node package="app.noraproxy" bounds="[9,140][431,710]" scrollable="true"/>
          <node package="app.noraproxy" bounds="[9,680][431,710]" enabled="true"
                content-desc="دانلود نسخه جدید، دکمه"/>
        </hierarchy>''')
        self.assertIsNotNone(smoke.update_control(tree, "دانلود نسخه جدید"))
        self.assertIsNone(smoke.update_control(tree, "نصب به‌روزرسانی"))
        x, start, x2, end, _ = smoke.update_view_scroll(tree)
        self.assertEqual(x, x2)
        self.assertTrue(140 < int(end) < int(start) < 710)

    def test_installer_fallback_requires_real_os_update_confirmation(self):
        from xml.etree import ElementTree as ET
        tree = ET.fromstring('''<hierarchy>
          <node package="com.google.android.packageinstaller" text="Do you want to update this app?"/>
          <node package="com.google.android.packageinstaller" resource-id="android:id/button1" enabled="true" text="Continue"/>
        </hierarchy>''')
        self.assertIsNotNone(smoke.update_confirmation(tree))
        tree.find("node").set("text", "Allow other apps to install unknown apps?")
        self.assertIsNone(smoke.update_confirmation(tree))
        self.assertEqual(smoke.handoff_landmarks(tree), "google_installer")

    def test_outage_and_other_version_diagnostics_only_contain_fixed_states(self):
        from xml.etree import ElementTree as ET
        tree = ET.fromstring('''<hierarchy>
          <node package="app.noraproxy" text="بررسی ناموفق: (HTTP 429), do not log me"/>
          <node package="app.noraproxy" text="نسخهٔ آزمایشی نورا منتشر شد: ۰٫۳٫۵-beta٫۲"/>
        </hierarchy>''')
        self.assertEqual(smoke.offered_state(tree), "check_failed,different_beta,http_429")

    def test_installer_diagnostics_redact_intents_and_expose_only_owned_session_markers(self):
        logs = """ActivityTaskManager: BAL_BLOCK original creator app.noraproxy and private intent contents
NoraProxyInstall: failure status=4 INSTALL_FAILED_INVALID_APK expensive path
ActivityTaskManager: BAL_BLOCK another.app ignore"""
        dump = """Active install sessions:
          Session 332:
            installerPackageName=app.noraproxy
            mCommitted=true
            mSealed=true
            stageDir=/data/app/private/value
        """
        self.assertEqual(smoke.installer_diagnostic_categories(logs, dump),
                         "INSTALL_FAILED_INVALID_APK nora_callback_background_launch_block "
                         "nora_packageinstaller_session_committed nora_packageinstaller_session_present "
                         "nora_packageinstaller_session_sealed status=4")
        self.assertEqual(smoke.installer_diagnostic_categories("", dump.replace("app.noraproxy", "app.noraproxy.foreign")), "")
