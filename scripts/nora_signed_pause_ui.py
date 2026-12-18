"""Signed app UI regression, fresh disposable GitHub emulator only."""
import base64
import os
import re
import secrets
import shlex
import subprocess
import sys
import time

from nora_ui_smoke import APP, adb, decline_reports, find, screen

if os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted" or os.environ.get("ANDROID_SERIAL") != "emulator-5554":
    raise SystemExit("Requires the disposable Actions emulator")

TITLE = "OpenVPN"
REJECTED = "این نوع کانفیگ فعلاً در دسترس نیست"


def share(profile):
    adb("shell", "am", "force-stop", APP)
    adb("shell", "am", "start", "-W", "-n", APP + "/com.v2ray.ang.ui.UrlSchemeActivity",
        "-a", "android.intent.action.SEND", "-t", "text/plain", "--es",
        "android.intent.extra.TEXT", shlex.quote(profile))
    find("وارد کردن", tap=True)


def profile():
    ca = subprocess.check_output([
        "openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
        "-subj", "/CN=Nora disposable offline release fixture", "-keyout", os.devnull,
    ], stderr=subprocess.DEVNULL, text=True)
    return ("client\ndev tun\nremote 192.0.2.1 1194 udp\nremote-cert-tls server\n"
            f"<ca>\n{ca}</ca>\n<auth-user-pass>\nfixture\n{secrets.token_urlsafe(24)}\n</auth-user-pass>")


def settings_ready(home_control):
    decline_reports()
    if any("متوجه شدم" in label for label, _ in screen()):
        find("متوجه شدم", tap=True)
    find(home_control)


def check_profiles(allow_previous):
    find("انتخاب لوکیشن", tap=True)
    items = find("SSH · ")
    old = any(re.fullmatch(r"OpenVPN · [0-9a-f]{6}", label) for label, _ in items)
    if old != allow_previous:
        raise AssertionError("Unexpected archived-profile visibility after signed upgrade")
    if not allow_previous and any(TITLE in label for label, _ in items):
        raise AssertionError("Dormant capability was advertised on the signed candidate")


def run():
    if sys.argv[1:] == ["seed"]:
        # An empty v0.3.1 Home deliberately shows Add subscription, not Choose location.
        settings_ready("افزودن اشتراک")
        # Public predecessor accepts these isolated records; no connection is started.
        pin = base64.b64encode(secrets.token_bytes(32)).decode("ascii").rstrip("=")
        share("ssh://fixture:offline@127.0.0.1:2222?hostkey=SHA256:" + pin)
        find("انتخاب لوکیشن")
        share(profile())
        find("انتخاب لوکیشن")
        check_profiles(allow_previous=True)
        print("Signed public predecessor loaded both synthetic profiles.")
        return
    if sys.argv[1:] != ["verify"]:
        raise ValueError("Expected seed or verify")
    settings_ready("انتخاب لوکیشن")
    check_profiles(allow_previous=False)
    share(profile())
    labels = find(REJECTED)
    if any(TITLE in label for label, _ in labels):
        raise AssertionError("Dormant capability was advertised during signed import rejection")
    time.sleep(.5)
    active = adb("shell", "dumpsys", "activity", "services", APP)
    if "NoraTunnelService" in active:
        raise AssertionError("Rejected import started the Android native tunnel service")
    print("Signed app hides the archived route, rejects the dormant import without a VPN service, and preserves the enabled profile.")


if __name__ == "__main__":
    try:
        run()
    except Exception as exc:
        # Keep category/known UI failure only. Never log synthetic credentials, shell args, or a screen dump.
        print(str(exc) if isinstance(exc, AssertionError) else type(exc).__name__)
        raise SystemExit(1) from None
