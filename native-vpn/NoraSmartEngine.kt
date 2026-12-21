package com.v2ray.ang.ui.main

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper

/**
 * Foreground-only adaptive routing. Native Xray/MMKV measurements are the only
 * inputs. No probing of arbitrary URLs, proxy credential reads or IP geolocation.
 */
internal class NoraSmartEngine {
    private val consecutiveFailures = mutableMapOf<String, Int>()
    private val reportedFailureGuids = mutableSetOf<String>()
    private var lastAutomaticSwitchMs = Long.MIN_VALUE
    private var lastManualSelectionMs = Long.MIN_VALUE

    /** Record one completed real Xray probe without pruning other routes' failure evidence. */
    fun recordActiveProbe(node: NoraNode) {
        when {
            node.latencyMs > 0L -> {
                consecutiveFailures.remove(node.guid)
                reportedFailureGuids.remove(node.guid)
            }
            node.latencyMs < 0L -> consecutiveFailures[node.guid] =
                ((consecutiveFailures[node.guid] ?: 0) + 1).coerceAtMost(10)
        }
    }

    /** Called only after a completed real all-server test batch. A 0 means not tested. */
    fun recordCompletedProbe(nodes: List<NoraNode>) {
        nodes.forEach(::recordActiveProbe)
        // Do not retain obsolete outcomes after the set of tested routes changes.
        val available = nodes.mapTo(hashSetOf()) { it.guid }
        consecutiveFailures.keys.retainAll(available)
        reportedFailureGuids.retainAll(available)
    }

    /** An explicit user choice always has priority over automatic failover. */
    fun recordManualChoice(nowMs: Long) { lastManualSelectionMs = nowMs }
    fun networkChanged() {
        // Old-network failures must not be treated as evidence on the new network.
        consecutiveFailures.clear()
        reportedFailureGuids.clear()
    }

    /** Report once when the active route crosses the repeated-failure threshold. */
    fun shouldReportRepeatedFailure(guid: String, threshold: Int = 2): Boolean {
        if (threshold < 1 || (consecutiveFailures[guid] ?: 0) < threshold) return false
        return reportedFailureGuids.add(guid)
    }

    fun bestRoute(nodes: List<NoraNode>, countryCode: String?): NoraNode? =
        NoraRouteSelector.bestForCountry(nodes, countryCode)

    /**
     * Never hand off solely for a faster ping. Requires the configured number of
     * independent negative native probes, a positive tested alternative, and
     * post-manual/automatic-switch protection. Restrict to the chosen country.
     */
    fun failoverCandidate(
        nodes: List<NoraNode>,
        currentGuid: String?,
        preferredCountry: String?,
        nowMs: Long,
        failureThreshold: Int = 2,
        cooldownMs: Long = 300_000L,
        qualityByGuid: Map<String, NoraRouteQuality> = emptyMap(),
        selectionGoal: NoraSelectionGoal = NoraSelectionGoal.FASTEST
    ): NoraNode? {
        val current = nodes.firstOrNull { it.guid == currentGuid } ?: return null
        if (current.latencyMs >= 0L) return null
        if (failureThreshold < 1 || (consecutiveFailures[current.guid] ?: 0) < failureThreshold) return null
        if (cooldownMs < 0L) return null
        if (lastManualSelectionMs != Long.MIN_VALUE &&
            nowMs >= lastManualSelectionMs && nowMs - lastManualSelectionMs < cooldownMs) return null
        if (lastAutomaticSwitchMs != Long.MIN_VALUE &&
            nowMs >= lastAutomaticSwitchMs && nowMs - lastAutomaticSwitchMs < cooldownMs) return null
        val alternatives = nodes.filter {
            it.launchable && it.guid != current.guid && it.latencyMs > 0L &&
                (preferredCountry == null || it.countryCode == preferredCountry)
        }
        val historical = alternatives.mapNotNull { node ->
            qualityByGuid[node.guid]?.takeIf { it.isReliable }?.let { node to it }
        }.maxWithOrNull(
            compareBy<Pair<NoraNode, NoraRouteQuality>> { it.second.score }
                .thenByDescending { it.second.medianLatencyMs ?: Long.MAX_VALUE }
        )
        // Preserve the established Fastest policy; alternate goals use their explicit metrics.
        return if (selectionGoal == NoraSelectionGoal.FASTEST) {
            historical?.takeIf { it.second.score >= 35 }?.first
                ?: bestRoute(alternatives, preferredCountry)
        } else {
            NoraSelectionGoalPolicy.rank(alternatives, qualityByGuid, selectionGoal).firstOrNull()
        }
    }

