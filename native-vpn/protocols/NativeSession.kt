package com.v2ray.ang.ui.main

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LocalServerSocket
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import com.v2ray.ang.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Keep the pre-start underlay identity even if the engine suspends during startup. */
internal suspend fun <T> startWithPhysicalSnapshot(
    snapshot: () -> Set<T>,
    start: suspend () -> Unit
): Set<T> {
    var starting = snapshot().toSet()
    while (starting.isEmpty()) {
        delay(300)
        starting = snapshot().toSet()
    }
    start()
    return starting
}

/** OS-owned exclusion across the UI service, :daemon, shortcuts, widget and always-on starts.
 * No commands or secrets are exchanged. Process death automatically releases the name. */
internal class TunnelLease {
    private var socket: LocalServerSocket? = null
    @Synchronized fun acquire(context: Context): Boolean {
        if (socket != null) return true
        return try {
            socket = LocalServerSocket(context.packageName + ".nora.tunnel.owner")
            true
        } catch (_: java.io.IOException) { false }
    }
    @Synchronized fun release() {
        try { socket?.close() } finally { socket = null }
    }
}

internal object NativeSession {
    private val current = MutableStateFlow(TunnelState())
    val state = current.asStateFlow()
    const val STOP = "app.noraproxy.tunnel.STOP"

    private var pendingLogin: OpenInput? = null

    @Synchronized fun reserve(row: TunnelRow, login: OpenInput? = null): Boolean {
        if (!row.kind.available) return false
        val id = row.id
        current.value = current.value.reserveFor(id, UUID.randomUUID().toString()) ?: return false
        pendingLogin = login
        return true
    }

    @Synchronized fun takeLogin(id: String): OpenInput? {
        if (current.value.id != id || current.value.stage != Stage.STARTING) return null
        return pendingLogin.also { pendingLogin = null }
    }

    @Synchronized fun denied(issue: Failure, attempt: String? = null) {
        val previous = current.value
        if (previous.stage == Stage.AUTHORIZING && (attempt == null || previous.authorization == attempt)) {
            pendingLogin = null
            current.value = previous.finishFor(requireNotNull(previous.id), issue)
        }
    }

    @Synchronized fun permissionResult(attempt: String, granted: Boolean) {
        current.value = current.value.permissionResult(attempt, granted)
        if (!current.value.active) pendingLogin = null
    }

    @Synchronized fun launch(context: Context, id: String, attempt: String) {
        if (current.value.stage != Stage.AUTHORIZING || current.value.id != id ||
            current.value.authorization != attempt) return
        current.value = current.value.advance(TunnelState(id, Stage.STARTING))
        try {
            val command = Intent(context, NoraTunnelService::class.java).putExtra("id", id)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(command) else context.startService(command)
        } catch (_: RuntimeException) {
            pendingLogin = null
            current.value = TunnelState(id, Stage.FAILED, Failure.ENGINE)
        }
    }

    fun stop(context: Context) {
        if (current.value.stage == Stage.AUTHORIZING) return denied(Failure.PERMISSION)
        if (current.value.active) context.startService(Intent(context, NoraTunnelService::class.java).setAction(STOP))
    }

    @Synchronized fun publish(value: TunnelState) {
        current.value = current.value.advance(value)
    }

    @Synchronized fun finish(id: String, issue: Failure?) {
        current.value = current.value.finishFor(id, issue)
        if (!current.value.active) pendingLogin = null
    }
}

