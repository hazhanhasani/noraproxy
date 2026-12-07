package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSubscriptionAlertsTest {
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
