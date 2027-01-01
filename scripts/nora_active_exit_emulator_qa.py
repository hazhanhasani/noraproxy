"""Actual debug NoraProxy UI and Xray VPN, one synthetic exit probe per connection."""
import os
from pathlib import Path
import re
import sys
import time

from nora_active_exit_fixture import peer
from nora_ui_smoke import APP, adb, capture, decline_reports, find, launch, screen, screen_tree
from nora_emulator_network import prepare_network

FIXTURE_PORT = 39191


def tap(bounds):
    x, y, u, v = map(int, re.findall(r"\d+", bounds))
    adb("shell", "input", "tap", str((x+u)//2), str((y+v)//2))


def exact(label):
    for _ in range(8):
        matches = [bounds for text, bounds in screen() if text == label]
        if matches:
            tap(matches[-1])
            return
        time.sleep(.5)
    raise AssertionError("Missing real UI control: " + label)


def allow_vpn():
    for node in screen_tree().iter("node"):
        if (node.get("package") == "com.android.vpndialogs"
                and node.get("resource-id") == "android:id/button1"
                and node.get("enabled") == "true" and node.get("text", "").lower() == "ok"):
            tap(node.get("bounds"))
            return


def failure_context():
    # Keep only the foreground component identifier and expected label booleans.
    # This fixture has no personal data; do not dump arbitrary log/intent payloads.
    info = adb("shell", "dumpsys", "activity", "activities")
    components = re.findall(r"(?:topResumedActivity|mResumedActivity):?[^\n]*? ([A-Za-z0-9._]+/[A-Za-z0-9._$]+)", info)
    capture("active-exit-failure")
    labels = [label for label, _ in screen()]
    print("Foreground activity:", components[:3], "connect marker:", "اتصال NoraProxy" in labels,
          "disconnect marker:", "قطع اتصال NoraProxy" in labels,
          "exit marker:", any("خروجی: آلمان" in label for label in labels), flush=True)


def await_exit(fixture, count):
    deadline = time.monotonic() + 55
    while time.monotonic() < deadline:
        allow_vpn()
        labels = [label for label, _ in screen()]
        if fixture.counts[0] > count:
            raise AssertionError("Unexpected additional HTTPS exit lookup")
        if ("قطع اتصال NoraProxy" in labels and any("خروجی: آلمان" in label for label in labels)
                and fixture.counts[0] == count and fixture.counts[2] > 0 and fixture.counts[3] > 0):
            return
        time.sleep(.4)
    failure_context()
    raise AssertionError("Active exit not verified in actual UI; fixed peer counts=" + str(fixture.counts))


def verify_unchanged(fixture, expected):
    for _ in range(3):
        time.sleep(.6)
        assert fixture.counts[0] == expected, "Navigation or resume caused another actual lookup"


def run(debug, test_apk):
    assert os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted"
    assert adb("shell", "getprop", "ro.kernel.qemu") == "1"
    assert f"package:{APP}" not in adb("shell","pm","list","packages").splitlines()
    prepare_network(adb)
    adb("shell", "wm", "size", "1080x2340")
    adb("shell", "wm", "density", "380")
    adb("install", str(debug))
    adb("install", str(test_apk))
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    with peer() as fixture:
        adb("reverse", f"tcp:{FIXTURE_PORT}", f"tcp:{fixture.server_address[1]}")
        try:
            runners = [line.split()[0].removeprefix("instrumentation:")
                       for line in adb("shell","pm","list","instrumentation").splitlines()
                       if line.startswith("instrumentation:") and line.endswith("(target="+APP+")")]
            assert len(runners) == 1
            r = adb("shell","am","instrument","-w","-e","class",
                    "com.v2ray.ang.ui.main.NoraActiveExitFixtureTest#seedOneSyntheticSocksRoute",
                    "-e","fixturePort",str(FIXTURE_PORT),runners[0])
            print(r, flush=True)
            assert "OK (1 test)" in r and "FAILURES!!!" not in r
            adb("shell","am","force-stop",APP)
            launch()
            decline_reports()
            if any("بدون موقعیت" in label for label, _ in screen()):
                find("بدون موقعیت", tap=True)
            exact("اتصال NoraProxy")
            await_exit(fixture, 1)
            capture("active-exit-first")
            print("First real connection exit verified:", fixture.counts, flush=True)
            # Switch ordinary tabs, HOME/resume, verify the observed exit
            # is still that same config and no extra network lookup.
            exact("لوکیشن‌ها")
            find("خروجی: آلمان")
            verify_unchanged(fixture, 1)
            exact("خانه")
            adb("shell","input","keyevent","KEYCODE_HOME")
            launch()
            await_exit(fixture, 1)
            verify_unchanged(fixture, 1)
            print("Navigation and ordinary resume preserved first exit:", fixture.counts, flush=True)
            exact("قطع اتصال NoraProxy")
            find("اتصال NoraProxy")
            assert not any("خروجی: آلمان" in label for label,_ in screen())
            verify_unchanged(fixture, 1)
            print("Disconnected; original exit cleared:", fixture.counts, flush=True)
            # Same config, new genuine connection => exactly one new lookup.
            exact("اتصال NoraProxy")
            await_exit(fixture, 2)
            capture("active-exit-second")
            exact("قطع اتصال NoraProxy")
            find("اتصال NoraProxy")
            verify_unchanged(fixture, 2)
            print("Actual Nora UI verified exit twice for two genuine connections; navigation/resume never repeated it. Fixed peer counts:",fixture.counts,flush=True)
        finally:
            try:
                capture("active-exit-final")
            finally:
                adb("shell","am","force-stop",APP)
                adb("reverse","--remove",f"tcp:{FIXTURE_PORT}")


if __name__ == "__main__":
    assert len(sys.argv)==3 and all(Path(arg).is_file() for arg in sys.argv[1:])
    run(Path(sys.argv[1]),Path(sys.argv[2]))
