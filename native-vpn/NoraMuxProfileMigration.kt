package com.v2ray.ang.ui.main

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Plans edits without mutating MMKV. Existing profile JSON is never rebuilt from a lossy schema. */
internal object NoraMuxProfileMigration {
    data class Legacy(val enabled: Boolean, val tcp: String?, val udp: String?, val udp443: String?)
    sealed interface Result {
        data object Keep : Result
        data object Invalid : Result
        data class Rewrite(val json: String, val review: NoraMuxMigrationPolicy.Reason?) : Result
    }
    private val muxFields = setOf("muxEnabled", "muxMaxInnerConns", "muxXudpMaxInnerConns",
        "muxXudpProxyUDP443", "muxMaxReuseTimes", "muxXudpMaxReuseTimes", "noraLegacyMuxReview")

    fun plan(raw: String, legacy: Legacy): Result {
        val profile = try { JsonParser.parseString(raw).takeIf { it.isJsonObject }?.asJsonObject }
            catch (_: RuntimeException) { null } ?: return Result.Invalid
        fun string(key: String): String? {
            val value = profile.get(key) ?: return null
            return value.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        }
        val protocol = string("configType") ?: return Result.Invalid
        if (protocol !in setOf("VLESS", "VMESS")) return Result.Keep
        if (muxFields.any { profile.has(it) && !profile.get(it).isJsonNull }) return Result.Keep
        for (field in listOf("network", "flow")) {
            if (profile.has(field) && !profile.get(field).isJsonNull && string(field) == null)
                return Result.Invalid
        }
        val decision = NoraMuxMigrationPolicy.decide(
            legacy.enabled, legacy.tcp, legacy.udp, legacy.udp443,
            protocol, string("network").orEmpty(), !string("flow").isNullOrEmpty(), false
        )
        when (decision) {
            NoraMuxMigrationPolicy.Decision.Keep -> return Result.Keep
            NoraMuxMigrationPolicy.Decision.Off -> profile.addProperty("muxEnabled", false)
            is NoraMuxMigrationPolicy.Decision.Mapped -> {
                putPools(profile, decision.tcp, decision.udp, decision.udp443)
                profile.addProperty("muxMaxReuseTimes", decision.tcpReuse)
                profile.addProperty("muxXudpMaxReuseTimes", decision.udpReuse)
            }
            is NoraMuxMigrationPolicy.Decision.Xdrive -> putPools(profile, decision.tcp, decision.udp, decision.udp443)
            is NoraMuxMigrationPolicy.Decision.Review -> {
                profile.addProperty("noraLegacyMuxReview", decision.reason.name)
                return Result.Rewrite(profile.toString(), decision.reason)
            }
        }
        return Result.Rewrite(profile.toString(), null)
    }

    private fun putPools(profile: JsonObject, tcp: Int, udp: Int, udp443: String) {
        profile.addProperty("muxEnabled", true)
        profile.addProperty("muxMaxInnerConns", tcp)
        profile.addProperty("muxXudpMaxInnerConns", udp)
        profile.addProperty("muxXudpProxyUDP443", udp443)
    }
}
