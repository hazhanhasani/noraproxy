package com.v2ray.ang.ui.main

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class NoraThemeLocationPolicyTest {
    private val now = 1_000_000L
    private fun fix(at: Long = now) = NoraThemeForegroundFix(35.31917, 46.98884, 40.0, at)

    @Test fun noProviderCallWithoutVisibleConsentedSession() = runBlocking {
        for ((resumed, allowed) in listOf(false to true, true to false, false to false)) {
            assertNull(NoraThemeLocationPolicy.sample({ resumed }, { allowed }, { now }, 100) {
                error("provider called without permission and foreground")
            })
        }
    }

    @Test fun freshFixIsCoarsenedAndStaleOrFutureFixIsRejected() = runBlocking {
        val result = NoraThemeLocationPolicy.sample({ true }, { true }, { now }, 100) { fix() }!!
        assertEquals(35.32, result.latitude, 0.000001)
        assertEquals(46.99, result.longitude, 0.000001)
        assertTrue(result.accuracyMeters >= 1_000.0)
        assertNull(result.sameFixArea)
        for (at in listOf(1L, now + 1L)) {
            assertNull(NoraThemeLocationPolicy.sample({ true }, { true }, { now }, 100) { fix(at) })
        }
    }

    @Test fun authorizationAndForegroundRecheckedAfterProviderReturns() = runBlocking {
        var allowed = true
        var resumed = true
        assertNull(NoraThemeLocationPolicy.sample({ resumed }, { allowed }, { now }, 100) {
            allowed = false
            fix()
        })
        allowed = true
        assertNull(NoraThemeLocationPolicy.sample({ resumed }, { allowed }, { now }, 100) {
            resumed = false
            fix()
        })
    }

    @Test fun timeoutCancelsAcquisitionAndRevocationRaceFallsBack() = runBlocking {
        var cancelled = false
        assertNull(NoraThemeLocationPolicy.sample({ true }, { true }, { now }, 10) {
            try { awaitCancellation() } finally { cancelled = true }
        })
        assertTrue(cancelled)
        assertNull(NoraThemeLocationPolicy.sample({ true }, { true }, { now }, 100) {
            throw SecurityException()
        })
    }

    @Test fun parentCancellationIsNeverSwallowed() = runBlocking {
        val cancellation = runCatching {
            withTimeout(15) {
                NoraThemeLocationPolicy.sample({ true }, { true }, { now }, 1000) { awaitCancellation() }
            }
        }.exceptionOrNull()
        assertTrue(cancellation is TimeoutCancellationException)
    }
}
