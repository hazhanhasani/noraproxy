"""The SDK's presentation flag must never hold Nora's own route/power controls."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class AdControlIndependenceTest(unittest.TestCase):
    def test_returned_app_does_not_gate_vpn_operations_on_ad_completion(self):
        screen = (ROOT / 'native-vpn/NoraMainScreen.kt').read_text()
        for start, end in (
            ('val startOrStop: () -> Unit = {', 'val openAdvancedProfiles = {'),
            ('val routeBlock = when {', 'val canChooseRoute ='),
            ('fun canProbeActive()', 'val probeEnabled ='),
            ('val openAdvancedProfiles = {', 'val ambient ='),
        ):
            with self.subTest(start=start):
                section = screen.split(start,1)[1].split(end,1)[0]
                self.assertNotIn('adShowing', section)
        self.assertNotIn('waiting = powerPending || adShowing', screen)
        # Do not accidentally remove ads from the confirmed connection path.
        self.assertIn('mainViewModel.noraPower.takeConnectedAd()', screen)
        self.assertIn('tapsell.onVpnConnected()', screen)
        self.assertIn('!showReportConsent && !adShowing', screen)

    def test_missing_callback_fixture_is_debug_variant_only(self):
        debug = (ROOT / 'native-vpn/NoraAdFixtureDebug.kt').read_text()
        release = (ROOT / 'native-vpn/NoraAdFixtureRelease.kt').read_text()
        self.assertIn('BuildConfig.DEBUG', debug)
        self.assertIn('Build.HARDWARE', debug)
        self.assertIn('simulate_missing_ad_completion', debug)
        self.assertNotIn('getSharedPreferences', release)
        self.assertNotIn('simulate_missing_ad_completion', release)
        self.assertIn('= false', release)
        script = (ROOT / 'scripts/prepare_native_vpn.py').read_text()
        self.assertIn('("debug", "NoraAdFixtureDebug.kt")', script)
        self.assertIn('("release", "NoraAdFixtureRelease.kt")', script)
