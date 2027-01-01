package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraAutoExitTest {
    @Test fun replayDoesNotBeginNewWorkAndLateRepliesCannotCrossGenerations() {
        val session = NoraAutoExitSession()
        val first = session.begin("A")
        assertEquals(first, session.snapshot())
        assertEquals(first, session.snapshot())
        assertEquals(NoraExitPhase.Measuring, first.phase)
        val second = session.begin("B")
        assertNull(session.complete(first, "8.8.8.8", "US"))
        assertEquals(second, session.snapshot())
        assertTrue(session.claim(second))
        val done = session.complete(second, "1.1.1.1", "DE")!!
        assertEquals(NoraExitPhase.Verified, done.phase)
        assertEquals("DE", done.country)
        assertNull(session.complete(second, "1.1.1.1", "IR"))
        session.clear()
        assertNull(session.snapshot())
        assertNull(session.complete(second, "1.1.1.1", "DE"))
    }

    @Test fun sameGuidAfterActualRestartIsANewGenerationButUnknownResultIsTerminal() {
        val session = NoraAutoExitSession()
        val first = session.begin("A")
        val second = session.begin("A")
        assertNotEquals(first.generation, second.generation)
        assertNull(session.complete(first, "8.8.8.8", "DE"))
        for (ip in listOf("localhost", "127.0.0.1", "10.0.0.1", "192.0.2.3", "::1", "invalid")) {
            val current = session.begin("A")
            assertTrue(session.claim(current))
            val result = session.complete(current, ip, "DE")!!
            assertEquals(NoraExitPhase.Unverified, result.phase)
            assertNull(result.country)
            assertEquals(result, session.snapshot())
            assertNull(session.complete(current, "8.8.8.8", "DE"))
        }
        val invalidCountry = session.begin("A")
        assertTrue(session.claim(invalidCountry))
        assertNull(session.complete(invalidCountry, "8.8.8.8", "ZZ")!!.country)
    }

    @Test fun duplicateDispatchAndCancelledStartCannotIssueNetworkWork() {
        val session = NoraAutoExitSession()
        val cancelled = session.begin("A")
        session.clear()
        assertFalse(session.claim(cancelled))
        val current = session.begin("A")
        assertTrue(session.claim(current))
        assertFalse(session.claim(current))
        assertFalse(session.claim(cancelled))
        session.clear()
        assertFalse(session.claim(current))
    }

    @Test fun nativeResponseMustBeStrictAndUnambiguousWithoutStoringRawIp() {
        assertEquals("DE", noraNativeExitCountry("""{"ip":"8.8.8.8","country_code":"DE","country":"Germany"}"""))
        assertEquals("DE", noraNativeExitCountry("""{"query":"1.1.1.1","location":{"country_code":"de"}}"""))
        assertEquals("FR", noraNativeExitCountry("""{"clientIp":"2606:4700:4700::1111","countryCode":"FR"}"""))
        for (invalid in listOf(
            """{"ip":"8.8.8.8","ip":"1.1.1.1","country_code":"DE"}""",
            """{"ip":"8.8.8.8","query":"1.1.1.1","country_code":"DE"}""",
            """{"ip":"8.8.8.8","country_code":"DE","countryCode":"IR"}""",
            """{"ip":"localhost","country_code":"DE"}""",
            """{"ip":"192.168.1.1","country_code":"DE"}""",
            """{"ip":"8.8.8.8","country_code":123}""",
            """{"ip":"8.8.8.8","country_code":"DE"}{}""",
            """{ip:"8.8.8.8",country_code:"DE"}""",
            " ".repeat(65537)
        )) assertNull(noraNativeExitCountry(invalid), invalid.take(70))
        val session = NoraAutoExitSession()
        val ticket = session.begin("A")
        assertTrue(session.claim(ticket))
        assertEquals("DE", session.completeNative(ticket, """{"ip":"8.8.8.8","country_code":"DE"}""")!!.country)
        assertNull(session.completeNative(ticket, """{"ip":"1.1.1.1","country_code":"IR"}"""))
    }

    @Test fun resultIsBoundToCurrentGuidAndDoesNotRequireLatency() {
        val session = NoraAutoExitSession()
        val pending = session.begin("A")
        assertNull(pending.verifiedCountry("A"))
        assertTrue(session.claim(pending))
        val verified = session.complete(pending, "2606:4700:4700::1111", "de")!!
        assertEquals("DE", verified.verifiedCountry("A"))
        assertNull(verified.verifiedCountry("B"))
        assertNull(verified.verifiedCountry(null))
    }
}
