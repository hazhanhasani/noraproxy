package com.v2ray.ang.ui.main

import java.net.InetAddress

/** Diagnostic categories cross JNI as numbers, never as logs or profile strings. */
internal enum class OpenTunDiagnostic(val nativeCode: Int) { DNS(-8), ROUTE(-9), ESTABLISH(-10) }
internal class OpenTunRejected(val diagnostic: OpenTunDiagnostic, hint: String) : ProfileError(hint)
internal inline fun <T> diagnoseOpenTun(stage: OpenTunDiagnostic, build: () -> T): T = try {
    build()
} catch (e: OpenTunRejected) {
    throw e
} catch (_: IllegalArgumentException) {
    throw OpenTunRejected(stage, "OpenVPN tunnel options rejected")
}

/** Validated snapshot of the layer-3 tunnel configuration supplied by the core. */
internal class EmbeddedOpenTunPlan private constructor(
    val addresses: List<Prefix>, val routes: List<Prefix>, val excluded: List<Prefix>,
    val dns: List<String>, val searchDomains: List<String>, val mtu: Int?
) {
    internal data class Prefix(val address: String, val length: Int)

    companion object {
        private fun address(value: String): InetAddress {
            // isIp accepts numeric literals only; never perform DNS here.
            checkProfile('%' !in value && isIp(value), "آدرس دریافتی از OpenVPN معتبر نیست")
            val parsed = InetAddress.getByName(value)
            checkProfile(':' !in value || parsed.address.size == 16, "آدرس دریافتی از OpenVPN معتبر نیست")
            return parsed
        }

        private fun prefix(value: Prefix, network: Boolean): Prefix {
            val bytes = address(value.address).address
            checkProfile(value.length in 0..bytes.size * 8, "پیشوند مسیر OpenVPN معتبر نیست")
            if (network) {
                for (i in bytes.indices) {
                    val bits = (value.length - i * 8).coerceIn(0, 8)
                    bytes[i] = (bytes[i].toInt() and (0xff shl (8 - bits))).toByte()
                }
            }
            return Prefix(InetAddress.getByAddress(bytes).hostAddress!!, value.length)
        }

        fun validate(
            addresses: List<Prefix>, routes: List<Prefix>, excluded: List<Prefix>,
            dns: List<String>, searchDomains: List<String>, mtu: Int?
        ): EmbeddedOpenTunPlan {
            val includes = diagnoseOpenTun(OpenTunDiagnostic.ROUTE) {
                checkProfile(addresses.size in 1..32 && routes.size <= 256 && excluded.size <= 256,
                    "تعداد تنظیمات تونل OpenVPN معتبر نیست")
                routes.map { prefix(it, network = true) }.distinct()
            }
            val exclusions = diagnoseOpenTun(OpenTunDiagnostic.ROUTE) {
                excluded.map { prefix(it, network = true) }.distinct().also { result ->
                    checkProfile(includes.none { it in result }, "مسیرهای OpenVPN با هم تداخل دارند")
                }
            }
            val interfaces = diagnoseOpenTun(OpenTunDiagnostic.ROUTE) {
                addresses.map { prefix(it, network = false) }.distinct()
            }
            val servers = diagnoseOpenTun(OpenTunDiagnostic.DNS) {
                checkProfile(dns.size <= 16 && searchDomains.size <= 16, "تعداد تنظیمات DNS معتبر نیست")
                dns.map { address(it).hostAddress!! }.distinct()
            }
            val domains = diagnoseOpenTun(OpenTunDiagnostic.DNS) {
                searchDomains.map {
                    checkProfile(!isIp(it) && validHost(it), "دامنهٔ جست‌وجوی DNS معتبر نیست")
                    it.lowercase(java.util.Locale.ROOT).removeSuffix(".")
                }.distinct()
            }
            diagnoseOpenTun(OpenTunDiagnostic.ESTABLISH) {
                checkProfile(mtu == null || mtu in 576..65535, "MTU تونل OpenVPN معتبر نیست")
            }
            return EmbeddedOpenTunPlan(interfaces, includes, exclusions, servers, domains, mtu)
        }
    }
}

/** Serializes lifecycle changes with platform callbacks; tokens are opaque and single-use. */
internal class EmbeddedOpenTunCallbacks {
    internal class Token
    private var active: Token? = null
    private var socketProtected = false
    private var established = false

    @Synchronized fun begin(): Token? {
        if (active != null) return null
        return Token().also { active = it }
    }

    @Synchronized fun end(token: Token) {
        if (active !== token) return
        active = null
        socketProtected = false
        established = false
    }

    @Synchronized fun protect(token: Token, fd: Int, block: (Int) -> Boolean): Boolean {
        if (active !== token || fd < 0) return false
        val allowed = block(fd)
        if (allowed) socketProtected = true
        return allowed
    }

    @Synchronized fun <T : Any> establish(token: Token, block: () -> T): T? {
        if (active !== token || !socketProtected || established) return null
        return block().also { established = true }
    }
}

/** One bounded set of OpenVPN builder callbacks. Validate again before touching Android. */
internal class OpenTunOptions {
    private val addresses = mutableListOf<EmbeddedOpenTunPlan.Prefix>()
    private val routes = mutableListOf<EmbeddedOpenTunPlan.Prefix>()
    private val excluded = mutableListOf<EmbeddedOpenTunPlan.Prefix>()
    private val dns = mutableListOf<String>()
    private val domains = mutableListOf<String>()
    private var mtu: Int? = null
    private var valid = true

    private fun <T> MutableList<T>.appendBounded(value: T, limit: Int): Boolean =
        size < limit && add(value)

    // Numeric option identifiers correspond to the private JNI protocol in nora.cpp.
    fun add(kind: Int, text: String, number: Int): Boolean {
        valid = valid && text.length <= 253 && when (kind) {
            1 -> addresses.appendBounded(EmbeddedOpenTunPlan.Prefix(text, number), 32)
            2 -> routes.appendBounded(EmbeddedOpenTunPlan.Prefix(text, number), 256)
            3 -> excluded.appendBounded(EmbeddedOpenTunPlan.Prefix(text, number), 256)
            4 -> dns.appendBounded(text, 16)
            5 -> domains.appendBounded(text, 16)
            6 -> { mtu = number; true }
            7 -> { dns.clear(); domains.clear(); true }
            else -> false
        }
        return valid
    }

    fun plan(): EmbeddedOpenTunPlan {
        diagnoseOpenTun(OpenTunDiagnostic.ROUTE) {
            checkProfile(valid && routes.isNotEmpty(), "مسیر معتبر برای تونل OpenVPN دریافت نشد")
        }
        diagnoseOpenTun(OpenTunDiagnostic.DNS) {
            checkProfile(routes.none { it.length == 0 } || dns.isNotEmpty(),
                "برای تونل کامل OpenVPN سرور DNS تعیین کنید")
        }
        return EmbeddedOpenTunPlan.validate(addresses, routes, excluded, dns, domains, mtu)
    }
}
