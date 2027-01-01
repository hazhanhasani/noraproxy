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

    @Test fun entryIsConsumedAcrossBackgroundAndReturn() {
        val gate = NoraVisitGate()
        assertTrue(gate.start(main = true))
        assertFalse(gate.start(main = false)) // settings
        assertFalse(gate.stop(recreating = false))
        assertFalse(gate.start(main = true))
        assertFalse(gate.stop(recreating = false))
        assertFalse(gate.stop(recreating = true))
        assertFalse(gate.start(main = true))
        assertTrue(gate.stop(recreating = false)) // document picker
        assertFalse(gate.start(main = true))
        assertTrue(gate.stop(recreating = false))
        assertFalse(gate.start(main = true)) // app was backgrounded, not closed
        assertFalse(gate.start(main = true)) // second multi-window activity
    }

    @Test fun startingInAChildScreenDoesNotConsumeTheMainVisit() {
        val gate = NoraVisitGate()
        assertFalse(gate.start(main = false))
        assertTrue(gate.start(main = true))
        assertFalse(gate.stop(false))
        assertTrue(gate.stop(false))
        assertFalse(gate.stop(false))
        assertFalse(gate.start(main = true))
    }

    @Test fun onlyExplicitlyFinishingLastMainActivityResetsSession() {
        val gate = NoraVisitGate()
        gate.created(main = true)
        assertTrue(gate.start(main = true))
        assertTrue(gate.stop(recreating = false))
        gate.destroyed(main = true, finishing = false, recreating = false) // OS recreation
        gate.created(main = true)
        assertFalse(gate.start(main = true))
        assertFalse(gate.stop(recreating = true))
        gate.destroyed(main = true, finishing = false, recreating = true)
        gate.created(main = true)
        assertFalse(gate.start(main = true))
        gate.created(main = true)
        assertFalse(gate.start(main = true))
        assertFalse(gate.stop(recreating = false))
        gate.destroyed(main = true, finishing = true, recreating = false)
        assertTrue(gate.stop(recreating = false))
        assertFalse(gate.start(main = true)) // other live MainActivity kept session
        assertTrue(gate.stop(recreating = false))
        gate.destroyed(main = true, finishing = true, recreating = false)
        gate.created(main = true)
        assertTrue(gate.start(main = true)) // new explicit launch
        assertTrue(NoraVisitGate().start(main = true)) // process restarted
    }

    @Test fun cancelOnBackgroundReleasesAdmissionAndSkipsThePendingPing() = runBlocking {
        val slot = NoraWorkSlot()
        val ready = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        assertTrue(slot.start(this) {
            try {
                calls += "refresh"
                ready.complete(Unit)
                pending.await()
                calls += "cancelled-ping"
            } finally { calls += "cleanup" }
        })
        ready.await()
        repeat(50) { assertFalse(slot.start(this) { calls += "duplicate" }) }
        slot.cancel()
        val done = CompletableDeferred<Unit>()
        assertTrue(slot.start(this) { calls += "new-entry"; done.complete(Unit) })
        done.await()
        assertEquals(listOf("refresh", "cleanup", "new-entry"), calls)
        assertFalse(slot.busy.value)
    }

    @Test fun explicitActionsAreIndependentAndEntryIsTheOnlyCombinedOperation() {
        assertTrue(NoraRequest.Entry.refresh && NoraRequest.Entry.measure)
        assertTrue(NoraRequest.Update.refresh && !NoraRequest.Update.measure)
        assertTrue(!NoraRequest.Ping.refresh && NoraRequest.Ping.measure)
    }

    @Test fun fullVisitDispatchesOnlyOnceAndManualOperationsStayIndependent() = runBlocking {
        val gate = NoraVisitGate()
        val calls = mutableListOf<String>()
        suspend fun run(kind: NoraRequest) {
            kind.dispatch(update = { calls.add("update") }, ping = { calls.add("ping") })
        }
        if (gate.start(true)) run(NoraRequest.Entry)
        repeat(5) {
            gate.start(false)
            gate.stop(false)
            gate.stop(true)
            if (gate.start(true)) run(NoraRequest.Entry)
        }
        gate.stop(false)
        if (gate.start(true)) run(NoraRequest.Entry)
        assertEquals(listOf("update", "ping"), calls)
        run(NoraRequest.Update)
        assertEquals(listOf("update", "ping", "update"), calls)
        run(NoraRequest.Ping)
        gate.stop(false)
        if (gate.start(true)) run(NoraRequest.Entry)
        assertEquals(listOf("update", "ping", "update", "ping"), calls)
    }

    @Test fun cancellationDuringUpdatePreventsChainedMeasurement() = runBlocking {
        var pings = 0
        val request = launch(start = CoroutineStart.UNDISPATCHED) {
            NoraRequest.Entry.dispatch(update = { CompletableDeferred<Unit>().await() }, ping = { pings++ })
        }
        request.cancelAndJoin()
        assertTrue(request.isCancelled)
        assertEquals(0, pings)
    }

    @Test fun replacementPreservesGroupAndAggregateHistoryOnceAcrossTransports() {
        val history = NoraRouteHealthHistory.empty()
        for (group in listOf("plan", "")) {
            history.recordBatch(group, "wifi", mapOf("old" to 10L), 1000)
            history.recordBatch(group, "cellular", mapOf("old" to 100L), 2000)
        }
        val mapping = mapOf("plan" to mapOf("old" to "new"))
        val before = history.quality("plan", "wifi", "old", 3000)
        assertTrue(history.rekey(mapping))
        assertFalse(history.rekey(mapping))
        assertNull(history.quality("plan", "wifi", "old", 3000))
        assertEquals(before, history.quality("plan", "wifi", "new", 3000))
        assertEquals(before, history.quality("", "wifi", "new", 3000))
        assertNotNull(history.quality("", "all", "new", 3000))
        assertNotNull(history.quality("plan", "cellular", "new", 3000))
        assertNull(history.quality("unrelated", "wifi", "new", 3000))
    }
}
