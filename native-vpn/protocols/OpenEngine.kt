package com.v2ray.ang.ui.main

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import de.blinkt.openvpn.api.IOpenVPNAPIService
import de.blinkt.openvpn.api.IOpenVPNStatusCallback
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

/** Only the verified F-Droid build may receive inline keys. No implicit service resolution. */
internal class OpenBinding(private val context: Context) : ServiceConnection, AutoCloseable {
    private val ready = CompletableDeferred<IOpenVPNAPIService>()
    private var bound = false
    @Volatile var lost = false
        private set

    companion object {
        const val PACKAGE = "de.blinkt.openvpn"
        private const val SIGNER = "4cd330fe6593e2e64b1e1fa383f0c6d73892184fc1cd1a909e71d558d862e212"
        @Suppress("DEPRECATION")
        private fun trusted(context: Context): Boolean = runCatching {
            val info = context.packageManager.getPackageInfo(PACKAGE,
                if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
            val cert = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
            info.versionCode >= 225 && cert?.singleOrNull()?.let { signature ->
                MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).toHexString() == SIGNER
            } == true
        }.getOrDefault(false)

        suspend fun permission(context: Context): Intent? = OpenBinding(context).use { binding ->
            val api = binding.open()
            val request = api.prepare(context.packageName) ?: api.prepareVPNService()
            if (request != null && request.component?.packageName != PACKAGE) throw TunnelFailure(Failure.OPENVPN)
            request
        }
    }

    suspend fun open(): IOpenVPNAPIService {
        if (!trusted(context)) throw TunnelFailure(Failure.OPENVPN)
        val intent = Intent("de.blinkt.openvpn.api.IOpenVPNAPIService")
            .setClassName(PACKAGE, PACKAGE + ".api.ExternalOpenVPNService")
        bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE)
        if (!bound) throw TunnelFailure(Failure.OPENVPN)
        val service = withTimeout(6000) { ready.await() }
        if (lost) throw TunnelFailure(Failure.OPENVPN)
        return service
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        if (trusted(context)) ready.complete(IOpenVPNAPIService.Stub.asInterface(binder))
        else ready.completeExceptionally(TunnelFailure(Failure.OPENVPN))
    }
    private fun bindingLost() {
        lost = true
        ready.completeExceptionally(TunnelFailure(Failure.OPENVPN))
    }

    override fun onNullBinding(name: ComponentName) = bindingLost()
    override fun onServiceDisconnected(name: ComponentName) = bindingLost()
    override fun onBindingDied(name: ComponentName) = bindingLost()
    override fun close() {
        if (bound) context.unbindService(this)
        bound = false
    }
}

internal class OpenEngine(context: Context, private val spec: OpenSpec) : AndroidEngine {
    private val binding = OpenBinding(context)
    private var api: IOpenVPNAPIService? = null
    private val initial = CompletableDeferred<Unit>()
    private val identified = CompletableDeferred<Unit>()
    private val stopped = CompletableDeferred<Unit>()
    @Volatile private var issue: Failure? = null
    @Volatile private var current = Signal.WAITING
    @Volatile private var starting = false
    @Volatile private var previous: String? = null
    @Volatile private var owned: String? = null
    @Volatile private var replaced = false

    // Ignore cached status on registration. Never consume free-form logs or propagate remote exceptions.
    private val callback = object : IOpenVPNStatusCallback.Stub() {
        @Synchronized override fun newStatus(uuid: String?, state: String?, message: String?, level: String?) {
            if (!initial.isCompleted) {
                previous = uuid
                if (level in setOf("LEVEL_CONNECTED", "LEVEL_CONNECTING_SERVER_REPLIED",
                        "LEVEL_CONNECTING_NO_SERVER_REPLY_YET", "LEVEL_VPNPAUSED", "LEVEL_WAITING_FOR_USER_INPUT"))
                    issue = Failure.BUSY
                initial.complete(Unit)
                return
            }
            if (!starting || replaced) return
            if (uuid.isNullOrBlank() || uuid == previous) return
            if (owned == null) {
                owned = uuid
                identified.complete(Unit)
            }
            if (owned != uuid) {
                replaced = true
                issue = Failure.BUSY
                return
            }
            when {
                level == "LEVEL_AUTH_FAILED" || state == "AUTH_FAILED" -> issue = Failure.AUTH
                state in setOf("TLS_ERROR", "VERIFY_ERROR") -> issue = Failure.TLS
                level == "LEVEL_CONNECTED" && state == "CONNECTED" -> current = Signal.HEALTHY
                level == "LEVEL_NOTCONNECTED" || state in setOf("NOPROCESS", "DISCONNECTED") -> {
                    current = Signal.DOWN
                    stopped.complete(Unit)
                }
                else -> current = Signal.RECONNECTING
            }
        }
    }

    override suspend fun start() {
        val remote = binding.open()
        api = remote
        remote.registerStatusCallback(callback)
        withTimeout(5000) { initial.await() }
        issue?.let { throw TunnelFailure(it) }
        // A temporary profile avoids adding a permanent copy to the other app's profile list.
        starting = true
        try {
            remote.startVPN(spec.engineText)
        } catch (_: android.os.RemoteException) {
            if (owned == null) starting = false
            throw TunnelFailure(Failure.OPENVPN)
        }
    }

    override fun health(): Signal {
        issue?.let { throw TunnelFailure(it) }
        if (binding.lost) throw TunnelFailure(Failure.STOP)
        return current
    }

    override suspend fun stop() {
        try {
            if (starting && !replaced && !stopped.isCompleted) {
                // The remote service's disconnect method is global. A request alone is insufficient.
                if (binding.lost) throw TunnelFailure(Failure.STOP)
                withTimeout(4000) { identified.await() }
                if (!replaced && !binding.lost && !stopped.isCompleted) {
                    api?.disconnect()
                    withTimeout(6000) { stopped.await() }
                }
            }
        } finally {
            starting = false
            try { api?.unregisterStatusCallback(callback) } finally { binding.close() }
        }
    }
}
