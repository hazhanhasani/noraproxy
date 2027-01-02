"""Integration contracts for the exact prepared Android sources (runtime behavior also has Kotlin tests)."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class ReviewRoutes(unittest.TestCase):
    def test_review_rows_have_edit_action_not_connect_action(self):
        main = (ROOT / "native-vpn/NoraMainScreen.kt").read_text()
        self.assertIn("val displayableRoutes = remember(ranked)", main)
        self.assertIn("if (route.muxReview != null) configDetails = route", main)
        self.assertIn("review = route.muxReview != null", main)

    def test_review_is_excluded_before_network_measurement(self):
        overlay = (ROOT / "scripts/nora_mux_review_overlay.py").read_text()
        self.assertIn("if (profile.noraMuxReason() != null) return@launch", overlay)
        self.assertIn("if (profileItem.noraMuxReason() != null) return null", overlay)

    def test_core_rejects_review_before_partial_chain_or_direct_fallback(self):
        overlay = (ROOT / "scripts/nora_mux_review_overlay.py").read_text()
        self.assertIn('require(config.noraMuxReason() == null)', overlay)
        self.assertIn('require(configContext.resolvedOutbounds.none', overlay)
        self.assertIn('resolved.entry.profile.noraMuxReason() != null', overlay)
        self.assertIn('resolved.resolvedEntries.any { it.profile.noraMuxReason() != null }', overlay)

    def test_mobile_and_tv_acknowledgment_reaches_validated_save_only(self):
        overlay = (ROOT / "scripts/nora_mux_review_overlay.py").read_text()
        self.assertIn("noraMuxResolution(state.noraMuxAcknowledged)", overlay)
        self.assertIn("noraMuxResolution(draft.noraMuxAcknowledged)", overlay)
        self.assertIn("NoraMuxReviewPolicy.Resolution.Clear -> config.noraLegacyMuxReview = null", overlay)
        self.assertIn("noraMuxInput().inputIssue()", overlay)
        self.assertIn("noraMuxAcknowledged", overlay)
        self.assertIn("noraMuxTcpInput", overlay)

if __name__ == "__main__":
    unittest.main()
