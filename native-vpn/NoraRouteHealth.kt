package com.v2ray.ang.ui.main

import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/** A single real Xray test result. Positive latency is success; negative is failure. */
internal data class NoraRouteSample(
    val atMillis: Long,
    val latencyMs: Long
)

internal data class NoraRouteQuality(
    val sampleCount: Int,
    val successCount: Int,
    val packetLossPercent: Int,
    val medianLatencyMs: Long?,
    val jitterMs: Long?,
    val score: Int,
    val confidencePercent: Int,
    val lastSampleAtMs: Long
) {
    val isReliable: Boolean get() = sampleCount >= NoraRouteHealthHistory.MIN_RANKING_SAMPLES
}

/**
 * Bounded, local-only route history. Keys are SHA-256 digests of group, physical
 * transport and profile GUID; no subscription URL, raw config or credential is stored.
 */
internal class NoraRouteHealthHistory private constructor(
    private val histories: MutableMap<String, MutableList<NoraRouteSample>>
) {
    @Synchronized
    fun recordBatch(
        groupId: String,
        transport: String,
        results: Map<String, Long>,
        nowMillis: Long
    ) {
        // The empty ID is the upstream All tab and has its own history.
        if (nowMillis <= 0L) return
        val safeTransport = normalizeTransport(transport)
        results.forEach { (guid, latency) ->
            if (guid.isBlank() || latency == 0L) return@forEach
            record(routeKey(groupId, safeTransport, guid), NoraRouteSample(nowMillis, latency), nowMillis)
            // Keep an all-network fallback profile for users who disable adaptive network profiles.
            if (safeTransport != ALL_TRANSPORT) {
                record(routeKey(groupId, ALL_TRANSPORT, guid), NoraRouteSample(nowMillis, latency), nowMillis)
            }
        }
        prune(nowMillis)
    }

    /** Only unique, byte-equivalent profiles may inherit samples after subscription replacement. */
    @Synchronized
    fun rekey(replacements: Map<String, Map<String, String>>): Boolean {
        if (histories.isEmpty()) return false
        var moved = false
        for ((group, changes) in replacements) {
            for ((before, after) in changes) {
                if (before == after) continue
                for (id in setOf(group, "")) {
                    for (transport in TRANSPORTS) {
                        val old = histories.remove(routeKey(id, transport, before)) ?: continue
                        val target = routeKey(id, transport, after)
                        histories[target] = (old + histories[target].orEmpty()).distinct()
                            .sortedBy { it.atMillis }.takeLast(MAX_SAMPLES).toMutableList()
                        moved = true
                    }
                }
            }
        }
        return moved
    }

    @Synchronized
    fun quality(
        groupId: String,
        transport: String,
        guid: String,
        nowMillis: Long
    ): NoraRouteQuality? {
        if (guid.isBlank()) return null
        val key = routeKey(groupId, normalizeTransport(transport), guid)
        val recent = histories[key].orEmpty().filter {
            it.atMillis <= nowMillis + FUTURE_CLOCK_TOLERANCE_MS &&
                nowMillis - it.atMillis <= SCORING_WINDOW_MS
        }.takeLast(MAX_SAMPLES)
        return NoraRouteQualityScorer.summarize(recent)
    }

    @Synchronized
    fun qualityMap(
        groupId: String,
        transport: String,
        nodes: List<NoraNode>,
        nowMillis: Long
    ): Map<String, NoraRouteQuality> = nodes.mapNotNull { node ->
        quality(groupId, transport, node.guid, nowMillis)?.let { node.guid to it }
    }.toMap()

    /** History influences ranking gradually; a new server can still win on fresh measurements. */
    @Synchronized
    fun rank(
        groupId: String,
        transport: String,
        nodes: List<NoraNode>,
        nowMillis: Long,
        goal: NoraSelectionGoal = NoraSelectionGoal.FASTEST
    ): List<NoraNode> {
        // Keep the established adaptive score for Fastest; alternate goals use their explicit metrics.
        if (goal != NoraSelectionGoal.FASTEST) {
            return NoraSelectionGoalPolicy.rank(nodes, qualityMap(groupId, transport, nodes, nowMillis), goal)
        }
        if (nodes.size < 2) return nodes
        val scores = nodes.associate { node ->
            val currentScore = instantaneousScore(node.latencyMs)
            val history = quality(groupId, transport, node.guid, nowMillis)
            val confidence = history?.let {
                (it.sampleCount.toDouble() / MIN_RANKING_SAMPLES).coerceIn(0.0, 1.0)
            } ?: 0.0
            val blended = history?.score?.toDouble()?.times(confidence)
                ?.plus(currentScore * (1.0 - confidence)) ?: currentScore
            node.guid to if (node.latencyMs < 0L) minOf(blended, -10.0) else blended
        }
        return nodes.sortedWith(
            compareByDescending<NoraNode> { it.latencyMs.compareTo(0L) }
                .thenByDescending { scores[it.guid] ?: instantaneousScore(it.latencyMs) }
                .thenBy { if (it.latencyMs > 0L) it.latencyMs else Long.MAX_VALUE }
                .thenBy { it.guid }
        )
    }

    @Synchronized
    fun bestRoute(
        groupId: String,
        transport: String,
        nodes: List<NoraNode>,
        countryCode: String?,
        nowMillis: Long
    ): NoraNode? = rank(groupId, transport, nodes, nowMillis).firstOrNull {
        it.launchable && (countryCode == null || it.countryCode == countryCode)
    }

    @Synchronized
    fun sampledRouteCount(): Int = histories.size

    @Synchronized
    fun clear() = histories.clear()

    /** Compact, versioned preference value. Only opaque route keys and numeric samples are serialized. */
    @Synchronized
    fun serialize(): String = buildString {
        append("v1|")
        histories.entries.sortedBy { it.key }.forEachIndexed { index, (key, samples) ->
            if (index > 0) append('|')
            append(key)
            append('=')
            append(samples.takeLast(MAX_SAMPLES).joinToString(",") { "${it.atMillis}:${it.latencyMs}" })
        }
    }

    private fun record(key: String, sample: NoraRouteSample, nowMillis: Long) {
        val current = histories[key].orEmpty().filter {
            it.atMillis <= nowMillis + FUTURE_CLOCK_TOLERANCE_MS &&
                nowMillis - it.atMillis <= STORAGE_WINDOW_MS
        }
        histories[key] = (current + sample).takeLast(MAX_SAMPLES).toMutableList()
    }

    private fun prune(nowMillis: Long) {
        histories.entries.removeAll { (_, samples) ->
            samples.removeAll {
                it.atMillis > nowMillis + FUTURE_CLOCK_TOLERANCE_MS ||
                    nowMillis - it.atMillis > STORAGE_WINDOW_MS
            }
            samples.isEmpty()
        }
        if (histories.size > MAX_ROUTES) {
            histories.entries.sortedBy { (_, samples) -> samples.lastOrNull()?.atMillis ?: 0L }
                .take(histories.size - MAX_ROUTES).forEach { histories.remove(it.key) }
        }
    }

    private fun routeKey(groupId: String, transport: String, guid: String): String {
        val input = "$groupId\u0000$transport\u0000$guid"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.toHexString(0, 16)

    }

    companion object {
        const val MIN_RANKING_SAMPLES = 3
        const val MAX_SAMPLES = 12
        const val MAX_ROUTES = 1_200
        const val SCORING_WINDOW_MS = 24L * 60 * 60 * 1000
        const val STORAGE_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
        private const val FUTURE_CLOCK_TOLERANCE_MS = 5L * 60 * 1000
        private const val ALL_TRANSPORT = "all"
        private val TRANSPORTS = listOf("wifi", "cellular", "ethernet", "unknown", ALL_TRANSPORT)

        fun empty() = NoraRouteHealthHistory(mutableMapOf())

        fun restore(
            serialized: String?,
            nowMillis: Long = System.currentTimeMillis()
        ): NoraRouteHealthHistory {
            val result = empty()
            if (serialized.isNullOrBlank() || serialized.length > 500_000) return result
            val body = serialized.substringAfter("v1|", missingDelimiterValue = "")
            if (body.isBlank()) return result
            body.split('|').take(MAX_ROUTES).forEach { entry ->
                val key = entry.substringBefore('=', "")
                if (key.length != 32 || key.any { it !in '0'..'9' && it !in 'a'..'f' }) return@forEach
                val samples = entry.substringAfter('=', "").split(',').mapNotNull { token ->
                    val at = token.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
                    val latency = token.substringAfter(':', "").toLongOrNull() ?: return@mapNotNull null
                    if (at <= 0L || latency == 0L) null else NoraRouteSample(at, latency)
                }.takeLast(MAX_SAMPLES)
                if (samples.isNotEmpty()) result.histories[key] = samples.toMutableList()
            }
            result.prune(nowMillis)
            return result
        }

        private fun normalizeTransport(transport: String): String = when (transport.lowercase()) {
            "wifi", "cellular", "ethernet", ALL_TRANSPORT -> transport.lowercase()
            else -> "unknown"
        }

        private fun instantaneousScore(latencyMs: Long): Double = when {
            latencyMs < 0L -> -10.0
            latencyMs == 0L -> -5.0
            else -> (100.0 - latencyMs.coerceAtMost(500L) * 0.2).coerceIn(0.0, 100.0)
        }
    }
}

