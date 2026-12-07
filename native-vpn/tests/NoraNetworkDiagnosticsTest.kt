package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraNetworkDiagnosticsTest {
    @Test fun reportShowsNetworkCapabilitiesWithoutExposingAddresses() {
        val snapshot = NoraNetworkSnapshot(
            transport = "wifi",
            internetValidated = true,
            dnsConfigured = true,
            ipv4Configured = true,
            ipv6Configured = false,
            metered = false,
            defaultRouteConfigured = true
        )
        val report = NoraConnectionDiagnostics.report(
            null, NoraConnectionPhase.READY, null, snapshot
        )
        assertTrue(report.contains("Wi-Fi"))
        assertTrue(report.contains("تأیید شده"))
        assertTrue(report.contains("پیکربندی DNS: وجود دارد؛ عملکرد DNS جداگانه تست نشده"))
        assertTrue(report.contains("IPv4: آدرس رابط موجود است"))
        assertTrue(report.contains("IPv6: آدرس رابط شناسایی نشد"))
        assertTrue(report.contains("مسیر پیش‌فرض شبکه: پیکربندی شده"))
        assertFalse(report.contains("192.168."))
        assertFalse(report.contains("2001:"))
    }

    @Test fun unknownNetworkIsReportedAsUnknownRatherThanGuessed() {
        val report = NoraNetworkSnapshot(
            "unknown", false, false, false, false, true
        ).reportLines().joinToString("\n")
        assertTrue(report.contains("شبکهٔ فیزیکی: نامشخص"))
        assertTrue(report.contains("اعتبارسنجی اینترنت توسط Android: نامشخص"))
        assertTrue(report.contains("پیکربندی DNS: نامشخص"))
    }
}
