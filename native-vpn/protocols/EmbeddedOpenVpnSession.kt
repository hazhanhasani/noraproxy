package com.v2ray.ang.ui.main

import android.os.ParcelFileDescriptor

/** Dormant app-side start/stop entry point; native runner must not return before its worker joins. */
internal class EmbeddedOpenVpnSession(private val tun: EmbeddedOpenTun) {
    internal class StopHandle(private val action: () -> Boolean) {
        fun requestStop(): Boolean = action()
    }

    internal class Callbacks(
        private val tun: EmbeddedOpenTun,
        private val token: EmbeddedOpenTunCallbacks.Token,
        private val signalCoreStop: () -> Unit,
        private val releaseOwner: () -> Unit
    ) {
        private var workerDone = false
        private var signalInFlight = false
        val stopHandle = StopHandle(::requestStop)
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

        private fun revoke() {
            phase = Phase.STOPPING
            tun.end(token)
        }

        private fun requestStop(): Boolean {
            synchronized(this) {
                if (workerDone || phase == Phase.STOPPING) return false
                revoke()
                signalInFlight = true
            }
            // The captured per-run signal must be nonblocking and must not wait for this worker.
            try {
                signalCoreStop()
            } finally {
                val release = synchronized(this) {
                    signalInFlight = false
                    workerDone
                }
                if (release) releaseOwner()
            }
            return true
        }

        fun finish() {
            val release = synchronized(this) {
                check(!workerDone)
                workerDone = true
                if (phase != Phase.STOPPING) revoke()
                !signalInFlight
            }
            if (release) releaseOwner()
        }

        fun isStopping(): Boolean = phase == Phase.STOPPING
    }

    private var running = false

    @Synchronized private fun acquire(signalCoreStop: () -> Unit): Callbacks? {
        if (running) return null
        val token = tun.begin() ?: return null
        running = true
        return Callbacks(tun, token, signalCoreStop, ::release)
    }

    @Synchronized private fun release() { running = false }

    fun <T : Any> run(signalCoreStop: () -> Unit, core: (Callbacks) -> T): T? {
        val callbacks = acquire(signalCoreStop) ?: return null
        try {
            return core(callbacks)
        } finally {
            callbacks.finish()
        }
    }
}
