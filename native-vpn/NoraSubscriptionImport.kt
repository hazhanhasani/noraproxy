package com.v2ray.ang.ui.main

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.util.Utils
import java.net.URI
import java.util.Locale

internal sealed interface NoraImportPayload {
    data class Subscriptions(val urls: List<String>) : NoraImportPayload
    class Panel(val endpoint: String) : NoraImportPayload
    class Native(val text: String) : NoraImportPayload
    data class Raw(val text: String) : NoraImportPayload
    data class Invalid(val reason: String) : NoraImportPayload
}

internal data class NoraResolvedGroup(val guid: String, val created: Boolean)

/**
 * No user-selected group is needed:
 * - Each unique HTTPS subscription owns a distinct group.
 * - Raw share links always go to the persistent Default (local-only) group.
 * - An existing exact URL is reused rather than duplicating the group.
 */
internal object NoraImportRouter {
    private val protocols = listOf(
        "vless://", "vmess://", "trojan://", "ss://", "socks://",
        AppConfig.SOCKS4, AppConfig.SOCKS5, "hysteria2://", AppConfig.HY2, "wireguard://", AppConfig.MASQUE
    )

    // Chat and QR apps may wrap a URI in BOM/bidi controls. Strip only edge
    // characters and lowercase only the scheme, never credentials or URL paths.
    private fun cleanLine(line: String): String {
        val clean = line.trim { it.isWhitespace() || it in "\uFEFF\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069" }
        val delimiter = clean.indexOf("://")
        if (delimiter <= 0) return clean
        return clean.substring(0, delimiter).lowercase(Locale.ROOT) + clean.substring(delimiter)
    }

    fun classify(value: String): NoraImportPayload {
        val text = value.trim().removePrefix("\uFEFF").trimStart()
        if (text.isEmpty()) return NoraImportPayload.Invalid("ابتدا لینک یا کانفیگ را وارد کنید")
        if (text.length > 65_536) return NoraImportPayload.Invalid("متن بیش از حد طولانی است")

        if (text.startsWith("matelink://", true)) {
            return runCatching {
                val query = requireNotNull(URI(text).rawQuery)
                val encoded = query.split('&').single { it.startsWith("url=") }.drop(4)
                val url = java.net.URLDecoder.decode(encoded, "UTF-8")
                require(validateUrl(url) == null)
                val source = URI(url)
                require(source.rawQuery == null)
                val parts = source.rawPath.trim('/').split('/')
                val safe = Regex("[A-Za-z0-9._~-]+")
                require(parts.size >= 2 && parts.all { it.matches(safe) && it != "." && it != ".." })
                require(parts[parts.lastIndex - 1] == "sub" && parts.last() != "settings")
                val prefix = parts.dropLast(2).toMutableList()
                if (prefix.lastOrNull() == "api") prefix.removeAt(prefix.lastIndex)
                val path = (prefix + listOf("api", "sub", parts.last(), "subscription")).joinToString("/")
                NoraImportPayload.Panel("https://${source.rawAuthority}/$path?format=json")
            }.getOrElse { NoraImportPayload.Invalid("لینک Matelink باید شامل آدرس معتبر HTTPS پنل باشد") }
        }
        TunnelProfiles.detect(text)?.let { kind ->
            if (!kind.available) return NoraImportPayload.Invalid(NATIVE_PROFILE_UNAVAILABLE)
            return NoraImportPayload.Native(text)
        }
        val expanded = NoraProfileFormats.decodeList(text) ?: text
        if (expanded.startsWith("{") || expanded.startsWith("proxies:")) {
            val converted = NoraProfileFormats.convert(expanded)
                ?: return NoraImportPayload.Invalid("فقط فهرست سرورهای سازگار پشتیبانی می‌شود. تنظیمات یا پروتکل ناشناخته است.")
            return NoraImportPayload.Raw(converted)
        }
        val lines = try {
            expanded.lineSequence().map(::cleanLine).filter { it.isNotEmpty() }
                .map { cleanLine(NoraProfileFormats.unwrap(it)) }.distinct().toList()
        } catch (_: IllegalArgumentException) {
            return NoraImportPayload.Invalid("کدگذاری لینک اشتراک معتبر نیست")
        }
        if (lines.isEmpty()) return NoraImportPayload.Invalid("ابتدا لینک یا کانفیگ را وارد کنید")
        val links = lines.filter {
            it.startsWith("https://", true) || it.startsWith("http://", true)
        }
        if (links.isNotEmpty()) {
            if (links.size != lines.size) {
                return NoraImportPayload.Invalid("لینک‌های اشتراک و کانفیگ خام را جداگانه وارد کنید")
            }
            if (links.size > 20) return NoraImportPayload.Invalid("حداکثر ۲۰ اشتراک در هر بار")
            for (link in links) {
                val error = validateUrl(link)
                if (error != null) return NoraImportPayload.Invalid(error)
            }
            return NoraImportPayload.Subscriptions(links)
        }
        if (lines.any { it.startsWith("tuic://") }) {
            return NoraImportPayload.Invalid("پروتکل TUIC در این نسخه پشتیبانی نمی‌شود")
        }
        if (lines.any { line -> protocols.none { line.startsWith(it) && line.length > it.length } }) {
            return NoraImportPayload.Invalid("فقط کانفیگ خام یا لینک اشتراک معتبر وارد کنید")
        }
        return NoraImportPayload.Raw(lines.joinToString("\n"))
    }

