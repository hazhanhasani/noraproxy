"""Click only the Android system VPN confirmation, in the disposable CI AVD."""
import os
import re
import subprocess
import time
from xml.etree import ElementTree

if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("ANDROID_SERIAL") != "emulator-5554":
    raise SystemExit("Consent fixture must only run on the isolated CI emulator")
def adb(*args, timeout=5):
    return subprocess.check_output(["adb", *args], timeout=timeout, stderr=subprocess.STDOUT)


def dialog_resumed():
    activities = adb("shell", "dumpsys", "activity", "activities").decode(errors="replace")
    return any("com.android.vpndialogs/.ConfirmDialog" in line for line in activities.splitlines()
               if "topResumedActivity" in line or "mResumedActivity" in line)


def consent_observed():
    log = adb("logcat", "-d", "-s", "NoraVPNBridge:I", "*:S")
    return (b"BRIDGE_STAGE_CONSENT_RESULT_-1" in log
            or b"BRIDGE_STAGE_CONSENT_OBSERVED_ON_RESUME" in log
            or b"BRIDGE_STAGE_SERVICE_CONNECTED" in log)


path = "/sdcard/nora-bridge-consent.xml"
deadline = time.monotonic() + 55
taps = 0
while time.monotonic() < deadline:
    try:
        if not dialog_resumed():
            if consent_observed():
                print(f"Android VPN consent confirmed after {taps} tap(s)")
                raise SystemExit(0)
        else:
            adb("shell", "rm", "-f", path)
            adb("shell", "uiautomator", "dump", path, timeout=7)
            content = adb("exec-out", "cat", path)
            for node in ElementTree.fromstring(content).iter("node"):
                if (node.get("package") != "com.android.vpndialogs"
                    or node.get("resource-id") != "android:id/button1"
                    or node.get("enabled") != "true" or node.get("clickable") != "true"):
                    continue
                bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
                if not bounds:
                    continue
                x1, y1, x2, y2 = map(int, bounds.groups())
                if x1 >= x2 or y1 >= y2 or not dialog_resumed():
                    break
                adb("shell", "input", "-d", "0", "tap", str((x1+x2)//2), str((y1+y2)//2))
                taps += 1
                break
    except (subprocess.SubprocessError, ElementTree.ParseError):
        pass
    time.sleep(1)
raise SystemExit(f"Android VPN consent not confirmed after {taps} tap(s)")
