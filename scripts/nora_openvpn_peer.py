"""Temporary mTLS peer for Android CI. No public endpoints, default route or IP forwarding."""
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from pathlib import Path
import ipaddress
import os
import socket
import subprocess
import tempfile
import time
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID


def identity(name, issuer=None, authority=None, server=False):
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    subject = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, name)])
    ca = issuer is None
    now = datetime.now(timezone.utc)
    cert = (x509.CertificateBuilder().subject_name(subject).issuer_name(subject if ca else issuer.subject)
            .not_valid_before(now - timedelta(hours=1)).not_valid_after(now + timedelta(hours=1))
            .serial_number(x509.random_serial_number()).public_key(key.public_key())
            .add_extension(x509.BasicConstraints(ca=ca, path_length=None), critical=True)
            .add_extension(x509.KeyUsage(True, False, not ca, False, False, ca, ca, False, False), critical=True))
    if not ca:
        purpose = ExtendedKeyUsageOID.SERVER_AUTH if server else ExtendedKeyUsageOID.CLIENT_AUTH
        cert = cert.add_extension(x509.ExtendedKeyUsage([purpose]), critical=False)
    return cert.sign(key if ca else authority, hashes.SHA256()), key


def pem(item):
    if isinstance(item, x509.Certificate):
        data = item.public_bytes(serialization.Encoding.PEM)
    else:
        data = item.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                  serialization.NoEncryption())
    return data.decode("ascii")


@contextmanager
def local_server():
    if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted":
        raise RuntimeError("Only disposable CI peers are supported")
    network = ipaddress.ip_network("198.18.96.0/24")
    if subprocess.check_output(["ip", "route", "show", "exact", str(network)]).strip():
        raise AssertionError("OpenVPN test route already exists")
    ca, root = identity("NoraTestCA")
    server, server_key = identity("NoraTestServer", ca, root, server=True)
    client, client_key = identity("NoraTestClient", ca, root)
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    with tempfile.TemporaryDirectory() as output:
        directory = Path(output)
        for name, item in (("ca", ca), ("server", server), ("key", server_key)):
            path = directory / name
            path.write_text(pem(item), encoding="ascii")
            path.chmod(0o600)
        process = subprocess.Popen([
            "sudo", "-n", "timeout", "-s", "INT", "220", "/usr/sbin/openvpn",
            "--local", "127.0.0.1", "--port", str(port), "--proto", "udp4",
            "--dev", "noracivpn", "--dev-type", "tun", "--disable-dco",
            "--topology", "subnet", "--server", str(network.network_address), str(network.netmask),
            "--ca", str(directory / "ca"), "--cert", str(directory / "server"),
            "--key", str(directory / "key"), "--dh", "none", "--verb", "0",
            "--tls-version-min", "1.2", "--remote-cert-tls", "client"
        ], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            for _ in range(50):
                if process.poll() is not None:
                    raise AssertionError("OpenVPN test peer did not start")
                if Path("/sys/class/net/noracivpn").exists():
                    break
                time.sleep(.2)
            else:
                raise AssertionError("OpenVPN test peer missing interface")
            yield (f"client\ndev tun\nremote 10.0.2.2 {port} udp\nnobind\nremote-cert-tls server\n"
                   "route-nopull\nroute 198.18.96.1 255.255.255.255\nverify-x509-name NoraTestServer name\n"
                   f"<ca>\n{pem(ca)}</ca>\n<cert>\n{pem(client)}</cert>\n<key>\n{pem(client_key)}</key>")
        finally:
            if process.poll() is None:
                process.terminate()
            process.wait(timeout=15)
            if Path("/sys/class/net/noracivpn").exists():
                raise AssertionError("OpenVPN test peer interface was not removed")
