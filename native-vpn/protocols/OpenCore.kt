package com.v2ray.ang.ui.main

import java.util.concurrent.atomic.AtomicLong

/** A single-use OpenVPN worker. All JNI builder callbacks run on its connect thread. */
internal class OpenCore(private val session: EmbeddedOpenVpnSession) {
    companion object {
        private val next = AtomicLong()
        init { System.loadLibrary("noraopenvpn") }
    }

    private val id = next.incrementAndGet()
    private var options: OpenTunOptions? = null
    @Volatile private var callbacks: EmbeddedOpenVpnSession.Callbacks? = null
    @Volatile private var stopping = false
    @Volatile private var result: Int? = null
    private var worker: Thread? = null

    private external fun runNative(id: Long, config: ByteArray, user: ByteArray, password: ByteArray,
                                   certificate: Boolean, keyPassword: ByteArray): Int
    private external fun statusNative(id: Long): Int
    private external fun stopNative(id: Long)

    @Suppress("unused")
    private fun protectSocket(fd: Int) = !stopping && callbacks?.protect(fd) == true

    @Suppress("unused")
    private fun addOption(kind: Int, text: String, number: Int): Boolean {
        if (stopping) return false
        if (kind == 0) { options = OpenTunOptions(); return true }
        return options?.add(kind, text, number) == true
    }

    @Suppress("unused")
    private fun establishTun(): Int {
        if (stopping) return -1
        val builder = options ?: return -1
        options = null
        return try {
            callbacks?.establish(builder.plan())?.use { it.detachFd() } ?: OpenTunDiagnostic.ESTABLISH.nativeCode
        } catch (e: OpenTunRejected) {
            e.diagnostic.nativeCode
        }
    }

    fun start(config: String, user: String, password: String, certificate: Boolean, keyPassword: String) {
        check(worker == null && !stopping)
        worker = Thread({
            try {
                result = session.run({ stopNative(id) }) { active ->
                    callbacks = active
                    val bytes = config.toByteArray()
                    val login = user.toByteArray()
                    val secret = password.toByteArray()
                    val key = keyPassword.toByteArray()
                    try {
                        if (stopping) 0 else runNative(id, bytes, login, secret, certificate, key)
                    } finally {
                        bytes.fill(0)
                        login.fill(0)
                        secret.fill(0)
                        key.fill(0)
                        callbacks = null
                    }
                } ?: -4
            } catch (_: Exception) { result = -4 }
            catch (_: LinkageError) { result = -4 }
        }, "Nora-OpenVPN").also { it.start() }
    }

    fun status(): Int {
        result?.let { return if (it == 0) -1 else it }
        if (stopping) return -1
        val current = statusNative(id)
        if (current != 2) return current
        val active = callbacks ?: return -1
        return if (active.phase == EmbeddedOpenVpnSession.Callbacks.Phase.CONNECTED ||
            active.onAuthenticatedData()) 2 else -1
    }

    /** IO thread only. Do not release the service lease while the core owns its TUN. */
    fun stopAndJoin() {
        stopping = true
        val running = worker ?: return
        callbacks?.stopHandle?.requestStop()
        while (running.isAlive) {
            // Covers a request before the native generation has been registered.
            stopNative(id)
            running.join(100)
        }
    }
}
