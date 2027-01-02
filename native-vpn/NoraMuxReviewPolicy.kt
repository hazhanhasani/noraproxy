package com.v2ray.ang.ui.main

/** Check effective new-core fields, never coerce explicit invalid values to a different policy. */
internal object NoraMuxReviewPolicy {
    data class Settings(val enabled: Boolean, val tcp: Int?, val udp: Int?, val udp443: String?,
                        val tcpReuse: Int?, val udpReuse: Int?)
    data class Raw(val enabled: Boolean, val tcp: String, val udp: String, val udp443: String,
                   val tcpReuse: String, val udpReuse: String) {
        fun inputIssue(): Issue? = when {
            listOf(tcp, udp).any { it.isNotBlank() && it.trim().toIntOrNull() == null } -> Issue.POOL_RANGE
            listOf(tcpReuse, udpReuse).any { it.isNotBlank() && it.trim().toIntOrNull() == null } -> Issue.REUSE_RANGE
            enabled && listOfNotNull(tcp.trim().toIntOrNull(), udp.trim().toIntOrNull())
                .any { it !in 0..Short.MAX_VALUE.toInt() } -> Issue.POOL_RANGE
            enabled && listOfNotNull(tcpReuse.trim().toIntOrNull(), udpReuse.trim().toIntOrNull())
                .any { it < 0 } -> Issue.REUSE_RANGE
            else -> null
        }
        fun settings() = Settings(enabled, tcp.trim().toIntOrNull(), udp.trim().toIntOrNull(),
            udp443.takeUnless { it.isEmpty() }, tcpReuse.trim().toIntOrNull(), udpReuse.trim().toIntOrNull())
    }
    enum class Issue { POOL_RANGE, REUSE_RANGE, UDP_POLICY, NO_EFFECTIVE_POOL, TRANSPORT, EXPLICIT_VALUES_REQUIRED }
    sealed interface Resolution {
        data object Keep : Resolution
        data object Clear : Resolution
        data class Invalid(val issue: Issue) : Resolution
    }

    private fun supportsMux(protocol: String, network: String) =
        protocol in setOf("VLESS", "VMESS") && network != "xhttp"

    fun issue(protocol: String, network: String, vision: Boolean, settings: Settings): Issue? {
        if (!supportsMux(protocol, network)) return null
        val xdrive = network == "xdrive"
        if (!xdrive && !settings.enabled) return null
        if (settings.tcp != null && settings.tcp !in (if (xdrive) 1 else 0)..Short.MAX_VALUE.toInt() ||
            settings.udp != null && settings.udp !in 0..Short.MAX_VALUE.toInt()) return Issue.POOL_RANGE
        if (settings.tcpReuse != null && settings.tcpReuse < 0 ||
            settings.udpReuse != null && settings.udpReuse < 0) return Issue.REUSE_RANGE
        val policy = settings.udp443?.takeUnless { it.isEmpty() }
        val allowed = if (xdrive) setOf("reject", "allow") else setOf("reject", "allow", "skip")
        if (policy != null && policy !in allowed) return Issue.UDP_POLICY
        val tcp = if (vision && !xdrive) 0 else settings.tcp ?: 8
        val udp = settings.udp ?: 8
        if (tcp == 0 && udp == 0 && policy == "reject") return Issue.NO_EFFECTIVE_POOL
        return null
    }

    /** Unacknowledged edits retain the marker; only validated explicit choices clear it. */
    fun resolve(reason: String?, acknowledged: Boolean, protocol: String, network: String,
                vision: Boolean, settings: Settings): Resolution {
        // An unresolved marker prevents use, not validation of edited active values.
        // Valid edits can retain the marker; invalid values must not be persisted.
        if (reason != null && acknowledged) {
            if (network == "xdrive" && !settings.enabled ||
                settings.enabled && !supportsMux(protocol, network)) return Resolution.Invalid(Issue.TRANSPORT)
            if (settings.enabled && (settings.tcp == null || settings.udp == null ||
                    settings.udp443.isNullOrEmpty())) return Resolution.Invalid(Issue.EXPLICIT_VALUES_REQUIRED)
        }
        issue(protocol, network, vision, settings)?.let { return Resolution.Invalid(it) }
        return if (reason == null || !acknowledged) Resolution.Keep else Resolution.Clear
    }

    fun reasonText(reason: String): String = when (reason) {
        "UDP_BYPASS" -> "هستهٔ جدید نمی‌تواند دور زدن مستقل مسیر UDP را با همان تنظیمات قبلی حفظ کند."
        "UDP443_WITHOUT_POOL" -> "مسدودسازی UDP روی درگاه ۴۴۳ بدون مسیر چندگانه در هستهٔ جدید پشتیبانی نمی‌شود."
        "AMBIGUOUS_REFRESH" -> "کانفیگ‌های یکسان تنظیمات محلی متفاوت داشتند؛ تنظیمات درست را خودتان انتخاب کنید."
        else -> Issue.entries.firstOrNull { it.name == reason }?.let(::issueText)
            ?: "تنظیمات چندگانهٔ قبلی با هستهٔ جدید سازگار یا قابل تأیید نیست."
    }

    fun issueText(issue: Issue): String = when (issue) {
        Issue.POOL_RANGE -> "تعداد اتصال‌ها باید بین صفر و ۳۲۷۶۷ باشد؛ مسیر XDrive به عدد مثبت نیاز دارد."
        Issue.REUSE_RANGE -> "حد استفادهٔ مجدد نمی‌تواند منفی باشد."
        Issue.UDP_POLICY -> "سیاست UDP/443 برای این نوع مسیر معتبر نیست."
        Issue.NO_EFFECTIVE_POOL -> "برای مسدودکردن UDP/443 باید حداقل یک مسیر چندگانه فعال باشد."
        Issue.TRANSPORT -> "تنظیم روشن/خاموش با نوع مسیر سازگار نیست."
        Issue.EXPLICIT_VALUES_REQUIRED -> "تعداد اتصال‌های TCP و UDP و سیاست UDP/443 را مشخص کنید."
    }
}
