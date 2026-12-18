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
