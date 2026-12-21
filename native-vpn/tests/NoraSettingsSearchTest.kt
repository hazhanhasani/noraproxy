package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSettingsSearchTest {
    @Test fun matchesEachDigitScriptWithoutChangingTheStoredTitle() {
        for (number in listOf("12", "۱۲", "١٢")) {
            val title = "سرور $number"
            for (query in listOf("12", "۱۲", "١٢")) {
                assertTrue(NoraSettingsSearch.matches("سرور $query", title))
            }
            assertFalse(NoraSettingsSearch.matches("سرور ۱۳", title))
            assertEquals("سرور $number", title)
        }
    }

    @Test fun supportsAlternativeKeyboardsAndSpacing() {
        assertTrue(NoraSettingsSearch.matches("پروكسي", "پراکسی", "پروکسی"))
        assertTrue(NoraSettingsSearch.matches("پشتیبانگیری", "پشتیبان‌گیری و بازیابی"))
        assertTrue(NoraSettingsSearch.matches("مَسیر یابی", "قوانین مسیریابی"))
        assertTrue(NoraSettingsSearch.matches("اشتراك", "مدیریت اشتراک‌ها"))
    }

    @Test fun termsCanSpanTitleAndTechnicalDescription() {
        assertTrue(NoraSettingsSearch.matches("dns موتور", "تنظیمات موتور اتصال", "DNS، تونل VPN"))
        assertTrue(NoraSettingsSearch.matches(" user agent ", "User-Agent"))
        assertFalse(NoraSettingsSearch.matches("DNS بازیابی", "تنظیمات DNS"))
        assertTrue(NoraSettingsSearch.matches("   ", "هر گزینه"))
    }
}
