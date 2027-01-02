"""Refuses unknown destinations before any external connection; no network beyond loopback."""
import importlib.util
from pathlib import Path
import socket
import struct
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("active_exit_fixture", Path(__file__).resolve().parents[1] / "scripts/nora_active_exit_fixture.py")
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)


class FixtureTest(unittest.TestCase):
    def test_denies_non_fixture_domains_and_ports(self):
        real_connect = socket.create_connection
        with m.peer() as server, patch.object(m.socket, "create_connection", side_effect=AssertionError("unexpected upstream connection")):
            for domain, port in [(b"example.com", 443), (m.HOST, 80)]:
                with real_connect(server.server_address, timeout=1) as sock:
                    sock.sendall(b"\x05\x01\x00")
                    self.assertEqual(m.read_exact(sock, 2), b"\x05\x00")
                    sock.sendall(b"\x05\x01\x00\x03" + bytes([len(domain)]) + domain + struct.pack("!H", port))
                    self.assertEqual(m.read_exact(sock, 10)[:2], b"\x05\x02")
            self.assertEqual(server.counts, (0,0,0,0))
