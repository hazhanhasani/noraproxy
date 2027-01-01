#!/usr/bin/env python3
"""Real loopback proxy/authentication test for the pinned Hiddify CLI; never creates a VPN."""
import argparse
import contextlib
import http.server
import json
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
import threading
import time

try:
    from .hiddify_640_candidate import VERSION, CORE_REVISION, LINUX_SHA, verify_sha256, extract_exact_member
except ImportError:
    from hiddify_640_candidate import VERSION, CORE_REVISION, LINUX_SHA, verify_sha256, extract_exact_member

PROTOCOLS = ("vless", "trojan", "hysteria2", "tuic", "anytls")
UDP = {"hysteria2", "tuic"}
UUID = "00000000-0000-4000-8000-000000000001"
WRONG_UUID = "00000000-0000-4000-8000-000000000002"
PASSWORD = "nora-fixture-only"


def pair(protocol, server_port, socks_port, cert, key, *, authorized=True):
    if (protocol not in PROTOCOLS or not all(isinstance(p, int) and 1024 <= p <= 65535
            for p in (server_port, socks_port)) or server_port == socks_port):
        raise ValueError("invalid loopback fixture")
    # Same exact pinned TLS certificate for the server and client. No fallback
    # or unverified TLS. The only difference in the negative lane is credentials.
    user = {"name": "nora-fixture"}
    auth = {}
    if protocol in ("vless", "tuic"):
        user["uuid"] = UUID
        auth["uuid"] = UUID if authorized else WRONG_UUID
    if protocol != "vless":
        user["password"] = PASSWORD
        auth["password"] = PASSWORD if authorized else "nora-wrong-fixture"
    inbound = {"type": protocol, "tag": "in", "listen": "127.0.0.1",
               "listen_port": server_port, "users": [user],
               "tls": {"enabled": True, "certificate_path": str(cert), "key_path": str(key)}}
    outbound = {"type": protocol, "tag": "out", "server": "127.0.0.1", "server_port": server_port,
                **auth, "tls": {"enabled": True, "server_name": "localhost", "insecure": False,
                                "certificate_path": str(cert)}}
    server = {"log": {"level": "warn"}, "inbounds": [inbound],
              "outbounds": [{"type": "direct", "tag": "out"}], "route": {"final": "out"}}
    client = {"log": {"level": "warn"}, "inbounds": [{"type": "socks", "tag": "in",
              "listen": "127.0.0.1", "listen_port": socks_port}],
              "outbounds": [outbound], "route": {"final": "out"}}
    return server, client


def port(udp=False):
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM if udp else socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def certs(folder):
    cert, key = folder / "cert.pem", folder / "key.pem"
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
                    "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost,IP:127.0.0.1",
                    "-addext", "basicConstraints=critical,CA:TRUE",
                    "-keyout", str(key), "-out", str(cert)], check=True,
                   capture_output=True, timeout=30)
    key.chmod(0o600)
    return cert, key


def config_file(root, label, config):
    path = root / (label + ".json")
    path.write_text(json.dumps(config), encoding="utf-8")
    return path


def check(cli, root, path):
    result = subprocess.run([str(cli), "--disable-color", "-D", str(root), "scheck", "-c", str(path)],
                            capture_output=True, text=True, timeout=20)
    if result.returncode:
        raise RuntimeError(f"Schema check failed for {path.name}: {result.stderr[-500:]}")


@contextlib.contextmanager
def process(cli, root, path):
    # No shell and no sudo. Every config is constructed above with loopback binds only.
    log = root / (path.stem + ".log")
    with log.open("wb") as stream:
        child = subprocess.Popen([str(cli), "--disable-color", "-D", str(root), "srun", "-c", str(path)],
                                 stdout=stream, stderr=subprocess.STDOUT)
        try:
            time.sleep(.8)
            if child.poll() is not None:
                raise RuntimeError(f"Engine failed to start ({path.stem}): {log.read_text(errors='replace')[-800:]}")
            yield child
            if child.poll() is not None:
                raise RuntimeError(f"Engine exited unexpectedly ({path.stem})")
        finally:
            if child.poll() is None:
                child.terminate()
                try:
                    child.wait(timeout=6)
                except subprocess.TimeoutExpired:
                    child.kill()
                    child.wait(timeout=6)


