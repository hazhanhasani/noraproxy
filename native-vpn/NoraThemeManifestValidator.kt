package com.v2ray.ang.ui.main

import okio.ByteString.Companion.decodeBase64
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal data class NoraThemeRegion(val country: String, val region: String? = null, val city: String? = null)

internal data class NoraThemeRule(
    val id: String,
    val sceneId: String,
    val priority: Int,
    val startsAt: Long,
    val endsAt: Long,
    val country: String?,
    val region: String?,
    val city: String?,
    val light: String? = null, val dark: String? = null, val effect: String? = null,
    val intensity: Int? = null, val weather: String? = null, val asset: String? = null
) {
    fun layer() = NoraLayer(sceneId, light, dark, effect ?: "auto", intensity ?: 36,
        weather != "hide", asset, id)
    fun matches(now: Long, scope: NoraThemeRegion?): Boolean =
        now >= startsAt && now < endsAt &&
            (country == null || country == scope?.country) &&
            (region == null || region == scope?.region) &&
            (city == null || city == scope?.city)
}

internal data class NoraThemeManifest(
    val revision: Long,
    val issuedAt: Long,
    val expiresAt: Long,
    val rules: List<NoraThemeRule>
) {
    /** Expires even if a foreground caller has retained this instance across a clock tick. */
    fun sceneAt(now: Long, scope: NoraThemeRegion? = null): String? {
        if (now < issuedAt || now >= expiresAt) return null
        return rules.asSequence().filter { it.matches(now, scope) }
            .minWithOrNull(compareByDescending<NoraThemeRule> { it.priority }.thenBy { it.id })?.sceneId
    }
}

/** Trust is app-provisioned. The wire may choose one pinned key ID, but can never provide a key. */
internal class NoraThemeManifestValidator(trustedKeys: Map<String, ECPublicKey>) {
    private val keys = trustedKeys.toMap()

    fun verify(envelope: ByteArray, now: Long): NoraThemeManifest? {
        if (envelope.size !in 1..MAX_ENVELOPE_BYTES) return null
        return try {
            val outer = readJson(envelope) { json -> json.fields(ENVELOPE_FIELDS) { json.textOrSafeInteger(it) } }
            require(outer.getValue("schemaVersion") == 1L)
            val keyId = outer.string("keyId")
            require(keyIdPattern.matches(keyId))
            val key = keys[keyId] ?: return null
            require(key.params.curve.field.fieldSize == 256 &&
                key.params.order == p256Order && key.params.cofactor == 1)
            val bytes = decode(outer.string("payload"), MAX_PAYLOAD_BYTES)
            val p1363 = decode(outer.string("signature"), 64)
            require(p1363.size == 64)
            // Web Crypto emits fixed-width r||s. Android's JCA verifier consumes DER.
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(key)
            verifier.update(bytes)
            require(verifier.verify(derEncodeSignature(p1363)))
            parsePayload(bytes).takeIf { now >= it.issuedAt && now < it.expiresAt }
        } catch (_: Exception) {
            null // No network data or exception details enter logs.
        }
    }

    private fun parsePayload(bytes: ByteArray): NoraThemeManifest = readJson(bytes) { json ->
        val fields = json.fields(PAYLOAD_FIELDS) { field ->
            if (field == "rules") json.rules() else json.textOrSafeInteger(field)
        }
        require(fields.getValue("schemaVersion") == 1L)
        val revision = fields.getValue("revision") as Long
        val issuedAt = utc(fields.string("issuedAt"))
        val expiresAt = utc(fields.string("expiresAt"))
        require(revision in 1..MAX_REVISION && expiresAt > issuedAt && expiresAt - issuedAt <= 30 * DAY)
        @Suppress("UNCHECKED_CAST")
        NoraThemeManifest(revision, issuedAt, expiresAt, fields.getValue("rules") as List<NoraThemeRule>)
    }

    private fun JsonReader.rules(): List<NoraThemeRule> {
        val seen = hashSetOf<String>()
        val result = ArrayList<NoraThemeRule>()
        beginArray()
        while (hasNext()) {
            require(result.size < 64)
            val fields = fields(RULE_FIELDS, OPTIONAL_FIELDS) { textOrSafeInteger(it) }
            val id = fields.string("id")
            require(ruleIdPattern.matches(id) && seen.add(id))
            val scene = fields.string("sceneId")
            require(scene in BUILT_IN_SCENES)
            val priority = fields.getValue("priority") as Long
            require(priority in 0L..100L)
            val start = utc(fields.string("startsAt"))
            val end = utc(fields.string("endsAt"))
            require(end > start && end - start <= 366 * DAY)
            val country = fields["country"] as? String
            val region = fields["region"] as? String
            val city = fields["city"] as? String
            require(country == null || countryPattern.matches(country))
            require(region == null || (country != null && scopePattern.matches(region)))
            require(city == null || (country != null && scopePattern.matches(city)))
            val light = fields["light"] as? String
            val dark = fields["dark"] as? String
            val effect = fields["effect"] as? String
            val intensity = fields["intensity"] as? Long
            val weather = fields["weather"] as? String
            val asset = fields["asset"] as? String
            require(listOfNotNull(light, dark).all { it.matches(Regex("[0-9A-F]{6}")) })
            require(effect == null || effect in setOf("auto","seeds","petals","leaves","snow","stars","sparks","still","dust"))
            require(intensity == null || intensity in 0L..100L)
            require(weather == null || weather in setOf("show","hide"))
            require(asset == null || asset.matches(Regex("[a-f0-9]{64}")))
            result.add(NoraThemeRule(id, scene, priority.toInt(), start, end, country, region, city,
                light, dark, effect, intensity?.toInt(), weather, asset))
        }
        endArray()
        return result.toList()
    }

