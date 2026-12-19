package com.v2ray.ang.ui.main

import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.v2ray.ang.service.TProxyService
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID
import kotlinx.coroutines.delay

internal interface AndroidEngine {
    suspend fun start()
    fun health(): Signal
    suspend fun stop()
}

internal class WireEngine(private val service: VpnService, private val spec: WireSpec) : AndroidEngine, Tunnel {
    private val backend = GoBackend(service)
    @Volatile private var observed = Tunnel.State.DOWN
    override fun getName() = "NoraWG"
    override fun onStateChange(newState: Tunnel.State) { observed = newState }

    override suspend fun start() {
        // Resolve before handing off: the library includes failed DNS names in its own warnings.
        val numeric = spec.text.lines().joinToString("\n") { line ->
            if (!line.substringBefore('=').trim().equals("Endpoint", true)) line else {
                val endpoint = line.substringAfter('=').substringBefore('#').trim()
                val host = endpoint.substringBeforeLast(':').removeSurrounding("[", "]")
                val ip = InetAddress.getByName(host).hostAddress ?: throw TunnelFailure(Failure.DNS)
                val literal = if (':' in ip) "[$ip]" else ip
                "Endpoint = " + literal + ":" + endpoint.substringAfterLast(':')
            }
        }
        try {
            backend.setState(this, Tunnel.State.UP, Config.parse(numeric.byteInputStream()))
        } catch (e: BackendException) {
            throw TunnelFailure(when (e.reason) {
                BackendException.Reason.VPN_NOT_AUTHORIZED -> Failure.PERMISSION
                BackendException.Reason.DNS_RESOLUTION_FAILURE -> Failure.DNS
                else -> Failure.ENGINE
            })
        }
    }

    override fun health(): Signal {
        if (observed != Tunnel.State.UP || backend.getState(this) != Tunnel.State.UP) return Signal.DOWN
        val stats = backend.getStatistics(this)
        return Recovery.wireSignal(stats.peers().map {
            stats.peer(it)?.latestHandshakeEpochMillis() ?: 0L
        }, spec.peerCount, System.currentTimeMillis())
    }

    override suspend fun stop() {
        if (backend.setState(this, Tunnel.State.DOWN, null) != Tunnel.State.DOWN) throw TunnelFailure(Failure.STOP)
    }
}

internal class AwgEngine(private val service: VpnService, private val spec: WireSpec) : AndroidEngine, org.amnezia.awg.backend.Tunnel {
    private val backend = org.amnezia.awg.backend.GoBackend(service)
    @Volatile private var observed = org.amnezia.awg.backend.Tunnel.State.DOWN
    override fun getName() = "NoraAWG"
    override fun onStateChange(newState: org.amnezia.awg.backend.Tunnel.State) { observed = newState }

    override suspend fun start() {
        // Resolve before handing off: the library includes failed DNS names in its own warnings.
        val numeric = spec.text.lines().joinToString("\n") { line ->
            if (!line.substringBefore('=').trim().equals("Endpoint", true)) line else {
                val endpoint = line.substringAfter('=').substringBefore('#').trim()
                val host = endpoint.substringBeforeLast(':').removeSurrounding("[", "]")
                val ip = InetAddress.getByName(host).hostAddress ?: throw TunnelFailure(Failure.DNS)
                val literal = if (':' in ip) "[$ip]" else ip
                "Endpoint = " + literal + ":" + endpoint.substringAfterLast(':')
            }
        }
        try {
            backend.setState(this, org.amnezia.awg.backend.Tunnel.State.UP, org.amnezia.awg.config.Config.parse(numeric.byteInputStream()))
        } catch (e: org.amnezia.awg.backend.BackendException) {
            throw TunnelFailure(when (e.reason) {
                org.amnezia.awg.backend.BackendException.Reason.VPN_NOT_AUTHORIZED -> Failure.PERMISSION
                org.amnezia.awg.backend.BackendException.Reason.DNS_RESOLUTION_FAILURE -> Failure.DNS
                else -> Failure.ENGINE
            })
        }
    }

