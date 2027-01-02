package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraMuxReviewPolicyTest {
    private val valid = NoraMuxReviewPolicy.Settings(true, 128, 8, "reject", 1024, 1024)
    private fun issue(s: NoraMuxReviewPolicy.Settings, network: String = "tcp", vision: Boolean = false) =
        NoraMuxReviewPolicy.issue("VLESS", network, vision, s)

    @Test fun activePoolBoundsAreNotCoercedToDefaults() {
        for (bad in listOf(-1, 32768, Int.MAX_VALUE)) {
            assertNotNull(issue(valid.copy(tcp = bad)))
            assertNotNull(issue(valid.copy(udp = bad)))
        }
        assertNotNull(issue(valid.copy(tcpReuse = -1)))
        assertNotNull(issue(valid.copy(udpReuse = -1)))
        assertNotNull(issue(valid.copy(udp443 = "invalid")))
        assertNull(issue(valid.copy(tcp = 0, udp = 32767, tcpReuse = Int.MAX_VALUE, udpReuse = 0)))
        assertNull(issue(valid.copy(tcp = null, udp = null, udp443 = null)))
    }

    @Test fun zeroPoolsCannotSilentlyDiscardExplicitUdp443Policy() {
        assertNotNull(issue(valid.copy(tcp = 0, udp = 0)))
        assertNotNull(issue(valid.copy(udp = 0), vision = true))
        assertNull(issue(valid.copy(tcp = 0, udp = 0, udp443 = "allow")))
        assertNull(issue(valid.copy(tcp = 8, udp = 0)))
    }

    @Test fun xdriveCannotSilentlyCoerceExplicitUnsupportedFields() {
        assertNotNull(issue(valid.copy(tcp = 0), "xdrive"))
        assertNotNull(issue(valid.copy(udp = -1), "xdrive"))
        assertNotNull(issue(valid.copy(udp443 = "skip"), "xdrive"))
        assertNull(issue(valid.copy(enabled = false), "xdrive"))
        assertNull(issue(valid.copy(tcp = null, udp = null, udp443 = null), "xdrive"))
        assertNull(issue(valid.copy(enabled = false, tcp = -1)))
        assertNull(issue(valid.copy(tcp = -1), "xhttp"))
    }

    @Test fun reviewClearsOnlyWithValidExplicitChoice() {
        val unresolved = "unknown-future-reason"
        assertEquals(NoraMuxReviewPolicy.Resolution.Keep,
            NoraMuxReviewPolicy.resolve(unresolved, false, "VLESS", "tcp", false, valid))
        assertEquals(NoraMuxReviewPolicy.Resolution.Clear,
            NoraMuxReviewPolicy.resolve(unresolved, true, "VLESS", "tcp", false, valid))
        assertEquals(NoraMuxReviewPolicy.Resolution.Clear,
            NoraMuxReviewPolicy.resolve(unresolved, true, "VLESS", "tcp", false, valid.copy(enabled = false)))
        assertIsInvalid(NoraMuxReviewPolicy.resolve(unresolved, true, "VLESS", "tcp", false, valid.copy(tcp = -1)))
        assertIsInvalid(NoraMuxReviewPolicy.resolve(unresolved, true, "VLESS", "xdrive", false, valid.copy(enabled = false)))
        assertIsInvalid(NoraMuxReviewPolicy.resolve(unresolved, true, "VLESS", "xhttp", false, valid))
        assertIsInvalid(NoraMuxReviewPolicy.resolve(unresolved, true, "VLESS", "tcp", false, valid.copy(tcp = null)))
    }

    @Test fun rawEditorFieldsDoNotSilentlyTurnInvalidInputIntoDefault() {
        val raw = NoraMuxReviewPolicy.Raw(true, "128", "8", "reject", "", "1024")
        assertNull(raw.inputIssue())
        assertNull(raw.settings().tcpReuse)
        assertEquals(128, raw.settings().tcp)
        assertNotNull(raw.copy(tcp = "999999999999999").inputIssue())
        assertNotNull(raw.copy(udp = "abc").inputIssue())
        assertNotNull(raw.copy(tcpReuse = "1.5").inputIssue())
        assertNull(raw.copy(tcp = "", udp = "").inputIssue())
        assertNull(raw.copy(tcp = "", udp = "").settings().tcp)
    }

    @Test fun activeEditorReportsRepresentableButInvalidNumbersBeforeSave() {
        val raw = NoraMuxReviewPolicy.Raw(true, "128", "8", "reject", "1024", "2048")
        val pool = NoraMuxReviewPolicy.Issue.POOL_RANGE
        val reuse = NoraMuxReviewPolicy.Issue.REUSE_RANGE
        for (invalid in listOf("-1", "32768", "999999", Int.MAX_VALUE.toString())) {
            assertEquals(pool, raw.copy(tcp = invalid).inputIssue(), "TCP $invalid")
            assertEquals(pool, raw.copy(udp = invalid).inputIssue(), "UDP $invalid")
        }
        assertEquals(reuse, raw.copy(tcpReuse = "-1").inputIssue())
        assertEquals(reuse, raw.copy(udpReuse = "-1").inputIssue())
        assertNull(raw.copy(tcp = "0", udp = "32767", tcpReuse = "0",
            udpReuse = Int.MAX_VALUE.toString()).inputIssue())
        // Stored inactive values are preserved rather than silently rewritten.
        assertNull(raw.copy(enabled = false, tcp = "999999").inputIssue())
    }

    @Test fun pendingReviewDoesNotAllowInvalidActiveSettingsToBeSaved() {
        val reason = "UDP_BYPASS"
        val invalid = NoraMuxReviewPolicy.Resolution.Invalid(NoraMuxReviewPolicy.Issue.POOL_RANGE)
        for (acknowledged in listOf(false, true)) {
            assertEquals(invalid, NoraMuxReviewPolicy.resolve(reason, acknowledged, "VLESS",
                "tcp", false, valid.copy(tcp = 999999)))
            assertEquals(invalid, NoraMuxReviewPolicy.resolve(reason, acknowledged, "VLESS",
                "xdrive", false, valid.copy(tcp = 0)))
        }
        assertEquals(NoraMuxReviewPolicy.Resolution.Keep,
            NoraMuxReviewPolicy.resolve(reason, false, "VLESS", "tcp", false, valid))
        assertEquals(NoraMuxReviewPolicy.Resolution.Clear,
            NoraMuxReviewPolicy.resolve(reason, true, "VLESS", "tcp", false, valid))
    }

    private fun assertIsInvalid(resolution: NoraMuxReviewPolicy.Resolution) {
        assertTrue(resolution is NoraMuxReviewPolicy.Resolution.Invalid)
    }
}