    private fun JsonReader.fields(
        required: Set<String>,
        optional: Set<String> = emptySet(),
        read: (String) -> Any
    ): Map<String, Any> {
        val result = mutableMapOf<String, Any>()
        beginObject()
        while (hasNext()) {
            val name = nextName()
            require((name in required || name in optional) && !result.containsKey(name))
            result[name] = read(name)
        }
        endObject()
        require(result.keys.containsAll(required))
        return result
    }

    private fun JsonReader.textOrSafeInteger(field: String): Any {
        if (field in INTEGER_FIELDS) {
            require(peek() == JsonToken.NUMBER)
            val raw = nextString()
            require(integerPattern.matches(raw))
            return raw.toLong().also { require(it <= MAX_REVISION) }
        }
        require(peek() == JsonToken.STRING)
        return nextString()
    }

    private fun Map<String, Any>.string(name: String) = getValue(name) as String

    private fun <T> readJson(bytes: ByteArray, read: (JsonReader) -> T): T {
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        return JsonReader(StringReader(text)).use {
            it.strictness = Strictness.STRICT
            val result = read(it)
            require(it.peek() == JsonToken.END_DOCUMENT)
            result
        }
    }

    private fun utc(value: String): Long {
        require(utcPattern.matches(value))
        val format = if (value.length == 20) "yyyy-MM-dd'T'HH:mm:ss'Z'" else "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
        val parser = SimpleDateFormat(format, Locale.ROOT).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date = parser.parse(value) ?: error("date")
        require(parser.format(date) == value)
        return date.time
    }

    private fun decode(text: String, maxBytes: Int): ByteArray {
        val upperChars = (maxBytes * 4 + 2) / 3
        require(text.length in 2..upperChars && base64UrlPattern.matches(text))
        // Okio is already shipped via the app's OkHttp dependency and works on API 24.
        val bytes = text.decodeBase64() ?: error("base64url")
        require(bytes.size <= maxBytes && bytes.base64Url().trimEnd('=') == text)
        return bytes.toByteArray()
    }

    private fun derEncodeSignature(raw: ByteArray): ByteArray {
        fun integer(offset: Int): ByteArray {
            var i = offset
            val end = offset + 32
            while (i < end - 1 && raw[i] == 0.toByte()) i++
            val bytes = raw.copyOfRange(i, end)
            val value = if (bytes[0] < 0) byteArrayOf(0) + bytes else bytes
            return byteArrayOf(2, value.size.toByte()) + value
        }
        val pair = integer(0) + integer(32)
        return byteArrayOf(48, pair.size.toByte()) + pair
    }

    companion object {
        const val MAX_ENVELOPE_BYTES = 66_000
        const val MAX_REVISION = 9_007_199_254_740_991L
        private const val MAX_PAYLOAD_BYTES = 49_152
        private const val DAY = 86_400_000L
        private val ENVELOPE_FIELDS = setOf("schemaVersion", "keyId", "payload", "signature")
        private val PAYLOAD_FIELDS = setOf("schemaVersion", "revision", "issuedAt", "expiresAt", "rules")
        private val RULE_FIELDS = setOf("id", "sceneId", "priority", "startsAt", "endsAt")
        private val OPTIONAL_FIELDS = setOf("country", "region", "city", "light", "dark", "effect", "intensity", "weather", "asset")
        private val INTEGER_FIELDS = setOf("schemaVersion", "revision", "priority", "intensity")
        private val BUILT_IN_SCENES = setOf("nora", "yalda", "nowruz", "new-year", "spring", "summer",
            "autumn", "winter", "sanandaj", "rasht", "tehran", "isfahan", "shiraz",
            "tabriz", "caspian", "gulf", "desert")
        private val p256Order = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)
        private val keyIdPattern = Regex("[a-z0-9-]{1,32}")
        private val ruleIdPattern = Regex("[a-z][a-z0-9-]{0,47}")
        private val countryPattern = Regex("[A-Z]{2}")
        private val scopePattern = Regex("[a-z0-9-]{1,40}")
        private val base64UrlPattern = Regex("[A-Za-z0-9_-]+")
        private val integerPattern = Regex("(0|[1-9][0-9]{0,15})")
        private val utcPattern = Regex("20[0-9]{2}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{3})?Z")
    }
}
