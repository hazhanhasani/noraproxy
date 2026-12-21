package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraRouteHealthTest {
    @Test fun aggregateTabSupportsAdaptiveRankingAndNeverPrefersUnmeasuredOverResponsive() {
        val history = NoraRouteHealthHistory.empty()
        repeat(3) { history.recordBatch("", "wifi", mapOf("old" to 12L), 1000L + it) }
        assertEquals(3, history.quality("", "wifi", "old", 2000)!!.sampleCount)
        assertNull(history.quality("separate", "wifi", "old", 2000))
        val nodes = listOf(node("old", 0), node("reply", 630), node("failed", -1))
        assertEquals(listOf("reply", "old", "failed"), history.rank("", "wifi", nodes, 2000).map { it.guid })
    }

    private fun node(guid: String, ping: Long) =
        NoraNode(guid, "DE", "آلمان", "🇩🇪", ping)

    @Test fun computesMedianJitterAndPacketLossFromRealSamples() {
        val quality = NoraRouteQualityScorer.summarize(listOf(
            NoraRouteSample(1_000, 50),
            NoraRouteSample(2_000, 90),
            NoraRouteSample(3_000, -1),
            NoraRouteSample(4_000, 70)
        ))!!
        assertEquals(4, quality.sampleCount)
        assertEquals(3, quality.successCount)
        assertEquals(25, quality.packetLossPercent)
        assertEquals(70L, quality.medianLatencyMs)
        assertEquals(30L, quality.jitterMs)
        assertTrue(quality.score in 0..100)
    }

    @Test fun staleAndFutureSamplesAreExcludedFromQuality() {
        val history = NoraRouteHealthHistory.empty()
        history.recordBatch("group", "wifi", mapOf("old" to 20L), 1_000L)
        assertNull(history.quality("group", "wifi", "old",
            1_000L + 2 * NoraRouteHealthHistory.SCORING_WINDOW_MS))

        history.recordBatch("group", "wifi", mapOf("future" to 30L), 1_000_000L)
        assertNull(history.quality("group", "wifi", "future", 1_000L))
    }

    @Test fun historyIsSeparatedByPhysicalNetwork() {
        val history = NoraRouteHealthHistory.empty()
        history.recordBatch("group", "wifi", mapOf("route" to 45L), 10_000)
        history.recordBatch("group", "cellular", mapOf("route" to -1L), 11_000)
        assertEquals(45L, history.quality("group", "wifi", "route", 12_000)?.medianLatencyMs)
        assertEquals(100, history.quality("group", "cellular", "route", 12_000)?.packetLossPercent)
        assertEquals(45L, history.quality("group", "all", "route", 12_000)?.medianLatencyMs)
    }

    @Test fun stableRouteCanOutrankLowerButHighlyVariableLatestPing() {
        val history = NoraRouteHealthHistory.empty()
        repeat(3) { index ->
            val at = 10_000L + index * 1_000
            history.recordBatch("group", "wifi", mapOf(
                "unstable" to listOf(20L, 300L, 25L)[index],
                "stable" to listOf(70L, 75L, 72L)[index]
            ), at)
        }
        val ranked = history.rank("group", "wifi", listOf(
            node("unstable", 25), node("stable", 72)
        ), 20_000)
        assertEquals("stable", ranked.first().guid)
        assertTrue(history.quality("group", "wifi", "stable", 20_000)!!.score >
            history.quality("group", "wifi", "unstable", 20_000)!!.score)
    }

    @Test fun newRouteStillCompetesUsingItsFreshMeasurement() {
        val history = NoraRouteHealthHistory.empty()
        repeat(3) { index ->
            history.recordBatch("group", "wifi", mapOf("old" to 180L), 10_000L + index * 1_000)
        }
        val ranked = history.rank("group", "wifi", listOf(
            node("old", 180), node("new", 20)
        ), 20_000)
        assertEquals("new", ranked.first().guid)
    }

    @Test fun serializesOpaqueKeysOnlyAndRestoresSamples() {
        val history = NoraRouteHealthHistory.empty()
        history.recordBatch("private-subscription-id", "wifi",
            mapOf("private-profile-guid" to 61L), 10_000)
        val encoded = history.serialize()
        assertFalse(encoded.contains("private-subscription-id"))
        assertFalse(encoded.contains("private-profile-guid"))
        val restored = NoraRouteHealthHistory.restore(encoded, nowMillis = 11_000)
        assertEquals(61L, restored.quality(
            "private-subscription-id", "wifi", "private-profile-guid", 11_000
        )?.medianLatencyMs)
    }

    @Test fun restorePrunesEntriesOlderThanSevenDays() {
        val history = NoraRouteHealthHistory.empty()
        history.recordBatch("group", "wifi", mapOf("route" to 40L), 1_000L)
        val restored = NoraRouteHealthHistory.restore(
            history.serialize(), nowMillis = 1_000L + 8 * 24 * 60 * 60 * 1000
        )
        assertEquals(0, restored.sampledRouteCount())
    }

    @Test fun malformedAndOversizedPersistenceIsIgnored() {
        assertEquals(0, NoraRouteHealthHistory.restore("broken").sampledRouteCount())
        assertEquals(0, NoraRouteHealthHistory.restore("x".repeat(250_001)).sampledRouteCount())
        assertEquals(0, NoraRouteHealthHistory.restore("v1|not-a-hash=1:40").sampledRouteCount())
    }

    @Test fun boundsSamplesAndRoutes() {
        val history = NoraRouteHealthHistory.empty()
        repeat(NoraRouteHealthHistory.MAX_SAMPLES + 5) { index ->
            history.recordBatch("g", "wifi", mapOf("r" to (index + 1L)), 1_000L + index)
        }
        assertEquals(NoraRouteHealthHistory.MAX_SAMPLES,
            history.quality("g", "wifi", "r", 2_000)?.sampleCount)
        repeat(NoraRouteHealthHistory.MAX_ROUTES + 2) { index ->
            history.recordBatch("g$index", "wifi", mapOf("r$index" to 20L), 10_000L + index)
        }
        assertTrue(history.sampledRouteCount() <= NoraRouteHealthHistory.MAX_ROUTES)
    }
}
