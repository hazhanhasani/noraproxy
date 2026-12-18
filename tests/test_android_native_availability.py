"""Structural checks complement the signed-app emulator behavior checks."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1] / "native-vpn"


class NativeAvailabilityContract(unittest.TestCase):
    def read(self, path):
        return (ROOT / path).read_text(encoding="utf-8")

    def test_android_service_and_engine_refuse_disabled_profiles_before_start(self):
        session = self.read("protocols/NativeSession.kt")
        self.assertIn("if (!row.kind.available) return false", session)
        self.assertLess(session.index("if (!saved.row.kind.available"), session.index("cm.registerNetworkCallback"))
        engine = self.read("protocols/OpenEngine.kt")
        self.assertLess(engine.index("if (!spec.kind.available)"), engine.index("OpenCore(session)"))

    def test_ui_hides_the_protocol_and_preserves_encrypted_profile_rows(self):
        profiles = self.read("protocols/TunnelProfiles.kt")
        self.assertIn('OPENVPN("OpenVPN", "ovpn", available = false)', profiles)
        vault = self.read("protocols/TunnelVault.kt")
        self.assertIn("data.forEach { p ->", vault)
        self.assertIn("index.value = data.map { it.row }.filter { it.kind.available }", vault)
        self.assertIn("read(context).map { it.row }.filter { it.kind.available }", vault)
        screen = self.read("NoraMainScreen.kt")
        self.assertNotIn("OpenVPN", screen)
        self.assertIn("!kind.available", self.read("NoraSubscriptionImport.kt"))

    def test_historical_copy_is_filtered_before_search_and_display(self):
        notes = self.read("NoraReleaseNotes.kt")
        self.assertIn(".filter(TunnelKind.Companion::showReleaseLine)", notes)
        self.assertIn(".filter(TunnelKind.Companion::showReleaseLine)", self.read("NoraUpdater.kt"))
        self.assertIn("!it.available && line.contains(it.label, ignoreCase = true)", self.read("protocols/TunnelProfiles.kt"))
        self.assertNotIn("application/x-openvpn-profile", (ROOT.parent / "scripts/nora_protocols.py").read_text())

    def test_offline_parser_remains_usable_for_archived_profiles(self):
        profiles = self.read("protocols/TunnelProfiles.kt")
        self.assertIn("TunnelKind.OPENVPN -> OpenSpec.parse(text)", profiles)
        self.assertIn("TunnelKind.WIREGUARD -> WireSpec.parse(text)", profiles)


if __name__ == "__main__":
    unittest.main()
