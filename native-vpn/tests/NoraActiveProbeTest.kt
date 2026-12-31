package com.v2ray.ang.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraActiveProbeTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val ticks = Channel<Unit>(Channel.UNLIMITED)
    private val route = NoraProbeRoute("A", "G")
    private var abandoned = 0
    private val cancelled = mutableListOf<String>()
    private val probe = NoraActiveProbe(scope, { abandoned++ }, { cancelled.add(it) }) {
        assertEquals(20_000L, it)
        ticks.receive()
    }

    @AfterEach fun cleanup() { scope.cancel() }

    @Test fun resetAlsoCancelsAnOutstandingExitLookupAfterLatencyArrived() {
        probe.begin("first", route, true)
        probe.complete("first", route, 20, 1)
        probe.reset()
        probe.reset()
        probe.begin("second", route, true)
        probe.cancel("first")
        probe.reset()
        probe.begin("finished", route, true)
        probe.complete("finished", route, 22, 2)
        probe.acceptExit("finished", route, "8.8.8.8", "US")
        probe.reset()
        assertEquals(listOf("first", "second"), cancelled)
    }

    @Test fun onlyAnIdleCurrentBatchTimesOutAndAllowsRetry() {
        var now = 0L
        val timedOut = mutableListOf<String>()
        val timer = NoraBatchTimeout(scope, { now }, { timedOut.add(it) }) { ticks.receive() }
        timer.start("first")
        now = 50_000
        timer.progress("first")
        now = 60_000
        check(ticks.trySend(Unit).isSuccess)
        assertTrue(timedOut.isEmpty())
        now = 100_000
        timer.progress("stale")
        now = 110_000
        check(ticks.trySend(Unit).isSuccess)
        assertEquals(listOf("first"), timedOut)
        timer.start("cancelled")
        timer.stop()
        timer.start("retry")
        now += 60_000
        check(ticks.trySend(Unit).isSuccess)
        assertEquals(listOf("first", "retry"), timedOut)
    }

    @Test fun ignoresStaleAndDuplicateRepliesWithoutCancellingCurrentMeasurement() {
        assertTrue(probe.begin("1", route, manual = true))
        assertFalse(probe.begin("2", route, manual = false))
        assertFalse(probe.complete("stale", route, 12, 1))
        probe.cancel("stale")
        assertTrue(probe.state.value.measuring)
        assertTrue(probe.complete("1", route, 80, 2))
        assertFalse(probe.complete("1", route, 70, 3))
        assertTrue(probe.state.value.latest!!.manual)
        assertEquals(80L, probe.state.value.quality!!.medianLatencyMs)
        assertEquals(1, probe.state.value.samples.size)
    }

    @Test fun switchOfGroupServerOrNetworkCannotAttributeLateReplies() {
        for (next in listOf(route.copy(groupId = "H"), route.copy(guid = "B"), null)) {
            probe.begin("1", route, false)
            assertFalse(probe.complete("1", next, -1, 21))
            assertEquals(NoraProbeState(), probe.state.value)
        }
        probe.begin("wifi", route, false)
        probe.reset()
        probe.begin("mobile", route, false)
        assertFalse(probe.complete("wifi", route, -1, 23))
        assertTrue(probe.complete("mobile", route, 33, 24))
        assertEquals(1, probe.state.value.quality!!.successCount)
        assertEquals(4, abandoned)
    }

    @Test fun timeoutUnlocksRetryWithoutInventingAFailure() {
        assertTrue(probe.begin("1", route, true))
        check(ticks.trySend(Unit).isSuccess)
        assertEquals(NoraProbeStatus.TimedOut, probe.state.value.status)
        assertEquals(1, abandoned)
        assertNull(probe.state.value.quality)
        assertTrue(probe.begin("2", route, true))
        assertFalse(probe.complete("1", route, -1, 23))
        assertTrue(probe.complete("2", route, 23, 24))
        assertEquals(0, probe.state.value.quality!!.packetLossPercent)
    }

    @Test fun cancellationAndUnknownLatencyDoNotErasePreviousResultsOrCreateSamples() {
        probe.begin("1", route, true)
        probe.complete("1", route, 30, 1)
        probe.begin("2", route, true)
        probe.cancel("2")
        probe.begin("3", route, true)
        assertFalse(probe.complete("3", route, 0, 3))
        probe.begin("4", route, true)
        assertFalse(probe.complete("4", route, Long.MAX_VALUE, 4))
        assertEquals(3, abandoned)
        assertEquals(NoraProbeStatus.Incomplete, probe.state.value.status)
        assertEquals(30L, probe.state.value.latest!!.latencyMs)
        assertEquals(1, probe.state.value.samples.size)
    }

    @Test fun boundedChartUsesOnlyActualResultsIncludingIndependentFailures() {
        repeat(15) { i ->
            probe.begin("r$i", route, false)
            val delay = if (i < 5) -1L else 10L * i
            assertTrue(probe.complete("r$i", route, delay, i.toLong()))
        }
        val stats = probe.state.value.quality!!
        assertEquals(12, stats.sampleCount)
        assertEquals(10, stats.successCount)
        assertEquals(95L, stats.medianLatencyMs)
        assertEquals(10L, stats.jitterMs)
        probe.reset()
        assertTrue(probe.state.value.samples.isEmpty())
    }

    @Test fun onlyMatchingPublicExitCanEnrichACompletedSampleOnce() {
        assertTrue(probe.begin("first", route, true))
        assertTrue(probe.complete("first", route, 55, 10))
        assertFalse(probe.acceptExit("earlier", route, "8.8.8.8", "US"))
        assertFalse(probe.acceptExit("first", route.copy(guid = "B"), "8.8.8.8", "DE"))
        for (invalid in listOf("127.0.0.1", "localhost", "10.0.0.1", "::1", "192.0.2.1", "1.1.1.999")) {
            assertFalse(probe.acceptExit("first", route, invalid, "US"))
        }
        assertFalse(probe.acceptExit("first", route, "8.8.8.8", "ZZ"))
        assertTrue(probe.acceptExit("first", route, "2606:4700:4700::1111", "us"))
        assertFalse(probe.acceptExit("first", route, "8.8.8.8", "DE"))
        assertEquals("US", probe.state.value.exitCountry)
        assertEquals(1, probe.state.value.samples.size)
        assertTrue(probe.begin("second", route, true))
        assertNull(probe.state.value.exitCountry)
        assertFalse(probe.acceptExit("first", route, "8.8.8.8", "US"))
        probe.reset()
        assertNull(probe.state.value.exitCountry)
    }
}
