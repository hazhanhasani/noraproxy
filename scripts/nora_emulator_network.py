"""Network readiness checks for Nora's disposable Android emulator tests."""
import secrets
import socket
import time


def host_reachable(adb):
    """Prove the AVD can reach a fresh loopback listener without touching any external server."""
    marker = secrets.token_hex(8).encode("ascii")
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        listener.listen(1)
        listener.settimeout(.5)
        port = listener.getsockname()[1]
        # Bound both connect and teardown. Check the bytes received on the host,
        # independent of the exit status of the guest's netcat implementation.
        adb("shell", f"echo {marker.decode()} | timeout 3 toybox nc -w 2 10.0.2.2 {port} >/dev/null 2>&1 || true")
        try:
            with listener.accept()[0] as peer:
                peer.settimeout(1)
                with peer.makefile("rb") as stream:
                    return stream.readline(32).strip() == marker
        except OSError:
            return False


def prepare_network(adb, probe=host_reachable, pause=time.sleep):
    """A fresh AVD may have an emulated Wi-Fi adapter but no usable SIM."""
    if adb("shell", "getprop", "ro.kernel.qemu") != "1":
        raise RuntimeError("Requires the disposable Android emulator")
    adb("shell", "cmd", "connectivity", "airplane-mode", "disable")
    adb("shell", "svc", "data", "enable")
    adb("shell", "svc", "wifi", "enable")
    for attempt in range(12):
        pause(2)
        if probe(adb):
            return
        if attempt == 4:
            # AndroidWifi is the emulator's built-in virtual access point.
            adb("shell", "cmd wifi connect-network AndroidWifi open >/dev/null 2>&1 || true")
    raise AssertionError("AVD could not reach its local test host before VPN startup")
