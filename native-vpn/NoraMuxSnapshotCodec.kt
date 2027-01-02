package com.v2ray.ang.ui.main

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader

/** Bounded versioned private journal. Any unexpected format is a blocking corrupt snapshot, not missing. */
internal object NoraMuxSnapshotCodec {
    private const val MAX_IDS = 20_000
    private const val MAX_VALUE = 128
    private const val MAX_CHARS = 4 * 1024 * 1024
    private val idPattern = Regex("[A-Za-z0-9._-]{1,128}")

    fun encode(snapshot: NoraMuxMigrationStore.Snapshot.Existing): String? {
        val ids = snapshot.ids
        val legacy = snapshot.legacy
        if (ids.size > MAX_IDS || ids.distinct().size != ids.size ||
            ids.any { !idPattern.matches(it) } ||
            listOf(legacy.tcp, legacy.udp, legacy.udp443).any { it != null && it.length > MAX_VALUE }) return null
        val fields = JsonObject().apply {
            addProperty("enabled", legacy.enabled)
            for ((key, value) in listOf("tcp" to legacy.tcp, "udp" to legacy.udp, "udp443" to legacy.udp443)) {
                if (value == null) add(key, JsonNull.INSTANCE) else addProperty(key, value)
            }
        }
        val value = JsonObject().apply {
            addProperty("version", 1)
            add("ids", JsonArray().apply { ids.forEach { add(it) } })
            add("legacy", fields)
        }.toString()
        return value.takeIf { it.length <= MAX_CHARS }
    }

    fun decode(raw: String?): NoraMuxMigrationStore.Snapshot {
        if (raw == null) return NoraMuxMigrationStore.Snapshot.Missing
        val corrupt = NoraMuxMigrationStore.Snapshot.Corrupt
        if (raw.isEmpty() || raw.length > MAX_CHARS) return corrupt
        return try {
            JsonReader(StringReader(raw)).use { r ->
                // The journal is written only by encode(), in this schema order.
                // Strict streaming rejects duplicate/missing/unknown fields, coercions and trailing JSON.
                r.strictness = Strictness.STRICT
                fun key(expected: String) { require(r.nextName() == expected) }
                fun nullableValue(expected: String): String? {
                    key(expected)
                    if (r.peek() == JsonToken.NULL) { r.nextNull(); return null }
                    require(r.peek() == JsonToken.STRING)
                    return r.nextString().also { require(it.length <= MAX_VALUE) }
                }
                r.beginObject()
                key("version")
                require(r.peek() == JsonToken.NUMBER && r.nextString() == "1")
                key("ids")
                r.beginArray()
                val ids = LinkedHashSet<String>()
                while (r.hasNext()) {
                    require(ids.size < MAX_IDS && r.peek() == JsonToken.STRING)
                    val id = r.nextString()
                    require(idPattern.matches(id) && ids.add(id))
                }
                r.endArray()
                key("legacy")
                r.beginObject()
                key("enabled")
                require(r.peek() == JsonToken.BOOLEAN)
                val enabled = r.nextBoolean()
                val legacy = NoraMuxProfileMigration.Legacy(enabled, nullableValue("tcp"),
                    nullableValue("udp"), nullableValue("udp443"))
                r.endObject()
                r.endObject()
                require(r.peek() == JsonToken.END_DOCUMENT)
                NoraMuxMigrationStore.Snapshot.Existing(ids.toList(), legacy)
            }
        } catch (_: Exception) { corrupt }
    }
}
