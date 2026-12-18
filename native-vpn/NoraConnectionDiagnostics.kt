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
    OPENVPN_PROFILE("openvpn_profile_rejected", "پروفایل در موتور OpenVPN پذیرفته نشد",
        "سازگاری گزینه‌های پروفایل با OpenVPN داخلی را بررسی کنید، بدون تضعیف بررسی گواهی."),
    OPENVPN_TUN_DNS("openvpn_tun_dns_rejected", "تنظیم DNS تونل OpenVPN پذیرفته نشد",
        "تنظیم DNS معتبر برای تونل را از ارائه‌دهنده بخواهید."),
    OPENVPN_TUN_ROUTE("openvpn_tun_route_rejected", "تنظیم مسیر یا آدرس تونل OpenVPN پذیرفته نشد",
        "سازگاری سیاست مسیرها با نسخهٔ اندروید را بررسی کنید."),
    OPENVPN_TUN_ESTABLISH("openvpn_tun_establish_failed", "ایجاد رابط VPN در اندروید تأیید نشد",
        "وضعیت مجوز VPN و تونل فعال دیگر را در تنظیمات اندروید بررسی کنید."),
    OPENVPN_RUNTIME("openvpn_failure_unclassified", "علت دقیق توقف OpenVPN تأیید نشد",
        "این گزارش ثابت نمی‌کند مشکل از گواهی، DNS یا سرور است."),
    TUNNEL_PERMISSION("tunnel_permission", Failure.PERMISSION.messageFa,
        "مجوز VPN را در تنظیمات اندروید بررسی کنید و دوباره وصل شوید."),
    TUNNEL_BUSY("tunnel_busy", Failure.BUSY.messageFa,
        "اتصال قبلی را قطع کنید و دوباره تلاش کنید."),
    TUNNEL_VAULT("tunnel_vault", Failure.VAULT.messageFa,
        "دسترسی به پروفایل ذخیره‌شده را بررسی کنید."),
    TUNNEL_AUTH("tunnel_auth", Failure.AUTH.messageFa,
        "اطلاعات ورود یا کلید را با ارائه‌دهنده بررسی کنید."),
    TUNNEL_HOST("ssh_host_key", Failure.HOST.messageFa,
        "تا تأیید اثر انگشت از طریق مدیر سرور، اتصال را ادامه ندهید."),
    TUNNEL_PROTECT("ssh_socket_protection", Failure.PROTECT.messageFa,
        "مجوز VPN و وضعیت سرویس اندروید را بررسی کنید."),
    TUNNEL_UNREACHABLE("ssh_unreachable", Failure.UNREACHABLE.messageFa,
        "آدرس و پورت سرور SSH را بررسی کنید."),
    TUNNEL_SSH_HANDSHAKE("ssh_handshake", Failure.SSH_HANDSHAKE.messageFa,
        "دسترسی به سرویس SSH را بررسی کنید."),
    TUNNEL_SSH_CRYPTO("ssh_crypto", Failure.SSH_CRYPTO.messageFa,
        "از مدیر سرور دربارهٔ الگوریتم‌های پشتیبانی‌شده بپرسید."),
    TUNNEL_FORWARD("ssh_forward", Failure.FORWARD.messageFa,
        "پورت انتخابی و مجوز انتقال پورت را بررسی کنید."),
    TUNNEL_OPENVPN_NO_DATA("openvpn_no_inbound_data", Failure.OPENVPN_NO_DATA.messageFa,
        "بعد از ساخت تونل، صفحه‌ای را از مسیر VPN باز کنید و تنظیمات مسیر و DNS را بررسی کنید."),
    TUNNEL_TLS("openvpn_tls", Failure.TLS.messageFa,
        "تاریخ دستگاه و اعتبار گواهی‌های پروفایل و سرور را بررسی کنید."),
    TUNNEL_NETWORK("tunnel_network_changed", Failure.NETWORK.messageFa,
        "بعد از پایدار شدن شبکه دوباره امتحان کنید."),
    TUNNEL_DNS("tunnel_dns", Failure.DNS.messageFa,
        "دسترسی به DNS را بررسی کنید."),
    TUNNEL_TIMEOUT("tunnel_timeout", Failure.TIMEOUT.messageFa,
        "شبکه و دسترسی به سرور را بررسی کنید و دوباره تلاش کنید."),
    TUNNEL_PEER("wireguard_handshake", Failure.PEER.messageFa,
        "آدرس، پورت و کلیدهای همتا را بررسی کنید و از مسیر تونل ترافیک بفرستید."),
    TUNNEL_ENGINE("tunnel_engine", Failure.ENGINE.messageFa,
        "پروفایل و وضعیت سرویس VPN را بررسی کنید."),
    TUNNEL_LOST("tunnel_lost", Failure.LOST.messageFa,
        "دسترسی به شبکه و سرور را بررسی کنید."),
    TUNNEL_STOP("tunnel_stop", Failure.STOP.messageFa,
        "پیش از اتصال بعدی، وضعیت قطع VPN را در اندروید بررسی کنید."),
    TUNNEL_UNKNOWN("tunnel_failure_unclassified", "علت دقیق خطا ثبت نشد",
        "دوباره تلاش کنید و در صورت تکرار، گزارش اتصال را بررسی کنید."),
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

