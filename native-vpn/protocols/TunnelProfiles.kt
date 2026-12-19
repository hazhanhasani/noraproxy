package com.v2ray.ang.ui.main

import java.io.InputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import kotlin.io.encoding.Base64

internal enum class TunnelKind(val label: String, val extension: String, val available: Boolean = true) {
    SSH("SSH", "txt"),
    // Keep the stored identity and offline parser while the Android transport is paused.
    OPENVPN("OpenVPN", "ovpn", available = false),
    WIREGUARD("WireGuard", "conf"),
    AMNEZIA("AmneziaWG", "conf");

    companion object {
        // Filter display lines before building the history search index, not public release source.
        fun showReleaseLine(line: String): Boolean =
            entries.none { !it.available && line.contains(it.label, ignoreCase = true) }
    }
}
internal const val NATIVE_PROFILE_UNAVAILABLE = "این نوع کانفیگ فعلاً در دسترس نیست"

// Only these strings may be presented after a parsing error. Never propagate native exceptions.
internal open class ProfileError(val hint: String) : IllegalArgumentException(hint)
internal fun checkProfile(ok: Boolean, hint: String) {
    if (!ok) throw ProfileError(hint)
}

internal sealed class TunnelSpec(val kind: TunnelKind, val text: String) {
    final override fun toString() = kind.label
    open val identity: String get() = text
}

internal object TunnelProfiles {
    val awgFields = setOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4",
        "i1", "i2", "i3", "i4", "i5")
    const val LIMIT = 65_536
    fun read(input: InputStream): String {
        val bytes = ByteArray(LIMIT + 1)
        try {
            var n = 0
            while (n <= LIMIT) {
                val count = input.read(bytes, n, bytes.size - n)
                if (count < 0) break
                checkProfile(count > 0, "خواندن فایل ممکن نیست")
                n += count
            }
            checkProfile(n in 1..LIMIT, "فایل خالی یا بیش از ۶۴ کیلوبایت است")
            return bytes.decodeToString(0, n, throwOnInvalidSequence = true)
        } finally {
            bytes.fill(0)
        }
    }

    // Classify only standalone native profiles. In particular wireguard:// stays with Xray.
    fun detect(text: String): TunnelKind? {
        val first = text.lineSequence().map { it.trim().removePrefix("\uFEFF").trimStart() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith('#') && !it.startsWith(';') } ?: return null
        return when {
            first.startsWith("ssh://", true) -> TunnelKind.SSH
            first.substringBefore('#').trim().equals("[interface]", true) ->
                if (text.lineSequence().any { it.substringBefore('=').trim().lowercase() in awgFields })
                    TunnelKind.AMNEZIA else TunnelKind.WIREGUARD
            "://" in first || first.startsWith("{") || first.startsWith("proxies:") -> null
            text.lineSequence().any { it.trim() == "client" || it.trim().matches(Regex("remote[ \t]+.+")) } ->
                TunnelKind.OPENVPN
            else -> null
        }
    }

    fun parse(raw: String): TunnelSpec {
        checkProfile(raw.length in 1..LIMIT && raw.encodeToByteArray().size <= LIMIT, "حداکثر حجم مجاز ۶۴ کیلوبایت است")
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").trim()
        checkProfile(text.none { (it.isISOControl() && it !in "\n\t") || it == '\uFFFD' } &&
            text.count { it == '\n' } < 2048, "متن کانفیگ معتبر نیست")
        return try {
            when (detect(text)) {
                TunnelKind.SSH -> SshSpec.parse(text)
                TunnelKind.WIREGUARD -> WireSpec.parse(text)
                TunnelKind.AMNEZIA -> WireSpec.parse(text, true)
                TunnelKind.OPENVPN -> OpenSpec.parse(text)
                null -> throw ProfileError("نوع پروفایل شناخته نشد")
            }
        } catch (e: ProfileError) {
            throw e
        } catch (_: Exception) {
            throw ProfileError("ساختار کانفیگ، آدرس یا کلید معتبر نیست")
        }
    }
}

