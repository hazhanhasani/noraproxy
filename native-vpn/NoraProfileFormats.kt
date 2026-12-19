package com.v2ray.ang.ui.main

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.io.encoding.Base64

/** Convert node lists only. Never reinterpret an entire routing/DNS policy as a proxy list. */
internal object NoraProfileFormats {
    private val base64Chars = Regex("[A-Za-z0-9+/_=-]+")
    private fun decode(s: String) = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    // Reject duplicate keys (including nested TLS fields) before Gson builds a map.
    private fun checkedJson(text: String): JsonObject {
        JsonReader(StringReader(text)).use { reader ->
            reader.setStrictness(Strictness.STRICT)
            fun visit(depth: Int) {
                require(depth <= 12)
                when (reader.peek()) {
                    JsonToken.BEGIN_OBJECT -> {
                        val names = mutableSetOf<String>()
                        reader.beginObject()
                        while (reader.hasNext()) {
                            require(names.add(reader.nextName()))
                            visit(depth + 1)
                        }
                        reader.endObject()
                    }
                    JsonToken.BEGIN_ARRAY -> {
                        reader.beginArray()
                        while (reader.hasNext()) visit(depth + 1)
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            visit(0)
            require(reader.peek() == JsonToken.END_DOCUMENT)
        }
        return JsonParser.parseString(text).asJsonObject
    }

    fun panelConfigs(text: String): List<Pair<String, String?>> {
        val records = checkedJson(text).getAsJsonObject("data").getAsJsonArray("configs")
        require(records.size() in 1..500)
        return records.mapNotNull { item ->
            if (!item.isJsonObject) return@mapNotNull null
            val obj = item.asJsonObject
            fun field(key: String) = obj.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            val protocol = field("protocol")
            if (protocol !in setOf("wireguard", "amneziawg")) return@mapNotNull null
            val config = field("config")?.replace("\r\n", "\n")?.trim() ?: return@mapNotNull null
            if (protocol == "amneziawg" && TunnelProfiles.detect(config) != TunnelKind.AMNEZIA) return@mapNotNull null
            val title = field("remark")?.trim()?.takeIf { name ->
                name.length in 1..60 && "://" !in name && name.none { it.isISOControl() || it.category == CharCategory.FORMAT }
            }
            config to title
        }
    }

    fun unwrap(line: String): String {
        val wrapped = when {
            line.startsWith("hiddify://import/", true) -> line.drop("hiddify://import/".length)
            line.startsWith("hiddify://install-sub?", true) ||
                line.startsWith("v2rayng://install-sub?", true) -> {
                val url = line.substringAfter('?').split('&').singleOrNull { it.startsWith("url=") }
                    ?: return line
                url.drop(4)
            }
            else -> return line
        }
        val value = if (wrapped.startsWith("https%3A", true)) decode(wrapped) else wrapped
        return if (value.startsWith("https://", true)) value.substringBefore('#') else line
    }

    // One layer only, strict UTF-8. Encoded text never recursively triggers another import.
    fun decodeList(text: String): String? {
        if (text.length !in 8..65_536 || ':' in text) return null
        val compact = text.filterNot { it.isWhitespace() }
        if (!base64Chars.matches(compact)) return null
        return runCatching {
            val codec = if ('-' in compact || '_' in compact) Base64.UrlSafe else Base64.Default
            codec.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)
                .decode(compact).decodeToString(throwOnInvalidSequence = true).trim()
        }.getOrNull()?.takeIf { "://" in it }
    }

    private fun JsonObject.only(vararg allowed: String) {
        require(keySet().all { it in allowed })
    }
    private fun JsonObject.value(key: String): String? = get(key)?.let {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
        it.asString.also { s -> require(s.length <= 2048 && s.none { ch -> ch.isISOControl() }) }
    }
    private fun JsonObject.flag(key: String, fallback: Boolean = false): Boolean =
        get(key)?.let { require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean); it.asBoolean } ?: fallback
    private fun JsonObject.required(key: String) = requireNotNull(value(key)).also { require(it.isNotBlank()) }

    private fun node(obj: JsonObject, clash: Boolean): String {
        val type = obj.required("type")
        val name = if (clash) "name" else "tag"
        val portKey = if (clash) "port" else "server_port"
        val port = requireNotNull(obj.get(portKey)).asString.toInt()
        require(port in 1..65535)
        val rawHost = obj.required("server")
        val host = if (':' in rawHost && !rawHost.startsWith("[")) "[$rawHost]" else rawHost
        val endpoint = "$host:$port"
        require(URI("https://$endpoint").let { it.host == host && it.port == port })
        val label = encode(obj.value(name) ?: type)
        val common = arrayOf("type", name, "server", portKey)
        if (type == (if (clash) "ss" else "shadowsocks")) {
            val methodKey = if (clash) "cipher" else "method"
            obj.only(*common, methodKey, "password")
            val method = obj.required(methodKey)
            require(method.matches(Regex("[a-zA-Z0-9_-]+")))
            val auth = Base64.UrlSafe.encode((method + ":" + obj.required("password")).encodeToByteArray())
            return "ss://$auth@$endpoint#$label"
        }
        require(type in setOf("vless", "vmess", "trojan", "hysteria2"))
        val authKey = if (type == "vless" || type == "vmess") "uuid" else "password"
        val auth = encode(obj.required(authKey))
        val query = linkedMapOf<String, String>()
        if (type == "vless") query["encryption"] = "none"
        val vmessKeys = if (type != "vmess") emptyArray<String>() else
            if (clash) arrayOf("cipher", "alterId") else arrayOf("security", "alter_id")
        val tls: Boolean
        if (clash) {
            obj.only(*common, *vmessKeys, authKey, "tls", "servername", "sni", "skip-cert-verify", "network",
                "ws-opts", "grpc-opts", "flow", "client-fingerprint", "reality-opts")
            require(!obj.flag("skip-cert-verify"))
            tls = obj.flag("tls", type == "trojan" || type == "hysteria2")
            require(!obj.has("sni") || !obj.has("servername"))
            (obj.value("sni") ?: obj.value("servername"))?.let { query["sni"] = it }
            obj.value("client-fingerprint")?.let { query["fp"] = it }
            obj.getAsJsonObject("reality-opts")?.let {
                it.only("public-key", "short-id")
                query["pbk"] = it.required("public-key")
                it.value("short-id")?.let { id -> query["sid"] = id }
            }
        } else {
            obj.only(*common, *vmessKeys, authKey, "tls", "transport", "flow")
            val options = obj.getAsJsonObject("tls")
            tls = options?.flag("enabled", type == "hysteria2") ?: (type == "hysteria2")
            options?.let {
                it.only("enabled", "server_name", "insecure", "utls", "reality")
                require(!it.flag("insecure"))
                it.value("server_name")?.let { s -> query["sni"] = s }
                it.getAsJsonObject("utls")?.let { u ->
                    u.only("enabled", "fingerprint")
                    require(u.flag("enabled"))
                    query["fp"] = u.required("fingerprint")
                }
                it.getAsJsonObject("reality")?.let { r ->
                    r.only("enabled", "public_key", "short_id")
                    require(r.flag("enabled"))
                    query["pbk"] = r.required("public_key")
                    r.value("short_id")?.let { id -> query["sid"] = id }
                }
            }
        }
        require(tls || (type == "vless" && query.keys == setOf("encryption")) ||
            (type == "vmess" && query.isEmpty()))
        query["security"] = if ("pbk" in query) "reality" else if (tls) "tls" else "none"
        obj.value("flow")?.takeIf { it.isNotEmpty() }?.let {
            require(tls && type == "vless")
            query["flow"] = it
        }
        val transport = obj.getAsJsonObject("transport")
        val network = obj.value("network") ?: transport?.required("type") ?: "tcp"
        require(!obj.has("ws-opts") || network == "ws")
        require(!obj.has("grpc-opts") || network == "grpc")
        when (network) {
            "tcp" -> transport?.only("type")
            "ws" -> (transport ?: obj.getAsJsonObject("ws-opts"))?.let {
                it.only("type", "path", "headers")
                it.value("path")?.let { p -> query["path"] = p }
                it.getAsJsonObject("headers")?.let { h ->
                    h.only("Host")
                    query["host"] = h.required("Host")
                }
            }
            "grpc" -> (transport ?: obj.getAsJsonObject("grpc-opts"))?.let {
                val service = if (clash) "grpc-service-name" else "service_name"
                it.only("type", service)
                it.value(service)?.let { s -> query["serviceName"] = s }
            }
            else -> error("Unsupported transport")
        }
        if (type == "vmess") {
            require("pbk" !in query)
            val alterId = obj.get(if (clash) "alterId" else "alter_id")
            require(alterId == null || alterId.asString == "0")
            val method = obj.value(if (clash) "cipher" else "security") ?: "auto"
            require(method in setOf("auto", "aes-128-gcm", "chacha20-poly1305", "none", "zero"))
            val data = JsonObject().apply {
                addProperty("v", "2")
                addProperty("ps", obj.value(name) ?: type)
                addProperty("add", host.removeSurrounding("[", "]"))
                addProperty("port", port.toString())
                addProperty("id", obj.required("uuid"))
                addProperty("aid", "0")
                addProperty("scy", method)
                addProperty("net", network)
                addProperty("type", if (network == "grpc") "gun" else "none")
                addProperty("host", query["host"].orEmpty())
                addProperty("path", (query["serviceName"] ?: query["path"]).orEmpty())
                addProperty("tls", if (tls) "tls" else "")
                addProperty("sni", query["sni"].orEmpty())
                addProperty("fp", query["fp"].orEmpty())
                addProperty("insecure", "0")
            }
            return "vmess://" + Base64.Default.encode(data.toString().encodeToByteArray())
        }
        if (type == "hysteria2") {
            require(network == "tcp" && "pbk" !in query && "fp" !in query && !obj.has("transport") && !obj.has("network"))
            query["type"] = "hysteria"
        } else query["type"] = network
        val params = query.entries.joinToString("&") { (k, v) -> k + "=" + encode(v) }
        return "$type://$auth@$endpoint?$params#$label"
    }

    // A flat Clash provider list. Reject complex YAML instead of evaluating tags, aliases or rules.
    private fun flatClash(text: String): JsonObject {
        val rows = com.google.gson.JsonArray()
        var row: JsonObject? = null
        val lines = text.lines()
        require(lines.first().trim() == "proxies:")
        for (line in lines.drop(1)) {
            var field = line.trim()
            if (field.isBlank() || field.startsWith("#")) continue
            if (field.startsWith("- ")) {
                row = JsonObject()
                rows.add(row)
                field = field.drop(2).trim()
            } else require(line.startsWith(" "))
            val target = requireNotNull(row)
            val k = field.substringBefore(':')
            require((k == "alterId" || k.matches(Regex("[a-z_-]+"))) && !target.has(k))
            val v = field.substringAfter(':', "").trim()
            require(v.isNotEmpty() && v.first() !in "&*!{}[]|>" && " #" !in v)
            when {
                k in setOf("tls", "skip-cert-verify") -> target.addProperty(k, v.toBooleanStrict())
                v.startsWith('"') -> target.addProperty(k, JsonParser.parseString(v).asString)
                v.startsWith('\'') -> {
                    require(v.length >= 2 && v.endsWith('\''))
                    target.addProperty(k, v.drop(1).dropLast(1).replace("''", "'"))
                }
                else -> target.addProperty(k, v)
            }
        }
        return JsonObject().apply { add("proxies", rows) }
    }

    // Leave native Xray JSON (outbounds with "protocol") and share links to upstream.
    // An unsupported provider list fails before any replacement of the cached group.
    fun subscriptionBody(body: String): String? {
        val text = body.trim().removePrefix("\uFEFF").trimStart()
        if (text.startsWith("proxies:")) return convert(text)
        if (!text.startsWith("{") || text.length > 65_536) return body
        val root = try { JsonParser.parseString(text).asJsonObject } catch (_: Exception) { return body }
        if (root.has("proxies")) return convert(text)
        val rows = root.get("outbounds")?.takeIf { it.isJsonArray }?.asJsonArray ?: return body
        return if (rows.any { it.isJsonObject && it.asJsonObject.has("type") &&
                !it.asJsonObject.has("protocol") }) convert(text) else body
    }

    fun convert(text: String): String? = try {
        require(text.length <= 65_536)
        val root = if (text.startsWith("proxies:")) flatClash(text)
            else checkedJson(text)
        val clash = root.has("proxies")
        val field = if (clash) "proxies" else "outbounds"
        root.only(field)
        val rows = requireNotNull(root.getAsJsonArray(field))
        require(rows.size() in 1..512)
        rows.map { node(it.asJsonObject, clash) }.distinct().joinToString("\n")
            .also { require(it.length <= 65_536) }
    } catch (_: Exception) {
        null
    }
}
