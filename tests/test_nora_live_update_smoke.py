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
    ["adb", "capture", "decline_reports", "find", "launch", "reveal_setting", "screen", "screen_tree"]))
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
        tree.find("node").set("text", "نسخهٔ آزمایشی نورا منتشر شد: ۰٫۴٫۱-beta٫۱")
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
          <node package="app.noraproxy" text="نسخهٔ آزمایشی نورا منتشر شد: ۰٫۴٫۱-beta٫۲"/>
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

class CurrentPublicProofTest(unittest.TestCase):
    def tree(self, body):
        from xml.etree import ElementTree as ET
        return ET.fromstring("<hierarchy>" + body + "</hierarchy>")

    def test_exact_public_lanes(self):
        self.assertEqual(smoke.public_lane("full"), (
            "51cd5f155bdec3cf673d6a382934ca5f0df14279474a67298889f06fd118500b",
            "cb4df73e7b04780b8c0c7337f6e1d938fefdcd5c865691cee280847b8f85d834"))
        self.assertEqual(smoke.public_lane("lite"), (
            "1bd874f1e49107190572b33697ab77ed581e05c64d04e0c8553c7daf5df7f228",
            "58a2bc5ce102c5389ef60ec385351ce21fb0df9590aea8b481dbbf4c2fc2354b"))
        with self.assertRaises(ValueError):
            smoke.public_lane("other")

    def test_stable_requires_actual_successful_no_newer_release(self):
        self.assertFalse(smoke.stable_feed_confirmed(self.tree('<node package="app.noraproxy" text="بررسی نسخه جدید..."/>')))
        self.assertFalse(smoke.stable_feed_confirmed(self.tree('<node package="app.noraproxy" text="بررسی ناموفق: HTTP 503"/>')))
        correct = '<node package="app.noraproxy" text="نسخهٔ جدیدتری در کانال انتخاب‌شده موجود نیست."/>'
        self.assertTrue(smoke.stable_feed_confirmed(self.tree(correct)))
        with self.assertRaisesRegex(AssertionError, "beta_offered_before_opt_in"):
            smoke.stable_feed_confirmed(self.tree(correct+'<node package="app.noraproxy" text="نسخهٔ آزمایشی نورا منتشر شد: ۰٫۴٫۱-beta٫۱"/>'))

    def test_no_os_confirmation_before_explicit_continue(self):
        with self.assertRaisesRegex(AssertionError, "installer_opened_before_continue"):
            smoke.pending_continue(self.tree('<node package="com.android.packageinstaller" text="Update" enabled="true"/>'))
        node = smoke.pending_continue(self.tree('<node package="app.noraproxy" text="ادامهٔ نصب در اندروید" bounds="[10,40][210,110]" enabled="true" clickable="true"/>'))
        self.assertIsNotNone(node)

    def test_checkable_switch_child_is_actual_evidence_not_merged_title(self):
        tree = self.tree('''<node package="app.noraproxy" enabled="true" bounds="[10,40][210,110]"
          content-desc="دریافت نسخههای آزمایشی (بتا)"><node package="app.noraproxy" class="android.widget.Switch"
          enabled="true" checkable="true" checked="true" bounds="[150,40][210,110]"/></node>''')
        self.assertIs(smoke.beta_checked_state(tree), True)
        tree.find(".//node[@class='android.widget.Switch']").set("checked", "false")
        self.assertIs(smoke.beta_checked_state(tree), False)
        tree.find(".//node[@class='android.widget.Switch']").set("checkable", "false")
        self.assertIsNone(smoke.beta_checked_state(tree))

    def test_explicit_new_updater_summary_proves_state_only_inside_actual_row(self):
        tree = self.tree('''<node package="app.noraproxy" enabled="true" bounds="[10,40][210,110]"
            content-desc="دریافت نسخههای آزمایشی (بتا)">
            <node package="app.noraproxy" text="دریافت بتا روشن است؛ نصب با تأیید شما."/>
            </node>''')
        self.assertIs(smoke.beta_checked_state(tree), True)
        tree.find(".//node[@text]").set("text", "دریافت بتا خاموش است؛ فقط نسخهٔ پایدار.")
        self.assertIs(smoke.beta_checked_state(tree), False)
        from xml.etree import ElementTree as ET
        tree.find("node").append(ET.fromstring('<node package="app.noraproxy" class="android.widget.Switch" enabled="true" checkable="true" checked="true"/>'))
        self.assertIsNone(smoke.beta_checked_state(tree))
        unrelated = self.tree('''<node package="app.noraproxy" enabled="true" bounds="[10,40][210,110]"
            content-desc="دریافت نسخههای آزمایشی (بتا)"/>
            <node package="app.noraproxy" text="دریافت بتا روشن است؛ نصب با تأیید شما." bounds="[10,500][210,550]"/>''')
        self.assertIsNone(smoke.beta_checked_state(unrelated))

    def test_version_match_never_accepts_beta_prefix(self):
        self.assertFalse(smoke.exact_beta_offer(self.tree(
            '<node package="app.noraproxy" text="نسخهٔ آزمایشی نورا منتشر شد: ۰٫۴٫۱-beta٫۱۰"/>')))
        self.assertTrue(smoke.exact_beta_offer(self.tree(
            '<node package="app.noraproxy" content-desc="نسخهٔ آزمایشی نورا منتشر شد: ۰٫۴٫۱-beta٫۱"/>')))

    def test_successful_official_mirror_has_distinct_evidence(self):
        off = self.tree('<node package="app.noraproxy" text="نسخهٔ جدیدتری در فهرست رسمی پشتیبان یافت نشد؛ بررسی مستقیم GitHub ناموفق بود."/>')
        self.assertTrue(smoke.stable_feed_confirmed(off))
        self.assertEqual(smoke.offered_state(off), "mirror,no_matching_release")
        self.assertEqual(smoke.offered_state(self.tree(
            '<node package="app.noraproxy" text="نسخه جدید از فهرست رسمی پشتیبان آماده دانلود است."/>')), "mirror")

    def test_post_update_notice_requires_current_version_and_no_history_controls(self):
        title = '<node package="app.noraproxy" text="تغییرات نسخهٔ جدید"/>'
        current = '<node package="app.noraproxy" text="نسخهٔ ۰٫۴٫۱-beta٫۳"/>'
        confirm = '<node package="app.noraproxy" text="متوجه شدم" enabled="true" bounds="[10,40][210,110]"/>'
        self.assertIsNotNone(smoke.current_release_notice(self.tree(title+current+confirm), "0.4.1-beta.3"))
        self.assertIsNone(smoke.current_release_notice(self.tree(current+confirm), "0.4.1-beta.3"))
        for older in ('<node package="app.noraproxy" text="نسخهٔ ۰٫۴٫۱-beta٫۲"/>',
                      '<node package="app.noraproxy" text="همهٔ نسخه‌ها"/>',
                      '<node package="app.noraproxy" text="جست‌وجوی نسخه یا قابلیت"/>'):
            with self.assertRaises(AssertionError):
                smoke.current_release_notice(self.tree(title+current+older+confirm), "0.4.1-beta.3")
        with self.assertRaises(AssertionError):
            smoke.current_release_notice(self.tree(title+'<node package="app.noraproxy" text="نسخهٔ ۰٫۴٫۱-beta٫۳۰"/>'+confirm), "0.4.1-beta.3")

    def test_sibling_summary_within_same_immediate_toggle_row_is_evidence(self):
        tree = self.tree('''<node package="app.noraproxy" enabled="true" clickable="true" bounds="[10,40][210,130]">
          <node package="app.noraproxy" enabled="true" text="دریافت نسخههای آزمایشی (بتا)" bounds="[10,40][140,75]"/>
          <node package="app.noraproxy" enabled="true" text="دریافت بتا خاموش است؛ فقط نسخهٔ پایدار." bounds="[10,80][140,125]"/>
          </node>''')
        self.assertIs(smoke.beta_checked_state(tree), False)
        tree.find(".//node[@text='دریافت بتا خاموش است؛ فقط نسخهٔ پایدار.']").set("bounds", "[10,500][140,550]")
        self.assertIsNone(smoke.beta_checked_state(tree))

    def test_post_install_open_retry_only_on_observed_launcher_before_any_app_ui(self):
        launcher = self.tree('<node package="com.google.android.apps.nexuslauncher"/>')
        installer = self.tree('<node package="com.google.android.packageinstaller"/>')
        app = self.tree('<node package="app.noraproxy" text="افزودن اشتراک"/>')
        tracker = smoke.PostInstallOpen()
        self.assertFalse(tracker.retry(installer))
        self.assertTrue(tracker.retry(launcher))
        self.assertFalse(tracker.retry(launcher))
        tracker = smoke.PostInstallOpen()
        self.assertFalse(tracker.retry(app))
        self.assertFalse(tracker.retry(launcher))
        tracker = smoke.PostInstallOpen()
        self.assertFalse(tracker.retry(self.tree('<node package="com.android.settings"/><node package="com.android.launcher3"/>')))

    def test_conflicting_switches_are_not_proof(self):
        tree = self.tree('''<node package="app.noraproxy" enabled="true" bounds="[10,40][210,110]"
          content-desc="دریافت نسخههای آزمایشی (بتا)"><node package="app.noraproxy" class="android.widget.Switch"
          enabled="true" checkable="true" checked="true" bounds="[150,40][210,110]"/>
          <node package="app.noraproxy" class="android.widget.Switch"
          enabled="true" checkable="true" checked="false" bounds="[150,40][210,110]"/></node>''')
        self.assertIsNone(smoke.beta_checked_state(tree))

