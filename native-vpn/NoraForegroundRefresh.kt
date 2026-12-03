package com.v2ray.ang.ui.main

import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Guard repeated foreground callbacks (including ad and permission activities).
 * Elapsed realtime is monotonic; in-flight calls never overlap.
 */
internal class NoraForegroundRefreshGate(private val intervalMs: Long = 30_000L) {
    private var inFlight = false
    private var lastStart: Long? = null

    @Synchronized
    fun tryStart(nowMs: Long): Boolean {
        if (inFlight) return false
        val previous = lastStart
        if (previous != null && nowMs >= previous && nowMs - previous < intervalMs) return false
        inFlight = true
        lastStart = nowMs
        return true
    }

    @Synchronized
    fun finish() { inFlight = false }
}

/** Sync enabled URL-backed groups on cold launch and on return to the foreground. */
internal object NoraForegroundSubscriptions {
    private val gate = NoraForegroundRefreshGate()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** Raw/local groups and disabled remote groups must never be overwritten. */
    fun eligibleGroupIds(groups: List<SubscriptionCache>): List<String> =
        groups.filter { it.subscription.enabled && it.subscription.url.isNotBlank() }
            .map { it.guid }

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

    private fun updateKeepingMeasuredDelays(id: String, current: SubscriptionCache) {
        // Upstream allocates new GUIDs on import, even for unchanged configurations.
        // Match the exact profile and raw payload locally, ignoring only creation time.
        val former = MmkvManager.decodeServerList(id).mapNotNull { guid ->
            val previousDelay = MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L
            if (previousDelay == 0L) null else routeKey(guid)?.let { it to previousDelay }
        }.toMap()
        val result = AngConfigManager.updateConfigViaSub(current)
        if (result.successCount == 0 || former.isEmpty()) return
        MmkvManager.decodeServerList(id).forEach { guid ->
            val previousDelay = routeKey(guid)?.let(former::get) ?: return@forEach
            if ((MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L) == 0L) {
                MmkvManager.encodeServerTestDelayMillis(guid, previousDelay)
            }
        }
    }

    /** True when a full refresh was attempted (including when there were no remote groups). */
    suspend fun refresh(onFinished: suspend () -> Unit): Boolean {
        if (!gate.tryStart(SystemClock.elapsedRealtime())) return false
        _running.value = true
        try {
            val ids = withContext(Dispatchers.IO) {
                eligibleGroupIds(MmkvManager.decodeSubscriptions())
            }
            if (ids.isEmpty()) return true

            // Sequential writes avoid concurrent replacement of MMKV server lists.
            // A failed URL must not prevent updates of later groups.
            withContext(Dispatchers.IO) {
                ids.forEach { id ->
                    val current = MmkvManager.decodeSubscription(id) ?: return@forEach
                    if (!current.enabled || current.url.isBlank()) return@forEach
                    try {
                        updateKeepingMeasuredDelays(id, SubscriptionCache(id, current))
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        // Continue with remaining groups even if one URL fails.
                    }
                }
            }
            // The UI and quota metadata must reflect the new server lists.
            onFinished()
            return true
        } finally {
            _running.value = false
            gate.finish()
        }
    }
}

internal data class NoraPingRouteKey private constructor(val profile: ProfileItem, val raw: String?) {
    companion object {
        fun of(profile: ProfileItem, raw: String?) = NoraPingRouteKey(profile.copy(addedTime = 0L), raw)
    }
}
