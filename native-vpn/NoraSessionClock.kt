package com.v2ray.ang.ui.main

/**
 * Monotonic clock for the observed VPN session. A deliberate automatic route restart
 * can emit STOP followed by START; retain the session only inside that handoff window.
 */
internal data class NoraSessionClock(
    val startedAtMs: Long? = null,
    private val handoff: Handoff? = null
) {
    internal data class Handoff(val requestedAtMs: Long, val sawStop: Boolean = false)

    val isSwitching: Boolean get() = handoff != null

    fun beginAutomaticHandoff(nowMs: Long): NoraSessionClock {
        if (handoff != null || startedAtMs == null) return this
        return copy(handoff = Handoff(nowMs))
    }

    fun observeRunning(nowMs: Long, confirmedStart: Boolean = false): NoraSessionClock {
        val current = expireHandoff(nowMs)
        val pending = current.handoff
        if (pending != null) {
            // A duplicate registration report while the old service still runs isn't a handoff.
            return if (confirmedStart || pending.sawStop) current.copy(handoff = null) else current
        }
        return if (current.startedAtMs != null) current else NoraSessionClock(startedAtMs = nowMs)
    }

    fun observeStopped(nowMs: Long): NoraSessionClock {
        val current = expireHandoff(nowMs)
        val pending = current.handoff ?: return NoraSessionClock()
        return current.copy(handoff = pending.copy(sawStop = true))
    }

    fun observeFailure(): NoraSessionClock = NoraSessionClock()

    fun failedHandoff(nowMs: Long): Boolean {
        val pending = handoff ?: return false
        return pending.sawStop && nowMs >= pending.requestedAtMs &&
            nowMs - pending.requestedAtMs >= HANDOFF_TIMEOUT_MS
    }

    fun expireHandoff(nowMs: Long): NoraSessionClock {
        val pending = handoff ?: return this
        if (nowMs - pending.requestedAtMs < HANDOFF_TIMEOUT_MS) return this
        return if (pending.sawStop) NoraSessionClock() else copy(handoff = null)
    }

    companion object {
        const val HANDOFF_TIMEOUT_MS = 10_000L

        fun elapsedSeconds(startedAtMs: Long?, nowMs: Long): Int =
            if (startedAtMs == null) 0 else
                ((nowMs - startedAtMs).coerceAtLeast(0L) / 1000L)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
}
