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

    @Test fun consecutiveEqualFailuresStayDistinct() {
        val initial = NoraStartFailure()
        val first = initial.next(NoraConnectionIssue.NATIVE_START_FAILED)
        val second = first.next(NoraConnectionIssue.NATIVE_START_FAILED)
        assertNotEquals(first, second)
        assertEquals(first.issue, second.issue)
        assertEquals(first.sequence + 1, second.sequence)
    }
}
