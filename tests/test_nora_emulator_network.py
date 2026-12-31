import re
import socket
import unittest
from unittest.mock import Mock

from scripts.nora_emulator_network import host_reachable, prepare_network


class EmulatorNetworkTest(unittest.TestCase):
    def test_device_guard_runs_before_radio_changes(self):
        adb = Mock(return_value="0")
        with self.assertRaises(RuntimeError):
            prepare_network(adb)
        adb.assert_called_once_with("shell", "getprop", "ro.kernel.qemu")

    def test_existing_route_does_not_force_reassociation(self):
        adb = Mock(return_value="1")
        prepare_network(adb, lambda _: True, lambda _: None)
        adb.assert_any_call("shell", "svc", "wifi", "enable")
        self.assertNotIn("connect-network", str(adb.call_args_list))

    def test_waits_until_local_peer_is_reachable(self):
        adb = Mock(return_value="1")
        probe = Mock(side_effect=[False] * 5 + [True])
        prepare_network(adb, probe, lambda _: None)
        self.assertEqual(6, probe.call_count)
        self.assertIn("AndroidWifi", str(adb.call_args_list))
        with self.assertRaisesRegex(AssertionError, "local test host"):
            prepare_network(adb, lambda _: False, lambda _: None)

    def test_challenge_must_arrive_on_a_real_loopback_socket(self):
        def simulate_guest(_, command):
            marker, port = re.search(r"echo ([a-f0-9]+) .* 10\.0\.2\.2 (\d+)", command).groups()
            with socket.create_connection(("127.0.0.1", int(port)), timeout=2) as peer:
                peer.sendall((reply(marker) + "\n").encode())
        reply = lambda marker: marker
        self.assertTrue(host_reachable(simulate_guest))
        reply = lambda marker: "wrong"
        self.assertFalse(host_reachable(simulate_guest))
