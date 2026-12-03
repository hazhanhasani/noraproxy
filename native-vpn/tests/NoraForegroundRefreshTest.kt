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
