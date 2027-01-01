package com.v2ray.ang.ui.main

import java.io.Serializable
import java.net.InetAddress
import java.util.UUID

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
    ): NoraExitSnapshot? {
        if (!claimed || current != ticket || ticket.phase != NoraExitPhase.Measuring) return null
        val verified = noraVerifiedExitCountry(rawIp, country)
        return ticket.copy(
            phase = if (verified == null) NoraExitPhase.Unverified else NoraExitPhase.Verified,
            country = verified
        ).also { current = it }
    }

    @Synchronized fun clear() { current = null; claimed = false }
}

internal data class NoraExitUpdate(val snapshot: NoraExitSnapshot?) : Serializable
