"""Positive tunnel checks for the disposable GitHub Android emulator only.

No user endpoints, external forwarding, retained configuration or live reporting.
Run after nora_ui_smoke.py, when the offline tests have completed.
"""
import base64
import hashlib
import os
import re
import secrets
import shlex
import socket
import subprocess
import sys
import threading
import time
from pathlib import Path

from nora_ui_smoke import APP, adb, install, launch, screen, decline_reports, find

if os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted" or os.environ.get("ANDROID_SERIAL") != "emulator-5554":
    raise SystemExit("Requires the disposable Actions emulator")

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tests"))
import ssh_loopback


def exact(*labels):
    for _ in range(6):
        for label, bounds in screen():
            if label in labels:
                tap(bounds)
                return
        time.sleep(.5)
    raise AssertionError("Session control unavailable")


def tap(bounds):
    x, y, u, v = map(int, re.findall(r"\d+", bounds))
    adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
    time.sleep(.8)


def prepare(profile, kind):
    if "package:" + APP in adb("shell", "pm", "list", "packages", APP).splitlines():
        adb("uninstall", APP)
    install()
    launch()
    decline_reports()
    adb("shell", "am", "force-stop", APP)
    adb("shell", "am", "start", "-W", "-n", APP + "/com.v2ray.ang.ui.UrlSchemeActivity",
        "-a", "android.intent.action.SEND", "-t", "text/plain", "--es",
        "android.intent.extra.TEXT", shlex.quote(profile))
    find("وارد کردن", tap=True)
    time.sleep(2)
    find("انتخاب لوکیشن", tap=True)
    find(kind + " · ")
    exact("انتخاب")


def handle_consent():
    # Only Android's VPN confirmation in the disposable CI AVD.
    from xml.etree import ElementTree
    nodes = ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/nora-test.xml"))
    for item in nodes.iter("node"):
        package, resource = item.get("package"), item.get("resource-id")
        if package != "com.android.vpndialogs":
            continue
        if resource == "android:id/button1" and item.get("enabled") == "true" and item.get("text", "").lower() == "ok":
            tap(item.get("bounds"))
            return


def connect(kind):
    exact("اتصال NoraProxy", "اتصال")
    find("اتصال به " + kind)
    exact("اتصال")
    deadline = time.monotonic() + 65
    categories = {
        "راه‌اندازی تونل انجام نشد": "startup", "مجوز اتصال صادر نشد": "permission",
        "پاسخی از DNS": "DNS", "تبادل کلید WireGuard تأیید نشد": "handshake",
        "اثر انگشت SSH با سرور": "host-key", "کلید پذیرفته نشد": "auth",
        "زمان تأیید اتصال تمام شد": "timeout", "ارتباط شبکه قطع شد": "network",
        "سوکت SSH": "protect", "سرور SSH در دسترس": "transport",
        "راه‌اندازی OpenVPN داخلی": "embedded", "گواهی یا تنظیمات TLS": "certificate",
        "قطع اتصال تأیید نشد": "stop", "ارتباط تونل قطع شد": "session",
        "مذاکرهٔ SSH": "handshake", "الگوریتم‌های امن SSH": "crypto",
    }
    last = "pending"
    while time.monotonic() < deadline:
        labels = screen(include_system=True)
        handle_consent()
        # The app requires authenticated inbound tunnel data before reporting online.
        # Probe only after Android installed the fixture-specific TUN host route.
        if kind == "OpenVPN" and has_fixture_route():
            adb("shell", "ping", "-c", "1", "-W", "3", "198.18.96.1")
        for label, bounds in labels:
            if label == "سرویس روشن است" or label == "قطع اتصال NoraProxy":
                return
            for phrase, code in categories.items():
                if phrase in label:
                    last = code
        time.sleep(.5)
    raise AssertionError(kind + " did not reach confirmed online state, category " + last)


def disconnect():
    exact("قطع اتصال NoraProxy", "قطع اتصال")
    for _ in range(10):
        labels = {label for label, _ in screen()}
        if "اتصال NoraProxy" in labels and "قطع اتصال NoraProxy" not in labels:
            assert not any("قطع اتصال تأیید نشد" in label for label in labels)
            return
        time.sleep(.5)
    raise AssertionError("Manual disconnection was not confirmed")


