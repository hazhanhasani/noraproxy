package com.v2ray.ang.ui.main

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraForegroundRefreshTest {

    @Test
    fun onlyCompleteNonEmptyShareListsAreAccepted() {
        assertTrue(NoraGroupRefreshStatus.completeShareList(2, 2))
        assertFalse(NoraGroupRefreshStatus.completeShareList(2, 1))
        assertFalse(NoraGroupRefreshStatus.completeShareList(0, 0))
        val success = NoraGroupRefreshStatus().finished(true, 42L, 2)
        val failed = success.started(NoraGroupRefreshSource.Manual).finished(false, 43L, reason = "incomplete")
        assertEquals(2, success.importedCount)
        assertEquals(42L, failed.lastSuccessAtMillis)
        assertEquals(0, failed.importedCount)
        assertEquals("incomplete", failed.failure)
    }

    @Test fun exactPinOnlyFollowsOneIdenticalReplacement() {
        val before = mapOf("old-a" to "exact-A", "old-b" to "exact-B", "old-c" to "removed", "live" to "kept")
        val after = mapOf("a-new" to "exact-A", "b-one" to "exact-B", "b-two" to "exact-B",
            "different" to "different", "live" to "kept")
        assertEquals(mapOf("old-a" to "a-new"), exactRouteReplacements(before, after))
    }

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

    @Test fun queuedDeletionRunsAfterRefreshWritesItsCapturedSubscription() = runBlocking {
        val gate = NoraSubscriptionMutationGate()
        val subscriptions = mutableMapOf("group" to "old label")
        val responseArrived = CompletableDeferred<Unit>()
        val refresh = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.mutate {
                val captured = subscriptions.getValue("group")
                responseArrived.await()
                subscriptions["group"] = captured // the upstream response commits a previously captured item
            }
        }
        val deletion = async(start = CoroutineStart.UNDISPATCHED) {
            gate.mutate { subscriptions.remove("group") }
        }
        assertFalse(deletion.isCompleted)
        responseArrived.complete(Unit)
        refresh.join()
        assertEquals("old label", deletion.await())
        assertFalse(subscriptions.containsKey("group"))
    }

    @Test fun cancelledQueuedMutationDoesNotRunOrLeakTheLock() = runBlocking {
        val gate = NoraSubscriptionMutationGate()
        var ran = false
        val responseArrived = CompletableDeferred<Unit>()
        val refresh = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.mutate { responseArrived.await() }
        }
        val pending = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.mutate { ran = true }
        }
        pending.cancelAndJoin()
        responseArrived.complete(Unit)
        refresh.join()
        assertFalse(ran)
        assertEquals("next writer", gate.mutate { "next writer" })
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
