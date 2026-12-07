package com.v2ray.ang.ui.main

internal data class NoraConnectionEvent(
    val atMillis: Long,
    val type: String,
    val countryCode: String,
    val transport: String
)

/** Local-only, bounded timeline. Never persists server names, GUIDs, URLs or profile payloads. */
internal class NoraConnectionHistory private constructor(
    private val events: MutableList<NoraConnectionEvent>
) {
    @Synchronized
    fun record(type: String, countryCode: String?, transport: String, atMillis: Long) {
        if (atMillis <= 0L || type !in EVENT_TYPES) return
        val safeCountry = countryCode?.takeIf { it.matches(Regex("[A-Z]{2}")) } ?: "UNKNOWN"
        val safeTransport = transport.takeIf { it in TRANSPORTS } ?: "unknown"
        val event = NoraConnectionEvent(atMillis, type, safeCountry, safeTransport)
        val last = events.lastOrNull()
        if (last != null && last.type == event.type && last.countryCode == event.countryCode &&
            last.transport == event.transport && atMillis >= last.atMillis &&
            atMillis - last.atMillis < DEDUPE_WINDOW_MS) return
        events += event
        if (events.size > MAX_EVENTS) events.subList(0, events.size - MAX_EVENTS).clear()
    }

    @Synchronized
    fun latest(limit: Int = 20): List<NoraConnectionEvent> =
        events.asReversed().take(limit.coerceIn(0, MAX_EVENTS))

    @Synchronized
    fun size(): Int = events.size

    @Synchronized
    fun clear() = events.clear()

    @Synchronized
    fun serialize(): String = "v1|" + events.joinToString(";") {
        "${it.atMillis},${it.type},${it.countryCode},${it.transport}"
    }

    companion object {
        const val MAX_EVENTS = 100
        private const val DEDUPE_WINDOW_MS = 5_000L
        private val EVENT_TYPES = setOf("connected", "disconnected", "route_changed", "network_changed", "failover")
        private val TRANSPORTS = setOf("wifi", "cellular", "ethernet", "unknown")

        fun empty() = NoraConnectionHistory(mutableListOf())

        fun restore(serialized: String?): NoraConnectionHistory {
            val result = empty()
            if (serialized.isNullOrBlank() || serialized.length > 20_000) return result
            if (!serialized.startsWith("v1|")) return result
            serialized.substringAfter("v1|").split(';').takeLast(MAX_EVENTS).forEach { row ->
                val fields = row.split(',')
                if (fields.size != 4) return@forEach
                val at = fields[0].toLongOrNull() ?: return@forEach
                val type = fields[1]
                val country = fields[2]
                val transport = fields[3]
                if (at > 0L && type in EVENT_TYPES &&
                    country.matches(Regex("[A-Z]{2}|UNKNOWN")) && transport in TRANSPORTS) {
                    result.events += NoraConnectionEvent(at, type, country, transport)
                }
            }
            return result
        }

        fun displayLabel(event: NoraConnectionEvent): String {
            val action = when (event.type) {
                "connected" -> "اتصال برقرار شد"
                "disconnected" -> "اتصال قطع شد"
                "route_changed" -> "مسیر تغییر کرد"
                "network_changed" -> "شبکه تغییر کرد"
                "failover" -> "بازیابی خودکار مسیر"
                else -> "رویداد اتصال"
            }
            val network = when (event.transport) {
                "wifi" -> "Wi-Fi"
                "cellular" -> "دیتای موبایل"
                "ethernet" -> "Ethernet"
                else -> "شبکه نامشخص"
            }
            val country = event.countryCode.takeUnless { it == "UNKNOWN" }?.let { " · $it" }.orEmpty()
            return "$action · $network$country"
        }
    }
}
