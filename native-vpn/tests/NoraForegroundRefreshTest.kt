package com.v2ray.ang.ui.main

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraForegroundRefreshTest {
    @Test fun refreshesEveryEnabledRemoteGroupIncludingNonSelected() {
        val groups = listOf(
            SubscriptionCache("remote-a", SubscriptionItem(remarks = "A", url = "https://example.com/a", enabled = true, autoUpdate = false)),
            SubscriptionCache("raw-default", SubscriptionItem(remarks = "Default", url = "", enabled = true)),
            SubscriptionCache("inactive", SubscriptionItem(remarks = "Off", url = "https://example.com/off", enabled = false)),
            SubscriptionCache("remote-b", SubscriptionItem(remarks = "B", url = "https://example.com/b", enabled = true, autoUpdate = true))
        )
        assertEquals(listOf("remote-a", "remote-b"), NoraForegroundSubscriptions.eligibleGroupIds(groups))
    }

    @Test fun pingsDefaultAndEnabledGroupsWithoutDuplicates() {
        val groups = listOf(
            SubscriptionCache(AppConfig.DEFAULT_SUBSCRIPTION_ID, SubscriptionItem(enabled = true)),
            SubscriptionCache("raw", SubscriptionItem(url = "", enabled = true)),
            SubscriptionCache("disabled", SubscriptionItem(url = "https://example.com/off", enabled = false)),
            SubscriptionCache("remote", SubscriptionItem(url = "https://example.com/sub", enabled = true))
        )
        assertEquals(listOf(AppConfig.DEFAULT_SUBSCRIPTION_ID, "raw", "remote"),
            NoraForegroundSubscriptions.pingGroupIds(groups))
        assertEquals(listOf(AppConfig.DEFAULT_SUBSCRIPTION_ID),
            NoraForegroundSubscriptions.pingGroupIds(emptyList()))
    }

    @Test fun preserveDelayIdentityOnlyForUnchangedRouteAndRawPayload() {
        val profile = ProfileItem.create(EConfigType.CUSTOM).copy(
            addedTime = 100L, server = "example.com", serverPort = "443")
        val key = NoraPingRouteKey.of(profile, "raw A")
        assertEquals(key, NoraPingRouteKey.of(profile.copy(addedTime = 200L), "raw A"))
        assertNotEquals(key, NoraPingRouteKey.of(profile.copy(serverPort = "8443"), "raw A"))
        assertNotEquals(key, NoraPingRouteKey.of(profile, "raw B"))
    }

    @Test fun groupStatusRecordsOnlyRealSuccessAndKeepsItAfterFailure() {
        val started = NoraGroupRefreshStatus().started(NoraGroupRefreshSource.Foreground)
        assertEquals(NoraGroupRefreshPhase.Refreshing, started.phase)
        assertNull(started.lastSuccessAtMillis)
        val failed = started.finished(false, 500L)
        assertEquals(NoraGroupRefreshPhase.Failed, failed.phase)
        assertNull(failed.lastSuccessAtMillis)
        val succeeded = failed.started(NoraGroupRefreshSource.Manual).finished(true, 600L)
        assertEquals(NoraGroupRefreshPhase.Succeeded, succeeded.phase)
        assertEquals(NoraGroupRefreshSource.Manual, succeeded.source)
        assertEquals(600L, succeeded.lastSuccessAtMillis)
        val laterFailure = succeeded.started(NoraGroupRefreshSource.Foreground).finished(false, 700L)
        assertEquals(NoraGroupRefreshPhase.Failed, laterFailure.phase)
        assertEquals(NoraGroupRefreshSource.Foreground, laterFailure.source)
        assertEquals(600L, laterFailure.lastSuccessAtMillis)
    }

    @Test fun eligibleRefreshDeduplicatesGroupsAndIgnoresMissingIdentifiers() {
        val sub = SubscriptionItem(url = "https://example.com/sub", enabled = true)
        val groups = listOf(SubscriptionCache("", sub), SubscriptionCache("a", sub), SubscriptionCache("a", sub))
        assertEquals(listOf("a"), NoraForegroundSubscriptions.eligibleGroupIds(groups))
    }

    @Test fun foregroundRefreshHasDebounceAndNoOverlappingRuns() {
        val gate = NoraForegroundRefreshGate(30_000L)
        assertTrue(gate.tryStart(100L))
        assertFalse(gate.tryStart(60_000L)) // an existing run is still active
        gate.finish()
        assertFalse(gate.tryStart(20_000L))
        assertTrue(gate.tryStart(30_100L))
        gate.finish()
        assertTrue(gate.tryStart(60_100L))
    }
}
