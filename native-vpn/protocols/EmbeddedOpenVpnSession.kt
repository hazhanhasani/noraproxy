package com.v2ray.ang.ui.main

import android.os.ParcelFileDescriptor

/** Dormant app-side start/stop entry point; native runner must not return before its worker joins. */
internal class EmbeddedOpenVpnSession(private val tun: EmbeddedOpenTun) {
    internal class Callbacks(private val tun: EmbeddedOpenTun, private val token: EmbeddedOpenTunCallbacks.Token) {
        @Volatile private var stopping = false
        fun protect(fd: Int): Boolean = !stopping && tun.protectSocket(token, fd)
        fun establish(plan: EmbeddedOpenTunPlan): ParcelFileDescriptor? =
            if (stopping) null else tun.establish(token, plan)

        @Synchronized fun requestStop() {
            if (stopping) return
            stopping = true
            tun.end(token)
        }
        fun isStopping(): Boolean = stopping
    }

    private var running = false

    @Synchronized private fun acquire(): Callbacks? {
        if (running) return null
        val token = tun.begin() ?: return null
        running = true
        return Callbacks(tun, token)
    }

    @Synchronized private fun release() { running = false }

    fun <T : Any> run(core: (Callbacks) -> T): T? {
        val callbacks = acquire() ?: return null
        try {
            return core(callbacks)
        } finally {
            callbacks.requestStop()
            release()
        }
    }
}
