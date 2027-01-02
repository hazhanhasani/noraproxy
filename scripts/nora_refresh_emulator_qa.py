#!/usr/bin/env python3
"""Actual Android UI regression on a fresh Actions emulator and separate test APK.

The native instrument drives real accessibility controls without the idle wait
of shell uiautomator dump. The host fixture independently counts TCP events.
No external service, real configuration, production signing key or user data.
"""
from pathlib import Path
import sys

from nora_refresh_fixture import SlowSubscription
from nora_ui_smoke import APP, adb, decline_reports, find, install, launch, screen


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def run_instrumentation(runner, method, device_port, test_class="NoraRefreshFixtureTest"):
    result = adb("shell", "am", "instrument", "-w", "-e", "class",
                 "com.v2ray.ang.ui.main." + test_class + "#" + method,
                 "-e", "fixturePort", str(device_port), runner)
    # This output comes only from the isolated synthetic fixture and test.
    print(result, flush=True)
    require("OK (1 test)" in result and "FAILURES!!!" not in result,
            method + " did not pass")


def install_runner(test_apk):
    adb("install", str(test_apk))
    runners = [line.split()[0].removeprefix("instrumentation:")
               for line in adb("shell", "pm", "list", "instrumentation").splitlines()
               if line.startswith("instrumentation:") and line.endswith("(target=" + APP + ")")]
    require(len(runners) == 1, "Expected one isolated instrumentation runner")
    return runners[0]


def seed(test_apk, device_port):
    runner = install_runner(test_apk)
    run_instrumentation(runner, "migrateLegacyMuxAndRestoreOldBackup", device_port)
    run_instrumentation(runner, "reviewedMuxProfilesRemainVisibleAndEditorDraftsPreserveInputs", device_port)
    run_instrumentation(runner, "legacyCustomConfigsUseNativeFlatRuntimeWithoutChangingRawStorage", device_port)
    run_instrumentation(runner, "seedDisposableLoopbackSubscription", device_port)
    print("Seeded 156 synthetic loopback profiles in real MMKV using the separate test APK.", flush=True)
    return runner


def verify_completed_fixture(fixture):
    require(fixture.counts == (2, 2), "Expected two actual subscription requests and two closed sockets")
    require(fixture.ping_connections > 0, "Manual ping never reached the synthetic TCP peer")


def prepare_disposable():
    adb("shell", "wm", "size", "1080x2520")
    adb("shell", "wm", "density", "320")
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    install()
    launch()
    decline_reports()
    if any("بدون موقعیت" in label for label, _ in screen()):
        find("بدون موقعیت", tap=True)
    find("افزودن اشتراک")
    adb("shell", "am", "force-stop", APP)


def run_editor(test_apk):
    prepare_disposable()
    runner = install_runner(test_apk)
    try:
        # The port is ignored by the actual editor tests. No network fixture
        # or production endpoint is started in this independent emulator.
        run_instrumentation(runner, "mobileReviewSave", 39081, test_class="NoraMuxEditorUiTest")
        adb("shell", "am", "force-stop", APP)
        run_instrumentation(runner, "tvReviewSave", 39081, test_class="NoraMuxEditorUiTest")
    finally:
        adb("shell", "am", "force-stop", APP)


def run(test_apk):
    device_port = 39081
    prepare_disposable()
    with SlowSubscription() as fixture:
        reverse_ports = []
        try:
            adb("reverse", f"tcp:{device_port}", f"tcp:{fixture.address[1]}")
            reverse_ports.append(device_port)
            # The first synthetic VLESS route already uses 42000. Let the real
            # endpoint survey connect to this independent, payload-free peer.
            adb("reverse", "tcp:42000", f"tcp:{fixture.ping_address[1]}")
            reverse_ports.append(42000)
            runner = seed(test_apk, device_port)
            adb("shell", "am", "force-stop", APP)
            # Instrumentation starts the actual MainActivity in a fresh process;
            # it does not call Nora's refresh/cancel/ping methods.
            run_instrumentation(runner, "exerciseLiveRefresh", device_port)
            verify_completed_fixture(fixture)
            print("Cold refresh kept cached routes visible; both cancellations closed real sockets; manual ping stayed separate.", flush=True)
        finally:
            adb("shell", "am", "force-stop", APP)
            for port in reverse_ports:
                adb("reverse", "--remove", f"tcp:{port}")


if __name__ == "__main__":
    require(len(sys.argv) in (3, 4) and Path(sys.argv[1]).is_file() and Path(sys.argv[2]).is_file() and
            (len(sys.argv) == 3 or sys.argv[3] == "--editor"),
            "Usage: nora_refresh_emulator_qa.py DEBUG.apk ANDROID_TEST.apk [--editor]")
    (run_editor if len(sys.argv) == 4 else run)(Path(sys.argv[2]))