internal class NoraTunnelService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var task: Job? = null
    @Volatile private var activeId: String? = null
    private val lease = TunnelLease()
    private val openSession by lazy { EmbeddedOpenVpnSession(EmbeddedOpenTun(this)) }
    private val physical = ConcurrentHashMap.newKeySet<Network>()
    private val cm by lazy { getSystemService(ConnectivityManager::class.java)!! }
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { physical.add(network) }
        override fun onLost(network: Network) { physical.remove(network) }
    }

    private fun notification(text: String): Notification {
        val channel = "nora_tunnel"
        val nm = getSystemService(NotificationManager::class.java)!!
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(channel, "اتصال نورا", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, channel)
        } else Notification.Builder(this)
        val stop = PendingIntent.getService(this, 21, Intent(this, NoraTunnelService::class.java)
            .setAction(NativeSession.STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return builder.setSmallIcon(R.drawable.nora_status).setContentTitle("NoraProxy")
            .setContentText(text).setOnlyAlertOnce(true).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "قطع اتصال", stop).build()).build()
    }

    // ATOMIC guarantees the finally block releases the lease even on immediate cancellation.
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == NativeSession.STOP) {
            stopCurrent()
            return START_NOT_STICKY
        }
        if (task != null) return START_NOT_STICKY
        startForeground(5471, notification("در حال تأیید اتصال"))
        val id = intent?.getStringExtra("id")
        if (id == null || NativeSession.state.value != TunnelState(id, Stage.STARTING)) {
            stopSelf()
            return START_NOT_STICKY
        }
        activeId = id
        if (!lease.acquire(this)) {
            NativeSession.finish(id, Failure.BUSY)
            stopSelf()
            return START_NOT_STICKY
        }
        task = scope.launch(start = kotlinx.coroutines.CoroutineStart.ATOMIC) {
            var failure: Failure? = null
            try {
                currentCoroutineContext().ensureActive()
                val saved = try { TunnelVault.get(this@NoraTunnelService, id) }
                    catch (_: Exception) { throw TunnelFailure(Failure.VAULT) }
                if (!saved.row.kind.available || TunnelProfiles.detect(saved.body)?.available == false) {
                    throw TunnelFailure(Failure.DISABLED)
                }
                val profile = try { TunnelProfiles.parse(saved.body) }
                    catch (_: Exception) { throw TunnelFailure(Failure.VAULT) }
                val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
                cm.registerNetworkCallback(request, callback)
                operate(id, profile, NativeSession.takeLogin(id))
            } catch (_: CancellationException) {
                // User disconnect and revoke suppress retries.
            } catch (e: TunnelFailure) { failure = e.issue }
            catch (_: Exception) { failure = Failure.ENGINE }
            catch (_: LinkageError) { failure = Failure.ENGINE }
            finally {
                try { cm.unregisterNetworkCallback(callback) } catch (_: IllegalArgumentException) { }
                lease.release()
                withContext(NonCancellable + Dispatchers.Main) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    activeId = null
                    task = null
                    NativeSession.finish(id, failure)
                    stopSelf()
                }
            }
        }
        // Never start from a stale "connected" preference after process death.
        return START_NOT_STICKY
    }

    private fun show(id: String, spec: TunnelSpec, stage: Stage, issue: Failure? = null) {
        val old = NativeSession.state.value
        if (old.stage == Stage.STOPPING || (old.stage == stage && old.issue == issue)) return
        val now = SystemClock.elapsedRealtime().takeIf { stage == Stage.ONLINE }
        NativeSession.publish(TunnelState(id, stage, issue, now))
        val label = when (stage) {
            Stage.VERIFYING -> "در انتظار دریافت داده از تونل"
            Stage.ONLINE -> "متصل"
            Stage.RECOVERING -> "در حال بازیابی ارتباط"
            else -> "در حال اتصال"
        }
        getSystemService(NotificationManager::class.java)!!.notify(5471, notification(spec.kind.label + " · " + label))
    }

    private suspend fun operate(id: String, spec: TunnelSpec, login: OpenInput?) {
        var attempts = 0
        var wasOnline = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val engine: AndroidEngine = when (spec) {
                is WireSpec -> if (spec.kind == TunnelKind.AMNEZIA) AwgEngine(this, spec) else WireEngine(this, spec)
                is SshSpec -> SshEngine(this, spec)
                is OpenSpec -> OpenEngine(openSession, spec, login)
            }
            val reason = try {
                val baseline = withTimeout(40_000) {
                    startWithPhysicalSnapshot({ physical.toSet() }) { engine.start() }
                }
                val confirmation = ConfirmationWindow(SystemClock.elapsedRealtime())
                var connectedSince = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val now = SystemClock.elapsedRealtime()
                    val networks = physical.toSet()
                    if (networks != baseline) {
                        // Restart each embedded transport with fresh socket protection after handover.
                        throw TunnelFailure(Failure.NETWORK)
                    }
                    val health = if (networks.isEmpty()) Signal.RECONNECTING else engine.health()
                    confirmation.observe(health, now, spec is WireSpec)?.let { throw TunnelFailure(it) }
                    when (health) {
                        Signal.HEALTHY -> {
                            wasOnline = true
                            if (connectedSince == 0L) connectedSince = now
                            if (now - connectedSince > 60_000) attempts = 0
                            show(id, spec, Stage.ONLINE)
                        }
                        else -> {
                            connectedSince = 0
                            if (health == Signal.RECONNECTING) show(id, spec, Stage.RECOVERING)
                            if (health == Signal.LINKED) show(id, spec, Stage.VERIFYING)
                        }
                    }
                    delay(if (health == Signal.HEALTHY) 3000 else 600)
                }
                @Suppress("UNREACHABLE_CODE") Failure.LOST
            } catch (_: TimeoutCancellationException) { Failure.TIMEOUT }
            catch (e: CancellationException) { throw e }
            catch (e: TunnelFailure) { e.issue }
            catch (_: UnknownHostException) { Failure.DNS }
            catch (_: SecurityException) { Failure.PERMISSION }
            catch (_: Exception) { Failure.ENGINE }
            finally {
                withContext(NonCancellable) {
                    if (NativeSession.state.value.online) show(id, spec, Stage.RECOVERING)
                    try { engine.stop() } catch (_: Exception) { throw TunnelFailure(Failure.STOP) }
                }
            }
            currentCoroutineContext().ensureActive()
            val wait = Recovery.delayMs(reason, attempts++, false, wasOnline) ?: throw TunnelFailure(reason)
            show(id, spec, Stage.RECOVERING, reason)
            delay(wait)
        }
    }

    private fun stopCurrent() {
        val id = activeId
        if (id == null || task == null) { stopSelf(); return }
        NativeSession.publish(TunnelState(id, Stage.STOPPING))
        task?.cancel()
    }
    override fun onRevoke() { stopCurrent() }
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
