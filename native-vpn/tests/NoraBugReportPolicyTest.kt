package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraBugReportPolicyTest {
    @Test fun reportPayloadSchemaMatchesReceiverContract() {
        assertEquals(1, NoraBugReportPolicy.REPORT_SCHEMA)
    }

    @Test fun onlyHttpsWithExactRecipientPath() {
        assertNotNull(NoraBugReportPolicy.endpoint("https://reports.example.org/v1/bug-reports"))
        for (invalid in listOf(
            "", "http://example.org/v1/bug-reports", "https://a@example.org/v1/bug-reports",
            "https://example.org:444/v1/bug-reports", "https://example.org/other",
            "https://example.org/v1/bug-reports?secret=x", "https://example.org/v1/bug-reports#x"
        )) assertNull(NoraBugReportPolicy.endpoint(invalid), invalid)
    }

    @Test fun reportableErrorsAreNotUserBehaviors() {
        assertNull(NoraBugReportPolicy.issueEvent(NoraConnectionIssue.PERMISSION_DENIED))
        assertNull(NoraBugReportPolicy.issueEvent(NoraConnectionIssue.NO_USABLE_ROUTE))
        assertEquals(NoraBugEvent.NativeStart,
            NoraBugReportPolicy.issueEvent(NoraConnectionIssue.NATIVE_START_FAILED))
        assertEquals(NoraBugEvent.ActiveRouteProbeFailed,
            NoraBugReportPolicy.issueEvent(NoraConnectionIssue.ACTIVE_ROUTE_PROBE_FAILED))
        assertEquals(NoraBugEvent.UnderlyingNetworkLost,
            NoraBugReportPolicy.issueEvent(NoraConnectionIssue.UNDERLYING_NETWORK_LOST))
        assertEquals(NoraBugEvent.AutoRecoveryFailed,
            NoraBugReportPolicy.issueEvent(NoraConnectionIssue.AUTO_RECOVERY_FAILED))
        assertNull(NoraBugReportPolicy.issueEvent(null))
    }

    @Test fun errorReportsCanUseMeteredNetworksButDailyActivityIsScoped() {
        assertTrue(NoraBugReportPolicy.mayUseMeteredNetwork(
            isDailyActivity = false, dailyActivityMobileAllowed = false
        ))
        assertTrue(NoraBugReportPolicy.mayUseMeteredNetwork(
            isDailyActivity = false, dailyActivityMobileAllowed = true
        ))
        assertFalse(NoraBugReportPolicy.mayUseMeteredNetwork(
            isDailyActivity = true, dailyActivityMobileAllowed = false
        ))
        assertTrue(NoraBugReportPolicy.mayUseMeteredNetwork(
            isDailyActivity = true, dailyActivityMobileAllowed = true
        ))
        assertTrue(NoraBugReportPolicy.activityAcknowledged(202))
        for (status in listOf(200, 301, 400, 403, 429, 503)) {
            assertFalse(NoraBugReportPolicy.activityAcknowledged(status))
        }
    }

    @Test fun countsExpiryAndRetryAreBounded() {
        assertEquals(8, NoraBugReportPolicy.increment(8))
        assertEquals(1, NoraBugReportPolicy.increment(-1))
        assertTrue(NoraBugReportPolicy.isRecent(1000L, 5000L))
        assertFalse(NoraBugReportPolicy.isRecent(5000L, 1000L))
        assertFalse(NoraBugReportPolicy.isRecent(1000L, 1000L + NoraBugReportPolicy.TTL_MS))
        assertTrue(NoraBugReportPolicy.retryable(429))
        assertTrue(NoraBugReportPolicy.retryable(503))
        assertFalse(NoraBugReportPolicy.retryable(307))
        assertFalse(NoraBugReportPolicy.retryable(400))
    }

    @Test fun oneReportConsentIncludesDailyCountsAndMobileData() {
        val enabled = NoraBugReportPolicy.reportingScope(true)
        assertTrue(enabled.dailyActivity)
        assertTrue(enabled.mobileDailyActivity)

        val disabled = NoraBugReportPolicy.reportingScope(false)
        assertFalse(disabled.dailyActivity)
        assertFalse(disabled.mobileDailyActivity)
    }

    @Test fun onlyConfirmedReportsLeaveQueue() {
        val policy = NoraBugReportPolicy
        for (attempt in 0..6) {
            assertEquals(NoraBugReportPolicy.Delivery.Accepted, policy.delivery(202, attempt))
            for (status in listOf(200, 201, 204, 301, 307, 400, 403, 413, 422)) {
                assertEquals(NoraBugReportPolicy.Delivery.Pending, policy.delivery(status, attempt))
            }
            for (status in listOf(0, 408, 429, 500, 503)) {
                val expected = if (attempt < 4) NoraBugReportPolicy.Delivery.Retry else NoraBugReportPolicy.Delivery.Pending
                assertEquals(expected, policy.delivery(status, attempt))
            }
        }
        assertFalse(policy.isRecent(1L, 1L + policy.TTL_MS))
    }
}