class Origin(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.server.requests.append(self.path)
        self.send_response(200)
        self.end_headers()
        self.wfile.write(self.server.marker.encode("ascii"))

    def log_message(self, *_):
        pass


@contextlib.contextmanager
def origin():
    with http.server.ThreadingHTTPServer(("127.0.0.1", 0), Origin) as server:
        server.marker = secrets.token_hex(16)
        server.requests = []
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            yield server
        finally:
            server.shutdown()
            thread.join(timeout=3)


def request(socks, endpoint, path, seconds):
    return subprocess.run(["curl", "--silent", "--show-error", "--fail", "--noproxy", "",
                           "--max-time", str(seconds), "--proxy", f"socks5h://127.0.0.1:{socks}",
                           f"http://127.0.0.1:{endpoint}{path}"], capture_output=True, text=True,
                          timeout=seconds + 3)


def verify(archive, *, check_only=False):
    verify_sha256(archive, LINUX_SHA)
    with tempfile.TemporaryDirectory(prefix="nora-hiddify-local-") as directory:
        root = Path(directory)
        cli = root / "hiddify-core"
        extract_exact_member(archive, "hiddify-core-linux-amd64-glibc/hiddify-core", cli, 300_000_000)
        cli.chmod(0o700)
        version = subprocess.run([str(cli), "--disable-color", "version"], capture_output=True,
                                 text=True, check=True, timeout=15).stdout
        if f"hiddify-core version {VERSION}" not in version or f"Revision: {CORE_REVISION}" not in version:
            raise RuntimeError("wrong binary revision")
        cert, key = certs(root)
        passed = []
        for protocol in PROTOCOLS:
            server_port, socks_port = port(protocol in UDP), port()
            while socks_port == server_port:
                socks_port = port()
            server, client = pair(protocol, server_port, socks_port, cert, key)
            _, unauthorized = pair(protocol, server_port, socks_port, cert, key, authorized=False)
            server_file = config_file(root, protocol + "-server", server)
            client_file = config_file(root, protocol + "-client", client)
            bad_file = config_file(root, protocol + "-bad-client", unauthorized)
            for path in (server_file, client_file, bad_file):
                check(cli, root, path)
            print(f"{protocol}: exact pinned schema checked", flush=True)
            if check_only:
                continue
            with origin() as http, process(cli, root, server_file):
                with process(cli, root, client_file):
                    result = request(socks_port, http.server_port, "/authenticated", 12)
                    if result.returncode or result.stdout != http.marker or http.requests != ["/authenticated"]:
                        raise RuntimeError(f"{protocol}: exact loopback response not proven")
                with process(cli, root, bad_file):
                    rejected = request(socks_port, http.server_port, "/unauthorized", 5)
                    if rejected.returncode == 0 or "/unauthorized" in http.requests or http.requests != ["/authenticated"]:
                        raise RuntimeError(f"{protocol}: unauthorized request unexpectedly reached origin")
                passed.append(protocol)
                print(f"{protocol}: real TLS proxy reached localhost; wrong credentials rejected", flush=True)
        return {"version": VERSION, "revision": CORE_REVISION,
                "schema_checked": list(PROTOCOLS),
                "linux_loopback_authenticated": passed,
                "android_vpn_verified": False, "windows_vpn_verified": False}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--linux-archive", required=True, type=Path)
    parser.add_argument("--check-only", action="store_true", help="Schema only; does not assert transport success")
    args = parser.parse_args()
    print(json.dumps(verify(args.linux_archive, check_only=args.check_only), indent=2))
