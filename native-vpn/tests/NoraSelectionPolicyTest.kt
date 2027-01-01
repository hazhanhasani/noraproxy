package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSelectionPolicyTest {
    @Test fun allLocationsOnlyFollowsAnUnambiguousExactReplacement() {
        val changes = mapOf("a" to mapOf("old" to "new"), "b" to mapOf("other" to "x"))
        assertEquals("new", NoraSelectionPolicy.replacement(changes, "", "old"))
        assertEquals("new", NoraSelectionPolicy.replacement(changes, "a", "old"))
        assertNull(NoraSelectionPolicy.replacement(changes, "b", "old"))
        assertNull(NoraSelectionPolicy.replacement(changes, "", "missing"))
        assertNull(NoraSelectionPolicy.replacement(changes + ("b" to mapOf("old" to "y")), "", "old"))
    }

    @Test fun rekeyUpdatesOnlyTheMatchingSyntheticCountry() {
        assertEquals("UNKNOWN:new", NoraSelectionPolicy.rekeyCountry("UNKNOWN:old", "old", "new"))
        assertEquals("DE", NoraSelectionPolicy.rekeyCountry("DE", "old", "new"))
        assertEquals("UNKNOWN:other", NoraSelectionPolicy.rekeyCountry("UNKNOWN:other", "old", "new"))
        assertNull(NoraSelectionPolicy.rekeyCountry(null, "old", "new"))
    }

    @Test fun bookmarkRekeyPreservesOrderAndDeduplicatesOnlyExactProfiles() {
        assertEquals(listOf("a2", "b", "unchanged"), NoraSelectionPolicy.rekeyRouteIds(
            listOf("a", "b", "a2", "unchanged"), mapOf("a" to "a2")))
    }

    @Test fun offlineSelectionPersistsWithoutAttemptingToStartVpn() {
        assertTrue(NoraSelectionPolicy.shouldChange("server-a", "server-b"))
        assertFalse(NoraSelectionPolicy.mustRestart(false))
    }

    @Test fun onlineRouteSelectionRequiresNativeServiceRestart() {
        assertTrue(NoraSelectionPolicy.mustRestart(true))
    }

    @Test fun repeatOrBlankGuidNeverChangesSelection() {
        assertFalse(NoraSelectionPolicy.shouldChange("same", "same"))
        assertFalse(NoraSelectionPolicy.shouldChange(null, ""))
    }
}
