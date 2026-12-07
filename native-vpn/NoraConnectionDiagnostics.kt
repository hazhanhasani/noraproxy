package com.v2ray.ang.ui.main

/** Explicit observations only. Never infer a provider, server or network cause. */
internal enum class NoraConnectionIssue(val code: String, val title: String, val guidance: String) {
    PERMISSION_DENIED(
        "permission_denied",
        "مجوز VPN داده نشد",
        "دوباره اتصال را بزنید و درخواست مجوز اندروید را تأیید کنید."
    ),
    PERMISSION_DIALOG_FAILED(
        "permission_dialog_failed",
        "درخواست مجوز VPN باز نشد",
        "برنامه را دوباره باز کنید و برای اتصال تلاش کنید."
    ),
    NO_USABLE_ROUTE(
        "no_usable_route",
        "مسیر قابل راه‌اندازی پیدا نشد",
        "اشتراک را به‌روزرسانی کنید یا موقعیت دیگری انتخاب کنید."
    ),
    INVALID_CONFIG(
        "invalid_configuration",
        "کانفیگ قابل اجرا نیست",
        "این کانفیگ را دوباره از ارائه‌دهنده دریافت کنید یا مسیر دیگری انتخاب کنید."
    ),
    NATIVE_START_FAILED(
        "native_start_failed",
        "سرویس VPN شروع نشد",
        "دلیل دقیق تأیید نشده است. دوباره تلاش کنید یا گزارش را برای پشتیبانی بفرستید."
    ),
    PREPARATION_FAILED(
        "preparation_failed",
        "آماده‌سازی اتصال انجام نشد",
        "دلیل دقیق تأیید نشده است. دوباره تلاش کنید."
    ),
    CONFIRMATION_TIMEOUT(
        "confirmation_timeout",
        "تغییر وضعیت در مهلت مقرر تأیید نشد",
        "وضعیت فعلی را بررسی کنید و در صورت نیاز دوباره تلاش کنید."
    ),
    ACTIVE_ROUTE_PROBE_FAILED(
        "active_route_probe_failed",
        "مسیر فعال در دو سنجش پیاپی پاسخ نداد",
        "کیفیت شبکه یا سرور انتخاب‌شده را بررسی کنید."
    ),
    UNDERLYING_NETWORK_LOST(
        "underlying_network_lost",
        "شبکهٔ اصلی هنگام اتصال VPN قطع شد",
        "وضعیت Wi-Fi یا دیتای موبایل را بررسی کنید."
    ),
    AUTO_RECOVERY_FAILED(
        "auto_recovery_failed",
        "بازیابی خودکار مسیر در مهلت مقرر موفق نشد",
        "یک سرور دیگر انتخاب کنید و دوباره متصل شوید."
    )
}

/** A sequence distinguishes consecutive failures of the same kind. */
internal data class NoraStartFailure(val sequence: Long = 0, val issue: NoraConnectionIssue? = null) {
    fun next(issue: NoraConnectionIssue) = NoraStartFailure(sequence + 1, issue)
}

internal object NoraConnectionDiagnostics {
    /**
     * The only accepted data are enum values and a completed native-probe value.
     * No free text, identifiers, destination details or logs can enter this report.
     * An absent/zero sample is not interpreted as an unsuccessful measurement.
     */
    fun report(
        issue: NoraConnectionIssue?,
        phase: NoraConnectionPhase,
        completedProbeMs: Long?,
        network: NoraNetworkSnapshot? = null
    ): String {
        val probe = when {
            completedProbeMs == null || completedProbeMs == 0L -> "نتیجهٔ معتبر ثبت نشده"
            completedProbeMs in 1L..120_000L -> "${completedProbeMs} میلی‌ثانیه"
            completedProbeMs < 0L -> "سنجش موفق نبود؛ علت مشخص نشده"
            else -> "نتیجه خارج از بازهٔ گزارش"
        }
        val lines = mutableListOf(
            "NoraProxy | گزارش اتصال",
            "وضعیت: ${phase.statusLabel}",
            "مشکل ثبت‌شده: ${issue?.title ?: "موردی ثبت نشده"}",
            "کد: ${issue?.code ?: "none"}",
            "آخرین سنجش مسیر: $probe"
        )
        network?.let { lines += it.reportLines() }
        return lines.joinToString("\n")
    }
}