internal fun isIp(host: String): Boolean {
    if (':' in host) return host.matches(Regex("[0-9a-fA-F:]+")) &&
        runCatching { InetAddress.getByName(host) is Inet6Address }.getOrDefault(false)
    val fields = host.split('.')
    return fields.size == 4 && fields.all { it.matches(Regex("0|[1-9][0-9]{0,2}")) && it.toInt() < 256 }
}

internal fun validHost(host: String) = isIp(host) || (host.length in 1..253 &&
    host.any { it.isLetter() } && host.removeSuffix(".").split('.').all {
        it.matches(Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"))
    })

internal fun port(s: String) = s.toIntOrNull()?.takeIf { it in 1..65535 }
    ?: throw ProfileError("شماره پورت معتبر نیست")

internal class SshForward(val listen: Int, val host: String, val target: Int)
internal class SshSpec private constructor(
    text: String, val host: String, val port: Int, val user: String, val password: String?,
    val pin: ByteArray, val key: ByteArray?, val passphrase: String?, val dns: String,
    val local: SshForward?, val remote: SshForward?
) : TunnelSpec(TunnelKind.SSH, text) {
    override val identity get() = text.substringBefore('#')
    companion object {
        private fun decode(s: String) = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8").also {
            checkProfile(it.isNotBlank() && it.none { c -> c.isISOControl() || c == '\uFFFD' }, "کدگذاری SSH نامعتبر است")
        }

        private fun forward(value: String, local: Boolean): SshForward {
            val p = value.split(':')
            checkProfile(p.size == 3 && validHost(p[1]) && (local || p[1] == "127.0.0.1"),
                "قالب انتقال پورت نادرست است. مقصد انتقال راه دور باید 127.0.0.1 باشد")
            return SshForward(port(p[0]), p[1], port(p[2]))
        }

        fun parse(text: String): SshSpec {
            val uri = URI(text)
            val host = uri.host?.removeSurrounding("[", "]").orEmpty()
            checkProfile(uri.scheme.equals("ssh", true) && validHost(host) && uri.rawPath in listOf("", "/"),
                "آدرس سرور SSH معتبر نیست")
            val auth = uri.rawUserInfo.orEmpty().split(':', limit = 2)
            val fields = mutableMapOf<String, String>()
            uri.rawQuery?.split('&')?.forEach {
                val name = it.substringBefore('=')
                checkProfile(name in setOf("hostkey", "key", "passphrase", "dns", "local", "remote") &&
                    name !in fields && '=' in it, "گزینه ناشناخته یا تکراری در SSH")
                fields[name] = decode(it.substringAfter('='))
            }
            val pin = fields["hostkey"].orEmpty()
            checkProfile(pin.matches(Regex("SHA256:[A-Za-z0-9+/]{43}=?")),
                "اثر انگشت معتبر سرور را با hostkey=SHA256 وارد کنید")
            val fingerprint = Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(pin.drop(7))
            val key = fields["key"]?.let { Base64.Default.decode(it) }
            val password = auth.getOrNull(1)?.let(::decode)
            checkProfile((password != null) xor (key != null) && (key != null || "passphrase" !in fields),
                "یکی از رمز عبور یا کلید خصوصی SSH لازم است")
            if (key != null) {
                checkProfile(key.decodeToString().startsWith("-----BEGIN ") &&
                    "PRIVATE KEY-----" in key.decodeToString(), "کلید SSH معتبر نیست")
            }
            val dns = fields["dns"] ?: "1.1.1.1"
            checkProfile(isIp(dns), "نشانی DNS معتبر نیست")
            return SshSpec(text, host, if (uri.port == -1) 22 else port(uri.port.toString()),
                decode(auth.first()), password, fingerprint, key, fields["passphrase"], dns,
                fields["local"]?.let { forward(it, true) }, fields["remote"]?.let { forward(it, false) })
        }
    }
}

