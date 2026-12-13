package com.v2ray.ang.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraPowerControllerTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val ticks = Channel<Unit>(Channel.UNLIMITED)
    private val intervals = mutableListOf<Long>()
    private var running = false
    private var checks = 0
    private val reports = mutableListOf<NoraConnectionIssue>()
    private val power = NoraPowerController(scope, { running }, { checks++ }, { reports.add(it) }) {
        intervals += it
        ticks.receive()
    }

    private fun advance() { check(ticks.trySend(Unit).isSuccess) }
    @AfterEach fun cleanup() { scope.cancel() }

    @Test fun noTimerBeforeNativeDispatchAndNoOverlappingCommands() {
        assertTrue(intervals.isEmpty())
        assertFalse(power.dispatched(false))
        assertTrue(power.dispatched(true))
        assertFalse(power.dispatched(true))
        assertFalse(power.dispatched(false))
        power.observed(false)
        assertTrue(power.state.value.pending)
        assertFalse(power.takeConnectedAd())
        assertEquals(listOf(4_000L), intervals)
    }

    @Test fun delayedStateAfterOneRecheckCommitsOnlyOnceAcrossCollectors() {
        power.dispatched(true)
        advance()
        assertEquals(1, checks)
        assertEquals(1, power.state.value.checks)
        running = true
        power.observed(true)
        power.observed(true)
        assertFalse(power.state.value.pending)
        assertTrue(power.takeConnectedAd())
        assertFalse(power.takeConnectedAd())
        assertTrue(reports.isEmpty())
    }

    @Test fun readLiveStateBeforeReportingTimeout() {
        power.dispatched(true)
        advance()
        advance()
        running = true
        advance()
        assertFalse(power.state.value.pending)
        assertTrue(reports.isEmpty())
        assertTrue(power.takeConnectedAd())
    }

    @Test fun timeoutDoesNotInventSuccessOrRepeatAfterLateStart() {
        power.dispatched(true)
        repeat(3) { advance() }
        assertEquals(listOf(4_000L, 8_000L, 3_000L), intervals)
        assertEquals(2, checks)
        assertEquals(listOf(NoraConnectionIssue.CONFIRMATION_TIMEOUT), reports)
        assertEquals(true, power.state.value.unconfirmedTarget)
        assertFalse(power.state.value.pending)
        power.observed(false)
        assertNotNull(power.state.value.issue)
        running = true
        power.observed(true)
        assertNull(power.state.value.issue)
        assertFalse(power.takeConnectedAd())
    }

    @Test fun stopTimeoutIsDistinctAndLateStopClearsIt() {
        running = true
        assertTrue(power.dispatched(false))
        repeat(3) { advance() }
        assertEquals(false, power.state.value.unconfirmedTarget)
        power.observed(true)
        assertNotNull(power.state.value.issue)
        running = false
        power.observed(false)
        assertEquals(NoraPowerState(), power.state.value)
    }

    @Test fun consecutiveFailuresAreReportedOncePerAttemptAndRetryHasItsOwnTimer() {
        repeat(2) {
            assertTrue(power.dispatched(true))
            power.failed(NoraConnectionIssue.NATIVE_START_FAILED)
        }
        assertEquals(List(2) { NoraConnectionIssue.NATIVE_START_FAILED }, reports)
        assertTrue(power.dispatched(true))
        advance()
        assertEquals(1, checks)
        running = true
        power.observed(true)
        assertNull(power.state.value.issue)
        assertTrue(power.dispatched(false))
        running = false
        power.observed(false)
        assertFalse(power.takeConnectedAd())
        assertFalse(power.state.value.pending)
    }

    @Test fun permissionDenialAndExternalStartDoNotScheduleAnAd() {
        power.failed(NoraConnectionIssue.PERMISSION_DENIED)
        assertTrue(intervals.isEmpty())
        assertFalse(power.state.value.pending)
        running = true
        power.observed(true)
        assertFalse(power.takeConnectedAd())
        assertNull(power.state.value.issue)
    }
}
