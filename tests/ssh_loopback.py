"""Run a test command twice against a disposable SSH server. Requires Paramiko 5.1.
Only two destinations are accepted. Both are served in-process, without forwarding any traffic.
Example from the staged V2rayNG directory:
  python /path/to/tests/ssh_loopback.py ./gradlew --no-daemon :app:testPlaystoreDebugUnitTest \
      --tests '*NativeTunnelTest*' --rerun-tasks
On Windows use the same runner with dotnet run --project desktop/windows/NoraProxy.Windows.Tests.
"""
import base64
import hashlib
import io
import os
import secrets
import socket
import struct
import subprocess
import sys
import threading

import paramiko


def encode(data):
    return base64.b64encode(data).decode("ascii")


def receive(channel, count):
    value = bytearray()
    while len(value) < count:
        part = channel.recv(count - len(value))
        if not part:
            raise EOFError
        value.extend(part)
    return bytes(value)


class Peer(paramiko.ServerInterface):
    def __init__(self, password, identity):
        self.password = password
        self.identity = identity
        self.destinations = {}

    def get_allowed_auths(self, username):
        return "publickey,password"

    def check_auth_password(self, username, password):
        valid = username == "test" and secrets.compare_digest(password, self.password)
        return paramiko.AUTH_SUCCESSFUL if valid else paramiko.AUTH_FAILED

    def check_auth_publickey(self, username, key):
        valid = username == "test" and key == self.identity
        return paramiko.AUTH_SUCCESSFUL if valid else paramiko.AUTH_FAILED

    def check_channel_direct_tcpip_request(self, chanid, origin, destination):
        if destination not in (("127.0.0.1", 7681), ("192.0.2.53", 53)):
            return paramiko.OPEN_FAILED_ADMINISTRATIVELY_PROHIBITED
        self.destinations[chanid] = destination
        return paramiko.OPEN_SUCCEEDED


def serve(listener, hostkey, password, identity, witnessed, dns_probe=None):
    while True:
        try:
            sock, _ = listener.accept()
        except OSError:
            return
        peer = Peer(password, identity)
        transport = paramiko.Transport(sock)
        transport.add_server_key(hostkey)
        try:
            transport.start_server(server=peer)
            while transport.is_active():
                channel = transport.accept(8)
                if channel is None:
                    break
                with channel:
                    channel.settimeout(5)
                    _, port = peer.destinations.pop(channel.get_id())
                    if port == 7681:
                        payload = receive(channel, 5)
                        if payload == b"hello":
                            channel.sendall(payload)
                            witnessed.set()
                    else:
                        length, = struct.unpack("!H", receive(channel, 2))
                        if not 12 <= length <= 4096:
                            break
                        query = receive(channel, length)
                        # A bounded, empty NOERROR response for the test's root NS query.
                        if dns_probe is not None and query[12:] == b"\x07example\x03com\x00\x00\x01\x00\x01":
                            dns_probe.set()
                        answer = query[:2] + b"\x81\x80" + query[4:]
                        channel.sendall(struct.pack("!H", len(answer)) + answer)
        except (EOFError, OSError, paramiko.SSHException):
            pass  # The wrong-pin case deliberately terminates during negotiation.
        finally:
            transport.close()


def run(command):
    if not command:
        raise SystemExit("Supply the local test command as arguments")
    hostkey = paramiko.RSAKey.generate(2048)
    identity = paramiko.RSAKey.generate(2048)
    password = secrets.token_urlsafe(24)
    pem = io.StringIO()
    identity.write_private_key(pem, password=password)
    pin = encode(hashlib.sha256(hostkey.asbytes()).digest()).rstrip("=")
    key = encode(pem.getvalue().encode("ascii"))
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        listener.listen(4)
        port = listener.getsockname()[1]
        witnessed = threading.Event()
        threading.Thread(target=serve, args=(listener, hostkey, password, identity, witnessed),
                         daemon=True).start()
        for auth, query in (("test:" + password, ""), ("test", f"key={key}&passphrase={password}&")):
            witnessed.clear()
            profile = f"ssh://{auth}@127.0.0.1:{port}?{query}hostkey=SHA256:{pin}"
            subprocess.run(command, env=dict(os.environ, NORA_LOOPBACK_SSH=profile), check=True)
            if not witnessed.is_set():
                raise SystemExit("The test command did not exercise the local tunnel")
    print("Both SSH authentication methods and loopback forwarding passed.")


if __name__ == "__main__":
    run(sys.argv[1:])
