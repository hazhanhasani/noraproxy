package com.v2ray.ang.ui.main

import android.net.VpnService

// CI-only stand-ins for unrelated app profile helpers. Only fixed synthetic addresses are admitted.
internal enum class Failure { ENGINE, PERMISSION }
internal class TunnelFailure(failure: Failure) : IllegalStateException(failure.name)
internal open class ProfileError(hint: String) : IllegalArgumentException(hint)
internal fun checkProfile(ok: Boolean, message: String) { if (!ok) throw ProfileError(message) }
internal fun isIp(value: String): Boolean = value == "198.18.96.1" || value == "198.18.96.2"
internal fun validHost(value: String): Boolean = false

class ProductionTunFixture(service: VpnService) : AutoCloseable {
    private val session = EmbeddedOpenVpnSession(EmbeddedOpenTun(service, restrictToOwnApp = true))
    @Volatile private var callbacks: EmbeddedOpenVpnSession.Callbacks? = null

    private var previousStop: EmbeddedOpenVpnSession.StopHandle? = null
    private val cancellationSignals = java.util.concurrent.atomic.AtomicInteger()

    fun run(stop: java.util.function.BooleanSupplier, core: java.util.function.IntSupplier): Int = session.run(
        signalCoreStop = { if (stop.asBoolean) cancellationSignals.incrementAndGet() }
    ) {
        cancellationSignals.set(0)
        check(previousStop?.requestStop() != true)
        check(cancellationSignals.get() == 0 && !it.isStopping())
        callbacks = it
        try {
            core.asInt
        } finally {
            callbacks = null
            previousStop = it.stopHandle
        }
    } ?: -1

    fun protect(fd: Int): Boolean = callbacks?.protect(fd) == true

    fun establish(ip: String, prefix: Int): Int {
        if (ip != "198.18.96.2" || prefix != 24) return -1
        val plan = EmbeddedOpenTunPlan.validate(
            listOf(EmbeddedOpenTunPlan.Prefix(ip, prefix)),
            listOf(EmbeddedOpenTunPlan.Prefix("198.18.96.1", 32)),
            emptyList(), emptyList(), emptyList(), null
        )
        return callbacks?.establish(plan)?.use { it.detachFd() } ?: -1
    }

    fun onAuthenticatedData(): Boolean = callbacks?.onAuthenticatedData() == true

    fun requestStop(): Boolean {
        val active = callbacks ?: return false
        val handle = active.stopHandle
        return handle.requestStop() && !handle.requestStop() &&
            active.isStopping() && cancellationSignals.get() == 1
    }

    // Exercise the product worker, JNI generation guard, profile evaluation,
    // socket protection, TUN plan, traffic counters and stop/join together.
    fun runEmbedded(ca: String, cert: String, key: String, probe: java.util.function.IntSupplier): Int {
        val client = OpenCore(session)
        val config = "client\ndev tun\nproto tcp-client\nremote 127.0.0.1 21194\nremote-cert-tls server\n" +
            "verify-x509-name nora-server name\ndata-ciphers AES-256-GCM\ncipher AES-256-GCM\n" +
            "route-nopull\nroute 198.18.96.1 255.255.255.255\n" +
            "<ca>\n$ca\n</ca>\n<cert>\n$cert\n</cert>\n<key>\n$key\n</key>\n"
        try {
            client.start(config, "", "", true, "")
            val deadline = android.os.SystemClock.elapsedRealtime() + 15000
            while (client.status() == 0 && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(25)
            val linked = client.status()
            if (linked !in 1..2) return 50 - linked
            val payload = probe.asInt
            if (payload != 0) return 100 + payload
            repeat(80) {
                if (client.status() == 2) return 0
                Thread.sleep(25)
            }
            return 60
        } finally { client.stopAndJoin() }
    }

    override fun close() { callbacks?.stopHandle?.requestStop() }
}
