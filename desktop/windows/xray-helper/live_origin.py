"""Local-only, synthetic HTTP origin for the Windows Xray TUN integration test."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import sys

port_file, marker = sys.argv[1:]
data = marker.encode("ascii")

class Origin(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/nora-tun-check":
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *_):
        pass

with ThreadingHTTPServer(("127.0.0.1", 0), Origin) as server:
    # The PowerShell parent treats file existence as readiness. Publish only
    # after the buffered text is flushed and the handle is closed.
    ready = Path(port_file)
    pending = ready.with_suffix(".tmp")
    pending.write_text(str(server.server_port), encoding="ascii")
    pending.replace(ready)
    server.serve_forever()
