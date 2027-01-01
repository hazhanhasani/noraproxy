import socket
import unittest
from scripts.nora_refresh_fixture import SlowSubscription


class SlowSubscriptionTest(unittest.TestCase):
    def test_abort_closes_real_slow_response_and_counts_each_visit(self):
        with SlowSubscription(interval=0.02) as fixture:
            self.assertEqual(fixture.address[0], "127.0.0.1")
            for attempt in (1, 2):
                with socket.create_connection(fixture.address, timeout=2) as client:
                    client.sendall(b"GET /subscription HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                    self.assertTrue(fixture.wait_for_requests(attempt, timeout=2))
                    response = b""
                    while b"\r\n\r\n" not in response:
                        chunk = client.recv(4096)
                        self.assertTrue(chunk, "response closed before headers")
                        response += chunk
                    self.assertIn(b"200 OK", response)
                    self.assertIn(b"Content-Length: 8192", response)
                    client.shutdown(socket.SHUT_RDWR)
                self.assertTrue(fixture.wait_for_aborts(attempt, timeout=2))
            self.assertEqual(fixture.counts, (2, 2))

    def test_state_endpoint_observes_live_and_closed_sockets_without_counting_probes(self):
        from urllib.request import urlopen
        with SlowSubscription(interval=0.02) as fixture:
            state = f"http://127.0.0.1:{fixture.address[1]}/qa-state"
            with urlopen(state, timeout=2) as response:
                self.assertEqual(response.read(), b"0,0")
            with socket.create_connection(fixture.address, timeout=2) as client:
                client.sendall(b"GET /subscription HTTP/1.1\r\nHost: localhost\r\n\r\n")
                self.assertTrue(fixture.wait_for_requests(1, timeout=2))
                with urlopen(state, timeout=2) as response:
                    self.assertEqual(response.read(), b"1,0")
                client.shutdown(socket.SHUT_RDWR)
            self.assertTrue(fixture.wait_for_aborts(1, timeout=2))
            with urlopen(state, timeout=2) as response:
                self.assertEqual(response.read(), b"1,1")

    def test_ping_peer_counts_real_tcp_connection_separately(self):
        from urllib.request import urlopen
        with SlowSubscription(interval=0.02) as fixture:
            self.assertEqual(fixture.ping_address[0], "127.0.0.1")
            state = f"http://127.0.0.1:{fixture.address[1]}/qa-ping"
            with urlopen(state, timeout=2) as response:
                self.assertEqual(response.read(), b"0")
            with socket.create_connection(fixture.ping_address, timeout=2):
                self.assertTrue(fixture.wait_for_ping(timeout=2))
            with urlopen(state, timeout=2) as response:
                self.assertGreaterEqual(int(response.read()), 1)
            self.assertEqual(fixture.counts, (0, 0))

    def test_unrelated_path_is_rejected_without_counting_a_refresh(self):
        with SlowSubscription(interval=0.02) as fixture:
            with socket.create_connection(fixture.address, timeout=2) as client:
                client.sendall(b"GET /unrelated HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                self.assertIn(b"404", client.recv(4096))
            self.assertEqual(fixture.counts, (0, 0))


class RefreshFixtureReleaseIsolationTest(unittest.TestCase):
    def test_instrumentation_only_staged_on_pull_requests(self):
        from pathlib import Path
        root = Path(__file__).resolve().parents[1]
        workflow = (root / ".github/workflows/native-vpn.yml").read_text(encoding="utf-8")
        self.assertIn("- name: Build isolated subscription refresh instrumentation", workflow)
        stage = workflow.split("- name: Build isolated subscription refresh instrumentation", 1)[1].split("- name:", 1)[0]
        self.assertIn("if: github.event_name == 'pull_request'", stage)
        self.assertIn("src/androidTest/", stage)
        self.assertIn(":app:assemblePlaystoreDebugAndroidTest", stage)
        self.assertNotIn("src/main/", stage)
        self.assertIn("NoraProxy-Refresh-Instrumentation", workflow)
        self.assertIn("nora_refresh_emulator_qa.py debug/*_x86_64.apk refresh-fixture/*.apk", workflow)
        prepare = (root / "scripts/prepare_native_vpn.py").read_text(encoding="utf-8")
        self.assertNotIn("NoraRefreshFixtureTest", prepare)


if __name__ == "__main__":
    unittest.main()
