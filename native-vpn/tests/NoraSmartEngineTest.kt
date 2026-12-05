package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSmartEngineTest {
    private fun node(guid: String, country: String, ping: Long) =
        NoraNode(guid, country, country, "🌐", ping)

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

    @Test fun networkChangeRequiresFreshFailureEvidence() {
        val smart = NoraSmartEngine()
        val tested = listOf(node("bad", "DE", -1), node("backup", "DE", 42))
        smart.recordCompletedProbe(tested)
        smart.recordCompletedProbe(tested)
        smart.networkChanged()
        assertNull(smart.failoverCandidate(tested, "bad", null, 900_000))
    }

    @Test fun freshLowestPingWinsEvenWhenHistoryFavoredAnotherRoute() {
        val smart = NoraSmartEngine()
        smart.recordCompletedProbe(listOf(node("old-fast", "DE", 35), node("fresh-fast", "DE", 110)))
        val latest = listOf(node("old-fast", "DE", 90), node("fresh-fast", "DE", 42), node("foreign", "FR", 20))
        assertEquals("fresh-fast", smart.bestRoute(latest, "DE")?.guid)
        assertNull(smart.failoverCandidate(latest, "old-fast", "DE", 900_000))
    }
}
