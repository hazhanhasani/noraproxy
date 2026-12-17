package com.v2ray.ang.ui.main

import android.os.ParcelFileDescriptor

/** Dormant app-side start/stop entry point; native runner must not return before its worker joins. */
internal class EmbeddedOpenVpnSession(private val tun: EmbeddedOpenTun) {
    internal class Callbacks(private val tun: EmbeddedOpenTun, private val token: EmbeddedOpenTunCallbacks.Token) {
        enum class Phase { STARTING, CONNECTED, STOPPING }
        @Volatile var phase = Phase.STARTING
            private set
        fun protect(fd: Int): Boolean = phase != Phase.STOPPING && tun.protectSocket(token, fd)
        fun establish(plan: EmbeddedOpenTunPlan): ParcelFileDescriptor? =
            if (phase == Phase.STOPPING) null else tun.establish(token, plan)

        /** Call only after an authenticated data-plane check, never on core startup alone. */
        @Synchronized fun onAuthenticatedData(): Boolean {
            if (phase != Phase.STARTING) return false
            phase = Phase.CONNECTED
            return true
        }

        @Synchronized fun requestStop() {
            if (phase == Phase.STOPPING) return
            phase = Phase.STOPPING
            tun.end(token)
        }
        fun isStopping(): Boolean = phase == Phase.STOPPING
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
