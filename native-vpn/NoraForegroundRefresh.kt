package com.v2ray.ang.ui.main

import android.content.Context
import android.content.SharedPreferences
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class NoraGroupRefreshPhase { Idle, Refreshing, Succeeded, Failed }
internal enum class NoraGroupRefreshSource { Foreground, Manual }

/** No URL, profile contents, or exception messages enter the presentation state. */
internal data class NoraGroupRefreshStatus(
    val phase: NoraGroupRefreshPhase = NoraGroupRefreshPhase.Idle,
    val source: NoraGroupRefreshSource? = null,
    val lastSuccessAtMillis: Long? = null,
    val importedCount: Int = 0,
    val failure: String? = null
) {
    fun started(origin: NoraGroupRefreshSource) =
        copy(phase = NoraGroupRefreshPhase.Refreshing, source = origin, importedCount = 0, failure = null)

    fun finished(succeeded: Boolean, nowMillis: Long, count: Int = 0, reason: String? = null) = if (succeeded) {
        copy(phase = NoraGroupRefreshPhase.Succeeded, lastSuccessAtMillis = nowMillis, importedCount = count, failure = null)
    } else copy(phase = NoraGroupRefreshPhase.Failed, importedCount = 0, failure = reason)

    companion object {
        fun completeShareList(rows: Int, accepted: Int) = rows > 0 && accepted == rows
    }
}

/**
 * Serialize Nora's profile and subscription mutations. In particular, upstream
 * refresh can save a captured subscription after network I/O; a pending rename
 * or deletion must not be written before that refresh completes.
 */
internal class NoraSubscriptionMutationGate {
    private val mutex = Mutex()

    suspend fun <T> mutate(action: suspend () -> T): T = mutex.withLock { action() }
}

/** Sync enabled URL-backed groups on cold launch and on return to the foreground. */
internal object NoraForegroundSubscriptions {
    private const val REFRESH_HISTORY = "nora_subscription_refresh_history"
    private val refreshes = Mutex()
    private val profileMutations = NoraSubscriptionMutationGate()

    /** Activity-owned imports, edits and deletes share each group's refresh transaction. */
    suspend fun <T> mutateProfiles(action: () -> T): T = profileMutations.mutate { action() }
    private val _groupStatuses = MutableStateFlow<Map<String, NoraGroupRefreshStatus>>(emptyMap())
    val groupStatuses: StateFlow<Map<String, NoraGroupRefreshStatus>> = _groupStatuses.asStateFlow()
    private val _routeReplacements = MutableStateFlow<Map<String, Map<String, String>>>(emptyMap())
    val routeReplacements = _routeReplacements.asStateFlow()
    private val _importRevision = MutableStateFlow(0L)
    val importRevision = _importRevision.asStateFlow()
    fun imported() { _importRevision.update { it + 1L } }
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** Raw/local groups and disabled remote groups must never be overwritten. */
    fun eligibleGroupIds(groups: List<SubscriptionCache>): List<String> =
        groups.filter { it.subscription.enabled && it.subscription.url.isNotBlank() }
            .map { it.guid }.filter { it.isNotBlank() }.distinct()

    /** Local configs are pinged too, but are never refreshed over the network. */
    fun pingGroupIds(groups: List<SubscriptionCache>): List<String> =
        (listOf(AppConfig.DEFAULT_SUBSCRIPTION_ID) +
            groups.filter { it.subscription.enabled }.map { it.guid })
            .filter { it.isNotBlank() }.distinct()

    fun allPingGuids(): List<String> =
        pingGroupIds(MmkvManager.decodeSubscriptions())
            .flatMap { MmkvManager.decodeServerList(it) }.distinct()

    fun hasPingProfiles(): Boolean =
        pingGroupIds(MmkvManager.decodeSubscriptions())
            .any { MmkvManager.decodeServerList(it).isNotEmpty() }

    private fun routeKey(guid: String): NoraPingRouteKey? =
        MmkvManager.decodeServerConfig(guid)?.let {
            NoraPingRouteKey.of(it, MmkvManager.decodeServerRaw(guid))
        }

    /** Caller holds the profile mutation lock, including when re-importing an existing URL. */
    fun updateKeepingMeasuredDelays(current: SubscriptionCache,
                                    routes: SharedPreferences): SubscriptionUpdateResult {
        val id = current.guid
        // Upstream allocates new GUIDs on import, even for unchanged configurations.
        // Match the exact profile and raw payload locally, ignoring only creation time.
        val before = runCatching {
            MmkvManager.decodeServerList(id).mapNotNull { guid ->
                routeKey(guid)?.let { guid to it }
            }.toMap()
        }.getOrDefault(emptyMap())
        val oldDelays = runCatching {
            before.entries.mapNotNull { (guid, key) ->
                val delay = MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L
                if (delay == 0L) null else key to delay
            }.toMap()
        }.getOrDefault(emptyMap())
        val result = AngConfigManager.updateConfigViaSub(current)
        if (result.successCount <= 0) return result
        // Cache continuity is best-effort, never reported as a successful test.
        runCatching {
            val after = MmkvManager.decodeServerList(id).mapNotNull { guid ->
                routeKey(guid)?.let { guid to it }
            }.toMap()
            val changes = exactRouteReplacements(before, after)
            NoraRoutePreferences.rekey(routes, id, changes)
            NoraMeasurements.rekey(before.keys - after.keys, changes)
            _routeReplacements.update { all -> all + (id to changes) }
            after.forEach { (guid, key) ->
                val previousDelay = oldDelays[key] ?: return@forEach
                if ((MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L) == 0L) {
                    MmkvManager.encodeServerTestDelayMillis(guid, previousDelay)
                }
            }
        }
        return result
    }

