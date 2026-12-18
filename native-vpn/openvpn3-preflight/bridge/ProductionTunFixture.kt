package com.v2ray.ang.ui.main

import android.net.VpnService

// CI-only stand-ins for unrelated app profile helpers. Only fixed synthetic addresses are admitted.
internal enum class Failure { ENGINE, PERMISSION }
internal class TunnelFailure(failure: Failure) : IllegalStateException(failure.name)
internal fun checkProfile(ok: Boolean, message: String) { require(ok) { message } }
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

    override fun close() { callbacks?.stopHandle?.requestStop() }
}
