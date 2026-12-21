import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from nora_theme_emulator_qa import globe_crop, phase_zone, vpn_network_id


class ThemeEmulatorEvidence(unittest.TestCase):
    def test_fixed_zone_covers_every_utc_hour(self):
        for utc in range(24):
            for desired in (9, 21):
                with self.subTest(utc=utc, desired=desired):
                    zone = phase_zone(utc, desired)
                    minutes = int(zone.removeprefix("Etc/GMT")) if zone != "Etc/UTC" else 0
                    self.assertEqual(desired, (utc - minutes) % 24)
                    self.assertLessEqual(abs(minutes), 12)

    def test_reports_one_actual_vpn_network_agent(self):
        sample = """Current Networks:
 NetworkAgentInfo{network{100} handle{1} ni{WIFI CONNECTED extra:} nc{[ Transports: WIFI ]}}
 NetworkAgentInfo{network{102} handle{2} ni{VPN CONNECTED extra:} nc{[ Transports: WIFI|VPN ]}}
   NetworkRequest [ REQUEST id=9, [ Transports: VPN ] ]
"""
        self.assertEqual(102, vpn_network_id(sample))
        with self.assertRaises(AssertionError):
            vpn_network_id(sample.replace("network{102}", "other"))
        history = "Network transition history:\n NetworkAgentInfo{network{122} ni{VPN CONNECTED}}\n"
        self.assertEqual(102, vpn_network_id(sample + history))
        with self.assertRaises(AssertionError):
            vpn_network_id(sample + " NetworkAgentInfo{network{122} ni{VPN CONNECTED}}\n")

    def test_orbit_sample_stays_away_from_rtl_status_and_timer(self):
        left, top, right, bottom = globe_crop(1080, 2340, "[601,281][951,354]")
        self.assertLess(right, 601)
        self.assertLess(left, right)
        self.assertLess(top, bottom)
        self.assertGreaterEqual(top, 281)
        self.assertLessEqual(bottom, 354)
        with self.assertRaises(AssertionError):
            globe_crop(1080, 2340, "[95,281][410,354]")
