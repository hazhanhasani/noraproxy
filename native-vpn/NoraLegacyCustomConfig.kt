package com.v2ray.ang.ui.main

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.util.Locale

/** Runtime-only compatibility for exact single-endpoint legacy Xray custom JSON.
 * Never writes a profile, changes a transport, invents credentials or drops a route.
 * The original raw MMKV record remains available for manual review and export. */
internal object NoraLegacyCustomConfig {
    sealed interface Result
    class Ready(val value: JsonObject, val converted: Int) : Result {
        override fun toString() = "Ready(converted=$converted)"
    }
    data class Review(val reason: Reason) : Result
    enum class Reason(val message: String) {
        INVALID("ساختار کانفیگ اختصاصی معتبر نیست؛ فایل اصلی حفظ شده است."),
        ENDPOINT("ساختار قدیمی سرور یا کاربر مبهم است؛ کانفیگ را در ویرایشگر بررسی کنید."),
        MUX("تنظیمات چنداتصالی قدیمی نیازمند بازبینی است؛ کانفیگ را در ویرایشگر بررسی کنید."),
        TRANSPORT("روش انتقال یا مسیر قدیمی دیگر پشتیبانی نمی‌شود؛ کانفیگ را بررسی کنید."),
        TLS("تنظیمات امنیتی قدیمی نیازمند بازبینی است؛ اعتبارسنجی TLS غیرفعال نمی‌شود.")
    }

    internal class Blocked(val reason: Reason) : Exception(reason.message)

    private class NeedsReview(val reason: Reason) : Exception()
    private fun review(reason: Reason): Nothing = throw NeedsReview(reason)
    private fun JsonObject.field(name: String): JsonElement? =
        entrySet().firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    private fun JsonElement?.present() = this != null && !isJsonNull
    private fun JsonElement?.text(): String? = this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
    private fun JsonElement?.bool(): Boolean? = this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
    private fun JsonElement?.integer(max: Long): Long? =
        this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asString
            ?.takeIf { it.matches(Regex("0|[1-9][0-9]{0,9}")) }
            ?.toLongOrNull()?.takeIf { it in 0..max }

    private fun parseRoot(raw: String): JsonObject {
        if (raw.length !in 2..8 * 1024 * 1024) review(Reason.INVALID)
        return JsonReader(StringReader(raw)).use { reader ->
            reader.strictness = Strictness.STRICT
            val obj = read(reader, 0).takeIf { it.isJsonObject }?.asJsonObject ?: review(Reason.INVALID)
            if (reader.peek() != JsonToken.END_DOCUMENT) review(Reason.INVALID)
            obj
        }
    }

    private inline fun guarded(block: () -> Ready): Result = try {
        block()
    } catch (e: NeedsReview) {
        Review(e.reason)
    } catch (_: Exception) {
        // Never propagate parser exception text: it can contain addresses or credentials.
        Review(Reason.INVALID)
    }

    fun prepareOutbound(raw: String): Result = guarded {
        val route = parseRoot(raw)
        if (route.field("protocol").text().isNullOrBlank()) review(Reason.INVALID)
        validateStream(route)
        val converted = if (flatten(route)) 1 else 0
        Ready(route, converted)
    }

    /** The app's typed outbound DTO must not discard a supplied setting.
     * Newly inserted defaults are upstream behavior; all explicit values must remain. */
    fun retainsFields(expected: JsonElement, actual: JsonElement): Boolean = when {
        expected.isJsonObject -> actual.isJsonObject && expected.asJsonObject.entrySet().all {
            val value = actual.asJsonObject.get(it.key)
            value != null && retainsFields(it.value, value)
        }
        expected.isJsonArray -> actual.isJsonArray && expected.asJsonArray.size() == actual.asJsonArray.size() &&
            expected.asJsonArray.withIndex().all { (i, element) -> retainsFields(element, actual.asJsonArray[i]) }
        expected.isJsonPrimitive -> actual.isJsonPrimitive &&
            expected.asJsonPrimitive.isNumber == actual.asJsonPrimitive.isNumber &&
            expected.asJsonPrimitive.isBoolean == actual.asJsonPrimitive.isBoolean &&
            expected.asJsonPrimitive.isString == actual.asJsonPrimitive.isString &&
            expected.asString == actual.asString
        else -> expected == actual
    }

