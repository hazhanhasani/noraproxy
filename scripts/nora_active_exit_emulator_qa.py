"""Actual debug NoraProxy UI and Xray VPN, one synthetic exit probe per connection."""
import os
from pathlib import Path
import re
import sys
import time

from nora_active_exit_fixture import peer
from nora_active_exit_resume import resume_existing
from nora_ui_smoke import APP, adb, capture, decline_reports, find, launch, screen, screen_tree
from nora_emulator_network import prepare_network

FIXTURE_PORT = 39191
OTHER_FIXTURE_PORT = 39192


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


def choose_named_location(name):
    exact("لوکیشن‌ها")
    # The real route list may extend below the quality card. Scroll, never
    # change MMKV or restart the app to manufacture a successful selection.
    for attempt in range(6):
        assert current_foreground() == APP + "/com.v2ray.ang.ui.mobile.main.MainActivity", (
            "Location choice left the real app foreground")
        nodes = screen()
        matches = [bounds for text, bounds in nodes if text == name]
        if matches:
            tap(matches[-1])
            return
        if attempt == 5:
            break
        # The emulator can keep a 1920px physical viewport even when wm size
        # requests 2340px. A fixed y=1900 lands on Android's HOME gesture bar.
        rects = [tuple(map(int, re.findall(r"\d+", b))) for _, b in nodes]
        rects = [r for r in rects if len(r) == 4 and r[2]>r[0] and r[3]>r[1]]
        assert rects, "Location choice lost the app layout"
        left, top, right, bottom = max(rects, key=lambda r: (r[2]-r[0])*(r[3]-r[1]))
        x = str((left+right)//2)
        start = str(top + (bottom-top)*7//10)
        end = str(top + (bottom-top)*3//10)
        adb("shell", "input", "swipe", x, start, x, end, "400")
        time.sleep(.5)
    failure_context()
    raise AssertionError("Missing individual selectable location: " + name)


def allow_vpn():
    for node in screen_tree().iter("node"):
        if (node.get("package") == "com.android.vpndialogs"
                and node.get("resource-id") == "android:id/button1"
                and node.get("enabled") == "true" and node.get("text", "").lower() == "ok"):
            tap(node.get("bounds"))
            return


def foreground_components():
    # Keep only the foreground component identifier, not arbitrary intents.
    info = adb("shell", "dumpsys", "activity", "activities")
    return re.findall(r"(?:topResumedActivity|mResumedActivity):?[^\n]*? ([A-Za-z0-9._]+/[A-Za-z0-9._$]+)", info)


def current_foreground():
    components = foreground_components()
    return components[0] if components else None


def processes():
    # Assert health of the real UI process AND the independently running VPN daemon.
    result = []
    for package in (APP, APP + ":daemon"):
        values = adb("shell", "pidof", package).split()
        assert len(values) == 1 and values[0].isdigit(), "missing or ambiguous app/daemon process"
        result.append(values[0])
    return tuple(result)


def failure_context():
    # This fixture has no personal data; do not dump arbitrary log/intent payloads.
    components = foreground_components()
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


def assert_ad_still_pending():
    # Only the debug-only fixture tag; no external ad events or arbitrary logs.
    events = adb("shell", "logcat", "-d", "-s", "NoraAdFixture:I", "*:S")
    matches = re.findall(r"synthetic completion (pending|released)", events)
    assert matches and matches[-1] == "pending", "synthetic missing ad completion not active"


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
    with peer() as fixture, peer() as other:
        adb("reverse", f"tcp:{FIXTURE_PORT}", f"tcp:{fixture.server_address[1]}")
        adb("reverse", f"tcp:{OTHER_FIXTURE_PORT}", f"tcp:{other.server_address[1]}")
        try:
            runners = [line.split()[0].removeprefix("instrumentation:")
                       for line in adb("shell","pm","list","instrumentation").splitlines()
                       if line.startswith("instrumentation:") and line.endswith("(target="+APP+")")]
            assert len(runners) == 1
            r = adb("shell","am","instrument","-w","-e","class",
                    "com.v2ray.ang.ui.main.NoraActiveExitFixtureTest#seedTwoSyntheticSocksRoutes",
                    "-e","fixturePort",str(FIXTURE_PORT),"-e","otherFixturePort",str(OTHER_FIXTURE_PORT),runners[0])
            print(r, flush=True)
            assert "OK (1 test)" in r and "FAILURES!!!" not in r
            adb("shell","am","force-stop",APP)
            launch()
            decline_reports()
            choose_named_location("Exit-QA-A")
            find("Exit-QA-A")
            verify_unchanged(fixture, 0)
            verify_unchanged(other, 0)
            exact("اتصال NoraProxy")
            await_exit(fixture, 1)
            assert_ad_still_pending()
            capture("active-exit-first")
            print("First real connection exit verified:", fixture.counts, flush=True)
            # Switch ordinary tabs, HOME/resume, verify the observed exit
            # is still that same config and no extra network lookup.
            exact("لوکیشن‌ها")
            find("خروجی: آلمان")
            verify_unchanged(fixture, 1)
            exact("خانه")
            original_processes = processes()
            def check_peer():
                assert fixture.counts[0] == 1, "HOME/resume caused another actual lookup"
            resume_existing(current_foreground, processes,
                            lambda: adb("shell","input","keyevent","KEYCODE_HOME"),
                            launch, check_peer)
            await_exit(fixture, 1)
            assert processes() == original_processes, "resume restarted app or daemon"
            verify_unchanged(fixture, 1)
            print("Navigation and ordinary resume preserved first exit:", fixture.counts, flush=True)
            assert_ad_still_pending()
            exact("قطع اتصال NoraProxy")
            find("اتصال NoraProxy")
            assert_ad_still_pending()
            print("Actual VPN disconnect succeeded while synthetic advertising completion was still missing.", flush=True)
            assert not any("خروجی: آلمان" in label for label,_ in screen())
            verify_unchanged(fixture, 1)
            print("Disconnected; original exit cleared:", fixture.counts, flush=True)
            # Explicit selection while stopped must remain possible without a process
            # restart, and must not start a VPN until the user presses Connect.
            app_pid = adb("shell", "pidof", APP).strip()
            choose_named_location("Exit-QA-B")
            find("اتصال NoraProxy")
            find("Exit-QA-B")
            assert adb("shell", "pidof", APP).strip() == app_pid
            verify_unchanged(fixture, 1)
            verify_unchanged(other, 0)
            exact("اتصال NoraProxy")
            await_exit(other, 1)
            find("Exit-QA-B")
            print("Stopped selection changed the actual subsequent route without restarting Nora.", flush=True)
            # Switch to a distinct config while already connected. Never manually
            # disconnect or send another Connect command to hide a broken handoff.
            choose_named_location("Exit-QA-A")
            await_exit(fixture, 2)
            find("Exit-QA-A")
            assert adb("shell", "pidof", APP).strip() == app_pid
            verify_unchanged(other, 1)
            capture("active-exit-switched")
            exact("قطع اتصال NoraProxy")
            find("اتصال NoraProxy")
            verify_unchanged(fixture, 2)
            verify_unchanged(other, 1)
            print("Actual Nora UI switched a connected route and changed a stopped selection; separate peer counts:", fixture.counts, other.counts, flush=True)
        finally:
            try:
                capture("active-exit-final")
            finally:
                adb("shell","am","force-stop",APP)
                adb("reverse","--remove",f"tcp:{FIXTURE_PORT}")
                adb("reverse","--remove",f"tcp:{OTHER_FIXTURE_PORT}")


if __name__ == "__main__":
    assert len(sys.argv)==3 and all(Path(arg).is_file() for arg in sys.argv[1:])
    run(Path(sys.argv[1]),Path(sys.argv[2]))
