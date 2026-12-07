package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSelectionGoalTest {
    private fun node(guid: String, ping: Long) =
        NoraNode(guid, "DE", "آلمان", "🇩🇪", ping)

    private fun quality(
        loss: Int,
        latency: Long,
        jitter: Long,
        score: Int,
        samples: Int = 4
    ) = NoraRouteQuality(
        sampleCount = samples,
        successCount = samples - (loss * samples / 100),
        packetLossPercent = loss,
        medianLatencyMs = latency,
        jitterMs = jitter,
        score = score,
        confidencePercent = 100,
        lastSampleAtMs = 10_000L
    )

    @Test fun fastestUsesMedianLatencyFromReliableHistory() {
        val nodes = listOf(node("stable-slow", 70), node("fast", 30))
        val ranked = NoraSelectionGoalPolicy.rank(
            nodes,
            mapOf(
                "stable-slow" to quality(0, 68, 3, 92),
                "fast" to quality(0, 28, 12, 88)
            ),
            NoraSelectionGoal.FASTEST
        )
        assertEquals("fast", ranked.first().guid)
    }

    @Test fun mostStablePrefersReliableRouteOverLowerSinglePing() {
        val ranked = NoraSelectionGoalPolicy.rank(
            listOf(node("fast-variable", 20), node("stable", 65)),
            mapOf(
                "fast-variable" to quality(20, 35, 40, 58),
                "stable" to quality(0, 65, 4, 94)
            ),
            NoraSelectionGoal.MOST_STABLE
        )
        assertEquals("stable", ranked.first().guid)
    }

    @Test fun gamingPrioritizesMeasuredJitter() {
        val ranked = NoraSelectionGoalPolicy.rank(
            listOf(node("low-ping", 24), node("low-jitter", 58)),
            mapOf(
                "low-ping" to quality(0, 24, 35, 78),
                "low-jitter" to quality(0, 58, 4, 91)
            ),
            NoraSelectionGoal.GAMING
        )
        assertEquals("low-jitter", ranked.first().guid)
    }

    @Test fun streamingPrioritizesPacketLossBeforeLatency() {
        val ranked = NoraSelectionGoalPolicy.rank(
            listOf(node("fast-lossy", 18), node("slower-stable", 72)),
            mapOf(
                "fast-lossy" to quality(25, 30, 8, 50),
                "slower-stable" to quality(0, 72, 10, 90)
            ),
            NoraSelectionGoal.STREAMING
        )
        assertEquals("slower-stable", ranked.first().guid)
    }

    @Test fun firstWorkingPreservesSubscriptionOrderAmongHealthyRoutes() {
        val ranked = NoraSelectionGoalPolicy.rank(
            listOf(node("first", 120), node("second", 20), node("failed", -1)),
            goal = NoraSelectionGoal.FIRST_WORKING
        )
        assertEquals(listOf("first", "second", "failed"), ranked.map { it.guid })
    }

    @Test fun healthyRoutesAlwaysOutrankUnknownAndFailedRoutes() {
        val ranked = NoraSelectionGoalPolicy.rank(
            listOf(node("failed", -1), node("unknown", 0), node("healthy", 90)),
            goal = NoraSelectionGoal.GAMING
        )
        assertEquals(listOf("healthy", "unknown", "failed"), ranked.map { it.guid })
    }

    @Test fun unknownStoredGoalFallsBackToFastest() {
        assertEquals(NoraSelectionGoal.FASTEST, NoraSelectionGoal.fromStorage("not-a-goal"))
        assertEquals(NoraSelectionGoal.GAMING, NoraSelectionGoal.fromStorage("GAMING"))
    }
}
