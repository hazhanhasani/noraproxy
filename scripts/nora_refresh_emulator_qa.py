#!/usr/bin/env python3
"""Real Android UI regression: cached subscription survives a slow, cancelled refresh.

Only run using the disposable Actions emulator and separate instrumentation APK.
No external service, real configuration, production signing key or user data.
"""
from pathlib import Path
import re
import sys
import time

from nora_refresh_fixture import SlowSubscription
from nora_ui_smoke import APP, adb, decline_reports, find, find_any, install, launch, screen, screen_tree

CACHE_COUNT = "۱۵۶"
CANCEL = "لغو به‌روزرسانی"
PING = "پینگ"
REFRESH_ALL = "به‌روزرسانی همه"


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def tap(bounds):
    values = tuple(map(int, re.findall(r"\d+", bounds or "")))
    require(len(values) == 4, "Unable to identify a visible control")
    x, y, right, bottom = values
    require(x < right and y < bottom, "Control has no visible bounds")
    adb("shell", "input", "tap", str((x + right) // 2), str((y + bottom) // 2))


def tab(title):
    # The footer is the lowest exact-matching label; don't tap a header or CTA.
    candidates = [b for label, b in screen() if label == title]
    require(candidates, "Navigation control missing: " + title)
    tap(max(candidates, key=lambda b: int(re.findall(r"\d+", b)[1])))


def enabled_control(tree, title):
    def walk(node, clickable=None):
        if node.get("enabled") == "false":
            return None
        if node.get("package") == APP and node.get("clickable") == "true":
            clickable = node.get("bounds")
        if clickable and title in (node.get("text"), node.get("content-desc")):
            return clickable
        for child in node:
            result = walk(child, clickable)
            if result:
                return result
        return None
    return walk(tree)


def await_control(title, timeout=15):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        bounds = enabled_control(screen_tree(), title)
        if bounds:
            return bounds
        time.sleep(0.25)
    raise AssertionError("Enabled control missing: " + title)


def cached_locations(require_refresh):
    # Real Compose semantics expose the numeric quality count and country row.
    # The conditional refresh label must be visible in the very same hierarchy.
    deadline = time.monotonic() + 14
    while time.monotonic() < deadline:
        tree = screen_tree()
        labels = [node.get("text", "") + " " + node.get("content-desc", "")
                  for node in tree.iter("node") if node.get("package") == APP]
        if (any(CACHE_COUNT in label for label in labels)
                and any("کشور نامشخص" in label for label in labels)
                and (not require_refresh or any(CANCEL in label for label in labels))):
            if require_refresh:
                require(enabled_control(tree, PING) is None, "Ping admitted while refresh is running")
                bounds = enabled_control(tree, CANCEL)
                require(bounds, "Cancellation control is not enabled")
                # The verified cancel bounds belong to this same hierarchy.
                # A second uiautomator dump can outlive the 15 s HTTP deadline.
                return bounds
            return None
        time.sleep(0.25)
    raise AssertionError("Saved 156 routes and location row were not visible during refresh" if require_refresh
                         else "Saved 156 routes disappeared after cancellation")


def cancel_live_refresh(fixture, attempt, bounds):
    require(fixture.counts == (attempt, attempt - 1),
            "Subscription socket closed or duplicated before cancellation")
    tap(bounds)
    require(fixture.wait_for_aborts(attempt, timeout=5),
            "Cancel did not close the live subscription socket")
    print(f"Cancelled live subscription request {attempt}.", flush=True)


def cached_subscription_after_cancel():
    # A timeout also closes TCP. Distinguish it from user cancellation:
    # cancellation restores the previous group state, not the failure state.
    nodes = find(CACHE_COUNT + " کانفیگ")
    failed = ("دریافت اشتراک ناموفق", "پاسخ ناقص یا ناسازگار بود",
              "کانفیگ قابل استفاده پیدا نشد", "آخرین تلاش ناموفق بود")
    require(not any(marker in label for label, _ in nodes for marker in failed),
            "Subscription failed instead of cancelling")


def seed(test_apk, device_port):
    adb("install", str(test_apk))
    # pm output is `instrumentation:package/runner (target=package)`.
    # Extract the real component separately: only one runner targets our app.
    runners = [line.split()[0].removeprefix("instrumentation:")
               for line in adb("shell", "pm", "list", "instrumentation").splitlines()
               if line.startswith("instrumentation:") and line.endswith("(target=" + APP + ")")]
    require(len(runners) == 1, "Expected one isolated instrumentation runner")
    result = adb("shell", "am", "instrument", "-w", "-e", "class",
                 "com.v2ray.ang.ui.main.NoraRefreshFixtureTest#seedDisposableLoopbackSubscription",
                 "-e", "fixturePort", str(device_port), runners[0])
    require("OK (1 test)" in result and "FAILURES!!!" not in result, "Synthetic fixture seed did not pass")
    print("Seeded 156 synthetic loopback profiles in real MMKV using the separate test APK.", flush=True)


def run(test_apk):
    device_port = 39081
    adb("shell", "wm", "size", "1080x2520")
    adb("shell", "wm", "density", "320")
    # Keep normal radio paths off; adb reverse still reaches the local fixture.
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    install()
    launch()
    decline_reports()
    # Fresh installations may present optional weather consent. No location is needed.
    if any("بدون موقعیت" in label for label, _ in screen()):
        find("بدون موقعیت", tap=True)
    find("افزودن اشتراک")
    adb("shell", "am", "force-stop", APP)
    with SlowSubscription() as fixture:
        adb("reverse", f"tcp:{device_port}", f"tcp:{fixture.address[1]}")
        try:
            seed(test_apk, device_port)
            adb("shell", "am", "force-stop", APP)
            launch(settle=0)
            require(fixture.wait_for_requests(1, timeout=8), "Cold app entry did not fetch the subscription")
            tab("لوکیشن‌ها")
            cancel_live_refresh(fixture, 1, cached_locations(require_refresh=True))
            cached_locations(require_refresh=False)
            require(fixture.counts == (1, 1), "Navigation or cancellation duplicated refresh traffic")
            await_control(PING)
            tab("اشتراک")
            cached_subscription_after_cancel()
            tap(await_control(REFRESH_ALL))
            require(fixture.wait_for_requests(2, timeout=8), "Manual refresh did not start a second request")
            cancel_live_refresh(fixture, 2, await_control(CANCEL, timeout=6))
            await_control(REFRESH_ALL)
            cached_subscription_after_cancel()
            tab("لوکیشن‌ها")
            cached_locations(require_refresh=False)
            tap(await_control(PING))
            find_any("در حال سنجش؛ نمایش آخرین نتیجه", "آخرین سنجش:", "سنجش متوقف شد")
            # The real ping must not start another subscription HTTP request.
            require(not fixture.wait_for_requests(3, timeout=3), "Manual ping unexpectedly refreshed subscriptions")
            require(fixture.counts == (2, 2), "Unexpected subscription network operation")
            print("Cold refresh kept cached routes visible; both cancellations closed real sockets; manual ping stayed separate.", flush=True)
        finally:
            adb("shell", "am", "force-stop", APP)
            adb("reverse", "--remove", f"tcp:{device_port}")


if __name__ == "__main__":
    require(len(sys.argv) == 3 and Path(sys.argv[1]).is_file() and Path(sys.argv[2]).is_file(),
            "Usage: nora_refresh_emulator_qa.py DEBUG.apk ANDROID_TEST.apk")
    run(Path(sys.argv[2]))
