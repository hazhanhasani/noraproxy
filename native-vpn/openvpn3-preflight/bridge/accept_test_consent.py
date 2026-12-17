"""Click only the Android system VPN confirmation, in the disposable CI AVD."""
import os
import re
import subprocess
import time
from xml.etree import ElementTree

if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("ANDROID_SERIAL") != "emulator-5554":
    raise SystemExit("Consent fixture must only run on the isolated CI emulator")
for _ in range(10):
    try:
        subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/nora-bridge-consent.xml"],
                       timeout=7, check=True, stdout=subprocess.DEVNULL)
        content = subprocess.check_output(["adb", "exec-out", "cat", "/sdcard/nora-bridge-consent.xml"], timeout=4)
        for node in ElementTree.fromstring(content).iter("node"):
            if (node.get("package") != "com.android.vpndialogs"
                or node.get("resource-id") != "android:id/button1"
                or node.get("enabled") != "true" or node.get("text", "").lower() != "ok"):
                continue
            bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
            if not bounds:
                continue
            x1, y1, x2, y2 = map(int, bounds.groups())
            subprocess.run(["adb", "shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2)],
                           timeout=5, check=True)
            raise SystemExit(0)
    except (subprocess.SubprocessError, ElementTree.ParseError):
        pass
    time.sleep(1)
raise SystemExit("Android's VPN confirmation button was not observed")
