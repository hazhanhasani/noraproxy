package com.v2ray.ang.ui.main

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.util.Utils
import java.io.File
import java.io.Serializable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** No IPs, DNS names, remarks or credentials cross the process boundary with these results. */
data class NoraEndpoint(
    val key: String,
    val country: String? = null,
    val dnsMs: Long? = null,
    val tcpMs: Long? = null,
    val ambiguous: Boolean = false
) : Serializable {
    companion object {
        fun key(profile: ProfileItem): String {
            val value = "${profile.configType.name}|${profile.server}|${profile.serverPort}"
            return MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).toHexString()
        }

        fun consensus(addresses: List<InetAddress>, lookup: (InetAddress) -> String?): String? {
            if (addresses.isEmpty()) return null
            val codes = addresses.map { if (NoraGeoIp.isPublic(it)) lookup(it) else null }
            return codes.distinct().singleOrNull()
        }

        fun tcpApplicable(profile: ProfileItem): Boolean = !profile.configType.isComplexType() &&
            profile.configType != EConfigType.HYSTERIA2 && profile.configType != EConfigType.WIREGUARD &&
            profile.configType != EConfigType.MASQUE &&
            profile.alpn?.split(',')?.all { it.trim().startsWith("h3") } != true
    }
}

/** One resolver per native batch. Resolution and connect share the same socket destination. */
internal class NoraEndpointSurvey(
    openDatabase: () -> NoraGeoIp?,
    private val lookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }
) {
    constructor(context: Context) : this(
        openDatabase = { NoraGeoIp.open(File(Utils.userAssetPath(context), AppConfig.GEOIP_DAT)) }
    )

    private val database by lazy(openDatabase)
    private data class Answer(val addresses: List<InetAddress>, val country: String?, val dnsMs: Long?)
    private val answers = ConcurrentHashMap<String, Answer>()
    private fun elapsed(start: Long) = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)

    private fun resolve(host: String): Answer {
        val literal = Utils.isPureIpAddress(host)
        val start = System.nanoTime()
        val addresses = try {
            lookup(host)
        } catch (_: Exception) { emptyList() }
        val dns = if (literal) null else if (addresses.isEmpty()) -1L else elapsed(start)
        val code = NoraEndpoint.consensus(addresses) { database?.country(it) }
        return Answer(addresses, code, dns)
    }

    suspend fun measure(profile: ProfileItem): NoraEndpoint? {
        if (profile.configType.isComplexType()) return null
        val host = profile.server?.trim()?.removeSurrounding("[", "]")?.takeIf {
            it.isNotBlank() && it.length <= 253 && '/' !in it && '@' !in it && '%' !in it
        } ?: return null
        currentCoroutineContext().ensureActive()
        val answer = answers.computeIfAbsent(host.lowercase(java.util.Locale.ROOT), ::resolve)
        currentCoroutineContext().ensureActive()
        val port = profile.serverPort?.toIntOrNull()?.takeIf { it in 1..65535 }
        val address = answer.addresses.firstOrNull()
        val tcp = if (port != null && address != null && NoraEndpoint.tcpApplicable(profile)) {
            val start = System.nanoTime()
            try {
                Socket().use { it.connect(InetSocketAddress(address, port), 1_000) }
                elapsed(start)
            } catch (_: Exception) { -1L }
        } else null
        return NoraEndpoint(NoraEndpoint.key(profile), answer.country, answer.dnsMs, tcp,
            answer.addresses.size > 1 && answer.country == null)
    }
}

/** Cache by GUID and endpoint, only for this process. A refresh can move exact matches to new IDs. */
internal object NoraMeasurements {
    private const val LIMIT = 4096
    private val cache = LinkedHashMap<String, NoraEndpoint>()

    @Synchronized fun commit(values: Map<String, NoraEndpoint>) {
        values.forEach { (id, value) ->
            cache.remove(id)
            cache[id] = value
            if (cache.size > LIMIT) cache.remove(cache.keys.first())
        }
    }

    @Synchronized fun rekey(oldIds: Set<String>, changed: Map<String, String>) {
        for (old in oldIds) {
            val value = cache.remove(old) ?: continue
            changed[old]?.let { cache[it] = value }
        }
    }

    fun read(id: String, profile: ProfileItem): NoraEndpoint? =
        synchronized(this) { cache[id] }?.takeIf { it.key == NoraEndpoint.key(profile) }

    @Synchronized fun clear() { cache.clear() }
}