    override fun health(): Signal {
        if (observed != org.amnezia.awg.backend.Tunnel.State.UP || backend.getState(this) != org.amnezia.awg.backend.Tunnel.State.UP) return Signal.DOWN
        val stats = backend.getStatistics(this)
        return Recovery.wireSignal(stats.peers().map {
            stats.peer(it)?.latestHandshakeEpochMillis() ?: 0L
        }, spec.peerCount, System.currentTimeMillis())
    }

    override suspend fun stop() {
        if (backend.setState(this, org.amnezia.awg.backend.Tunnel.State.DOWN, null) != org.amnezia.awg.backend.Tunnel.State.DOWN) throw TunnelFailure(Failure.STOP)
    }
}

internal class SshEngine(private val vpn: VpnService, private val spec: SshSpec) : AndroidEngine {
    private val session = SshSession(spec) { vpn.protect(it) }
    private var tun: ParcelFileDescriptor? = null
    private var bridge: SshBridge? = null
    private var config: File? = null
    private var started = false

    override suspend fun start() {
        session.open()
        val proxy = SshBridge(session, spec.dns).also { bridge = it }
        proxy.start()
        val fd = vpn.Builder().setSession("Nora SSH").setMtu(1500)
            .addAddress("10.111.0.2", 30).addAddress("fd71:6e6f:7261::2", 126)
            .addRoute("0.0.0.0", 0).addRoute("::", 0).addDnsServer(spec.dns)
            .establish() ?: throw TunnelFailure(Failure.PERMISSION)
        tun = fd
        // The only credential here is a fresh loopback capability. No SSH or profile secrets go to HEV.
        val path = File(vpn.cacheDir, "nora-hev-" + UUID.randomUUID())
        config = path
        path.writeText("""
            tunnel:
              mtu: 1500
              ipv4: 10.111.0.2
              ipv6: 'fd71:6e6f:7261::2'
            socks5:
              address: 127.0.0.1
              port: ${proxy.port}
              username: 'nora'
              password: '${proxy.token}'
              udp: 'tcp'
            misc:
              log-level: error
              tcp-read-write-timeout: 300000
              udp-read-write-timeout: 60000
        """.trimIndent() + "\n")
        started = TProxyService.beginNoraBridge(path.absolutePath, fd.fd)
        if (!started) throw TunnelFailure(Failure.ENGINE)
        delay(300)
        // A DNS response must have traversed our authenticated local bridge, not the physical network.
        val dns = InetAddress.getByName(spec.dns)
        val query = sshDnsProbePacket(java.security.SecureRandom().nextInt(65_536))
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 6500
                socket.connect(dns, 53)
                socket.send(DatagramPacket(query, query.size))
                val reply = DatagramPacket(ByteArray(4096), 4096)
                socket.receive(reply)
                check(reply.length >= 12 && reply.data[0] == query[0] && reply.data[1] == query[1] &&
                    reply.data[2].toInt() and 128 != 0 && reply.data[3].toInt() and 15 == 0 && proxy.replies.get() > 0)
            }
        } catch (_: Exception) { throw TunnelFailure(Failure.DNS) }
        path.delete()
    }

    override fun health() = if (started && tun?.fileDescriptor?.valid() == true &&
        TProxyService.noraBridgeRunning() && bridge?.alive == true) Signal.HEALTHY else Signal.DOWN

    override suspend fun stop() {
        try {
            if (started && !TProxyService.endNoraBridge()) throw TunnelFailure(Failure.STOP)
        } finally {
            started = false
            bridge?.close()
            session.close()
            config?.delete()
            tun?.close()
            tun = null
        }
    }
}

/** A complete recursive A-record query used to prove DNS traverses the SSH bridge. */
internal fun sshDnsProbePacket(id: Int): ByteArray {
    require(id in 0..65_535)
    val question = byteArrayOf(7) + "example".encodeToByteArray() +
        byteArrayOf(3) + "com".encodeToByteArray() + byteArrayOf(0, 0, 1, 0, 1)
    val header = ByteArray(12).apply {
        this[0] = (id ushr 8).toByte()
        this[1] = id.toByte()
        this[2] = 1 // recursion desired
        this[5] = 1 // one question
    }
    return header + question
}
