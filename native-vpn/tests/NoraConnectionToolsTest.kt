package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraConnectionToolsTest {
    @Test fun viewOrderDoesNotReplaceSmartPriority() {
        val a = NoraNode("a", "US", "USA", "", 0)
        val b = NoraNode("b", "DE", "Germany", "", 135)
        val c = a.copy(guid = "c", latencyMs = 7)
        val input = listOf(b, a, c)
        assertEquals("DE", NoraListOrder.Name.arrange(input).first().countryCode)
        assertEquals("US", NoraListOrder.Count.arrange(input).first().countryCode)
        assertEquals("c", NoraListOrder.Ping.arrange(input).first().guid)
        assertEquals(input, NoraListOrder.Smart.arrange(input))
        assertEquals(listOf("b", "a", "c"), input.map { it.guid })
    }

    @Test fun filtersNeverCountAggregateTwice() {
        assertTrue(NoraGroupFilter.Attention.accepts(false, true, true, true))
        assertFalse(NoraGroupFilter.Attention.accepts(false, true, false, true))
        assertFalse(NoraGroupFilter.Attention.accepts(false, true, true, false))
        assertFalse(NoraGroupFilter.Local.accepts(true, false, true, false))
        assertTrue(NoraGroupFilter.Disabled.accepts(false, true, false, false))
    }

    @Test fun groupSortKeepsAggregateSeparateAndMissingExpiryLast() {
        val input = listOf("", "b", "c", "a").map { SubscriptionCache(it, SubscriptionItem(remarks = it)) }
        val usage = mapOf("a" to NoraSubscriptionUsage(null, null, null, 0),
            "b" to NoraSubscriptionUsage(null, null, null, 30))
        fun ids(order: NoraGroupOrder) = input.sortedWith(order.comparator("c",
            mapOf("" to 10, "a" to 4, "b" to 6), usage,
            mapOf("a" to NoraGroupRefreshStatus(lastSuccessAtMillis = 600L))) { it.guid }).map { it.guid }
        assertEquals("c", ids(NoraGroupOrder.Selected).first())
        assertEquals(listOf("a", "b", "c", ""), ids(NoraGroupOrder.Name))
        assertEquals(listOf("b", "a", "c", ""), ids(NoraGroupOrder.Count))
        assertEquals("b", ids(NoraGroupOrder.Expiry).first())
        assertEquals("a", ids(NoraGroupOrder.Updated).first())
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

    @Test fun allSortModesKeepEveryProfileAndPingIsGlobal() {
        val a = NoraNode("a", "UNKNOWN:a", "?", "", 100)
        val b = a.copy(guid = "b", countryCode = "UNKNOWN:b", latencyMs = 7)
        val c = a.copy(guid = "c", countryCode = "IR", countryName = "ایران", latencyMs = 20)
        val routes = listOf(a, c, b)
        assertEquals(listOf("b", "c", "a"), NoraListOrder.Ping.arrange(routes).map { it.guid })
        for (order in NoraListOrder.entries) {
            assertEquals(3, order.arrange(routes).size)
            assertEquals(routes.map { it.guid }.toSet(), order.arrange(routes).map { it.guid }.toSet())
        }
    }
}
