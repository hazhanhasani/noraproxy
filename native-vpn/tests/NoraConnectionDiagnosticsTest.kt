package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraConnectionDiagnosticsTest {
    @Test fun reportContainsOnlyExpectedPublicFields() {
        val report = NoraConnectionDiagnostics.report(
            NoraConnectionIssue.PERMISSION_DENIED, NoraConnectionPhase.FAILED, null
        )
        assertEquals(
            listOf(
                "NoraProxy | گزارش اتصال",
                "وضعیت: ${NoraConnectionPhase.FAILED.statusLabel}",
                "مشکل ثبت‌شده: مجوز VPN داده نشد",
                "کد: permission_denied",
                "آخرین سنجش مسیر: نتیجهٔ معتبر ثبت نشده"
            ), report.lines()
        )
    }

    @Test fun localOpenVpnReportUsesFixedStageCodes() {
        val entries = mapOf(
            NoraConnectionIssue.OPENVPN_PROFILE to "openvpn_profile_rejected",
            NoraConnectionIssue.OPENVPN_TUN_DNS to "openvpn_tun_dns_rejected",
            NoraConnectionIssue.OPENVPN_TUN_ROUTE to "openvpn_tun_route_rejected",
            NoraConnectionIssue.OPENVPN_TUN_ESTABLISH to "openvpn_tun_establish_failed",
            NoraConnectionIssue.OPENVPN_RUNTIME to "openvpn_failure_unclassified"
        )
        for ((category, code) in entries) {
            val report = NoraConnectionDiagnostics.report(category, NoraConnectionPhase.FAILED, null)
            assertTrue("کد: $code" in report.lines())
            assertFalse(report.contains("remote-cert-tls"))
            assertNull(NoraBugReportPolicy.issueEvent(category))
        }
    }

    @Test fun everyNativeFailureHasALocalOnlyCodeAndIgnoresXrayMeasurements() {
        for (kind in TunnelKind.entries.filter { it.available }) {
            val row = TunnelRow("private-id", "private-name", kind)
            for (reason in Failure.entries) {
                val failure = TunnelState(row.id, Stage.FAILED, reason, authorization = "private-token")
                val issue = requireNotNull(NoraConnectionDiagnostics.tunnelIssue(row, failure))
                val report = NoraConnectionDiagnostics.report(issue, NoraConnectionPhase.FAILED, 98765L,
                    tunnelKind = row.kind)
                assertTrue("پروتکل: ${kind.label}" in report.lines())
                assertTrue("کد: ${issue.code}" in report.lines())
                assertTrue(issue.guidance.isNotBlank())
                assertFalse(report.contains("private-") || report.contains("98765") || report.contains("کد: none"))
                assertNull(NoraBugReportPolicy.issueEvent(issue))
            }
        }
    }

    @Test fun reportsAreBoundToTheCurrentProfileAndAttempt() {
        val row = TunnelRow("selected", "secret", TunnelKind.WIREGUARD)
        val failure = TunnelState(row.id, Stage.FAILED, Failure.AUTH)
        fun issue(state: TunnelState) = NoraConnectionDiagnostics.tunnelIssue(row, state)
        assertEquals("tunnel_auth", issue(failure)?.code)
        assertEquals("tunnel_timeout", issue(failure.copy(issue = Failure.TIMEOUT))?.code)
        assertEquals("tunnel_failure_unclassified", issue(failure.copy(issue = null))?.code)
        assertEquals("tunnel_network_changed", issue(failure.copy(stage = Stage.RECOVERING, issue = Failure.NETWORK))?.code)
        assertNull(issue(failure.copy(id = "another")))
        assertNull(issue(requireNotNull(failure.reserveFor(row.id, "retry"))))
        for (stage in listOf(Stage.STARTING, Stage.VERIFYING, Stage.ONLINE, Stage.STOPPING, Stage.IDLE)) {
            assertNull(issue(failure.copy(stage = stage)))
        }
    }

    @Test fun dormantProfilesDoNotExposeReportsToTheUser() {
        val row = TunnelRow("archived", "private-archived-name", TunnelKind.OPENVPN)
        for (reason in Failure.entries) {
            assertNull(NoraConnectionDiagnostics.tunnelIssue(row, TunnelState(row.id, Stage.FAILED, reason)))
        }
    }

    @Test fun absentMeasurementIsNotReportedAsFailure() {
        val unmeasured = NoraConnectionDiagnostics.report(null, NoraConnectionPhase.READY, null)
        assertEquals(unmeasured, NoraConnectionDiagnostics.report(null, NoraConnectionPhase.READY, 0))
        assertFalse(unmeasured.contains("سنجش موفق نبود"))
        assertTrue(NoraConnectionDiagnostics.report(null, NoraConnectionPhase.READY, -1)
            .contains("سنجش موفق نبود؛ علت مشخص نشده"))
    }

    @Test fun elapsedTimeHasANumericBound() {
        assertTrue(NoraConnectionDiagnostics.report(null, NoraConnectionPhase.CONNECTED, 153)
            .contains("آخرین سنجش مسیر: 153 میلی‌ثانیه"))
        assertFalse(NoraConnectionDiagnostics.report(null, NoraConnectionPhase.CONNECTED, Long.MAX_VALUE)
            .contains(Long.MAX_VALUE.toString()))
    }

    @Test fun timeoutDirectionDoesNotDiscloseAnEndpointOrClaimSuccess() {
        val report = NoraConnectionDiagnostics.report(NoraConnectionIssue.CONFIRMATION_TIMEOUT,
            NoraConnectionPhase.CONNECTED, null, unconfirmedTarget = false)
        assertTrue(report.contains("درخواست تأییدنشده: قطع اتصال"))
        assertTrue(report.contains("confirmation_timeout"))
        assertFalse(NoraConnectionDiagnostics.report(null, NoraConnectionPhase.READY, null,
            unconfirmedTarget = true).contains("درخواست تأییدنشده"))
    }
}
