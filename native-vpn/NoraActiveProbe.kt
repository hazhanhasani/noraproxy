package com.v2ray.ang.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A stalled worker must not block all further scans. Size of a healthy batch is unbounded. */
internal class NoraBatchTimeout(
    private val scope: CoroutineScope,
    private val clockMs: () -> Long,
    private val onTimeout: (String) -> Unit,
    private val pause: suspend (Long) -> Unit = { delay(it) }
) {
    private var request: String? = null
    private var lastProgress = 0L
    private var watchdog: Job? = null

    fun start(id: String) {
        stop()
        request = id
        lastProgress = clockMs()
        watchdog = scope.launch {
            while (request == id) {
                val remaining = 60_000L - (clockMs() - lastProgress)
                if (remaining <= 0L) {
                    request = null
                    onTimeout(id)
                    return@launch
                }
                pause(remaining)
            }
        }
    }

    fun progress(id: String) {
        if (id == request) lastProgress = clockMs()
    }

    fun stop() {
        request = null
        watchdog?.cancel()
        watchdog = null
    }
}

internal enum class NoraProbeStatus { Idle, Measuring, Completed, Incomplete, TimedOut }

/** In-memory identity is used for correlation only and never enters a report. */
internal data class NoraProbeRoute(val guid: String, val groupId: String)
internal data class NoraProbeResult(
    val requestId: String,
    val route: NoraProbeRoute,
    val latencyMs: Long,
    val manual: Boolean
)

internal data class NoraProbeState(
    val status: NoraProbeStatus = NoraProbeStatus.Idle,
    val latest: NoraProbeResult? = null,
    val samples: List<NoraRouteSample> = emptyList(),
    val exitCountry: String? = null
) {
    val measuring get() = status == NoraProbeStatus.Measuring
    val quality get() = NoraRouteQualityScorer.summarize(samples)
}

/**
 * One native measurement at a time. Only an actual negative Xray result counts
 * as a failure. Missing, cancelled and late replies never affect route scoring.
 * All access is on the ViewModel's main dispatcher.
 */
internal class NoraActiveProbe(
    private val scope: CoroutineScope,
    private val onAbandoned: () -> Unit,
    private val stopRequest: (String) -> Unit = {},
    private val pause: suspend (Long) -> Unit = { delay(it) }
) {
    private data class Pending(val id: String, val route: NoraProbeRoute, val manual: Boolean)
    private var pending: Pending? = null
    private var watchdog: Job? = null
    private val mutable = MutableStateFlow(NoraProbeState())
    val state = mutable.asStateFlow()

    fun begin(id: String, route: NoraProbeRoute, manual: Boolean): Boolean {
        if (pending != null || id.isBlank() || route.guid.isBlank()) return false
        if (state.value.latest?.route != route) reset()
        pending = Pending(id, route, manual)
        mutable.value = state.value.copy(status = NoraProbeStatus.Measuring, exitCountry = null)
        watchdog = scope.launch {
            pause(20_000L)
            abandon(id, NoraProbeStatus.TimedOut)
        }
        return true
    }

    fun complete(id: String, route: NoraProbeRoute?, latencyMs: Long, nowMs: Long): Boolean {
        val request = pending?.takeIf { it.id == id } ?: return false
        if (route != request.route) {
            reset()
            return false
        }
        if (latencyMs == 0L || latencyMs > 120_000L) {
            cancel(id)
            return false
        }
        watchdog?.cancel()
        pending = null
        mutable.value = NoraProbeState(
            status = NoraProbeStatus.Completed,
            latest = NoraProbeResult(id, route, latencyMs, request.manual),
            samples = (state.value.samples + NoraRouteSample(nowMs, latencyMs))
                .takeLast(NoraRouteHealthHistory.MAX_SAMPLES)
        )
        return true
    }

    /** Xray sends the proxied IP response after the latency reply. Never count that second reply as a sample. */
    fun acceptExit(id: String, route: NoraProbeRoute?, rawIp: String?, country: String?): Boolean {
        val current = state.value
        val latest = current.latest ?: return false
        if (current.status != NoraProbeStatus.Completed || current.exitCountry != null ||
            latest.requestId != id || latest.route != route || latest.latencyMs <= 0L) return false
        val code = NoraGeoIp.iso(country) ?: return false
        val text = rawIp?.trim()?.takeIf { it.length in 2..45 } ?: return false
        // Reject non-literals before getByName, so no hostname can trigger DNS here.
        if (':' in text) {
            if (!text.matches(Regex("[a-fA-F0-9:.]+"))) return false
        } else if (text.split('.').let { parts ->
                parts.size != 4 || parts.any { it.length !in 1..3 || it.any { c -> c !in '0'..'9' } ||
                    it.toInt() !in 0..255 }
            }) return false
        val ip = runCatching { java.net.InetAddress.getByName(text) }.getOrNull() ?: return false
        if (!NoraGeoIp.isPublic(ip)) return false
        mutable.value = current.copy(exitCountry = code)
        return true
    }

    fun cancel(id: String) = abandon(id, NoraProbeStatus.Incomplete)

    private fun abandon(id: String, status: NoraProbeStatus) {
        if (id != pending?.id) return
        watchdog?.cancel()
        pending = null
        mutable.value = state.value.copy(status = status)
        stopRequest(id)
        onAbandoned()
    }

    fun reset() {
        watchdog?.cancel()
        val wasMeasuring = pending != null
        val last = state.value
        val outstanding = pending?.id ?: last.latest?.takeIf {
            last.status == NoraProbeStatus.Completed && last.exitCountry == null && it.latencyMs > 0
        }?.requestId
        pending = null
        mutable.value = NoraProbeState()
        outstanding?.let(stopRequest)
        if (wasMeasuring) onAbandoned()
    }
}
