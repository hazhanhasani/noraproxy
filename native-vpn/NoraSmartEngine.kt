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
            it.guid != current.guid && it.latencyMs > 0L &&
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

internal class NoraNetworkObserver(
    context: Context,
    private val onTransportChanged: (previous: String?, next: String?) -> Unit
) {
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val main = Handler(Looper.getMainLooper())
    private var previousTransport: String? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var previousNetwork: Network? = null
    // Updated exclusively on the main Handler. Android may report several
    // physical networks, even when the app has only one effective route.
    private val networkTransports = mutableMapOf<Network, Pair<String, Boolean>>()

    private fun dispatchIfEffectiveNetworkChanged() {
        val available = networkTransports.values.map { it.first }
        val validated = networkTransports.values.filter { it.second }.map { it.first }
        val next = NoraTransportSelection.preferred(available, validated)
        val candidates = networkTransports.filterValues {
            it.first == next && (validated.isEmpty() || it.second)
        }.keys
        val current = previousNetwork?.takeIf { it in candidates } ?: candidates.firstOrNull()
        if (previousTransport != next || previousNetwork != current) {
            val previous = previousTransport
            previousTransport = next
            previousNetwork = current
            onTransportChanged(previous, next)
        }
    }

    // One callback per registration. A delayed delivery from a retired registration
    // must not be assigned to a new foreground session.
    private fun newCallback() = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val transport = when {
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                else -> null
            }
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            main.post {
                if (callback !== this) return@post
                if (transport == null) networkTransports.remove(network)
                else networkTransports[network] = transport to validated
                dispatchIfEffectiveNetworkChanged()
            }
        }

        override fun onLost(network: Network) {
            main.post {
                if (callback !== this) return@post
                networkTransports.remove(network)
                dispatchIfEffectiveNetworkChanged()
            }
        }
    }

    fun start() {
        if (callback != null) return
        networkTransports.clear()
        previousTransport = null
        previousNetwork = null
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
        runCatching { connectivity.unregisterNetworkCallback(listener) }
        networkTransports.clear()
        previousTransport = null
        previousNetwork = null
    }
}