    private fun history(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(REFRESH_HISTORY, Context.MODE_PRIVATE)

    /** Restore timestamp-only history without overwriting an active or newer result. */
    suspend fun restoreRefreshHistory(context: Context) = withContext(Dispatchers.IO) {
        restoreRefreshHistory(history(context))
    }

    private fun restoreRefreshHistory(preferences: SharedPreferences) {
        val timestamps = preferences.all.mapNotNull { (id, value) ->
            (value as? Long)?.takeIf { id.isNotBlank() && it > 0L }?.let { id to it }
        }.toMap()
        _groupStatuses.update { statuses ->
            statuses + timestamps.mapValues { (id, stamp) ->
                val status = statuses[id] ?: NoraGroupRefreshStatus()
                if (status.lastSuccessAtMillis == null) status.copy(lastSuccessAtMillis = stamp) else status
            }
        }
    }

    private fun tryRefresh(id: String, source: NoraGroupRefreshSource, preferences: SharedPreferences,
                           routes: SharedPreferences): SubscriptionUpdateResult {
        val before = _groupStatuses.value[id] ?: NoraGroupRefreshStatus()
        val running = before.started(source)
        val current = try {
            MmkvManager.decodeSubscription(id)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            val failed = running.finished(false, System.currentTimeMillis())
            _groupStatuses.update { it + (id to failed) }
            return SubscriptionUpdateResult(failureCount = 1)
        } ?: return SubscriptionUpdateResult(skipCount = 1)
        if (!current.enabled || current.url.isBlank()) return SubscriptionUpdateResult(skipCount = 1)
        _groupStatuses.update { it + (id to running) }
        val result = try {
            updateKeepingMeasuredDelays(SubscriptionCache(id, current), routes)
        } catch (cancel: CancellationException) {
            _groupStatuses.update { it + (id to before) }
            throw cancel
        } catch (_: Exception) {
            SubscriptionUpdateResult(failureCount = 1)
        }
        val succeeded = result.successCount > 0
        val finished = running.finished(succeeded, System.currentTimeMillis(), result.configCount, result.refreshFailure)
        _groupStatuses.update { it + (id to finished) }
        if (succeeded) finished.lastSuccessAtMillis?.let { stamp ->
            runCatching { preferences.edit().putLong(id, stamp).apply() }
        }
        return result
    }

    /** Null denotes an overlapping request. Manual refresh never starts measurement. */
    suspend fun refresh(
        context: Context,
        source: NoraGroupRefreshSource,
        selected: Set<String>? = null
    ): SubscriptionUpdateResult? {
        if (!refreshes.tryLock()) return null
        _running.value = true
        try {
            return withContext(Dispatchers.IO) {
                val preferences = history(context)
                val routes = context.getSharedPreferences(NoraRoutePreferences.FILE, Context.MODE_PRIVATE)
                val groups = MmkvManager.decodeSubscriptions()
                val live = groups.map { it.guid }.toSet()
                val obsolete = preferences.all.keys - live
                if (obsolete.isNotEmpty()) preferences.edit().apply { obsolete.forEach { remove(it) } }.apply()
                restoreRefreshHistory(preferences)
                _groupStatuses.update { it.filterKeys(live::contains) }
                _routeReplacements.update { it.filterKeys(live::contains) }
                var totals = SubscriptionUpdateResult()
                val visit = NoraVisits.token()
                for (id in eligibleGroupIds(groups)) {
                    if (selected != null && id !in selected) continue
                    currentCoroutineContext().ensureActive()
                    totals += try {
                        mutateProfiles {
                            NoraVisits.checkToken(visit)
                            tryRefresh(id, source, preferences, routes)
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        SubscriptionUpdateResult(failureCount = 1)
                    }
                }
                totals
            }
        } finally {
            _running.value = false
            refreshes.unlock()
        }
    }

}

/** An explicitly pinned route can follow a storage re-key only if its replacement is unique and unchanged. */
internal fun <K> exactRouteReplacements(before: Map<String, K>, after: Map<String, K>): Map<String, String> {
    val byKey = after.entries.groupBy({ it.value }, { it.key })
    return before.entries.mapNotNull { (oldGuid, key) ->
        if (oldGuid in after) null else byKey[key]?.singleOrNull()?.let { oldGuid to it }
    }.toMap()
}

@ConsistentCopyVisibility
internal data class NoraPingRouteKey private constructor(val profile: ProfileItem, val raw: String?) {
    companion object {
        fun of(profile: ProfileItem, raw: String?) = NoraPingRouteKey(profile.copy(addedTime = 0L), raw)
    }
}
