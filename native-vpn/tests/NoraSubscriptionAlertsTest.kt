package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSubscriptionAlertsTest {
    @Test fun distinguishExactQuotaFromRoundedUsage() {
        for ((consumed, code) in listOf(79 to null, 80 to "traffic_warning",
            90 to "traffic_critical", 99 to "traffic_critical",
            100 to "traffic_exhausted", 110 to "traffic_exhausted")) {
            val usage = NoraSubscriptionUsage(5, consumed.toLong() - 5, 100, null)
            assertEquals(code, NoraSubscriptionAlerts.highest(usage, 0)?.code)
        }
        val almost = NoraSubscriptionUsage(0, Long.MAX_VALUE - 1, Long.MAX_VALUE, null)
        assertEquals("traffic_critical", NoraSubscriptionAlerts.highest(almost, 0)!!.code)
        assertTrue(NoraSubscriptionAlerts.highest(almost, 0)!!.message.contains("۹۹٪"))
        assertEquals("traffic_exhausted", NoraSubscriptionAlerts.highest(almost.copy(upload = 2), 0)!!.code)
        assertNull(NoraSubscriptionAlerts.highest(almost.copy(total = 0), 0))
        assertNull(NoraSubscriptionAlerts.highest(almost.copy(upload = null), 0))
    }

    @Test fun missingProviderMetadataDoesNotCreateAnAlert() {
        assertTrue(NoraSubscriptionAlerts.evaluate(null, 1_000).isEmpty())
        assertTrue(NoraSubscriptionAlerts.evaluate(
            NoraSubscriptionUsage(null, null, null, null), 1_000
        ).isEmpty())
    }

    @Test fun warnsAtEightyPercentAndEscalatesAtNinetyPercent() {
        val warning = NoraSubscriptionAlerts.highest(
            NoraSubscriptionUsage(0, 800, 1_000, null), 1_000
        )!!
        assertEquals("traffic_warning", warning.code)
        assertEquals(NoraSubscriptionAlertLevel.Warning, warning.level)

        val critical = NoraSubscriptionAlerts.highest(
            NoraSubscriptionUsage(0, 950, 1_000, null), 1_000
        )!!
        assertEquals("traffic_critical", critical.code)
        assertEquals(NoraSubscriptionAlertLevel.Critical, critical.level)
    }

    @Test fun warnsThreeDaysBeforeExpiryAndMarksExpiredAccountsCritical() {
        val expiring = NoraSubscriptionAlerts.highest(
            NoraSubscriptionUsage(0, 0, null, 1_000 + 2 * 86_400), 1_000
        )!!
        assertEquals("expiring", expiring.code)
        assertEquals(NoraSubscriptionAlertLevel.Warning, expiring.level)

        val expired = NoraSubscriptionAlerts.highest(
            NoraSubscriptionUsage(0, 0, null, 999), 1_000
        )!!
        assertEquals("expired", expired.code)
        assertEquals(NoraSubscriptionAlertLevel.Critical, expired.level)
    }

    @Test fun criticalTrafficAlertOutranksAnExpiryWarning() {
        val alerts = NoraSubscriptionAlerts.evaluate(
            NoraSubscriptionUsage(0, 950, 1_000, 1_000 + 86_400), 1_000
        )
        assertEquals("traffic_critical", alerts.first().code)
        assertEquals(2, alerts.size)
    }

    @Test fun unlimitedAndUnknownValuesDoNotTriggerFalseWarnings() {
        assertTrue(NoraSubscriptionAlerts.evaluate(
            NoraSubscriptionUsage(10, 20, 0, 0), 1_000
        ).isEmpty())
        assertTrue(NoraSubscriptionAlerts.evaluate(
            NoraSubscriptionUsage(null, null, 1_000, null), 1_000
        ).isEmpty())
    }
}
