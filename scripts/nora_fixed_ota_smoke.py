"""Nonpublishing, trusted Android 15/16 acceptance for the real fixed updater UI."""
import argparse
import os
from pathlib import Path
import re
import sys
import time

import nora_live_update_smoke as live
import nora_signed_current_upgrade as signed

OLD = "0.3.4-dev"
OLD_CODE = 4000253
NEW_CODE = 4000255
CONTINUE = "ادامهٔ نصب در اندروید"
INSTALL = "نصب به‌روزرسانی"


def verify_fixture_identity(version, version_code, actual_hash, expected_hash, revision, approved_revision):
    assert re.fullmatch(r"[a-f0-9]{40}", approved_revision or ""), "invalid_approved_revision"
    assert revision == approved_revision, "wrong_fixture_source_revision"
    assert version == OLD and version_code == OLD_CODE, "wrong_fixture_build_identity"
    assert re.fullmatch(r"[a-f0-9]{64}", expected_hash) and actual_hash == expected_hash \
        and actual_hash != live.BASELINE, "wrong_or_public_fixture_bytes"


def continue_button(root):
    assert live.update_confirmation(root) is None, "unsolicited_os_confirmation"
    return live.update_control(root, CONTINUE)


def identity_and_code():
    version, first, uid = live.identity()
    dump = live.adb("shell", "dumpsys", "package", live.APP)
    entries = re.findall(r"^\s*versionCode=(\d+)\b", dump, re.M)
    assert entries, "missing_package_version_code"
    return version, int(entries[0]), first, uid


def main(args):
    assert os.environ.get("GITHUB_REPOSITORY") == "hazhanhasani/noraproxy", "wrong_repository"
    assert os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted", "not_hosted_disposable"
    assert live.adb("shell", "getprop", "ro.kernel.qemu") == "1", "not_emulator"
    assert live.adb("shell", "getprop", "ro.build.version.sdk") in {"35", "36"}, "not_android_15_or_16"
    assert f"package:{live.APP}" not in live.adb("shell", "pm", "list", "packages").splitlines(), "not_disposable"
    assert signed.signer(args.apksigner, args.fixture) == signed.EXPECTED_CERT
    assert signed.native_abis(args.fixture) == {"x86_64"}, "not_native_x86_64_lite"
    # The protected builder passes the exact source SHA and fixture SHA; no tag,
    # URL, manifest or signer can be selected in the app.
    digest = live.span_hash(args.fixture)
    assert re.fullmatch(r"[a-f0-9]{64}", args.fixture_sha256) and digest == args.fixture_sha256
    assert digest != live.BASELINE, "public_legacy_apk_cannot_verify_fixed_source"
    assert os.environ.get("GITHUB_SHA") == args.source_sha, "wrong_fixed_build_source"
    assert re.fullmatch(r"[a-f0-9]{40}", args.source_sha), "invalid_fixed_build_source"

    # Sole adb install; all successor download/staging/consents are real user UI.
    assert "Success" in live.adb("install", "--no-incremental", str(args.fixture)), "fixture_install_failed"
    before = identity_and_code()
    verify_fixture_identity(before[0], before[1], live.installed_digest(), args.fixture_sha256,
                            os.environ["GITHUB_SHA"], args.source_sha)
    assert not live.source_permission_allowed(), "install_source_preapproved"
    live.adb("shell", "pm", "grant", live.APP, "android.permission.POST_NOTIFICATIONS")
    live.launch()
    live.go_to_settings()
    live.reveal_setting("به‌روزرسانی برنامه")
    live.find("نسخه و به‌روزرسانی")
    opt = live.until("opt_in_switch", live.beta_switch_ui)
    if opt.get("checkable") == "true":
        assert opt.get("checked") == "false", "beta_on_by_default"
    assert not live.exact_beta_offer(live.screen_tree()), "beta_offered_before_opt_in"
    live.tap(opt)
    live.await_exact_beta()
    live.tap(live.app_control("دانلود نسخهٔ جدید", "update_download_button"))
    live.tap(live.app_control(INSTALL, "download_or_validation", 260))

    def permission_screen(root):
        assert live.update_confirmation(root) is None, "unsolicited_os_confirmation"
        items = live.nodes_matching(root, {"com.android.settings"}, {"Allow from this source"})
        return items[0] if items else None

    source_switch = live.until("fresh_android_source_permission_screen", permission_screen)
    assert not live.source_permission_allowed(), "install_source_preapproved"
    live.tap(source_switch)
    live.until("source_permission_not_enabled", lambda _: live.source_permission_allowed(), 20)
    live.adb("shell", "input", "keyevent", "KEYCODE_BACK")
    live.tap(live.app_control(INSTALL, "stage_after_source_permission"))
    button = live.until("nora_visible_continue", continue_button, 100)
    assert identity_and_code() == before and live.installed_digest() == digest, "installed_before_user_approval"
    # Confirm the busy state actually settles into the in-app button without a
    # delayed background Activity appearing before the user chooses Continue.
    time.sleep(2)
    button = continue_button(live.screen_tree())
    assert button is not None, "continue_no_longer_visible"
    live.tap(button)
    system = live.until("android_confirmation_after_continue", live.update_confirmation)
    assert identity_and_code() == before, "installed_before_android_positive_action"
    live.tap(system)

    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        after = identity_and_code()
        if after[0] == live.NEW:
            assert after[1] == NEW_CODE and after[2:] == before[2:], "changed_install_identity_or_wrong_code"
            assert live.installed_digest() == live.EXPECTED, "wrong_successor_installed_bytes"
            print("Fixed signed updater passed fresh Android source permission, visible Nora Continue, "
                  "and separate Android approval; exact public successor bytes and original UID/install time confirmed.")
            return
        if reason := live.known_error(live.screen_tree()):
            raise AssertionError("post_confirmation:" + reason)
        time.sleep(2)
    raise AssertionError("post_confirmation:version_did_not_change")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixture", type=Path, required=True)
    parser.add_argument("--fixture-sha256", required=True)
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--apksigner", type=Path, required=True)
    args = parser.parse_args()
    try:
        main(args)
    except AssertionError as error:
        print(f"Fixed OTA acceptance stopped: {error}")
        print("Allowlisted installer diagnostics:", live.safe_installer_diagnostic() or "none")
        sys.exit(1)
    except Exception as error:
        print("Fixed OTA acceptance stopped:", type(error).__name__)
        sys.exit(1)
