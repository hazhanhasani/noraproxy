"""Disposable localhost-only slow subscription fixture, shared by CI and unit tests.

No network service outside the runner; the AVD reaches it only through adb reverse.
The response never contains a usable profile, so a failed refresh cannot replace
saved data. Client cancellation is observed at the socket, not guessed from UI.
"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import select
from socketserver import BaseRequestHandler, TCPServer
import threading
import time


class SlowSubscription:
    def __init__(self, interval=0.15):
        if not 0.001 <= interval <= 1:
            raise ValueError("Invalid fixture trickle interval")
        self._changed = threading.Condition()
        self._stop = threading.Event()
        self._requests = 0
        self._aborts = 0
        self._ping_connections = 0
        fixture = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, *_):
                pass

            def do_GET(self):
                self.close_connection = True
                if self.path in ("/qa-state", "/qa-ping"):
                    # Test-only, localhost-only read of real socket events. The
                    # native UI driver can distinguish cancellation from timeout.
                    body = (",".join(map(str, fixture.counts)) if self.path == "/qa-state"
                            else str(fixture.ping_connections)).encode("ascii")
                    self.send_response(200)
                    self.send_header("Content-Type", "text/plain")
                    self.send_header("Content-Length", str(len(body)))
                    self.send_header("Connection", "close")
                    self.end_headers()
                    self.wfile.write(body)
                    return
                if self.path != "/subscription":
                    self.send_error(404)
                    return
                with fixture._changed:
                    fixture._requests += 1
                    fixture._changed.notify_all()
                try:
                    self.send_response(200)
                    self.send_header("Content-Type", "text/plain")
                    self.send_header("Content-Length", "8192")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    self.wfile.write(b"#")
                    self.wfile.flush()
                    deadline = time.monotonic() + 70
                    while not fixture._stop.is_set() and time.monotonic() < deadline:
                        if select.select([self.connection], [], [], interval)[0]:
                            # No pipelining is expected: a readable zero-length
                            # peer socket proves the client terminated the request.
                            if not self.connection.recv(1):
                                fixture._record_abort()
                            return
                        self.wfile.write(b"#")
                        self.wfile.flush()
                except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                    if not fixture._stop.is_set():
                        fixture._record_abort()

        self._server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self._server.daemon_threads = True
        self._thread = threading.Thread(target=self._server.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True)

        class PingPeer(BaseRequestHandler):
            def handle(self):
                # Record only a TCP accept, never read or log payloads.
                with fixture._changed:
                    fixture._ping_connections += 1
                    fixture._changed.notify_all()

        self._ping_server = TCPServer(("127.0.0.1", 0), PingPeer)
        self._ping_thread = threading.Thread(target=self._ping_server.serve_forever,
                                             kwargs={"poll_interval": 0.05}, daemon=True)


    @property
    def address(self):
        return self._server.server_address

    @property
    def ping_address(self):
        return self._ping_server.server_address

    @property
    def ping_connections(self):
        with self._changed:
            return self._ping_connections

    def wait_for_ping(self, timeout):
        with self._changed:
            return self._changed.wait_for(lambda: self._ping_connections > 0, timeout)

    @property
    def counts(self):
        with self._changed:
            return self._requests, self._aborts

    def _record_abort(self):
        with self._changed:
            self._aborts += 1
            self._changed.notify_all()

    def wait_for_requests(self, count, timeout):
        with self._changed:
            return self._changed.wait_for(lambda: self._requests >= count, timeout)

    def wait_for_aborts(self, count, timeout):
        with self._changed:
            return self._changed.wait_for(lambda: self._aborts >= count, timeout)

    def __enter__(self):
        self._thread.start()
        self._ping_thread.start()
        return self

    def __exit__(self, *_):
        self._stop.set()
        self._server.shutdown()
        self._server.server_close()
        self._thread.join(timeout=2)
        self._ping_server.shutdown()
        self._ping_server.server_close()
        self._ping_thread.join(timeout=2)