internal object NoraRouteQualityScorer {
    fun summarize(samples: List<NoraRouteSample>): NoraRouteQuality? {
        if (samples.isEmpty()) return null
        val ordered = samples.sortedBy { it.atMillis }
        val successes = ordered.filter { it.latencyMs > 0L }
        val failures = ordered.count { it.latencyMs < 0L }
        val median = median(successes.map { it.latencyMs })
        val jitter = median(successes.zipWithNext { a, b -> abs(a.latencyMs - b.latencyMs) })
        val count = ordered.size
        val packetLoss = ((failures.toDouble() / count) * 100.0).roundToInt().coerceIn(0, 100)
        val reliabilityScore = successes.size.toDouble() / count * 100.0
        val latencyScore = median?.let { (100.0 - it.coerceAtMost(500L) * 0.2).coerceIn(0.0, 100.0) }
        val jitterScore = jitter?.let { (100.0 - it.coerceAtMost(250L) * 0.4).coerceIn(0.0, 100.0) }
        val score = when {
            latencyScore == null -> 0
            jitterScore == null ->
                ((reliabilityScore * 50.0 + latencyScore * 35.0) / 85.0).roundToInt()
            else ->
                (reliabilityScore * 0.50 + latencyScore * 0.35 + jitterScore * 0.15).roundToInt()
        }.coerceIn(0, 100)
        return NoraRouteQuality(
            sampleCount = count,
            successCount = successes.size,
            packetLossPercent = packetLoss,
            medianLatencyMs = median,
            jitterMs = jitter,
            score = score,
            confidencePercent = (count * 100 / NoraRouteHealthHistory.MAX_SAMPLES).coerceAtMost(100),
            lastSampleAtMs = ordered.last().atMillis
        )
    }

    private fun median(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle]
        else sorted[middle - 1] / 2L + sorted[middle] / 2L +
            (sorted[middle - 1] % 2L + sorted[middle] % 2L) / 2L
    }
}
