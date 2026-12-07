package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import java.util.Locale

/** Only the subscription provider can report account quota and expiry. */
internal data class NoraSubscriptionUsage(
    val upload: Long?,
    val download: Long?,
    val total: Long?,
    val expiresAtSeconds: Long?
) {
    val used: Long?
        get() {
            val up = upload ?: return null
            val down = download ?: return null
            return if (up > Long.MAX_VALUE - down) Long.MAX_VALUE else up + down
        }

    val remaining: Long?
        get() = total?.let { all -> used?.let { (all - it).coerceAtLeast(0) } }

    fun remainingTrafficLabel(): String = when {
        total == null -> "حجم نامشخص"
        total == 0L -> "حجم نامحدود"
        remaining == null -> "مصرف نامشخص"
        else -> formatBytes(remaining!!) + " باقی‌مانده"
    }

    fun remainingTimeLabel(nowSeconds: Long = System.currentTimeMillis() / 1000): String {
        val expiry = expiresAtSeconds ?: return "اعتبار نامشخص"
        if (expiry == 0L) return "اعتبار نامحدود"
        val seconds = expiry - nowSeconds
        if (seconds <= 0) return "منقضی شده"
        val days = (seconds / 86400) + if (seconds % 86400 == 0L) 0L else 1L
        return persianNumber(days.toString()) + " روز باقی‌مانده"
    }

    fun usagePercent(): Float? =
        if (total == null || total <= 0L || used == null) null
        else (used!!.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()
}

/** Format traffic in natural Persian; avoid LTR unit/number bidi reordering. */
internal fun persianNumber(value: String): String = buildString(value.length) {
    value.forEach { char ->
        append(when (char) {
            in '0'..'9' -> ('۰'.code + (char - '0')).toChar()
            '.' -> '٫'
            else -> char
        })
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return persianNumber(bytes.toString()) + " بایت"
    val div = listOf(1.0, 1024.0, 1048576.0, 1073741824.0, 1099511627776.0)
    val units = listOf("بایت", "کیلوبایت", "مگابایت", "گیگابایت", "ترابایت")
    val index = when {
        bytes >= 1024L * 1024 * 1024 * 1024 -> 4
        bytes >= 1024L * 1024 * 1024 -> 3
        bytes >= 1024L * 1024 -> 2
        else -> 1
    }
    return persianNumber(String.format(Locale.US, "%.1f", bytes.toDouble() / div[index])) +
        " " + units[index]
}

/**
 * Supports the conventional subscription-userinfo HTTP response header:
 * upload=123; download=456; total=789; expire=1712345678
 * No invented quota values and no sensitive URL logging.
 */
internal object NoraSubscriptionUsageReader {
    private val pairPattern = Regex("""(?:^|[;,\s])\s*(upload|download|total|expire)\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)

    fun parse(header: String?): NoraSubscriptionUsage? {
        if (header.isNullOrBlank() || header.length > 4096) return null
        val fields = pairPattern.findAll(header).associate { match ->
            match.groupValues[1].lowercase(Locale.ROOT) to match.groupValues[2].toLongOrNull()
        }
        if (fields.isEmpty() || fields.values.all { it == null }) return null
        return NoraSubscriptionUsage(
            upload = fields["upload"],
            download = fields["download"],
            total = fields["total"],
            expiresAtSeconds = fields["expire"]
        )
    }

    /**
     * Uses only metadata captured from the normal subscription refresh response.
     * This avoids extra direct requests that could bypass the active VPN tunnel.
     */
    fun fromStored(info: SubscriptionUsageInfo?): NoraSubscriptionUsage? {
        if (info == null) return null
        val upload = info.upload.takeIf { info.hasUpload || it > 0L }
        val download = info.download.takeIf { info.hasDownload || it > 0L }
        val total = info.total.takeIf { info.hasTotal || it > 0L }
        val expiry = info.expire.takeIf { info.hasExpire || it > 0L }
        if (upload == null && download == null && total == null && expiry == null) return null
        return NoraSubscriptionUsage(upload, download, total, expiry)
    }

}