internal object NoraConnectionDiagnostics {
    // Match by profile in memory only. A retry replaces the previous observation.
    fun tunnelIssue(row: TunnelRow, state: TunnelState): NoraConnectionIssue? {
        if (!row.kind.available || state.id != row.id || (state.stage != Stage.FAILED && state.stage != Stage.RECOVERING)) return null
        return when (state.issue) {
            null -> if (state.stage == Stage.FAILED) NoraConnectionIssue.TUNNEL_UNKNOWN else null
            Failure.OPENVPN -> NoraConnectionIssue.OPENVPN_RUNTIME
            Failure.OPENVPN_PROFILE -> NoraConnectionIssue.OPENVPN_PROFILE
            Failure.OPENVPN_TUN_DNS -> NoraConnectionIssue.OPENVPN_TUN_DNS
            Failure.OPENVPN_TUN_ROUTE -> NoraConnectionIssue.OPENVPN_TUN_ROUTE
            Failure.OPENVPN_TUN_ESTABLISH -> NoraConnectionIssue.OPENVPN_TUN_ESTABLISH
            Failure.ENGINE -> if (row.kind == TunnelKind.OPENVPN) NoraConnectionIssue.OPENVPN_RUNTIME
                else NoraConnectionIssue.TUNNEL_ENGINE
            Failure.PERMISSION -> NoraConnectionIssue.TUNNEL_PERMISSION
            Failure.BUSY -> NoraConnectionIssue.TUNNEL_BUSY
            Failure.DISABLED -> NoraConnectionIssue.TUNNEL_ENGINE
            Failure.VAULT -> NoraConnectionIssue.TUNNEL_VAULT
            Failure.AUTH -> NoraConnectionIssue.TUNNEL_AUTH
            Failure.HOST -> NoraConnectionIssue.TUNNEL_HOST
            Failure.PROTECT -> NoraConnectionIssue.TUNNEL_PROTECT
            Failure.UNREACHABLE -> NoraConnectionIssue.TUNNEL_UNREACHABLE
            Failure.SSH_HANDSHAKE -> NoraConnectionIssue.TUNNEL_SSH_HANDSHAKE
            Failure.SSH_CRYPTO -> NoraConnectionIssue.TUNNEL_SSH_CRYPTO
            Failure.FORWARD -> NoraConnectionIssue.TUNNEL_FORWARD
            Failure.OPENVPN_NO_DATA -> NoraConnectionIssue.TUNNEL_OPENVPN_NO_DATA
            Failure.TLS -> NoraConnectionIssue.TUNNEL_TLS
            Failure.NETWORK -> NoraConnectionIssue.TUNNEL_NETWORK
            Failure.DNS -> NoraConnectionIssue.TUNNEL_DNS
            Failure.TIMEOUT -> NoraConnectionIssue.TUNNEL_TIMEOUT
            Failure.PEER -> NoraConnectionIssue.TUNNEL_PEER
            Failure.LOST -> NoraConnectionIssue.TUNNEL_LOST
            Failure.STOP -> NoraConnectionIssue.TUNNEL_STOP
        }
    }

    /**
     * The only accepted data are enum values and a completed native-probe value.
     * No free text, identifiers, destination details or logs can enter this report.
     * An absent/zero sample is not interpreted as an unsuccessful measurement.
     */
    fun report(
        issue: NoraConnectionIssue?,
        phase: NoraConnectionPhase,
        completedProbeMs: Long?,
        network: NoraNetworkSnapshot? = null,
        unconfirmedTarget: Boolean? = null,
        tunnelKind: TunnelKind? = null
    ): String {
        val probe = when {
            tunnelKind != null -> "سنجش پینگ برای این نوع تونل انجام نمی‌شود"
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
        if (tunnelKind != null) lines.add(2, "پروتکل: ${tunnelKind.label}")
        if (issue == NoraConnectionIssue.CONFIRMATION_TIMEOUT && unconfirmedTarget != null) {
            lines += if (unconfirmedTarget) "درخواست تأییدنشده: اتصال" else "درخواست تأییدنشده: قطع اتصال"
        }
        network?.let { lines += it.reportLines() }
        return lines.joinToString("\n")
    }
}
