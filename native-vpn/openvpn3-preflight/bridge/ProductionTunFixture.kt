package com.v2ray.ang.ui.main

import android.net.VpnService

// CI-only stand-ins for unrelated app profile helpers. Only fixed synthetic addresses are admitted.
internal enum class Failure { ENGINE, PERMISSION }
internal class TunnelFailure(failure: Failure) : IllegalStateException(failure.name)
internal fun checkProfile(ok: Boolean, message: String) { require(ok) { message } }
internal fun isIp(value: String): Boolean = value == "198.18.96.1" || value == "198.18.96.2"
internal fun validHost(value: String): Boolean = false

class ProductionTunFixture(service: VpnService) : AutoCloseable {
    private val adapter = EmbeddedOpenTun(service, restrictToOwnApp = true)
    private val token = checkNotNull(adapter.begin())

    fun protect(fd: Int): Boolean = adapter.protectSocket(token, fd)

    fun establish(ip: String, prefix: Int): Int {
        if (ip != "198.18.96.2" || prefix != 24) return -1
        val plan = EmbeddedOpenTunPlan.validate(
            listOf(EmbeddedOpenTunPlan.Prefix(ip, prefix)),
            listOf(EmbeddedOpenTunPlan.Prefix("198.18.96.1", 32)),
            emptyList(), emptyList(), emptyList(), null
        )
        return adapter.establish(token, plan)?.use { it.detachFd() } ?: -1
    }

    override fun close() { adapter.end(token) }
}
