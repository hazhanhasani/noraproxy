package com.v2ray.ang.ui.main

import java.net.URI

internal enum class NoraBugEvent(val code: String) {
    NativeStart("native_start_failed"),
    Prepare("preparation_failed"),
    Timeout("confirmation_timeout"),
    InvalidConfig("invalid_configuration"),
    Crash("process_crash"),
    NativeCrash("process_native_crash"),
    Anr("process_anr"),
    ActiveRouteProbeFailed("active_route_probe_failed"),
    UnderlyingNetworkLost("underlying_network_lost"),
    AutoRecoveryFailed("auto_recovery_failed")
}

internal object NoraBugReportPolicy {
    const val PATH = "/v1/bug-reports"
    const val REPORT_SCHEMA = 1
    const val MAX_PER_EVENT = 8
    const val TTL_MS = 48L * 60L * 60L * 1000L
    const val MAX_BYTES = 2048

    data class ReportingScope(
        val dailyActivity: Boolean,
        val mobileDailyActivity: Boolean
    )

    /** A single explicit report consent covers both diagnostics and daily active counts. */
    fun reportingScope(enabled: Boolean) = ReportingScope(
        dailyActivity = enabled,
        mobileDailyActivity = enabled
    )

    fun endpoint(value: String): URI? = runCatching { URI(value) }.getOrNull()?.takeIf {
        it.scheme == "https" && !it.host.isNullOrBlank() && it.port in listOf(-1, 443) &&
            it.rawUserInfo == null && it.rawQuery == null && it.rawFragment == null &&
            it.rawPath == PATH
    }

    fun issueEvent(issue: NoraConnectionIssue?): NoraBugEvent? = when (issue) {
        NoraConnectionIssue.NATIVE_START_FAILED -> NoraBugEvent.NativeStart
        NoraConnectionIssue.PREPARATION_FAILED -> NoraBugEvent.Prepare
        NoraConnectionIssue.CONFIRMATION_TIMEOUT -> NoraBugEvent.Timeout
        NoraConnectionIssue.INVALID_CONFIG -> NoraBugEvent.InvalidConfig
        NoraConnectionIssue.ACTIVE_ROUTE_PROBE_FAILED -> NoraBugEvent.ActiveRouteProbeFailed
        NoraConnectionIssue.UNDERLYING_NETWORK_LOST -> NoraBugEvent.UnderlyingNetworkLost
        NoraConnectionIssue.AUTO_RECOVERY_FAILED -> NoraBugEvent.AutoRecoveryFailed
        else -> null // User permission decisions and missing subscriptions are not app faults.
    }

    fun isRecent(created: Long, now: Long): Boolean =
        created > 0L && now >= created && now - created < TTL_MS

    fun increment(count: Int): Int = (count.coerceIn(0, MAX_PER_EVENT) + 1).coerceAtMost(MAX_PER_EVENT)
    /** Error batches use any connected network; daily receipts need their mobile-data grant. */
    fun mayUseMeteredNetwork(isDailyActivity: Boolean, dailyActivityMobileAllowed: Boolean): Boolean =
        !isDailyActivity || dailyActivityMobileAllowed
    enum class Delivery { Accepted, Retry, Pending }

    fun delivery(status: Int, attempt: Int): Delivery = when {
        status == 202 -> Delivery.Accepted
        (status == 0 || retryable(status)) && attempt < 4 -> Delivery.Retry
        else -> Delivery.Pending
    }

    fun activityAcknowledged(status: Int): Boolean = delivery(status, 0) == Delivery.Accepted
    fun retryable(status: Int): Boolean = status == 408 || status == 429 || status in 500..599
}