class BetaToBetaStableFeedTest(unittest.TestCase):
    def test_existing_beta_can_observe_exact_current_stable_before_opt_in(self):
        from xml.etree import ElementTree as ET
        def tree(label, package='app.noraproxy'):
            root = ET.Element('hierarchy'); ET.SubElement(root, 'node', package=package, text=label)
            return root
        with patch.object(smoke, 'NEW', '0.4.2-beta.1'):
            self.assertTrue(smoke.stable_feed_confirmed(tree('نسخهٔ جدید نورا منتشر شد: ۰٫۴٫۱'), '0.4.1'))
            for label in ('نسخهٔ جدید نورا منتشر شد: ۰٫۴٫۱۰', 'نسخهٔ جدیدتری در کانال انتخاب‌شده موجود نیست.', 'بررسی ناموفق: HTTP 503'):
                self.assertFalse(smoke.stable_feed_confirmed(tree(label), '0.4.1'))
            self.assertFalse(smoke.stable_feed_confirmed(tree('نسخهٔ جدید نورا منتشر شد: ۰٫۴٫۱', 'other'), '0.4.1'))
            with self.assertRaisesRegex(AssertionError, 'beta_offered_before_opt_in'):
                smoke.stable_feed_confirmed(tree('نسخهٔ آزمایشی نورا منتشر شد: ۰٫۴٫۲-beta٫۱'), '0.4.1')