def ssh():
    host = ssh_loopback.paramiko.RSAKey.generate(2048)
    password = secrets.token_urlsafe(24)
    pin = base64.b64encode(hashlib.sha256(host.asbytes()).digest()).decode().rstrip("=")
    dns = threading.Event()
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        listener.listen(4)
        port = listener.getsockname()[1]
        threading.Thread(target=ssh_loopback.serve,
                         args=(listener, host, password, None, threading.Event(), dns),
                         daemon=True).start()
        prepare(f"ssh://test:{password}@10.0.2.2:{port}?hostkey=SHA256:{pin}&dns=192.0.2.53", "SSH")
        for _ in range(2):
            dns.clear()
            connect("SSH")
            assert dns.wait(5), "No DNS probe traversed the SSH session"
            disconnect()
        print("Android SSH TUN, DNS over the pinned SSH channel and two start/stop cycles passed.")


def tool(*args, data=None):
    return subprocess.check_output(args, input=data, stderr=subprocess.DEVNULL, timeout=15).strip()


def wireguard():
    name = "nora-ci-wg"
    server, client = tool("wg", "genkey"), tool("wg", "genkey")
    pub = tool("wg", "pubkey", data=server + b"\n").decode()
    peer = tool("wg", "pubkey", data=client + b"\n").decode()
    tool("sudo", "ip", "link", "add", name, "type", "wireguard")
    try:
        # Only a single synthetic peer with a /32. No default route, NAT or forwarding.
        tool("sudo", "wg", "set", name, "private-key", "/dev/stdin", "listen-port", "0",
             "peer", peer, "allowed-ips", "198.18.92.2/32", data=server + b"\n")
        tool("sudo", "ip", "address", "add", "198.18.92.1/30", "dev", name)
        tool("sudo", "ip", "link", "set", name, "up")
        port = int(tool("sudo", "wg", "show", name, "listen-port"))
        prepare(f"[Interface]\nPrivateKey={client.decode()}\nAddress=198.18.92.2/32\n"
                f"[Peer]\nPublicKey={pub}\nAllowedIPs=198.18.92.1/32\n"
                f"Endpoint=10.0.2.2:{port}\nPersistentKeepalive=2", "WireGuard")
        connect("WireGuard")
        stamp = int(tool("sudo", "wg", "show", name, "latest-handshakes").split()[-1])
        assert abs(time.time() - stamp) < 90, "Host did not confirm a new handshake"
        adb("shell", "ping", "-c", "1", "-W", "4", "198.18.92.1")
        disconnect()
        print("Android WireGuard handshake, bidirectional data through the interface and stop passed.")
    finally:
        tool("sudo", "ip", "link", "delete", name)


def has_fixture_route():
    routes = adb("shell", "ip", "route", "show", "table", "all")
    return bool(re.search(r"^198\.18\.96\.1(?:/32)? dev tun\d+\b", routes, re.M))


def openvpn():
    from nora_openvpn_peer import local_server
    assert "package:de.blinkt.openvpn" not in adb("shell", "pm", "list", "packages"), "Unexpected companion"
    with local_server() as profile:
        prepare(profile, "OpenVPN")
        for _ in range(2):
            connect("OpenVPN")
            assert has_fixture_route(), "OpenVPN route was not installed"
            adb("shell", "ping", "-c", "1", "-W", "4", "198.18.96.1")
            disconnect()
            for _ in range(20):
                if not has_fixture_route():
                    break
                time.sleep(.25)
            assert not has_fixture_route(), "OpenVPN route was not removed"
        print("Nora embedded OpenVPN, two authenticated UDP sessions, data and teardown passed.")


adb("shell", "wm", "size", "1080x2340")
adb("shell", "wm", "density", "420")
adb("shell", "svc", "wifi", "disable")
adb("shell", "cmd", "connectivity", "airplane-mode", "disable")
adb("shell", "svc", "data", "enable")
time.sleep(6)
failures = []
for case in (ssh, wireguard, openvpn):
    try:
        case()
    except Exception as error:
        # Never echo subprocess commands, dumps, tracebacks, secrets or screenshots.
        reason = str(error) if isinstance(error, AssertionError) else type(error).__name__
        print(case.__name__ + " failed: " + reason[:110])
        failures.append(case.__name__)
if failures:
    raise SystemExit("Android local sessions failed: " + ", ".join(failures))
