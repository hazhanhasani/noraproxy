package com.v2ray.ang.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class NoraPowerState(
    val target: Boolean? = null,
    val checks: Int = 0,
    val issue: NoraConnectionIssue? = null,
    val unconfirmedTarget: Boolean? = null,
    val adPending: Boolean = false
) {
    val pending get() = target != null
}

/**
 * Owned by MainViewModel and confined to its main dispatcher. A request begins
 * at native dispatch, after the permission dialog. Registration only asks the
 * existing daemon for state. It cannot start, stop or restart a VPN.
 */
internal class NoraPowerController(
    private val scope: CoroutineScope,
    private val readRunning: () -> Boolean,
    private val queryService: () -> Unit,
    private val report: (NoraConnectionIssue) -> Unit,
    private val pause: suspend (Long) -> Unit = { delay(it) }
) {
    private val mutable = MutableStateFlow(NoraPowerState())
    val state = mutable.asStateFlow()
    private var watchdog: Job? = null

    fun dispatched(target: Boolean): Boolean {
        if (state.value.pending || readRunning() == target) return false
        mutable.value = NoraPowerState(target = target)
        watchdog = scope.launch {
            // Recover a missed broadcast without ever replaying ToggleService.
            for (interval in listOf(4_000L, 8_000L, 3_000L)) {
                pause(interval)
                val current = state.value
                if (current.target != target) return@launch
                if (readRunning() == target) {
                    observed(target)
                    return@launch
                }
                if (current.checks == 2) {
                    failed(NoraConnectionIssue.CONFIRMATION_TIMEOUT)
                    return@launch
                }
                mutable.value = current.copy(checks = current.checks + 1)
                queryService()
            }
        }
        return true
    }

    fun observed(running: Boolean) {
        val current = state.value
        when {
            current.target == running -> {
                watchdog?.cancel()
                mutable.value = NoraPowerState(adPending = running)
            }
            current.pending -> Unit // Intermediate opposite state, e.g. a daemon still starting.
            current.unconfirmedTarget == running -> mutable.value = NoraPowerState()
            running && current.issue != null && current.unconfirmedTarget == null ->
                mutable.value = NoraPowerState()
            !running && current.adPending -> mutable.value = NoraPowerState()
        }
    }

    fun failed(issue: NoraConnectionIssue) {
        val current = state.value
        watchdog?.cancel()
        mutable.value = NoraPowerState(
            issue = issue,
            unconfirmedTarget = current.target.takeIf { issue == NoraConnectionIssue.CONFIRMATION_TIMEOUT }
        )
        report(issue)
    }

    fun clearIssue() {
        if (!state.value.pending) mutable.value = NoraPowerState()
    }

    /** Consume exactly once, even if an activity is recreated after confirmation. */
    fun takeConnectedAd(): Boolean {
        if (!state.value.adPending || !readRunning()) return false
        mutable.value = state.value.copy(adPending = false)
        return true
    }
}