    fun prepare(raw: String): Result = guarded {
        val root = parseRoot(raw)
        root.field("transport")?.takeIf { !it.isJsonNull }?.let {
            if (!it.isJsonObject || it.asJsonObject.size() != 0) review(Reason.TRANSPORT)
        }
        if (root.field("reverse").present()) review(Reason.TRANSPORT)
        var converted = 0
        for (direction in listOf("inbounds", "outbounds")) {
            val array = root.field(direction)?.takeIf { !it.isJsonNull } ?: continue
            if (!array.isJsonArray) review(Reason.INVALID)
            for (entry in array.asJsonArray) {
                val route = entry.takeIf { it.isJsonObject }?.asJsonObject ?: review(Reason.INVALID)
                validateStream(route)
                if (direction == "outbounds" && flatten(route)) converted++
            }
        }
        Ready(root, converted)
    }

    private fun read(reader: JsonReader, depth: Int): JsonElement {
        if (depth > 64) review(Reason.INVALID)
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> JsonObject().apply {
                reader.beginObject()
                val keys = mutableSetOf<String>()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    // Go's JSON decoder also matches fields case-insensitively.
                    if (!keys.add(key.lowercase(Locale.ROOT))) review(Reason.INVALID)
                    add(key, read(reader, depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JsonArray().apply {
                reader.beginArray()
                while (reader.hasNext()) add(read(reader, depth + 1))
                reader.endArray()
            }
            JsonToken.STRING -> JsonPrimitive(reader.nextString())
            JsonToken.NUMBER -> JsonParser.parseString(reader.nextString())
            JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); JsonNull.INSTANCE }
            else -> review(Reason.INVALID)
        }
    }

    private fun validateStream(route: JsonObject) {
        val stream = route.field("streamSettings")?.takeIf { !it.isJsonNull } ?: return
        if (!stream.isJsonObject) review(Reason.INVALID)
        val obj = stream.asJsonObject
        if (obj.field("network").text()?.lowercase(Locale.ROOT) in setOf("http","h2","h3","quic") ||
            obj.field("security").text()?.lowercase(Locale.ROOT) == "xtls") review(Reason.TRANSPORT)
        val tls = obj.field("tlsSettings")?.takeIf { !it.isJsonNull } ?: return
        if (!tls.isJsonObject) review(Reason.INVALID)
        val insecure = tls.asJsonObject.field("allowInsecure")
        if (insecure.present() && insecure.bool() != false) review(Reason.TLS)
    }

