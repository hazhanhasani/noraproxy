package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSubscriptionUsageTest {
    @Test fun localizedTrafficAndDigitsStayInPersian() {
        assertEquals("۱٫۱ ترابایت", formatBytes(1209462790553L))
        assertEquals("۱۱۷٫۱ گیگابایت", formatBytes(125735895450L))
    }
    @Test fun parsesStandardSubscriptionUserInfo() {
        val info = NoraSubscriptionUsageReader.parse(
            "upload=1073741824; download=2147483648; total=6442450944; expire=1730000000"
        )!!
        assertEquals(3221225472L, info.used)
        assertEquals(3221225472L, info.remaining)
        assertEquals(0.5f, info.usagePercent()!!, 0.0001f)
        assertEquals("۳٫۰ گیگابایت باقی‌مانده", info.remainingTrafficLabel())
    }

    @Test fun handlesMissingOrMalformedHeadersWithoutInventedValues() {
        assertNull(NoraSubscriptionUsageReader.parse(null))
        assertNull(NoraSubscriptionUsageReader.parse("Server: ok"))
        assertNull(NoraSubscriptionUsageReader.parse("total=broken; expire=no"))
        val info = NoraSubscriptionUsageReader.parse("total=4294967296")!!
        assertNull(info.remaining)
        assertEquals("مصرف نامشخص", info.remainingTrafficLabel())
        assertEquals("اعتبار نامشخص", info.remainingTimeLabel(100))
    }

    @Test fun zeroAndExpiredMetadataAreExplicit() {
        val unlimited = NoraSubscriptionUsageReader.parse(
            "UPLOAD=0; DOWNLOAD=0; TOTAL=0; EXPIRE=0"
        )!!
        assertEquals("حجم نامحدود", unlimited.remainingTrafficLabel())
        assertEquals("اعتبار نامحدود", unlimited.remainingTimeLabel(100))
        val expired = NoraSubscriptionUsageReader.parse("expire=100")!!
        assertEquals("منقضی شده", expired.remainingTimeLabel(101))
    }

    @Test fun clampsOverusedQuota() {
        val info = NoraSubscriptionUsageReader.parse("upload=8; download=7; total=10")!!
        assertEquals(0L, info.remaining)
        assertEquals(1.0f, info.usagePercent()!!, 0.0001f)
    }

    @Test fun calculatesRemainingDaysWithoutRoundingDown() {
        val info = NoraSubscriptionUsageReader.parse("expire=172800")!!
        assertEquals("۲ روز باقی‌مانده", info.remainingTimeLabel(1))
        assertEquals("۱ روز باقی‌مانده", info.remainingTimeLabel(86400))
        assertEquals("۲۳ ساعت و ۵۹ دقیقه باقی‌مانده", info.remainingTimeLabel(86401))
    }

    @Test fun lastDayUsesTheSameClockForCardsAndAlerts() {
        val now = 1_800_000_000L
        for ((remaining, label) in listOf(
            1 to "کمتر از یک دقیقه", 59 to "کمتر از یک دقیقه", 60 to "۱ دقیقه",
            3540 to "۵۹ دقیقه", 3600 to "۱ ساعت", 3660 to "۱ ساعت و ۱ دقیقه",
            82800 to "۲۳ ساعت", 86400 to "۱ روز"
        )) {
            val info = NoraSubscriptionUsage(null, null, null, now + remaining)
            assertEquals("$label باقی‌مانده", info.remainingTimeLabel(now))
            assertTrue(NoraSubscriptionAlerts.highest(info, now)!!.message.contains(label))
        }
        assertEquals("منقضی شده", NoraSubscriptionUsage(null, null, null, now).remainingTimeLabel(now))
    }

    @Test fun expiryClockWakesAtWarningAndExpiryAndRecomputesOnResume() {
        val info = NoraSubscriptionUsage(null, null, null, 259_210L)
        assertEquals(10L, info.nextChangeInSeconds(0))
        assertNull(NoraSubscriptionAlerts.highest(info, 9))
        assertEquals("expiring", NoraSubscriptionAlerts.highest(info, 10)!!.code)
        assertEquals(1L, info.nextChangeInSeconds(259_150))
        assertEquals(5L, info.nextChangeInSeconds(259_205))
        assertEquals("expired", NoraSubscriptionAlerts.highest(info, 259_210)!!.code)
        assertNull(info.nextChangeInSeconds(259_300))
        assertNull(info.copy(expiresAtSeconds = null).nextChangeInSeconds(0))
        assertNull(info.copy(expiresAtSeconds = 0).nextChangeInSeconds(0))
    }

    @Test fun rejectsOutOfRangeNumbers() {
        assertNull(NoraSubscriptionUsageReader.parse("upload=99999999999999999999999"))
    }

    @Test fun mapsOnlyMetadataActuallySentByTheProvider() {
        val info = SubscriptionUsageInfo(
            upload = 10, download = 20, total = 100, expire = 200,
            hasUpload = true, hasDownload = true, hasTotal = true, hasExpire = true
        )
        val usage = NoraSubscriptionUsageReader.fromStored(info)!!
        assertEquals(30L, usage.used)
        assertEquals(70L, usage.remaining)
        assertEquals(200L, usage.expiresAtSeconds)
    }

    @Test fun ignoresTitleOnlyMetadataInsteadOfCallingItUnlimited() {
        assertNull(NoraSubscriptionUsageReader.fromStored(SubscriptionUsageInfo(title = "My plan")))
    }

    @Test fun preservesExplicitUnlimitedAndNoExpiryValues() {
        val usage = NoraSubscriptionUsageReader.fromStored(
            SubscriptionUsageInfo(total = 0, expire = 0, hasTotal = true, hasExpire = true)
        )!!
        assertEquals("حجم نامحدود", usage.remainingTrafficLabel())
        assertEquals("اعتبار نامحدود", usage.remainingTimeLabel(100))
    }
}
