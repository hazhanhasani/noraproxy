package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraConnectionHistoryTest {
    @Test fun storesOnlyAllowlistedConnectionMetadata() {
        val history = NoraConnectionHistory.empty()
        history.record("connected", "DE", "wifi", 1_000)
        history.record("route_changed", "UNKNOWN:private-guid", "cellular", 2_000)
        val restored = NoraConnectionHistory.restore(history.serialize()).latest()
        assertEquals(2, restored.size)
        assertEquals("DE", restored[1].countryCode)
        assertEquals("UNKNOWN", restored[0].countryCode)
        assertFalse(history.serialize().contains("private-guid"))
    }

    @Test fun deduplicatesIdenticalEventsInsideFiveSeconds() {
        val history = NoraConnectionHistory.empty()
        history.record("connected", "DE", "wifi", 1_000)
        history.record("connected", "DE", "wifi", 5_999)
        assertEquals(1, history.size())
        history.record("connected", "DE", "wifi", 6_000)
        assertEquals(2, history.size())
    }

    @Test fun ignoresUnknownEventTypesAndUnsafeCountryOrTransportValues() {
        val history = NoraConnectionHistory.empty()
        history.record("secret", "DE", "wifi", 1_000)
        history.record("connected", "DE;profile", "private", 2_000)
        val event = history.latest().single()
        assertEquals("UNKNOWN", event.countryCode)
        assertEquals("unknown", event.transport)
    }

    @Test fun persistenceIsBoundedAndNewestEventsAreKept() {
        val history = NoraConnectionHistory.empty()
        repeat(NoraConnectionHistory.MAX_EVENTS + 10) { index ->
            history.record("network_changed", "GB", "wifi", 10_000L + index * 6_000L)
        }
        assertEquals(NoraConnectionHistory.MAX_EVENTS, history.size())
        assertEquals(10_000L + (NoraConnectionHistory.MAX_EVENTS + 9) * 6_000L,
            history.latest(1).single().atMillis)
    }

    @Test fun malformedOrOversizedHistoryIsIgnored() {
        assertEquals(0, NoraConnectionHistory.restore("broken").size())
        assertEquals(0, NoraConnectionHistory.restore("x".repeat(20_001)).size())
    }
}
