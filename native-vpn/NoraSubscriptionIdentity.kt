package com.v2ray.ang.ui.main

import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.JsonUtil
import java.net.URI
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Optional, privacy-preserving subscription identity.
 *
 * A random local secret is used to derive a different stable identifier for each HTTPS host.
 * No Android ID, IMEI, serial number, or other hardware identifier is read or transmitted.
 */
internal object NoraSubscriptionIdentity {
    private const val ENABLED_KEY = "nora_subscription_send_hwid"
    private const val BASE_KEY = "nora_subscription_hwid_base"
    private const val BASE_LENGTH = 24
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val random = SecureRandom()
    private val validBase = Regex("^[A-Za-z0-9]{24}$")

    fun isEnabled(): Boolean = MmkvManager.decodeSettingsBool(ENABLED_KEY, false)

    fun setEnabled(enabled: Boolean): Boolean {
        // Persist the random secret before enabling requests so the first refresh is stable.
        if (enabled && ensureBase() == null) return false
        return MmkvManager.encodeSettings(ENABLED_KEY, enabled)
    }

    fun reset(): Boolean = MmkvManager.encodeSettings(BASE_KEY, newHwid())

    fun requestHeaders(url: String, currentHeaders: String?): String? {
        if (!isEnabled()) return currentHeaders
        val base = ensureBase() ?: return currentHeaders
        return headersFor(url, currentHeaders, enabled = true, base = base)
    }

    private fun ensureBase(): String? {
        MmkvManager.decodeSettingsString(BASE_KEY)?.takeIf(::isValidBase)?.let { return it }
        val generated = newHwid()
        return generated.takeIf { MmkvManager.encodeSettings(BASE_KEY, it) }
    }

    internal fun headersFor(url: String, currentHeaders: String?, enabled: Boolean, base: String): String? {
        if (!enabled || !isValidBase(base)) return currentHeaders
        val host = publicHttpsHost(url) ?: return currentHeaders
        if (!currentHeaders.isNullOrBlank()) {
            val parsed = runCatching { JsonUtil.parseString(currentHeaders) }.getOrNull()
            if (parsed == null) return currentHeaders
        }
        val headers = JsonUtil.parseHeadersToMap(currentHeaders).toMutableMap()
        if (headers.keys.any { it.equals("x-hwid", ignoreCase = true) }) return currentHeaders
        headers["x-hwid"] = hwidForHost(base, host)
        return JsonUtil.toJson(headers)
    }

    internal fun newHwid(): String = buildString(BASE_LENGTH) {
        repeat(BASE_LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }

    internal fun hwidForHost(base: String, host: String): String {
        require(isValidBase(base))
        val normalizedHost = host.trim().lowercase(Locale.ROOT)
        require(normalizedHost.isNotBlank())
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(base.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(normalizedHost.toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private fun isValidBase(value: String): Boolean = validBase.matches(value)

    private fun publicHttpsHost(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (uri.scheme?.lowercase(Locale.ROOT) != "https" || uri.userInfo != null || uri.fragment != null ||
            host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host == "0.0.0.0" || host.matches(Regex("[0-9.]+")) || ':' in host) return null
        return host
    }
}
