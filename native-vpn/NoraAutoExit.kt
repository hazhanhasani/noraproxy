package com.v2ray.ang.ui.main

import java.io.Serializable
import java.net.InetAddress
import java.util.UUID
import java.io.StringReader
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

internal enum class NoraExitPhase { Measuring, Verified, Unverified }

/** Only a country and opaque connection identity cross IPC. Never store the observed IP. */
internal data class NoraExitSnapshot(
    val guid: String,
    val generation: String,
    val phase: NoraExitPhase,
    val country: String? = null
) : Serializable {
    fun verifiedCountry(activeGuid: String?): String? =
        country?.takeIf { activeGuid == guid && phase == NoraExitPhase.Verified }
}

internal fun noraVerifiedExitCountry(rawIp: String?, country: String?): String? {
    val code = NoraGeoIp.iso(country) ?: return null
    val text = rawIp?.trim()?.takeIf { it.length in 2..45 } ?: return null
    // Reject non-literals before getByName; this cannot trigger hostname DNS.
    if (':' in text) {
        if (!text.matches(Regex("[a-fA-F0-9:.]+"))) return null
    } else if (text.split('.').let { parts ->
        parts.size != 4 || parts.any { it.length !in 1..3 || it.any { c -> c !in '0'..'9' } ||
            it.toInt() !in 0..255 }
    }) return null
    val ip = runCatching { InetAddress.getByName(text) }.getOrNull() ?: return null
    return code.takeIf { NoraGeoIp.isPublic(ip) }
}

/** Interpret only the native, generation-bound HTTPS response. No IP crosses IPC. */
internal fun noraNativeExitCountry(body: String?): String? = runCatching {
    if (body == null || body.length !in 2..65536) return null
    val ips = mutableListOf<String>()
    val codes = mutableListOf<String>()
    JsonReader(StringReader(body)).use { reader ->
        reader.strictness = Strictness.STRICT
        fun stringOrNull(): String? = when (reader.peek()) {
            JsonToken.NULL -> { reader.nextNull(); null }
            JsonToken.STRING -> reader.nextString().trim().takeIf { it.isNotEmpty() }
            else -> error("invalid exit field")
        }
        fun code(value: String?, optionalName: Boolean = false) {
            if (value == null) return
            val normalized = NoraGeoIp.iso(value)
            if (normalized != null) codes.add(normalized)
            else if (!optionalName) error("invalid country code")
        }
        reader.beginObject()
        val seen = mutableSetOf<String>()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(seen.add(name))
            when (name) {
                "ip", "clientIp", "ip_addr", "query" -> stringOrNull()?.let { ips.add(it) }
                "country_code", "countryCode" -> code(stringOrNull())
                "country" -> code(stringOrNull(), optionalName = true)
                "location" -> if (reader.peek() == JsonToken.NULL) reader.nextNull() else {
                    reader.beginObject()
                    val nested = mutableSetOf<String>()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(nested.add(key))
                        if (key == "country_code") code(stringOrNull()) else reader.skipValue()
                    }
                    reader.endObject()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }
    val ip = ips.distinct().singleOrNull() ?: return null
    val country = codes.distinct().singleOrNull() ?: return null
    noraVerifiedExitCountry(ip, country)
}.getOrNull()

/** A daemon starts exactly one lookup per genuine start/reload; replay is read-only. */
internal class NoraAutoExitSession {
    private var current: NoraExitSnapshot? = null
    private var claimed = false

    @Synchronized fun begin(guid: String): NoraExitSnapshot {
        require(guid.isNotBlank())
        claimed = false
        return NoraExitSnapshot(guid, UUID.randomUUID().toString(), NoraExitPhase.Measuring)
            .also { current = it }
    }

    @Synchronized fun snapshot(): NoraExitSnapshot? = current

    @Synchronized fun claim(ticket: NoraExitSnapshot): Boolean {
        if (claimed || current != ticket || ticket.phase != NoraExitPhase.Measuring) return false
        claimed = true
        return true
    }

    @Synchronized fun complete(
        ticket: NoraExitSnapshot, rawIp: String?, country: String?
    ): NoraExitSnapshot? = finish(ticket, noraVerifiedExitCountry(rawIp, country))

    @Synchronized fun completeNative(ticket: NoraExitSnapshot, body: String?): NoraExitSnapshot? =
        finish(ticket, noraNativeExitCountry(body))

    private fun finish(ticket: NoraExitSnapshot, verified: String?): NoraExitSnapshot? {
        if (!claimed || current != ticket || ticket.phase != NoraExitPhase.Measuring) return null
        return ticket.copy(
            phase = if (verified == null) NoraExitPhase.Unverified else NoraExitPhase.Verified,
            country = verified
        ).also { current = it }
    }

    @Synchronized fun clear() { current = null; claimed = false }
}

internal data class NoraExitUpdate(val snapshot: NoraExitSnapshot?) : Serializable