    fun validateUrl(url: String): String? {
        if (url.length > 4096) return "لینک اشتراک بیش از حد طولانی است"
        val parsed = runCatching { URI(url) }.getOrNull()
            ?: return "آدرس اشتراک معتبر نیست"
        val host = parsed.host?.lowercase(Locale.ROOT)?.trimEnd('.')
            ?: return "دامنه اشتراک معتبر نیست"
        if (parsed.scheme?.lowercase(Locale.ROOT) != "https" ||
            parsed.userInfo != null || parsed.fragment != null ||
            parsed.port == 0 || parsed.port > 65535 ||
            '.' !in host || host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") || host == "0.0.0.0" ||
            host.matches(Regex("[0-9.]+")) || ':' in host) {
            return "لینک اشتراک باید آدرس HTTPS عمومی معتبر باشد"
        }
        return null
    }

    /**
     * Uses the upstream constant so raw server routing continues to work
     * even if a different subscription is selected or the app is connected.
     */
    fun ensureRawDefaultGroup(): String = synchronized(this) {
        val defaultId = AppConfig.DEFAULT_SUBSCRIPTION_ID
        val default = MmkvManager.decodeSubscription(defaultId)
        if (default == null) {
            MmkvManager.encodeSubscription(defaultId, SubscriptionItem(remarks = "Default"))
            SettingsChangeManager.makeSetupGroupTab()
            return@synchronized defaultId
        }
        if (default.url.isBlank()) return@synchronized defaultId

        // Preserve an older remote subscription stored in the upstream default ID.
        // Never silently overwrite its URL or profile list.
        val fallback = MmkvManager.decodeSubscriptions().firstOrNull {
            it.subscription.url.isBlank() && it.subscription.remarks == "Default · خام"
        }
        if (fallback != null) return@synchronized fallback.guid
        val localId = Utils.getUuid()
        MmkvManager.encodeSubscription(localId, SubscriptionItem(remarks = "Default · خام"))
        SettingsChangeManager.makeSetupGroupTab()
        localId
    }

    fun createOrFindSubscription(url: String): NoraResolvedGroup = synchronized(this) {
        require(validateUrl(url) == null) { "لینک اشتراک معتبر نیست" }
        val existing = MmkvManager.decodeSubscriptions().firstOrNull { it.subscription.url == url }
        if (existing != null) return@synchronized NoraResolvedGroup(existing.guid, false)

        val host = requireNotNull(URI(url).host).lowercase(Locale.ROOT)
        val name = ("اشتراک " + host).take(64)
        val groupId = Utils.getUuid()
        val item = SubscriptionItem(
            remarks = name,
            url = url,
            enabled = true,
            autoUpdate = true
        )
        MmkvManager.encodeSubscription(groupId, item)
        // NoraImportCoordinator fetches this group once after creation.
        // A second sync here caused duplicate traffic and competing MMKV writes.
        SettingsChangeManager.makeSetupGroupTab()
        NoraResolvedGroup(groupId, true)
    }
}
