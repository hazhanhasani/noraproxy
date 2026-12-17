package com.v2ray.ang.ui.main

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UserInfo
import java.io.Closeable
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine

internal class PinnedHost(private val expected: ByteArray) : HostKeyRepository {
    fun clear() = expected.fill(0)
    var mismatch = false
        private set
    override fun check(host: String, key: ByteArray): Int {
        mismatch = !MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(key))
        return if (mismatch) HostKeyRepository.CHANGED else HostKeyRepository.OK
    }
    override fun getHostKey() = emptyArray<HostKey>()
    override fun getHostKey(host: String?, type: String?) = getHostKey()
    override fun getKnownHostsRepositoryID() = "Nora"
    override fun add(hostkey: HostKey?, ui: UserInfo?) = throw UnsupportedOperationException()
    override fun remove(host: String?, type: String?) = throw UnsupportedOperationException()
    override fun remove(host: String?, type: String?, key: ByteArray?) = throw UnsupportedOperationException()
}

internal class SshSession(private val spec: SshSpec, private val protect: (Socket) -> Boolean) : Closeable {
    private val client = JSch()
    // Each reconnect gets fresh copies from the in-memory parsed profile. A session
    // must clear only its own working material, never the retry source.
    private val expectedPin = spec.pin.copyOf()
    private val sessionKey = spec.key?.copyOf()
    private val pinned = PinnedHost(expectedPin)
    private var session: Session? = null
    @Volatile private var socket: Socket? = null
    private val aborted = AtomicBoolean()
    val alive get() = session?.isConnected == true

    companion object {
        private fun loadKey(client: JSch, spec: SshSpec, material: ByteArray? = spec.key) {
            val key = material?.copyOf() ?: return
            val pass = spec.passphrase?.encodeToByteArray()
            try {
                client.addIdentity("Nora", key, null, pass)
                check(client.identityRepository.identities.single().isEncrypted.not())
            } catch (_: Exception) {
                throw ProfileError("کلید خصوصی SSH یا عبارت عبور آن معتبر نیست")
            } finally {
                key.fill(0)
                pass?.fill(0)
                material.fill(0)
            }
        }

        fun checkKey(spec: SshSpec) {
            val temp = JSch()
            try { loadKey(temp, spec) } finally { temp.removeAllIdentity() }
        }
    }

    // Called on the service IO dispatcher. Closing the transport unblocks JSch even
    // while the peer has accepted TCP but has not yet sent its identification.
    suspend fun open() = suspendCancellableCoroutine<Unit> { waiter ->
        waiter.invokeOnCancellation { abortTransport() }
        waiter.resumeWith(runCatching { connect() })
    }

    fun connect() {
        client.setHostKeyRepository(pinned)
        loadKey(client, spec, sessionKey)
        val ssh = client.getSession(spec.user, spec.host, spec.port)
        session = ssh
        ssh.setConfig("StrictHostKeyChecking", "yes")
        ssh.setConfig("PreferredAuthentications", if (sessionKey == null) "password" else "publickey")
        val password = spec.password?.encodeToByteArray()
        var protectDenied = false
        var transportReady = false
        try { if (password != null) ssh.setPassword(password) }
        finally { password?.fill(0) }
        ssh.setSocketFactory(object : SocketFactory {
            override fun createSocket(host: String, port: Int) = Socket().apply {
                socket = this
                if (aborted.get()) {
                    close()
                    throw java.io.IOException()
                }
                // Android creates the file descriptor lazily. Bind an ephemeral port
                // before VpnService.protect, and never connect an unprotected socket.
                bind(null)
                if (!protect(this)) {
                    protectDenied = true
                    close()
                    throw java.io.IOException()
                }
                if (aborted.get()) {
                    close()
                    throw java.io.IOException()
                }
                connect(InetSocketAddress(host, port), 12_000)
                transportReady = true
            }
            override fun getInputStream(socket: Socket) = socket.getInputStream()
            override fun getOutputStream(socket: Socket) = socket.getOutputStream()
        })
        ssh.serverAliveInterval = 20_000
        ssh.serverAliveCountMax = 3
        try {
            ssh.connect(15_000)
        } catch (e: JSchException) {
            throw TunnelFailure(when {
                pinned.mismatch -> Failure.HOST
                protectDenied -> Failure.PROTECT
                e.cause is java.net.UnknownHostException -> Failure.DNS
                e.cause is java.net.SocketTimeoutException -> Failure.TIMEOUT
                e.message?.contains("Auth fail", true) == true -> Failure.AUTH
                !transportReady -> Failure.UNREACHABLE
                e.cause is java.security.GeneralSecurityException -> Failure.SSH_CRYPTO
                e is com.jcraft.jsch.JSchAlgoNegoFailException -> Failure.SSH_CRYPTO
                else -> Failure.SSH_HANDSHAKE
            })
        }
        try {
            spec.local?.let { ssh.setPortForwardingL("127.0.0.1", it.listen, it.host, it.target) }
            spec.remote?.let { ssh.setPortForwardingR("127.0.0.1", it.listen, it.host, it.target) }
        } catch (_: JSchException) {
            throw TunnelFailure(Failure.FORWARD)
        }
    }

    fun channel(host: String, port: Int): ChannelDirectTCPIP {
        val ch = checkNotNull(session).openChannel("direct-tcpip") as ChannelDirectTCPIP
        ch.setHost(host)
        ch.setPort(port)
        ch.setOrgIPAddress("127.0.0.1")
        ch.setOrgPort(0)
        return ch
    }

    private fun abortTransport() {
        aborted.set(true)
        try { socket?.close() } catch (_: Exception) { }
    }

    override fun close() {
        abortTransport()
        try { session?.disconnect() } catch (_: Exception) { }
        try { client.removeAllIdentity() } catch (_: Exception) { }
        pinned.clear()
        expectedPin.fill(0)
        sessionKey?.fill(0)
    }
}
