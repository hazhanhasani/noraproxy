"""Loopback-only test SOCKS5 peer. Forward only a fixed public synthetic TLS fixture."""
from contextlib import contextmanager
import select
import socket
import socketserver
import struct
import threading

HOST = b"raw.githubusercontent.com"


def read_exact(sock, count):
    data = b""
    while len(data) < count:
        part = sock.recv(count - len(data))
        if not part:
            raise EOFError
        data += part
    return data


class FixtureServer(socketserver.ThreadingTCPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self):
        self.lock = threading.Lock()
        self.connected = 0
        self.completed = 0
        self.up = 0
        self.down = 0
        super().__init__(("127.0.0.1", 0), Handler)

    @property
    def counts(self):
        with self.lock:
            return self.connected, self.completed, self.up, self.down


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        client = self.request
        client.settimeout(8)
        try:
            version, method_count = read_exact(client, 2)
            if version != 5 or 0 not in read_exact(client, method_count):
                return
            client.sendall(b"\x05\x00")
            if read_exact(client, 4) != b"\x05\x01\x00\x03":
                client.sendall(b"\x05\x02\x00\x01" + bytes(6))
                return
            name = read_exact(client, read_exact(client, 1)[0])
            port = struct.unpack("!H", read_exact(client, 2))[0]
            if name != HOST or port != 443:
                client.sendall(b"\x05\x02\x00\x01" + bytes(6))
                return
            # Actual encrypted traffic only to the independently fixed
            # fixture. No HTTP or TLS termination, no arbitrary forwarding.
            with socket.create_connection((HOST.decode("ascii"), 443), timeout=5) as peer:
                with self.server.lock:
                    self.server.connected += 1
                client.sendall(b"\x05\x00\x00\x01\x7f\x00\x00\x01\x00\x00")
                active = [client, peer]
                while active:
                    readable, _, _ = select.select(active, [], [], 12)
                    if not readable:
                        break
                    for src in readable:
                        data = src.recv(16384)
                        dest = peer if src is client else client
                        if not data:
                            active.remove(src)
                            try:
                                dest.shutdown(socket.SHUT_WR)
                            except OSError:
                                pass
                            continue
                        dest.sendall(data)
                        with self.server.lock:
                            if src is client:
                                self.server.up += len(data)
                            else:
                                self.server.down += len(data)
                with self.server.lock:
                    self.server.completed += 1
        except (OSError, EOFError):
            return


@contextmanager
def peer():
    with FixtureServer() as server:
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            yield server
        finally:
            server.shutdown()
            worker.join(timeout=3)
