package com.v2ray.ang.ui.main

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Match exact subscription identity only; never transfer by name or address alone. */
internal object NoraMuxRefreshPolicy {
    data class Row(val json: String, val rawPayload: String?)
    sealed interface Result {
        data object Keep : Result
        data class Rewrite(val json: String) : Result
    }
    private val fields = setOf("muxEnabled", "muxMaxInnerConns", "muxXudpMaxInnerConns",
        "muxXudpProxyUDP443", "muxMaxReuseTimes", "muxXudpMaxReuseTimes", "noraLegacyMuxReview")
    private data class Key(val config: JsonObject, val rawPayload: String?)
    private data class Parsed(val identity: Key, val original: JsonObject, val localMux: JsonObject)

    private fun parse(row: Row): Parsed? {
        val profile = try { JsonParser.parseString(row.json).takeIf { it.isJsonObject }?.asJsonObject }
            catch (_: RuntimeException) { null } ?: return null
        val protocol = profile.get("configType")?.takeIf {
            it.isJsonPrimitive && it.asJsonPrimitive.isString
        }?.asString
        if (protocol !in setOf("VLESS", "VMESS")) return null
        val overrides = JsonObject()
        val key = profile.deepCopy()
        key.remove("addedTime")
        for (field in fields) {
            key.remove(field)?.takeUnless { it.isJsonNull }?.let { overrides.add(field, it) }
        }
        return Parsed(Key(key, row.rawPayload), profile, overrides)
    }

    private fun index(previous: List<Row>): Map<Key, List<JsonObject>> =
        previous.mapNotNull(::parse).groupBy({ it.identity }, { it.localMux })

    fun transfer(previous: List<Row>, incoming: Row): Result = transfer(index(previous), incoming)

    /** Build the exact identity index once for a whole subscription refresh. */
    fun transferBatch(previous: List<Row>, incoming: Map<String, Row>): Map<String, String> {
        val old = index(previous)
        return incoming.mapNotNull { (guid, row) ->
            (transfer(old, row) as? Result.Rewrite)?.let { guid to it.json }
        }.toMap()
    }

    private fun transfer(previous: Map<Key, List<JsonObject>>, incoming: Row): Result {
        val current = parse(incoming) ?: return Result.Keep
        if (current.localMux.size() != 0) return Result.Keep
        val options = previous[current.identity]?.distinct().orEmpty()
        if (options.isEmpty() || (options.size == 1 && options[0].size() == 0)) return Result.Keep
        if (options.size > 1) {
            // Different local choices on indistinguishable imported profiles:
            // don't silently attach one user's settings to another candidate.
            current.original.addProperty("noraLegacyMuxReview", "AMBIGUOUS_REFRESH")
        } else {
            for ((field, value) in options.single().entrySet()) current.original.add(field, value.deepCopy())
        }
        return Result.Rewrite(current.original.toString())
    }
}