internal class WireSpec private constructor(kind: TunnelKind, text: String, val peerCount: Int, override val identity: String) :
    TunnelSpec(kind, text) {
    companion object {
        private fun key(raw: String) {
            val bytes = Base64.Default.decode(raw)
            checkProfile(bytes.size == 32 && bytes.any { it.toInt() != 0 } && Base64.Default.encode(bytes) == raw,
                "کلید WireGuard معتبر نیست")
        }

        private fun network(s: String): String {
            val address = s.substringBefore('/')
            val mask = s.substringAfter('/', "").toIntOrNull()
            checkProfile(isIp(address) && mask != null && mask in 0..(if (':' in address) 128 else 32),
                "نشانی یا طول پیشوند شبکه معتبر نیست")
            val bits = requireNotNull(mask)
            // AllowedIPs are routes: different spellings and host bits
            // within the same prefix must not assign it to two peers.
            val bytes = InetAddress.getByName(address).address
            val masked = bytes.mapIndexed { index, byte ->
                val keep = (bits - index * 8).coerceIn(0, 8)
                (byte.toInt() and 0xff) and ((0xff shl (8 - keep)) and 0xff)
            }
            return masked.joinToString(".") + "/" + bits
        }

        fun parse(text: String, amnezia: Boolean = false): WireSpec {
            val sections = mutableListOf<MutableMap<String, String>>()
            val publicKeys = mutableSetOf<String>()
            val routes = mutableSetOf<String>()
            for ((index, raw) in text.lines().withIndex()) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                val error = "گزینه نامعتبر، تکراری یا پشتیبانی‌نشده در خط " + (index + 1)
                if (line.startsWith('[')) {
                    checkProfile(line.equals(if (sections.isEmpty()) "[Interface]" else "[Peer]", true)
                        && sections.size <= 32, error)
                    sections.add(mutableMapOf())
                    continue
                }
                checkProfile(sections.isNotEmpty() && '=' in line, error)
                val section = sections.last()
                val name = line.substringBefore('=').trim().lowercase()
                val value = line.substringAfter('=').trim()
                checkProfile(value.isNotEmpty() && (name !in section || name in listOf("address", "dns", "allowedips")), error)
                val values = value.split(',').map { it.trim() }
                if (sections.size == 1) when (name) {
                    "privatekey" -> key(value)
                    "address" -> values.forEach(::network)
                    "dns" -> checkProfile(values.all(::validHost), error)
                    "mtu" -> checkProfile(value.toInt() in 576..65535, error)
                    "listenport" -> checkProfile(value.toInt() in 0..65535, error)
                    in TunnelProfiles.awgFields -> checkProfile(amnezia && value.length <= 2048, error)
                    else -> throw ProfileError(error)
                } else when (name) {
                    "publickey" -> {
                        key(value)
                        checkProfile(publicKeys.add(value), "کلید همتا تکراری است")
                    }
                    "presharedkey" -> key(value)
                    "persistentkeepalive" -> checkProfile(value.toInt() in 0..65535, error)
                    "allowedips" -> values.forEach {
                        checkProfile(routes.add(network(it)), "مسیر WireGuard تکراری است")
                    }
                    "endpoint" -> {
                        val uri = URI("wg://" + value)
                        checkProfile(uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                            uri.rawPath == "" && validHost(uri.host.orEmpty().removeSurrounding("[", "]")), error)
                        port(uri.port.toString())
                    }
                    else -> throw ProfileError(error)
                }
                section[name] = listOfNotNull(section[name], value).joinToString(",")
            }
            checkProfile(sections.size >= 2 && sections.first().keys.containsAll(listOf("address", "privatekey")) &&
                sections.drop(1).all { it.keys.containsAll(listOf("publickey", "endpoint", "allowedips")) },
                "آدرس و کلید رابط و کلید، مقصد و مسیر هر همتا لازم است")
            return WireSpec(if (amnezia) TunnelKind.AMNEZIA else TunnelKind.WIREGUARD, text, sections.size - 1, sections.joinToString("\n") { it.toSortedMap().toString() })
        }
    }
}
