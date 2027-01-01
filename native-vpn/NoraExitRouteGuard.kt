package com.v2ray.ang.ui.main

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.util.Locale

/**
 * Conservative admission for automatic HTTPS diagnostics over the existing local proxy.
 * Never rewrite the user's rules or guess at geosite/regex/balancer matches.
 * Xray AsIs leaves CONNECT hostnames unresolved during routing; see
 * https://xtls.github.io/en/config/routing.html.
 */
internal object NoraExitRouteGuard {
    private val proxyProtocols = setOf("vless", "vmess", "trojan", "shadowsocks", "socks", "http", "wireguard", "hysteria2")

    private fun JsonObject.string(key: String) = get(key)?.let {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
        it.asString
    }
    private fun JsonObject.strings(key: String): List<String>? = get(key)?.let {
        require(it.isJsonArray)
        it.asJsonArray.map { e -> require(e.isJsonPrimitive && e.asJsonPrimitive.isString); e.asString }
    }

    /** null means cannot prove either match or nonmatch. */
    private fun domainMatch(pattern: String, host: String): Boolean? {
        val value = pattern.lowercase(Locale.ROOT)
        return when {
            value.startsWith("full:") -> host == value.removePrefix("full:")
            value.startsWith("domain:") -> value.removePrefix("domain:").let { host == it || host.endsWith(".$it") }
            ':' in value -> null
            else -> host.contains(value)
        }
    }

    /** Only exclude a rule if every explicitly bounded port/range excludes HTTPS. */
    private fun excludesHttpsPort(rule: JsonObject): Boolean {
        val raw = rule.get("port") ?: return false
        if (!raw.isJsonPrimitive || raw.asJsonPrimitive.isBoolean) return false
        val parts = raw.asString.split(',').map { token ->
            val bounds = token.split('-')
            if (bounds.size !in 1..2 || bounds.any { !it.matches(Regex("[0-9]{1,5}")) }) return false
            val first = bounds.first().toInt()
            val last = bounds.last().toInt()
            if (first !in 1..65535 || last !in first..65535) return false
            first..last
        }
        return parts.none { 443 in it }
    }

    fun permits(config: String, port: Int, url: String): Boolean = runCatching {
        if (port !in 1..65535) return false
        val uri = URI(url)
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (!uri.scheme.equals("https", true) || uri.userInfo != null || uri.fragment != null ||
            uri.port !in listOf(-1, 443) || !host.matches(Regex("[a-z0-9-]+(?:[.][a-z0-9-]+)+")) ||
            host.last().isDigit()) return false
        val json = JsonParser.parseString(config).asJsonObject
        val inbound = json.getAsJsonArray("inbounds").map { it.asJsonObject }.filter {
            it.get("port")?.let { p -> p.isJsonPrimitive && p.asJsonPrimitive.isNumber && p.asInt == port } == true
        }.singleOrNull() ?: return false
        val tag = inbound.string("tag")?.takeIf { it.isNotBlank() } ?: return false
        if (inbound.string("protocol") !in setOf("socks", "http", "mixed") ||
            inbound.string("listen") !in setOf("127.0.0.1", "0.0.0.0", null)) return false
        val outbounds = json.getAsJsonArray("outbounds").map { it.asJsonObject }
        val primary = outbounds.firstOrNull() ?: return false
        if (primary.string("tag") != "proxy" || primary.string("protocol") !in proxyProtocols ||
            outbounds.count { it.string("tag") == "proxy" } != 1) return false
        val routing = json.getAsJsonObject("routing") ?: return false
        if (!routing.string("script").isNullOrEmpty()) return false
        val strategy = routing.string("domainStrategy") ?: "AsIs"
        if (strategy !in setOf("AsIs", "IPIfNonMatch", "IPOnDemand")) return false
        for (element in routing.getAsJsonArray("rules") ?: return false) {
            val rule = element.asJsonObject
            val inboundTags = rule.strings("inboundTag")
            if (inboundTags != null && inboundTags.isNotEmpty() && tag !in inboundTags) continue
            val domains = rule.strings("domain")?.map { domainMatch(it, host) }
            if (!domains.isNullOrEmpty() && domains.all { it == false }) continue
            val network = rule.string("network")
            if (network == "udp") continue
            if (excludesHttpsPort(rule)) continue
            if (strategy == "AsIs" && !rule.strings("ip").isNullOrEmpty()) continue
            val proxy = rule.string("outboundTag") == "proxy" && rule.string("balancerTag").isNullOrEmpty()
            if (!proxy) return false
            // Only a provably matching earlier rule can make later direct rules irrelevant.
            val supported = setOf("type","ruleTag","outboundTag","inboundTag","domain","network")
            val definite = rule.keySet().all { it in supported } &&
                (domains.isNullOrEmpty() || domains.any { it == true }) &&
                (network == null || network == "tcp" || network == "tcp,udp" || network == "udp,tcp")
            if (definite) return true
        }
        true
    }.getOrDefault(false)
}
