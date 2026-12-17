package com.v2ray.ang.ui.main

import java.net.InetAddress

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
            checkProfile(addresses.size in 1..32 && routes.size <= 256 && excluded.size <= 256 &&
                dns.size <= 16 && searchDomains.size <= 16, "تعداد تنظیمات تونل OpenVPN معتبر نیست")
            checkProfile(mtu == null || mtu in 576..65535, "MTU تونل OpenVPN معتبر نیست")
            val includes = routes.map { prefix(it, network = true) }.distinct()
            val exclusions = excluded.map { prefix(it, network = true) }.distinct()
            checkProfile(includes.none { it in exclusions }, "مسیرهای OpenVPN با هم تداخل دارند")
            return EmbeddedOpenTunPlan(
                addresses.map { prefix(it, network = false) }.distinct(), includes, exclusions,
                dns.map { address(it).hostAddress!! }.distinct(),
                searchDomains.map {
                    checkProfile(!isIp(it) && validHost(it), "دامنهٔ جست‌وجوی DNS معتبر نیست")
                    it.lowercase(java.util.Locale.ROOT).removeSuffix(".")
                }.distinct(),
                mtu
            )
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
