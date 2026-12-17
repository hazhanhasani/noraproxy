package com.v2ray.ang.ui.main

import android.net.VpnService
import androidx.annotation.Keep
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/** OpenVPN 3 runs in the VPN service, with no profile handoff or external storage. */
@Keep
internal class OpenEngine(service: VpnService, private val spec: OpenSpec) : AndroidEngine {
    private companion object { val ids = AtomicLong() }
    private val id = ids.incrementAndGet()
    private val tun = EmbeddedOpenTun(service)
    private val token = requireNotNull(tun.begin())
    private val addresses = mutableListOf<EmbeddedOpenTunPlan.Prefix>()
    private val routes = mutableListOf<EmbeddedOpenTunPlan.Prefix>()
    private val excluded = mutableListOf<EmbeddedOpenTunPlan.Prefix>()
    private val dns = mutableListOf<String>()
    private val domains = mutableListOf<String>()
    private var mtu: Int? = null
    @Volatile private var stopping = false
    @Volatile private var issue: Failure? = null
    @Volatile private var current = Signal.WAITING
    private var worker: Thread? = null

    private external fun runCore(id: Long, profile: ByteArray, user: ByteArray, password: ByteArray): Int
    private external fun stopCore(id: Long)
    private fun protect(fd: Int) = !stopping && tun.protectSocket(token, fd)
    private fun option(kind: Int, value: String, bits: Int): Boolean {
        if (stopping) return false
        when (kind) {
            0 -> { addresses.clear(); routes.clear(); excluded.clear(); dns.clear(); domains.clear(); mtu = null }
            1 -> mtu = bits
            2 -> addresses.add(EmbeddedOpenTunPlan.Prefix(value, bits))
            3 -> routes.add(EmbeddedOpenTunPlan.Prefix(value, bits))
            4 -> excluded.add(EmbeddedOpenTunPlan.Prefix(value, bits))
            5 -> dns.add(value)
            6 -> domains.add(value)
            else -> return false
        }
        return addresses.size <= 32 && routes.size <= 256 && excluded.size <= 256 && dns.size <= 16 && domains.size <= 16
    }
    private fun establish(): Int {
        if (stopping) return -1
        val plan = EmbeddedOpenTunPlan.validate(addresses, routes, excluded, dns, domains, mtu)
        return tun.establish(token, plan)?.use { it.detachFd() } ?: -1
    }
    private fun status(code: Int) {
        if (stopping || issue != null) return
        when (code) {
            1 -> current = Signal.HEALTHY
            2 -> issue = Failure.AUTH
            3 -> issue = Failure.TLS
            4 -> current = Signal.RECONNECTING
        }
    }
    override suspend fun start() {
        try { System.loadLibrary("noraopenvpn") }
        catch (_: LinkageError) { throw TunnelFailure(Failure.OPENVPN) }
        val lines = spec.engineText.lines().toMutableList()
        val auth = lines.indexOfFirst { it.trim() == "<auth-user-pass>" }
        val user = if (auth < 0) byteArrayOf() else lines[auth+1].encodeToByteArray()
        val pass = if (auth < 0) byteArrayOf() else lines[auth+2].encodeToByteArray()
        if (auth >= 0) {
            lines.subList(auth, auth+4).clear()
            lines.add("auth-user-pass")
        }
        val profile = lines.joinToString("\n").encodeToByteArray()
        worker = Thread({
            try {
                if (!stopping) {
                    val result = runCore(id, profile, user, pass)
                    if (!stopping && issue == null && current == Signal.WAITING)
                        issue = if (result == 2) Failure.AUTH else Failure.OPENVPN
                }
            } catch (_: LinkageError) { issue = Failure.OPENVPN }
            catch (_: Exception) { issue = Failure.ENGINE }
            finally {
                profile.fill(0); user.fill(0); pass.fill(0)
                current = Signal.DOWN
                tun.end(token)
            }
        }, "NoraOpenVPN").also { it.start() }
    }
    override fun health(): Signal {
        issue?.let { throw TunnelFailure(it) }
        return current
    }
    override suspend fun stop() {
        stopping = true
        tun.end(token)
        withTimeout(12000) {
            while (worker?.isAlive == true) {
                stopCore(id)
                delay(80)
            }
        }
    }
}
