package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSessionClockTest {
    @Test fun automaticHandoffPreservesElapsedTimeAcrossStopAndStart() {
        val connected = NoraSessionClock().observeRunning(1_000)
        val switching = connected.beginAutomaticHandoff(40_000).observeStopped(40_100)
        assertTrue(switching.isSwitching)
        assertEquals(39, NoraSessionClock.elapsedSeconds(switching.startedAtMs, 40_500))
        val recovered = switching.observeRunning(40_700, confirmedStart = true)
        assertFalse(recovered.isSwitching)
        assertEquals(1_000L, recovered.startedAtMs)
        assertEquals(42, NoraSessionClock.elapsedSeconds(recovered.startedAtMs, 43_000))
    }

    @Test fun aNormalStopStartsANewSessionNextTime() {
        val stopped = NoraSessionClock().observeRunning(1_000).observeStopped(40_000)
        assertNull(stopped.startedAtMs)
        assertEquals(0, NoraSessionClock.elapsedSeconds(stopped.startedAtMs, 42_000))
        assertEquals(45_000L, stopped.observeRunning(45_000).startedAtMs)
    }

    @Test fun expiredHandoffClearsDisconnectedSessionButKeepsAStillRunningOne() {
        val switching = NoraSessionClock().observeRunning(1_000).beginAutomaticHandoff(40_000)
        assertFalse(switching.expireHandoff(50_000).isSwitching)
        assertEquals(1_000L, switching.expireHandoff(50_000).startedAtMs)
        val stopped = switching.observeStopped(40_200).expireHandoff(50_000)
        assertNull(stopped.startedAtMs)
        assertEquals(51_000L, stopped.observeRunning(51_000).startedAtMs)
    }

    @Test fun onlyAStoppedHandoffThatMissesItsDeadlineIsReportedFailed() {
        val switching = NoraSessionClock().observeRunning(1_000)
            .beginAutomaticHandoff(40_000).observeStopped(40_200)
        assertFalse(switching.failedHandoff(49_999))
        assertTrue(switching.failedHandoff(50_000))

        val stillRunning = NoraSessionClock().observeRunning(1_000).beginAutomaticHandoff(40_000)
        assertFalse(stillRunning.failedHandoff(50_000))
    }

    @Test fun duplicateRunningReportBeforeRestartDoesNotConsumeTheHandoff() {
        val switching = NoraSessionClock().observeRunning(1_000).beginAutomaticHandoff(40_000)
        val staleRunning = switching.observeRunning(40_010)
        assertTrue(staleRunning.isSwitching)
        val newRunning = staleRunning.observeStopped(40_020).observeRunning(41_000)
        assertFalse(newRunning.isSwitching)
        assertEquals(1_000L, newRunning.startedAtMs)
    }

    @Test fun handoffCannotStartForADisconnectedSessionAndIsNotExtendedByDuplicates() {
        val idle = NoraSessionClock().beginAutomaticHandoff(1_000)
        assertFalse(idle.isSwitching)
        val switching = idle.observeRunning(20_000).beginAutomaticHandoff(30_000)
        assertEquals(switching, switching.beginAutomaticHandoff(39_000))
        assertFalse(switching.expireHandoff(40_000).isSwitching)
    }

    @Test fun lateStartWithoutWatchdogObservationCreatesANewSession() {
        val clock = NoraSessionClock().observeRunning(1_000)
            .beginAutomaticHandoff(40_000).observeStopped(40_500)
        val recovered = clock.observeRunning(50_100, confirmedStart = true)
        assertEquals(50_100L, recovered.startedAtMs)
        assertFalse(recovered.isSwitching)
    }

    @Test fun failedReplacementDoesNotKeepTheOldClock() {
        val switching = NoraSessionClock().observeRunning(1_000).beginAutomaticHandoff(40_000)
        val failed = switching.observeStopped(40_200).observeFailure()
        assertFalse(failed.isSwitching)
        assertNull(failed.startedAtMs)
        assertEquals(42_000L, failed.observeRunning(42_000).startedAtMs)
    }
}
