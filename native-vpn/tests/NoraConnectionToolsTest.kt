package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraConnectionToolsTest {
    @Test fun viewOrderDoesNotReplaceSmartPriority() {
        val a = NoraNode("a", "US", "USA", "", 0)
        val b = NoraNode("b", "DE", "Germany", "", 135)
        val c = a.copy(guid = "c", latencyMs = 7)
        val input = listOf(b, a, c).groupBy { it.countryCode }
        assertEquals("DE", NoraListOrder.Name.arrange(input).keys.first())
        assertEquals("US", NoraListOrder.Count.arrange(input).keys.first())
        assertEquals("c", NoraListOrder.Ping.arrange(input).values.first().first().guid)
        assertSame(input, NoraListOrder.Smart.arrange(input))
        assertEquals("a", input["US"]!!.first().guid)
    }

    @Test fun filtersNeverCountAggregateTwice() {
        assertTrue(NoraGroupFilter.Attention.accepts(false, true, true, true))
        assertFalse(NoraGroupFilter.Attention.accepts(false, true, false, true))
        assertFalse(NoraGroupFilter.Attention.accepts(false, true, true, false))
        assertFalse(NoraGroupFilter.Local.accepts(true, false, true, false))
        assertTrue(NoraGroupFilter.Disabled.accepts(false, true, false, false))
    }

    @Test fun monitoringHonorsBudgetAndRestoresSafely() {
        assertEquals(180_000L, NoraMonitorRate.restore("unknown").interval("wifi", true))
        assertEquals(600_000L, NoraMonitorRate.Quick.interval("cellular", true))
        assertEquals(60_000L, NoraMonitorRate.Quick.interval("cellular", false))
        assertEquals(60_000L, NoraMonitorRate.Quick.interval("wifi", true))
    }

    @Test fun checksUseFixedHttpsDestinationsOnly() {
        for (target in NoraServiceTarget.entries) {
            val uri = java.net.URI(target.url)
            assertEquals("https", uri.scheme)
            assertNull(uri.userInfo)
            assertNull(uri.query)
            assertNotNull(uri.host)
        }
    }
}