    private fun flatten(route: JsonObject): Boolean {
        if (route.field("proxySettings").present()) review(Reason.TRANSPORT)
        val mux = route.field("mux")
        if (mux.present() && (!mux!!.isJsonObject || mux.asJsonObject.field("enabled").bool() != false))
            review(Reason.MUX)
        val protocol = route.field("protocol").text()?.lowercase(Locale.ROOT) ?: return false
        val legacy = when (protocol) {
            "vless","vmess" -> "vnext"
            "socks","http","shadowsocks","trojan" -> "servers"
            else -> return false
        }
        val value = route.field("settings")?.takeIf { !it.isJsonNull } ?: return false
        if (!value.isJsonObject) review(Reason.INVALID)
        val original = value.asJsonObject
        if (mux.present() && original.field("multiplex").present()) review(Reason.MUX)
        if (protocol == "trojan" && original.field("flow").present() && original.field("flow").text() != "")
            review(Reason.TRANSPORT)
        val endpoints = original.field(legacy) ?: return false
        // Only canonical legacy fields, no mixed old/new settings. HTTP's global
        // headers are the only independently supported outer field in the old schema.
        val outer = if (protocol == "http") setOf(legacy,"headers") else setOf(legacy)
        if (route.get("settings") !== value || route.get("protocol").text() != protocol ||
            original.keySet().any { it !in outer } || !endpoints.isJsonArray ||
            endpoints.asJsonArray.size() != 1) review(Reason.ENDPOINT)
        val endpoint = endpoints.asJsonArray[0].takeIf { it.isJsonObject }?.asJsonObject ?: review(Reason.ENDPOINT)
        val usersProtocol = protocol in setOf("vless","vmess","socks","http")
        val allowedEndpoint = when (protocol) {
            "shadowsocks" -> setOf("address","port","level","email","method","password")
            "trojan" -> setOf("address","port","level","email","password","flow")
            else -> setOf("address","port","users")
        }
        if (endpoint.keySet().any { it !in allowedEndpoint } ||
            endpoint.get("address").text().isNullOrBlank() ||
            endpoint.get("port").integer(65535)?.let { it > 0 } != true) review(Reason.ENDPOINT)
        val flat = JsonObject()
        for ((key, field) in endpoint.entrySet()) if (key != "users") flat.add(key, field.deepCopy())
        if (usersProtocol) {
            val users = endpoint.get("users")
            val required = protocol == "vless" || protocol == "vmess"
            if (users == null || users.isJsonNull) {
                if (required) review(Reason.ENDPOINT)
            } else {
                if (!users.isJsonArray || users.asJsonArray.size() !in (if (required) 1 else 0)..1)
                    review(Reason.ENDPOINT)
                if (users.asJsonArray.size() == 1) {
                    val user = users.asJsonArray[0].takeIf { it.isJsonObject }?.asJsonObject ?: review(Reason.ENDPOINT)
                    val allowed = when (protocol) {
                        "vless" -> setOf("id","encryption","flow","level","email")
                        "vmess" -> setOf("id","security","experiments","level","email","alterId")
                        else -> setOf("user","pass","level","email")
                    }
                    if (user.keySet().any { it !in allowed }) review(Reason.ENDPOINT)
                    if (required && user.get("id").text().isNullOrBlank()) review(Reason.ENDPOINT)
                    if (protocol == "vless" && user.get("encryption").text().isNullOrBlank()) review(Reason.ENDPOINT)
                    // Old core accepted an account with an empty username; new
                    // core omits the account. Never silently remove authentication.
                    if (!required && user.get("user").text().isNullOrEmpty()) review(Reason.ENDPOINT)
                    if (user.has("alterId") && user.get("alterId").integer(0) != 0L) review(Reason.ENDPOINT)
                    for ((key, field) in user.entrySet()) {
                        if (key == "alterId") continue
                        if (key == "level") {
                            if (field.integer(4294967295L) == null) review(Reason.ENDPOINT)
                        } else if (field.text() == null) review(Reason.ENDPOINT)
                        flat.add(key, field.deepCopy())
                    }
                }
            }
        } else {
            if (flat.get("password").text().isNullOrEmpty() ||
                (protocol == "shadowsocks" && flat.get("method").text().isNullOrEmpty())) review(Reason.ENDPOINT)
            if (flat.has("level") && flat.get("level").integer(255) == null) review(Reason.ENDPOINT)
            if (flat.has("email") && flat.get("email").text() == null) review(Reason.ENDPOINT)
            if (flat.has("flow")) {
                if (flat.get("flow").text() != "") review(Reason.TRANSPORT)
                flat.remove("flow")
            }
        }
        if (original.has("headers")) {
            val headers = original.get("headers")
            if (!headers.isJsonObject || headers.asJsonObject.entrySet().any { it.value.text() == null })
                review(Reason.ENDPOINT)
            flat.add("headers", headers.deepCopy())
        }
        route.add("settings", flat)
        return true
    }
}
