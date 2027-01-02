"""Offline smoke tests for the disposable CI emulator. No personal devices or live reports."""
from pathlib import Path
import os
import re
import shlex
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
    prefix = ["adb", "-s", SERIAL]
    read_only = args[0] == "exec-out" or args[:2] in (("shell", "dumpsys"), ("shell", "uiautomator"))
    for attempt in range(3):
        try:
            data = subprocess.check_output([*prefix, *args], timeout=70, stderr=subprocess.PIPE)
            break
        except subprocess.TimeoutExpired:
            raise AssertionError("Android command timeout during " + args[0]) from None
        except subprocess.CalledProcessError as error:
            # Never log a dumpsys payload or a profile passed to am. Replay reads only.
            if not read_only or attempt == 2 or (error.returncode != 255 and b"offline" not in error.stderr):
                # Reverse contains only synthetic loopback ports in this disposable
                # fixture. Preserve a bounded, non-payload diagnostic category.
                if args[0] == "reverse":
                    stderr = error.stderr.lower()
                    reason = next((name for pattern, name in (
                        (b"offline", "device offline"), (b"closed", "transport closed"),
                        (b"address already in use", "port occupied"), (b"cannot bind", "bind refused"),
                        (b"device not found", "device unavailable"), (b"permission denied", "denied"),
                    ) if pattern in stderr), "unclassified")
                    raise AssertionError("ADB reverse failed (" + reason + ", exit " +
                                         str(error.returncode) + ")") from None
                raise AssertionError("Android command failed during " + args[0]) from None
            print("ADB interrupted a read, waiting for the same disposable emulator.")
            subprocess.run([*prefix, "wait-for-device"], timeout=25, check=True)
            time.sleep(1)
    return data if binary else data.decode().strip()


def capture(name):
    (OUT / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p", binary=True))


def screen_tree():
    for attempt in range(3):
        status = adb("shell", "uiautomator", "dump", "/sdcard/nora-test.xml")
        if "dumped" in status.lower():
            break
        time.sleep(1)
    else:
        raise AssertionError("Android did not return a view hierarchy")
    return ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/nora-test.xml"))


def screen(include_system=False):
    nodes = screen_tree()

    def label(node):
        if node.get("class") == "android.widget.EditText":
            return "android.widget.EditText"
        if node.get("content-desc") in ("اتصال NoraProxy", "قطع اتصال NoraProxy"):
            return node.get("content-desc")
        return node.get("text") or node.get("content-desc", "")
    return [(label(n), n.get("bounds")) for n in nodes.iter("node")
            if include_system or n.get("package") == APP]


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



def find_any(*markers):
    for _ in range(6):
        nodes = screen()
        if any(marker in label for label, _ in nodes for marker in markers):
            return
        time.sleep(1)
    raise AssertionError("Missing destination landmark: " + " / ".join(markers))


def beta_setting_on_disk():
    # Disposable debug APK only; inspect the dedicated updater preference, not other app data.
    files = adb("exec-out", "run-as", APP, "ls", "shared_prefs").split()
    if "nora_updates.xml" not in files:
        return False
    prefs = adb("exec-out", "run-as", APP, "cat", "shared_prefs/nora_updates.xml")
    values = ElementTree.fromstring(prefs).findall("./boolean[@name='beta_updates_opt_in']")
    assert len(values) <= 1, "Duplicate Beta preference"
    if not values:
        return False
    assert values[0].get("value") in ("true", "false"), "Invalid Beta preference"
    return values[0].get("value") == "true"


def beta_switch(checked, tap=False):
    title = "دریافت نسخه‌های آزمایشی (بتا)"

    def normalize(text):
        return " ".join(text.replace("\u200c", "").split())

    for _ in range(6):
        if beta_setting_on_disk() == checked:
            if not tap:
                return
            matches = []
            for node in screen_tree().iter("node"):
                if node.get("package") != APP or node.get("enabled") != "true":
                    continue
                names = (node.get("content-desc", ""), node.get("text", ""))
                if any(normalize(title) in normalize(name) for name in names):
                    bounds = tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))
                    if len(bounds) == 4:
                        left, top, right, bottom = bounds
                        area = (right - left) * (bottom - top)
                        if area > 0:
                            matches.append((node.get("clickable") != "true", area, bounds))
            if matches:
                _, _, (x, y, u, v) = min(matches)
                adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
                return
        time.sleep(1)
    raise AssertionError(f"Android Beta switch or its persisted state did not become {checked}")

