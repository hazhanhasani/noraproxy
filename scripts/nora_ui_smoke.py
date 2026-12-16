"""Offline smoke tests for the disposable CI emulator. No personal devices or live reports."""
from pathlib import Path
import os
import re
import subprocess
import sys
import time
from xml.etree import ElementTree

APP = "app.noraproxy"
OUT = Path("android-previews")
OUT.mkdir(exist_ok=True)
SERIAL = os.environ.get("ANDROID_SERIAL", "")
if os.environ.get("GITHUB_ACTIONS") != "true" or not re.fullmatch("emulator-[0-9]+", SERIAL):
    raise SystemExit("Run only on the fresh Actions emulator")


def adb(*args, binary=False):
    data = subprocess.check_output(["adb", "-s", SERIAL, *args], timeout=70)
    return data if binary else data.decode().strip()


def capture(name):
    (OUT / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p", binary=True))


def screen():
    for attempt in range(3):
        status = adb("shell", "uiautomator", "dump", "/sdcard/nora-test.xml")
        if "dumped" in status.lower():
            break
        time.sleep(1)
    else:
        raise AssertionError("Android did not return a view hierarchy")
    nodes = ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/nora-test.xml"))
    return [(n.get("text") or n.get("content-desc", ""), n.get("bounds"))
            for n in nodes.iter("node") if n.get("package") == APP]


def find(text, tap=False):
    for _ in range(6):
        nodes = screen()
        for label, bounds in nodes:
            if text in label:
                if tap:
                    x, y, u, v = map(int, re.findall(r"\d+", bounds))
                    adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
                    time.sleep(.6)
                return nodes
        time.sleep(1)
    raise AssertionError("Missing control: " + text)


def launch():
    adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
        "-c", "android.intent.category.LAUNCHER", "-p", APP)
    time.sleep(3)


def install(*flags):
    adb("install", *flags, sys.argv[1])
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")


def decline_reports():
    # Report consent is optional and disabled in forks without an endpoint.
    for _ in range(3):
        if any("بدون ارسال" in label for label, _ in screen()):
            find("بدون ارسال", tap=True)
            return True
        time.sleep(.5)
    return False


def run():
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    adb("shell", "wm", "size", "1080x2340")
    adb("shell", "wm", "density", "420")
    # Emulate an upgrade from a build that has never saved a release marker.
    install()
    time.sleep(2)
    install("-r")
    launch()
    has_reports = decline_reports()
    find("چه چیزی تغییر کرده")
    capture("01-upgrade")
    find("متوجه شدم", tap=True)
    adb("shell", "am", "force-stop", APP)
    launch()
    nodes = find("افزودن اشتراک")
    assert not any("چه چیزی تغییر کرده" in label for label, _ in nodes)
    capture("02-home")
    for idx, (tab, title) in enumerate([("لوکیشن‌ها", "کیفیت سرورهای گروه"),
                                       ("اشتراک", "افزودن اشتراک یا کانفیگ"),
                                       ("تنظیمات", "ظاهر برنامه")], 3):
        # Match the exact tab label; the home CTA also contains the word اشتراک.
        target = max((b for label, b in screen() if label == tab),
                     key=lambda b: int(re.findall(r"\d+", b)[1]))
        x, y, u, v = map(int, re.findall(r"\d+", target))
        adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
        time.sleep(.8)
        find(title)
        capture("0" + str(idx) + "-" + ["locations", "subscription", "settings"][idx - 3])
    if has_reports:
        find("مرکز گزارش‌ها", tap=True)
        find("گزارش‌دهی خاموش است")
        capture("06-reports")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        find("ظاهر برنامه")
    adb("shell", "input", "swipe", "550", "1850", "550", "600", "400")
    find("به‌روزرسانی برنامه", tap=True)
    find("تاریخچهٔ تغییرات", tap=True)
    find("نسخهٔ")
    capture("07-history")
    # Test a truly fresh install separately. Only this test package is ever removed.
    adb("uninstall", APP)
    install()
    launch()
    decline_reports()
    nodes = find("افزودن اشتراک")
    assert not any("چه چیزی تغییر کرده" in label for label, _ in nodes)
    print("Offline upgrade, navigation, history, relaunch and clean install passed.")


try:
    run()
except Exception:
    capture("diagnostic")
    raise
