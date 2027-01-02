package com.v2ray.ang.ui.main

/** Explicit outcomes; a review case is never a license to silently alter legacy routing. */
internal object NoraMuxMigrationPolicy {
    enum class Reason { UDP_BYPASS, UDP443_WITHOUT_POOL, INVALID_LEGACY }
    sealed interface Decision {
        data object Keep : Decision
        data object Off : Decision
        data class Mapped(val tcp: Int, val udp: Int, val udp443: String, val tcpReuse: Int, val udpReuse: Int) : Decision
        data class Xdrive(val tcp: Int, val udp: Int, val udp443: String) : Decision
        data class Review(val reason: Reason) : Decision
    }

    fun decide(
        enabled: Boolean, tcp: String?, udp: String?, udp443: String?,
        protocol: String, transport: String, vision: Boolean, explicit: Boolean,
    ): Decision {
        if (explicit || protocol.uppercase() !in setOf("VLESS", "VMESS")) return Decision.Keep
        val network = transport.lowercase()
        if (network == "xhttp") return Decision.Keep
        val tcpRaw = tcp ?: "8"
        val udpRaw = udp ?: "8"
        val quic = udp443 ?: "reject"
        val invalid = Decision.Review(Reason.INVALID_LEGACY)

        // Old XDrive forced Mux irrespective of the global switch. Its new core
        // changes reuse internally; keep it distinct from exact migration.
        if (network == "xdrive") {
            val t = tcpRaw.trim().toIntOrNull()?.takeIf { it > 0 } ?: 8
            val u = udpRaw.trim().toIntOrNull()?.takeIf { it >= 0 } ?: 8
            if (t > Short.MAX_VALUE || u > Short.MAX_VALUE) return invalid
            val q = quic.takeIf { it.isNotBlank() && it != "skip" } ?: "reject"
            if (q !in setOf("reject", "allow")) return invalid
            return Decision.Xdrive(t.coerceAtLeast(128), u, q)
        }
        if (!enabled) return Decision.Keep

        // Legacy JSON fields were int16. Do not silently clamp an invalid saved value.
        val oldTcp = tcpRaw.toShortOrNull()?.toInt() ?: return invalid
        val oldUdp = udpRaw.toShortOrNull()?.toInt() ?: return invalid
        val q = quic.ifEmpty { "reject" }
        if (q !in setOf("reject", "allow", "skip")) return invalid
        val effectiveTcp = if (oldTcp < 0 || (vision && protocol.equals("VLESS", true))) 0
            else oldTcp.coerceAtLeast(128)

        // Legacy negative XUDP disabled its pool separately. New zero XUDP shares
        // a positive TCP pool; substituting zero would change routing behavior.
        if (oldUdp < 0 && effectiveTcp > 0) return Decision.Review(Reason.UDP_BYPASS)
        val effectiveUdp = oldUdp.coerceAtLeast(0)
        if (effectiveTcp == 0 && effectiveUdp == 0) {
            // The old outbound enforced UDP/443 reject even with disabled pools.
            // New NormalizeConfig returns nil when both pools are zero.
            return if (q == "reject") Decision.Review(Reason.UDP443_WITHOUT_POOL) else Decision.Off
        }
        return Decision.Mapped(effectiveTcp, effectiveUdp, q, 1024, 1024)
    }
}