def launch():
    # The application ID is Nora's but the activity retains its upstream namespace.
    component = APP + "/com.v2ray.ang.ui.mobile.main.MainActivity"
    result = adb("shell", "am", "start", "-W", "-n", component,
                 "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER")
    if "Error:" in result:
        raise AssertionError(result)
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


def is_setting_action(control, title):
    # Compose exposes a title alone or merges it with the row description.
    # An explanatory sentence that merely mentions the title is not a target.
    control = " ".join(control.split())
    return control == title or any(control.startswith(title + separator)
                                   for separator in (" ", ", ", "، "))


def reveal_setting(label):
    # Anchor scrolling to live app bounds, away from system navigation.
    for attempt in range(6):
        nodes = screen()
        for control, bounds in nodes:
            if is_setting_action(control, label):
                x, y, u, v = map(int, re.findall(r"\d+", bounds))
                adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
                time.sleep(.6)
                return
        if attempt == 5:
            break
        rects = [list(map(int, re.findall(r"\d+", b))) for _, b in nodes]
        left, top, right, bottom = max(rects, key=lambda r: (r[2] - r[0]) * (r[3] - r[1]))
        x = str((left + right) // 2)
        start = str(top + (bottom - top) * 7 // 10)
        end = str(top + (bottom - top) // 5)
        adb("shell", "input", "swipe", x, start, x, end, "400")
        time.sleep(1)
    raise AssertionError("Missing settings action: " + label)


def native_profile_check():
    # Keep airplane mode on. The intentionally unusable profile can never contact a real server.
    # No real keys, imported files, clipboard content, screenshots of secrets or server traffic.
    import base64
    import secrets
    pin = base64.b64encode(secrets.token_bytes(32)).decode().rstrip("=")
    sample = "ssh://example:offline@127.0.0.1:2222?hostkey=SHA256:" + pin
    adb("shell", "am", "force-stop", APP)
    adb("shell", "wm", "size", "1080x2340")
    for _ in range(2):
        adb("shell", "am", "start", "-W", "-n", APP + "/com.v2ray.ang.ui.UrlSchemeActivity",
            "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", sample)
        find("وارد کردن", tap=True)
        time.sleep(2)
        find("انتخاب لوکیشن")
        adb("shell", "am", "force-stop", APP)
    launch()
    find("انتخاب لوکیشن", tap=True)
    nodes = find("SSH · ")
    profiles = [label for label, _ in nodes if re.fullmatch(r"SSH · [0-9a-f]{6}", label)]
    assert len(profiles) == 1, "Duplicate or missing profile after process recreation"
    data = adb("exec-out", "run-as", APP, "cat", "no_backup/nora-tunnels.v1", binary=True)
    assert len(data) > 28 and b"example:offline" not in data and pin.encode() not in data
    find("انتخاب", tap=True)
    def tap_exact(*labels):
        for attempt in range(5):
            for label, bounds in screen():
                if label in labels:
                    x, y, u, v = map(int, re.findall(r"\d+", bounds))
                    adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
                    time.sleep(.8)
                    return
            time.sleep(.6)
        raise AssertionError("Native power or confirmation control missing")
    tap_exact("اتصال NoraProxy", "اتصال")
    find("اتصال به SSH")
    # Tap the app confirmation, then explicitly decline Android's system VPN prompt.
    tap_exact("اتصال")
    time.sleep(2)
    # Android's system VPN consent dialog is outside the app package. Back is
    # not reliable on every emulator image; explicitly tap its visible Cancel button.
    cancelled = False
    for _ in range(6):
        nodes = screen(include_system=True)
        for label, bounds in nodes:
            if label.strip().lower() in ("cancel", "لغو", "عدم اجازه"):
                x, y, u, v = map(int, bounds.replace("][", ",").strip("[]").split(","))
                adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
                cancelled = True
                break
        if cancelled:
            break
        time.sleep(.5)
    assert cancelled, "Android VPN consent dialog did not expose a cancel control"
    time.sleep(1)
    nodes = find("مجوز اتصال صادر نشد")
    assert not any("سرویس روشن است" in label for label, _ in nodes)
    print("Native share, duplicate, encrypted vault, process recreation and denied VPN permission passed.")

    # Retry the same profile and explicitly grant the OS permission this time.
    # With both radios still off, waiting for a physical network must become a
    # visible timeout, not "connected" or a second overlapping start.
    tap_exact("اتصال NoraProxy", "اتصال")
    find("اتصال به SSH")
    tap_exact("اتصال")
    for _ in range(6):
        ok = next((bounds for label, bounds in screen(include_system=True)
                   if label.strip().lower() in ("ok", "تأیید", "تایید")), None)
        if ok:
            x, y, u, v = map(int, re.findall(r"\d+", ok))
            adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
            break
        time.sleep(.5)
    else:
        raise AssertionError("Android VPN consent dialog did not expose an OK control")
    deadline = time.monotonic() + 65
    while time.monotonic() < deadline:
        nodes = screen()
        assert not any("سرویس روشن است" in label for label, _ in nodes), "Offline start looked online"
        if any("زمان تأیید اتصال تمام شد" in label for label, _ in nodes):
            print("Offline native start reports a timeout without claiming connectivity.")
            break
        time.sleep(1)
    else:
        raise AssertionError("Offline native connection never reported its timeout")
    # Close the test app before the existing upgrade/visual checks continue.
    adb("shell", "am", "force-stop", APP)
    launch()


def native_documents_check():
    # Exercise Nora's Keystore plus the official Android WireGuard parser, still offline.
    # Only throwaway material is generated. Do not retain screenshots of the import dialog.
    import base64
    import secrets
    def key():
        return base64.b64encode(secrets.token_bytes(32)).decode("ascii")
    private = key()
    wire = (f"[Interface]\nPrivateKey={private}\nAddress=10.1.0.2/32,fd01::2/128\n"
            "DNS=10.1.0.1,fd01::1\nMTU=1400\n"
            f"[Peer]\nPublicKey={key()}\nEndpoint=192.0.2.1:51820\nAllowedIPs=0.0.0.0/0\n"
            f"[Peer]\nPublicKey={key()}\nEndpoint=[2001:db8::1]:51820\nAllowedIPs=::/0")
    ca = subprocess.check_output([
        "openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
        "-subj", "/CN=Nora disposable emulator CA", "-keyout", os.devnull,
    ], stderr=subprocess.DEVNULL, text=True)
    password = secrets.token_urlsafe(24)
    client = ("client\ndev tun\nremote 192.0.2.1 1194 udp\nremote-cert-tls server\n"
              f"<ca>\n{ca}</ca>\n<auth-user-pass>\nexample\n{password}\n</auth-user-pass>")
    def vault():
        return adb("exec-out", "run-as", APP, "cat", "no_backup/nora-tunnels.v1", binary=True)
    for profile, accepted in [(wire, True), (client, False), (client + "\nscript-security 2", False)]:
        before = vault()
        adb("shell", "am", "force-stop", APP)
        adb("shell", "am", "start", "-W", "-n", APP + "/com.v2ray.ang.ui.UrlSchemeActivity",
            "-a", "android.intent.action.SEND", "-t", "text/plain", "--es",
            "android.intent.extra.TEXT", shlex.quote(profile))
        find("وارد کردن", tap=True)
        time.sleep(2)
        if accepted:
            find("انتخاب لوکیشن")
        else:
            labels = find("این نوع کانفیگ فعلاً در دسترس نیست")
            assert not any("OpenVPN" in label for label, _ in labels), "Disabled transport was advertised"
        after = vault()
        assert (after != before) == accepted, "Unexpected vault change after native document validation"
        assert private.encode() not in after and password.encode() not in after
    adb("shell", "am", "force-stop", APP)
    launch()
    find("انتخاب لوکیشن", tap=True)
    nodes = find("WireGuard · ")
    assert not any("OpenVPN" in label for label, _ in nodes), "Disabled transport visible in profile list"
    for kind in ("WireGuard", "SSH"):
        assert sum(bool(re.fullmatch(kind + r" · [0-9a-f]{6}", label)) for label, _ in nodes) == 1, \
            "Expected one persistent " + kind + " profile"
    print("Dual-stack WireGuard and SSH persisted; disabled imports leave the encrypted vault unchanged.")


def cache_home_banner():
    """Use one bundled test input in the offline, disposable debug app's cache."""
    import json
    directory = "cache/nora_promotions"
    adb("shell", "run-as", APP, "mkdir", "-p", directory)
    banner = Path("assets/ads/noraproxy-qr-scan.webp")
    manifest = {"version": 1, "banners": [{"file": banner.name, "title": "Nora QR"}]}
    for name, data in [(banner.name, banner.read_bytes()), ("manifest.json", json.dumps(manifest).encode())]:
        subprocess.run(["adb", "-s", SERIAL, "shell", "-T", "run-as", APP, "tee", f"{directory}/{name}"],
                       input=data, stdout=subprocess.DEVNULL, check=True, timeout=15)


def check_home_banner():
    nodes = find("تبلیغات")

    def top(label):
        bounds, = [b for text, b in nodes if label in text]
        return int(re.findall(r"\d+", bounds)[1])

    route, ad, plan = (top(label) for label in ("انتخاب دستی", "تبلیغات", "مدیریت اشتراک"))
    assert route < ad < plan, "Home banner must sit between the route and subscription in every channel"
    assert not any("کیفیت مسیر فعال" in label for label, _ in nodes)
    capture("11-home-banner")
    print("Verified a single cached Home banner and its position for the installed channel.")


def confirm_import():
    # Existing profiles may still be in the single entry scan. Wait for an
    # actionable control. Never retry a tap or log the shared profile.
    from nora_catalog_ui import import_button
    deadline = time.monotonic() + 75
    while time.monotonic() < deadline:
        bounds = import_button(screen_tree(), APP)
        if bounds:
            x, y, u, v = map(int, re.findall(r"\d+", bounds))
            if x < u and y < v:
                adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
                return
        time.sleep(.4)
    raise AssertionError("Import confirmation did not become actionable")


def manual_route_check():
    """Two separate shares must append. Picking a specific route must survive a cold start."""
    import uuid
    from nora_catalog_ui import subscription_controls
    adb("uninstall", APP)
    adb("shell", "wm", "size", "1080x2520")
    adb("shell", "wm", "density", "350")
    install()
    launch()
    decline_reports()
    # Decline local weather on the disposable offline test app; no location collection.
    find("بدون موقعیت", tap=True)
    assert adb("shell", "settings", "get", "global", "airplane_mode_on") == "1"
    for port, name in [(45001, "Germany-Alpha"), (45002, "Germany-Beta")]:
        sample = f"vless://{uuid.uuid4()}@127.0.0.1:{port}?encryption=none&type=tcp#{name}"
        adb("shell", "am", "force-stop", APP)
        adb("shell", "am", "start", "-W", "-n", APP + "/com.v2ray.ang.ui.UrlSchemeActivity",
            "-a", "android.intent.action.SEND", "-t", "text/plain", "--es",
            "android.intent.extra.TEXT", shlex.quote(sample))
        find("افزودن اشتراک یا کانفیگ")
        confirm_import()
        find("Germany-")
    find("لوکیشن‌ها", tap=True)
    # Both names are deliberately misleading. A loopback IP has no country.
    find("کشور نامشخص")
    find("۲ لوکیشن")
    find("Germany-Alpha")
    find("Germany-Beta", tap=True)
    find("انتخاب دستی")
    adb("shell", "am", "force-stop", APP)
    cache_home_banner()
    launch()
    nodes = find("انتخاب دستی")
    assert any("Germany-Beta" in label for label, _ in nodes), "Manual selection changed on relaunch"
    check_home_banner()
    assert "CoreVpnService" not in adb("shell", "dumpsys", "activity", "services", APP)
    find("لوکیشن‌ها", tap=True)
    find("انتخاب خودکار", tap=True)
    find("Germany-")
    adb("shell", "am", "force-stop", APP)
    launch()
    nodes = find("Germany-")
    assert not any("انتخاب دستی" in label for label, _ in nodes), "Automatic selection retained a manual pin"
    print("Confirmed shares append, exact offline selection survives relaunch and automatic mode clears the pin.")

    # Keep a non-default filter and a visible synthetic query through Activity recreation.
    tab = max((b for label, b in screen() if label == "اشتراک"),
              key=lambda b: int(re.findall(r"\d+", b)[1]))
    x, y, u, v = map(int, re.findall(r"\d+", tab))
    adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
    find("۲ کانفیگ")
    subscription_controls(find)
    find("اشتراک آنلاین", tap=True)
    find("گروهی با این شرایط پیدا نشد")
    find("android.widget.EditText", tap=True)
    adb("shell", "input", "text", "plan12")
    time.sleep(.8)
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("گروهی با این شرایط پیدا نشد")
    adb("shell", "wm", "density", "380")
    time.sleep(2)
    find("نمایش همهٔ گروه‌ها")
    nodes = [node for node in screen_tree().iter("node") if node.get("package") == APP]
    assert any(node.get("class") == "android.widget.EditText" and "plan12" in node.get("text", "")
               for node in nodes), "Group search did not survive density change"
    # Compose exposes the FilterChip text and checked state on different nodes.
    # Clear only the query. The online filter must still hide the local fixture.
    find("پاک کن", tap=True)
    nodes = find("گروهی با این شرایط پیدا نشد")
    assert not any("۲ کانفیگ" in label or "پاک کن" in label for label, _ in nodes)
    assert not any(node.get("class") == "android.widget.EditText" and "plan12" in node.get("text", "")
                   for node in screen_tree().iter("node") if node.get("package") == APP)
    # Repopulate the query to verify the combined reset actually clears both.
    find("android.widget.EditText", tap=True)
    adb("shell", "input", "text", "plan12")
    time.sleep(.8)
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("پاک کن")
    find("نمایش همهٔ گروه‌ها", tap=True)
    nodes = find("۲ کانفیگ")
    assert not any("گروهی با این شرایط" in label or "پاک کن" in label for label, _ in nodes)
    print("Group search and filter survived display density change and cleared together.")


def run():
    # Wait until Android's initial setup finishes changing display and radio settings.
    time.sleep(6)
    adb("shell", "wm", "size", "1080x2340")
    adb("shell", "wm", "density", "420")
    # Emulate a user who skipped several versions. On this disposable
    # debug APK only, seed the exact old acknowledgment marker before launch.
    install()
    time.sleep(2)
    install("-r")
    adb("shell", "am", "force-stop", APP)
    marker = '<?xml version="1.0" encoding="utf-8"?><map><string name="last_acknowledged_version">0.2.44</string></map>'
    command = "mkdir -p shared_prefs && printf '%s' " + shlex.quote(marker) + " > shared_prefs/nora_updates.xml"
    adb("shell", "run-as", APP, "sh", "-c", shlex.quote(command))
    assert ElementTree.fromstring(adb("exec-out", "run-as", APP, "cat", "shared_prefs/nora_updates.xml")).find(
        "./string[@name='last_acknowledged_version']").text == "0.2.44"
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    launch()
    has_reports = decline_reports()
    nodes = find("تغییرات نسخهٔ جدید")
    assert not any("همهٔ نسخه‌ها" in label or "جست‌وجوی نسخه یا قابلیت" in label for label, _ in nodes), "automatic notice offered history"
    version = re.search(r"^\s*versionName=(.+)$", adb("shell", "dumpsys", "package", APP), re.M).group(1).strip().removesuffix("-dev")
    normalize = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩٫", "01234567890123456789.")
    headers = [label.translate(normalize) for label, _ in nodes if label.startswith("نسخهٔ ")]
    assert headers == ["نسخهٔ " + version], "automatic notice must show only exact installed version"
    capture("01-upgrade")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    adb("shell", "am", "force-stop", APP)
    launch()
    find("تغییرات نسخهٔ جدید")
    find("متوجه شدم", tap=True)
    adb("shell", "am", "force-stop", APP)
    launch()
    nodes = find("افزودن اشتراک")
    assert not any("تغییرات نسخهٔ جدید" in label for label, _ in nodes)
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
        if tab == "لوکیشن‌ها":
            from nora_catalog_ui import location_controls
            location_controls(find)
        capture("0" + str(idx) + "-" + ["locations", "subscription", "settings"][idx - 3])
    find("نورا را تنظیم کن")
    reveal_setting("کانال رسمی نورا")
    find("با نورا همراه بمانید")
    find("مشاهدهٔ کانال رسمی")
    capture("05-community-aurora")
    find("فعلاً نه", tap=True)
    find("نورا را تنظیم کن")
    reveal_setting("کانال رسمی نورا")
    find("بستن دعوت کانال", tap=True)
    find("نورا را تنظیم کن")
    reveal_setting("کانال رسمی نورا")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("نورا را تنظیم کن")
    reveal_setting("اتصال و DNS")
    find("مرکز اتصال نورا")
    capture("06-engine-settings")
    find("تونل و DNS", tap=True)
    find("تنظیمات موتور نورا")
    capture("06-engine-tunnel-dns")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("مرکز اتصال نورا")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("اتصال و DNS")
    reveal_setting("اتصال هوشمند")
    find("انتخاب خودکار")
    find("رفتار اتصال")
    capture("06-smart-settings")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    reveal_setting("حریم خصوصی")
    find("تو تصمیم می‌گیری")
    find("پنهان‌کردن نام سرور در ویجت")
    capture("06-privacy-settings")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    if has_reports:
        reveal_setting("مرکز گزارش‌ها")
        find("گزارش‌دهی خاموش است")
        capture("06-reports")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    reveal_setting("سابقه و عیب‌یابی")
    find("ابزار تشخیص")
    capture("06-diagnostics-settings")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    reveal_setting("مدیریت پیشرفته")
    find("ابزارهای پیشرفتهٔ نورا")
    capture("06-advanced-settings")
    destinations = [
        ("مدیریت پروفایل‌های اتصال", "بازگشت به تنظیمات", "پروفایل‌های اتصال", "profiles"),
        ("تنظیمات پیشرفته اشتراک‌ها", "منابع اشتراک", "Subscription sources", "subscriptions"),
        ("قوانین مسیریابی", "ترتیب قوانین", "Rule order", "routing"),
        ("مسیریابی برنامه‌ها", "انتخاب کنید کدام برنامه‌ها", "Choose which installed apps", "per-app"),
        ("فایل‌های مسیریابی", "منابع مسیریابی", "Routing sources", "assets"),
        ("پشتیبان‌گیری و بازیابی", "نسخهٔ پشتیبان", "Configuration backup", "backup"),
        ("گزارش فنی", "پیش از کپی یا اشتراک", "Review logs for private data", "logs"),
        ("درباره نورا و مجوزها", "نورا و متن‌باز", "Nora and open source", "about"),
    ]
    for label, fa, en, name in destinations:
        reveal_setting(label)
        find_any(fa, en)
        capture("06-advanced-" + name)
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        # Android may still be closing the Activity when input returns.
        # The originating hub row remains visible at its preserved scroll position.
        find(label)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("عیب‌یابی و نگهداری")
    reveal_setting("به‌روزرسانی برنامه")
    find("نسخه و به‌روزرسانی")
    beta_switch(False, tap=True)
    beta_switch(True, tap=True)
    beta_switch(False)
    capture("06-update-settings")
    reveal_setting("تاریخچهٔ تغییرات")
    find("نسخهٔ")
    capture("07-history")
    inputs = screen()
    field = "android.widget.EditText" if any(label == "android.widget.EditText" for label, _ in inputs) else "جست‌وجوی نسخه یا قابلیت"
    find(field, tap=True)
    adb("shell", "input", "text", "0.2.5")
    time.sleep(.8)
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("شیائومی")
    capture("08-history-filtered")
    # Test a truly fresh install separately. Only this test package is ever removed.
    adb("uninstall", APP)
    # A narrow, dark phone exercises a second theme and the compact home.
    adb("shell", "cmd", "uimode", "night", "yes")
    adb("shell", "wm", "size", "840x1600")
    install()
    launch()
    decline_reports()
    nodes = find("افزودن اشتراک")
    assert not any("تغییرات نسخهٔ جدید" in label for label, _ in nodes)
    capture("09-compact-home")
    find("افزودن اشتراک", tap=True)
    find("افزودن اشتراک یا کانفیگ")
    capture("10-compact-import")
    print("Offline upgrade, navigation, history search, relaunch and compact clean install passed.")
    native_profile_check()
    native_documents_check()
    manual_route_check()


if __name__ == '__main__':
    try:
        run()
    except Exception:
        capture("diagnostic")
        # Keep exception class and source locations only, without SDK messages or settings.
        crash = adb("logcat", "-d", "-b", "crash", "-t", "100")
        for line in crash.splitlines():
            if "AndroidRuntime" in line:
                match = re.search(r"(?:[a-zA-Z0-9_$.]+(?:Exception|Error)\b|at com\.v2ray\.ang\.[^ ]+)", line)
                if match:
                    print(match[0][:220])
        raise
