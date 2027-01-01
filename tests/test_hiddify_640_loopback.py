import unittest
from scripts import hiddify_640_loopback as qa


class HiddifyLoopbackPolicy(unittest.TestCase):
    def test_exact_five_protocols_have_only_local_inbound_and_outbound(self):
        for protocol in qa.PROTOCOLS:
            server, client = qa.pair(protocol, 43001, 43002, "/tmp/test.crt", "/tmp/test.key")
            self.assertEqual(len(server["inbounds"]), 1)
            self.assertEqual(server["inbounds"][0]["listen"], "127.0.0.1")
            self.assertEqual(server["inbounds"][0]["type"], protocol)
            self.assertEqual(client["inbounds"][0]["listen"], "127.0.0.1")
            self.assertEqual(client["outbounds"][0]["type"], protocol)
            self.assertEqual(client["outbounds"][0]["server"], "127.0.0.1")
            self.assertEqual(client["outbounds"][0]["server_port"], 43001)
            self.assertEqual(client["route"]["final"], client["outbounds"][0]["tag"])
            self.assertEqual(len(client["outbounds"]), 1)
            self.assertEqual(server["outbounds"], [{"type": "direct", "tag": "out"}])

    def test_tls_validates_exact_ephemeral_ca_and_never_uses_insecure(self):
        for protocol in qa.PROTOCOLS:
            server, client = qa.pair(protocol, 43001, 43002, "/tmp/test.crt", "/tmp/test.key")
            tls = client["outbounds"][0]["tls"]
            self.assertTrue(tls["enabled"])
            self.assertEqual(tls["server_name"], "localhost")
            self.assertFalse(tls["insecure"])
            self.assertEqual(tls["certificate_path"], "/tmp/test.crt")
            self.assertEqual(server["inbounds"][0]["tls"]["key_path"], "/tmp/test.key")

    def test_wrong_credentials_do_not_change_transport_or_fallback(self):
        for protocol in qa.PROTOCOLS:
            original, good = qa.pair(protocol, 43001, 43002, "/tmp/test.crt", "/tmp/test.key")
            server, bad = qa.pair(protocol, 43001, 43002, "/tmp/test.crt", "/tmp/test.key", authorized=False)
            self.assertEqual(original, server)
            self.assertEqual(good["route"], bad["route"])
            self.assertNotEqual(good["outbounds"][0], bad["outbounds"][0])
            self.assertEqual(good["outbounds"][0]["tls"], bad["outbounds"][0]["tls"])

    def test_rejects_nonfixture_protocol_and_ports(self):
        for name, a, b in (("bad", 43001, 43002), ("vless", 0, 43002), ("vless", 43001, 43001)):
            with self.assertRaises(ValueError):
                qa.pair(name, a, b, "/tmp/test.crt", "/tmp/test.key")
