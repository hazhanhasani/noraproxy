package com.v2ray.ang.ui.main

internal enum class NoraSubscriptionAlertLevel { Warning, Critical }

internal data class NoraSubscriptionAlert(
    val code: String,
    val title: String,
    val message: String,
    val level: NoraSubscriptionAlertLevel
)

internal object NoraSubscriptionAlerts {
    private const val WARNING_TRAFFIC = 80
    private const val CRITICAL_TRAFFIC = 90
    private const val EXPIRY_WARNING_SECONDS = 3L * 24 * 60 * 60

    /** Alerts use only verified provider metadata; missing fields never become guessed values. */
    fun evaluate(
        usage: NoraSubscriptionUsage?,
        nowSeconds: Long = System.currentTimeMillis() / 1000L
    ): List<NoraSubscriptionAlert> {
        if (usage == null) return emptyList()
        val alerts = mutableListOf<NoraSubscriptionAlert>()
        val expiry = usage.expiresAtSeconds
        if (expiry != null && expiry > 0L) {
            val remaining = expiry - nowSeconds
            when {
                remaining <= 0L -> alerts += NoraSubscriptionAlert(
                    "expired", "اشتراک منقضی شده",
                    "اعتبار این اشتراک به پایان رسیده است؛ برای تمدید با ارائه‌دهنده تماس بگیرید.",
                    NoraSubscriptionAlertLevel.Critical
                )
                remaining <= EXPIRY_WARNING_SECONDS -> {
                    alerts += NoraSubscriptionAlert(
                        "expiring", "نزدیک‌شدن به پایان اعتبار",
                        "${remainingDuration(remaining)} تا پایان اعتبار باقی مانده است.",
                        NoraSubscriptionAlertLevel.Warning
                    )
                }
            }
        }
        val percent = usage.wholeUsagePercent()
        if (percent != null) {
            when {
                percent == 100 -> alerts += NoraSubscriptionAlert(
                    "traffic_exhausted", "حجم اشتراک تمام شده",
                    "طبق آخرین گزارش ارائه‌دهنده، حجم باقی‌مانده صفر است.",
                    NoraSubscriptionAlertLevel.Critical
                )
                percent >= CRITICAL_TRAFFIC -> alerts += NoraSubscriptionAlert(
                    "traffic_critical", "مصرف اشتراک به سقف نزدیک شده",
                    "${persianNumber(percent.toString())}٪ از حجم اشتراک مصرف شده است.",
                    NoraSubscriptionAlertLevel.Critical
                )
                percent >= WARNING_TRAFFIC -> alerts += NoraSubscriptionAlert(
                    "traffic_warning", "هشدار مصرف اینترنت",
                    "${persianNumber(percent.toString())}٪ از حجم اشتراک مصرف شده است.",
                    NoraSubscriptionAlertLevel.Warning
                )
            }
        }
        return alerts.sortedByDescending { if (it.level == NoraSubscriptionAlertLevel.Critical) 1 else 0 }
    }

    fun highest(usage: NoraSubscriptionUsage?, nowSeconds: Long = System.currentTimeMillis() / 1000L) =
        evaluate(usage, nowSeconds).firstOrNull()
}
