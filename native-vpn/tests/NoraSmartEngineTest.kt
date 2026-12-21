package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSmartEngineTest {
    private fun node(guid: String, country: String, ping: Long) =
        NoraNode(guid, country, country, "🌐", ping)

    @Test fun handoverDoesNotReportLossWhenReplacementCapabilitiesArrive() {
        val changes = mutableListOf<Pair<String?, String?>>()
        val tracker = NoraNetworkTracker<String> { old, new -> changes.add(old to new) }
        tracker.available("wifi-id")
        tracker.capabilities("wifi-id", "wifi", validated = true)
        tracker.available("mobile-id")
        tracker.lost("wifi-id")
        assertTrue(tracker.lossPending)
        tracker.capabilities("mobile-id", "cellular", validated = true)
        tracker.settleLoss()
        assertFalse(tracker.lossPending)
        assertEquals(listOf(null to "wifi", "wifi" to "cellular"), changes)
    }

    @Test fun staleCapabilitiesCannotUndoTrueLossAndItIsReportedOnlyOnce() {
        val changes = mutableListOf<Pair<String?, String?>>()
        val tracker = NoraNetworkTracker<String> { old, new -> changes.add(old to new) }
        tracker.available("wifi-id")
        tracker.capabilities("wifi-id", "wifi", validated = true)
        tracker.lost("wifi-id")
        tracker.capabilities("wifi-id", "wifi", validated = true)
        assertTrue(tracker.lossPending)
        tracker.settleLoss()
        tracker.settleLoss()
        assertEquals(listOf(null to "wifi", "wifi" to null), changes)
    }

    @Test fun unrelatedLossDoesNotReplaceActiveWifiAndResetDiscardsPendingLoss() {
        val changes = mutableListOf<Pair<String?, String?>>()
        val tracker = NoraNetworkTracker<String> { old, new -> changes.add(old to new) }
        tracker.available("wifi-id")
        tracker.capabilities("wifi-id", "wifi", validated = true)
        tracker.available("mobile-id")
        tracker.capabilities("mobile-id", "cellular", validated = true)
        tracker.lost("mobile-id")
        assertFalse(tracker.lossPending)
        tracker.lost("wifi-id")
        tracker.reset()
        tracker.settleLoss()
        assertEquals(listOf(null to "wifi"), changes)
    }

    @Test fun selectsLowestMeasuredLatencyWithoutUnknowns() {
        val smart = NoraSmartEngine()
        assertEquals("fast", smart.bestRoute(listOf(
            node("unknown", "DE", 0), node("slow", "DE", 220), node("fast", "DE", 60)
        ), null)?.guid)
    }

    @Test fun neverCrossesManuallyChosenCountry() {
        val smart = NoraSmartEngine()
        assertEquals("german", smart.bestRoute(listOf(
            node("usa", "US", 15), node("german", "DE", 70)
        ), "DE")?.guid)
        assertNull(smart.bestRoute(listOf(node("usa", "US", 15)), "DE"))
    }

    @Test fun oneFailedTestOrUnknownPingNeverTriggersFailover() {
        val smart = NoraSmartEngine()
        val oneFail = listOf(node("current", "DE", -1), node("backup", "DE", 42))
        smart.recordCompletedProbe(oneFail)
        assertNull(smart.failoverCandidate(oneFail, "current", "DE", 900_000))
        assertNull(smart.failoverCandidate(listOf(
            node("current", "DE", 0), node("backup", "DE", 42)
        ), "current", "DE", 900_000))
    }

    @Test fun repeatedNativeFailuresAllowHealthyAlternativeInSameCountry() {
        val smart = NoraSmartEngine()
        val tested = listOf(node("bad", "DE", -1), node("backup", "DE", 42),
            node("foreign", "US", 12))
        smart.recordCompletedProbe(tested)
        smart.recordCompletedProbe(tested)
        assertEquals("backup", smart.failoverCandidate(
            tested, "bad", "DE", 900_000
        )?.guid)
        assertEquals("foreign", smart.failoverCandidate(
            tested, "bad", null, 900_000
        )?.guid)
    }

    @Test fun recoveryNeverSelectsAnUnlaunchableProfileEvenWithGoodHistory() {
        val smart = NoraSmartEngine()
        val nodes = listOf(node("dead", "DE", -1), node("stale", "DE", 5).copy(launchable = false),
            node("backup", "DE", 112))
        repeat(2) { smart.recordCompletedProbe(nodes) }
        val history = NoraRouteQualityScorer.summarize(List(4) { NoraRouteSample(100L + it, 5) })!!
        for (goal in NoraSelectionGoal.entries) {
            assertEquals("backup", smart.failoverCandidate(nodes, "dead", "DE", 900_000,
                qualityByGuid = mapOf("stale" to history), selectionGoal = goal)?.guid)
        }
    }

    @Test fun repeatedActiveRouteFailureIsReportedOnceUntilRecovery() {
        val smart = NoraSmartEngine()
        val failed = listOf(node("active", "DE", -1), node("backup", "DE", 42))
        smart.recordCompletedProbe(failed)
        assertFalse(smart.shouldReportRepeatedFailure("active"))
        smart.recordCompletedProbe(failed)
        assertTrue(smart.shouldReportRepeatedFailure("active"))
        assertFalse(smart.shouldReportRepeatedFailure("active"))

        smart.recordCompletedProbe(listOf(node("active", "DE", 55), node("backup", "DE", 42)))
        assertFalse(smart.shouldReportRepeatedFailure("active"))
        smart.recordCompletedProbe(failed)
        smart.recordCompletedProbe(failed)
        assertTrue(smart.shouldReportRepeatedFailure("active"))
    }

    @Test fun networkChangeClearsFailureReportDebounce() {
        val smart = NoraSmartEngine()
        val failed = listOf(node("active", "DE", -1))
        smart.recordCompletedProbe(failed)
        smart.recordCompletedProbe(failed)
        assertTrue(smart.shouldReportRepeatedFailure("active"))
        smart.networkChanged()
        assertFalse(smart.shouldReportRepeatedFailure("active"))
    }

    @Test fun manualChoiceAndAutomaticSwitchPreventConnectionChurn() {
        val smart = NoraSmartEngine()
        val tested = listOf(node("bad", "DE", -1), node("backup", "DE", 42))
        smart.recordCompletedProbe(tested)
        smart.recordCompletedProbe(tested)
        smart.recordManualChoice(100_000)
        assertNull(smart.failoverCandidate(tested, "bad", null, 100_100))
        assertEquals("backup", smart.failoverCandidate(tested, "bad", null, 401_000)?.guid)
        smart.recordAutomaticSwitch(401_000)
        assertNull(smart.failoverCandidate(tested, "bad", null, 402_000))
    }

    @Test fun concurrentCellularAndWifiCallbacksDoNotMasqueradeAsHandoffs() {
        assertEquals("wifi", NoraTransportSelection.preferred(listOf("cellular", "wifi")))
        assertEquals("wifi", NoraTransportSelection.preferred(listOf("wifi", "cellular")))
        assertEquals("ethernet", NoraTransportSelection.preferred(listOf("cellular", "ethernet")))
        assertEquals("cellular", NoraTransportSelection.preferred(listOf("cellular")))
        assertNull(NoraTransportSelection.preferred(emptyList()))
    }

    @Test fun validatedNetworkOutranksAnUnvalidatedHigherPriorityTransport() {
        assertEquals("cellular", NoraTransportSelection.preferred(
            listOf("wifi", "cellular"), listOf("cellular")
        ))
        assertEquals("wifi", NoraTransportSelection.preferred(
            listOf("cellular", "wifi"), emptyList()
        ))
    }

    @Test fun networkChangeRequiresFreshFailureEvidence() {
        val smart = NoraSmartEngine()
        val tested = listOf(node("bad", "DE", -1), node("backup", "DE", 42))
        smart.recordCompletedProbe(tested)
        smart.recordCompletedProbe(tested)
        smart.networkChanged()
        assertNull(smart.failoverCandidate(tested, "bad", null, 900_000))
    }

    @Test fun activeProbeFailuresAccumulateWithoutPruningOtherRouteEvidence() {
        val smart = NoraSmartEngine()
        smart.recordCompletedProbe(listOf(node("active", "DE", -1), node("backup", "DE", -1)))
        smart.recordActiveProbe(node("active", "DE", -1))
        assertTrue(smart.shouldReportRepeatedFailure("active"))
        assertFalse(smart.shouldReportRepeatedFailure("backup"))
    }

    @Test fun failoverThresholdAndCooldownAreConfigurable() {
        val smart = NoraSmartEngine()
        val failed = listOf(node("bad", "DE", -1), node("backup", "DE", 42))
        smart.recordActiveProbe(node("bad", "DE", -1))
        assertNull(smart.failoverCandidate(failed, "bad", "DE", 900_000, failureThreshold = 2))
        smart.recordActiveProbe(node("bad", "DE", -1))
        smart.recordManualChoice(900_000)
        assertNull(smart.failoverCandidate(failed, "bad", "DE", 900_000,
            failureThreshold = 2, cooldownMs = 600_000))
        assertEquals("backup", smart.failoverCandidate(failed, "bad", "DE", 1_500_001,
            failureThreshold = 2, cooldownMs = 600_000)?.guid)
    }

    @Test fun reliableHistoryCanPreferStableRouteOverFasterButUnstableRoute() {
        val smart = NoraSmartEngine()
        val nodes = listOf(node("bad", "DE", -1), node("fast-variable", "DE", 20),
            node("stable", "DE", 72))
        smart.recordActiveProbe(node("bad", "DE", -1))
        smart.recordActiveProbe(node("bad", "DE", -1))
        val quality = NoraRouteQualityScorer.summarize(listOf(
            NoraRouteSample(1_000, 70), NoraRouteSample(2_000, 75), NoraRouteSample(3_000, 72)
        ))!!
        val selected = smart.failoverCandidate(nodes, "bad", "DE", 900_000,
            qualityByGuid = mapOf("stable" to quality))
        assertEquals("stable", selected?.guid)
    }

    @Test fun failoverRespectsGamingSelectionGoal() {
        val smart = NoraSmartEngine()
        val current = node("current", "DE", -1)
        smart.recordActiveProbe(current)
        smart.recordActiveProbe(current)
        val candidates = listOf(
            current,
            node("low-ping", "DE", 22),
            node("low-jitter", "DE", 65)
        )
        val quality = mapOf(
            "low-ping" to NoraRouteQuality(4, 4, 0, 22, 32, 70, 100, 10_000),
            "low-jitter" to NoraRouteQuality(4, 4, 0, 65, 3, 92, 100, 10_000)
        )
        assertEquals(
            "low-jitter",
            smart.failoverCandidate(
                candidates, "current", "DE", 900_000,
                qualityByGuid = quality,
                selectionGoal = NoraSelectionGoal.GAMING
            )?.guid
        )
    }

    @Test fun freshLowestPingWinsEvenWhenHistoryFavoredAnotherRoute() {
        val smart = NoraSmartEngine()
        smart.recordCompletedProbe(listOf(node("old-fast", "DE", 35), node("fresh-fast", "DE", 110)))
        val latest = listOf(node("old-fast", "DE", 90), node("fresh-fast", "DE", 42), node("foreign", "FR", 20))
        assertEquals("fresh-fast", smart.bestRoute(latest, "DE")?.guid)
        assertNull(smart.failoverCandidate(latest, "old-fast", "DE", 900_000))
    }
}
