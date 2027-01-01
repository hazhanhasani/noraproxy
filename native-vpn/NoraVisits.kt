package com.v2ray.ang.ui.main

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import java.lang.ref.WeakReference

/** Visibility controls cancellation; an app session controls one-time automatic work. */
internal class NoraVisitGate {
    private var started = 0
    private var consumed = false
    private var mainActivities = 0

    fun created(main: Boolean) { if (main) mainActivities++ }

    fun destroyed(main: Boolean, finishing: Boolean, recreating: Boolean) {
        if (!main || mainActivities == 0) return
        mainActivities--
        // An explicitly finished last main activity starts a new session next time.
        // Backgrounding, transient system recreation and rotation do not.
        if (mainActivities == 0 && finishing && !recreating) consumed = false
    }

    fun start(main: Boolean): Boolean {
        started++
        if (!main || consumed) return false
        consumed = true
        return true
    }

    /** Rotation keeps both the visit and the ViewModel's in-flight work. */
    fun stop(recreating: Boolean): Boolean {
        if (started == 0 || --started > 0 || recreating) return false
        return true
    }
}

/** Main-thread admission is synchronous. A rapid return waits for cancellation cleanup, never for a timer. */
internal class NoraWorkSlot {
    private var job: Job? = null
    private val mutable = MutableStateFlow(false)
    val busy = mutable.asStateFlow()

    fun start(scope: CoroutineScope, work: suspend () -> Unit): Boolean {
        val previous = job
        if (previous?.isActive == true || mutable.value) return false
        val next = scope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            currentCoroutineContext().ensureActive()
            work()
        }
        job = next
        mutable.value = true
        next.invokeOnCompletion {
            if (job === next) {
                job = null
                mutable.value = false
            }
        }
        return next.start()
    }

    fun cancel() {
        job?.cancel()
        mutable.value = false
    }
}

/** Installed once per Android process. No Activity, Compose state or HTTP payload is retained. */
internal object NoraVisits : Application.ActivityLifecycleCallbacks {
    private val gate = NoraVisitGate()
    private val slot = NoraWorkSlot()
    val busy = slot.busy
    private var owner = WeakReference<MainViewModel>(null)
    private val calls = mutableSetOf<Call>()
    @Volatile private var generation = 0L
    @Volatile private var visible = false
    var pingTransport = "unknown"

    override fun onActivityStarted(activity: Activity) {
        visible = true
        val main = activity as? MainActivity
        val enter = gate.start(main != null)
        if (main == null) return
        val vm = main.noraModel()
        owner = WeakReference(vm)
        if (enter) request(vm, NoraRequest.Entry)
    }

    override fun onActivityStopped(activity: Activity) {
        if (!gate.stop(activity.isChangingConfigurations)) return
        visible = false
        cancelVisitWork()
        pingTransport = "unknown"
        owner.get()?.let { vm ->
            if (vm.uiState.value.isTesting) vm.cancelAllPing()
            vm.noraProbe.reset()
        }
    }

    private fun cancelVisitWork() {
        generation++
        slot.cancel()
        synchronized(calls) { calls.toList() }.forEach { it.cancel() }
    }

    /** Cancel this update and its pending entry ping, not the VPN. A new manual
     * request may start after the transaction has released its mutation lock. */
    fun cancelRefresh() {
        if (visible && NoraForegroundSubscriptions.running.value) cancelVisitWork()
    }

    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityCreated(activity: Activity, state: Bundle?) {
        gate.created(activity is MainActivity)
    }
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        gate.destroyed(activity is MainActivity, activity.isFinishing, activity.isChangingConfigurations)
    }

    fun token(): Long = generation.also { checkToken(it) }
    fun checkToken(token: Long) {
        if (!visible || token != generation) throw CancellationException("Visit ended")
    }

    fun register(token: Long, call: Call) {
        synchronized(calls) {
            checkToken(token)
            calls.add(call)
        }
    }

    fun unregister(call: Call) {
        synchronized(calls) { calls.remove(call) }
    }

    fun available(): Boolean = visible && !busy.value && !NoraForegroundSubscriptions.running.value &&
        owner.get()?.uiState?.value?.isTesting != true

    fun manual(scope: CoroutineScope, work: suspend () -> Unit): Boolean =
        available() && slot.start(scope, work)

    fun request(vm: MainViewModel, kind: NoraRequest, group: String? = null): Boolean {
        val app = vm.getApplication<Application>()
        // A new visit can start while the prior IO job is unwinding. The slot joins that
        // job first. Manual actions never queue behind an existing request.
        if (!visible || vm.uiState.value.isTesting) return false
        if (kind != NoraRequest.Entry && (!available() || vm.noraPower.state.value.pending ||
            vm.noraPermissionPending.value || vm.noraSessionClock.value.isSwitching)) return false
        return slot.start(vm.viewModelScope) {
            kind.dispatch(update = {
                val source = if (kind == NoraRequest.Entry) NoraGroupRefreshSource.Foreground
                    else NoraGroupRefreshSource.Manual
                val result = NoraForegroundSubscriptions.refresh(app, source, group?.let { setOf(it) })
                if (result != null && result.successCount > 0) {
                    vm.setupGroupTab(forceRefresh = true).join()
                    NoraForegroundSubscriptions.imported()
                }
            }, ping = {
                vm.awaitNoraAssets()
                val transport = withContext(Dispatchers.IO) {
                    if (NoraForegroundSubscriptions.hasPingProfiles()) NoraNetworkDiagnostics.capture(app).transport
                    else null
                }
                currentCoroutineContext().ensureActive()
                if (transport != null && visible && !vm.uiState.value.isTesting) {
                    pingTransport = transport
                    vm.startNoraGlobalPing()
                }
            })
        }
    }
}

internal enum class NoraRequest(val refresh: Boolean, val measure: Boolean) {
    Entry(true, true), Update(true, false), Ping(false, true);

    suspend fun dispatch(update: suspend () -> Unit, ping: suspend () -> Unit) {
        if (refresh) runStep(update)
        currentCoroutineContext().ensureActive()
        if (measure) runStep(ping)
    }

    // One damaged local record or an unavailable subscription must not block other steps.
    private suspend fun runStep(action: suspend () -> Unit) {
        try {
            action()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            com.v2ray.ang.util.LogUtil.e(com.v2ray.ang.AppConfig.TAG, "Foreground operation failed")
        }
    }
}