    fun recordAutomaticSwitch(nowMs: Long) { lastAutomaticSwitchMs = nowMs }
}

/**
 * Network changes invalidate previous failure evidence; they never directly
 * launch a test or restart the VPN. Observe Wi-Fi/cellular outside the VPN tunnel while visible.
 */
/**
 * registerNetworkCallback reports ALL matching underlying networks concurrently.
 * A late mobile-data callback must not override already available Wi-Fi.
 */
internal object NoraTransportSelection {
    fun preferred(transports: Collection<String>): String? =
        listOf("ethernet", "wifi", "cellular").firstOrNull { it in transports }

    /** Prefer an Android-validated route; fall back to deterministic transport priority. */
    fun preferred(transports: Collection<String>, validated: Collection<String>): String? =
        preferred(validated.takeIf { it.isNotEmpty() } ?: transports)
}

/** Foreground diagnostics only. A physical handover is not a lost network if
 * a replacement becomes usable during the short callback-settling window. */
internal class NoraNetworkTracker<N : Any>(private val onChanged: (String?, String?) -> Unit) {
    private data class Path(val transport: String, val validated: Boolean)
    private val paths = linkedMapOf<N, Path?>()
    private var previous: N? = null
    private var previousTransport: String? = null

    var lossPending = false
        private set

    fun available(network: N) {
        if (network !in paths) paths[network] = null
    }

    fun capabilities(network: N, transport: String?, validated: Boolean) {
        if (network !in paths) return // No current onAvailable; e.g. a retired network.
        paths[network] = transport?.let { Path(it, validated) }
        reconcile()
    }

    fun lost(network: N) {
        if (network !in paths) return
        paths.remove(network)
        reconcile()
    }

    fun settleLoss() {
        if (!lossPending) return
        lossPending = false
        publish(null, null)
    }

    fun reset() {
        paths.clear()
        previous = null
        previousTransport = null
        lossPending = false
    }

    private fun reconcile() {
        val available = paths.values.filterNotNull()
        val validated = available.filter { it.validated }
        val selected = NoraTransportSelection.preferred(
            available.map { it.transport }, validated.map { it.transport }
        )
        if (selected == null) {
            lossPending = previous != null
            return
        }
        lossPending = false
        val candidates = paths.filterValues {
            it != null && it.transport == selected && (validated.isEmpty() || it.validated)
        }.keys
        publish(previous?.takeIf { it in candidates } ?: candidates.firstOrNull(), selected)
    }

    private fun publish(network: N?, transport: String?) {
        if (previous == network && previousTransport == transport) return
        val old = previousTransport
        previous = network
        previousTransport = transport
        onChanged(old, transport)
    }
}

internal class NoraNetworkObserver(
    context: Context,
    onTransportChanged: (previous: String?, next: String?) -> Unit
) {
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val main = Handler(Looper.getMainLooper())
    private val tracker = NoraNetworkTracker<Network>(onTransportChanged)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var lossTask: Runnable? = null

    // Only diagnostics are deferred. This never changes the active network or VPN.
    private fun scheduleLossIfNeeded() {
        if (!tracker.lossPending) {
            clearLossTask()
        } else if (lossTask == null) {
            val registration = callback
            val task = Runnable {
                lossTask = null
                if (callback === registration) tracker.settleLoss()
            }
            lossTask = task
            main.postDelayed(task, 250L)
        }
    }

    private fun clearLossTask() {
        lossTask?.let { main.removeCallbacks(it) }
        lossTask = null
    }

    // One callback per registration. A delayed delivery from a retired registration
    // must not be assigned to a new foreground session.
    private fun newCallback() = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                if (callback !== this) return@post
                tracker.available(network)
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val transport = when {
                !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) -> null
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                else -> null
            }
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            main.post {
                if (callback !== this) return@post
                tracker.capabilities(network, transport, validated)
                scheduleLossIfNeeded()
            }
        }

        override fun onLost(network: Network) {
            main.post {
                if (callback !== this) return@post
                tracker.lost(network)
                scheduleLossIfNeeded()
            }
        }
    }

    fun start() {
        if (callback != null) return
        tracker.reset()
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            val listener = newCallback()
            connectivity.registerNetworkCallback(request, listener)
            callback = listener
        }
    }

    fun stop() {
        val listener = callback ?: return
        callback = null
        clearLossTask()
        runCatching { connectivity.unregisterNetworkCallback(listener) }
        tracker.reset()
    }
}
