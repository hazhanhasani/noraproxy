package com.v2ray.ang.ui.main

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

internal object NoraBetaInstall {
    const val PREFERENCES = "nora_updates"
    const val OPT_IN = "beta_updates_opt_in"
    fun revoke(context: Context) = NoraInstallBridge.revokeBeta(context)
}

internal enum class NoraInstallSignal {
    Idle, Awaiting, Ready, Presented, ExistingConfirmation, Restage, Cancelled, Failed, Finished
}

/** One owned session; only a resumed app button press may launch a resolved OS confirmation. */
internal object NoraInstallBridge {
    // Android PackageInstaller's framework confirmation action (not a public SDK constant).
    const val ANDROID_CONFIRMATION_ACTION = NoraInstallerIntentPolicy.CONFIRM_ACTION
    private const val RESULT_ACTION = "app.noraproxy.update.INSTALL_STATUS"
    private const val JOURNAL = "private_install_journal"
    private const val SESSION = "session"
    private const val PRESENTED = "presented"
    private const val BETA = "beta"
    private const val OLD_BETA_SESSION = "pending_beta_package_session"

    private val mutable = MutableStateFlow(NoraInstallSignal.Idle)
    val state = mutable.asStateFlow()
    private var lease: NoraInstallLease? = null
    private var confirmation: Intent? = null

    private fun journal(context: Context) = context.getSharedPreferences(JOURNAL, Context.MODE_PRIVATE)
    private fun channel(context: Context) = context.getSharedPreferences(NoraBetaInstall.PREFERENCES, Context.MODE_PRIVATE)
    private fun betaEnabled(context: Context) = channel(context).getBoolean(NoraBetaInstall.OPT_IN, false)
    private fun installer(context: Context) = context.packageManager.packageInstaller
    private fun revokeOwn(context: Context, id: Int) {
        if (id >= 0) runCatching {
            val info = installer(context).getSessionInfo(id)
            if (info?.appPackageName == context.packageName && installer(context).mySessions.any { it.sessionId == id }) {
                installer(context).abandonSession(id)
            }
        }
    }

    /** Discard an unpresented orphan on app recreation; do not cancel an OS confirmation already shown. */
    @Synchronized fun reconcile(context: Context) {
        lease?.let { active ->
            if (active.phase == NoraInstallPhase.Presented && !ownsSession(context, active.sessionId))
                finish(context, NoraInstallSignal.Restage)
            return
        }
        val saved = journal(context)
        val id = saved.getInt(SESSION, -1)
        if (id < 0) return
        if (saved.getBoolean(PRESENTED, false)) {
            if (ownsSession(context, id)) {
                mutable.value = NoraInstallSignal.ExistingConfirmation
                return
            }
        } else {
            revokeOwn(context, id)
        }
        if (saved.edit().clear().commit()) mutable.value = NoraInstallSignal.Restage
    }

    private fun ownsSession(context: Context, id: Int) = runCatching {
        installer(context).mySessions.any { it.sessionId == id && it.appPackageName == context.packageName }
    }.getOrElse { true }

    @Synchronized fun begin(context: Context, id: Int, beta: Boolean): Intent {
        reconcile(context)
        check(lease == null && journal(context).getInt(SESSION, -1) < 0)
        check(!beta || betaEnabled(context))
        val token = UUID.randomUUID().toString()
        check(journal(context).edit().putInt(SESSION, id).putBoolean(PRESENTED, false)
            .putBoolean(BETA, beta).commit())
        lease = NoraInstallLease(id, token, beta, SystemClock.elapsedRealtime())
        confirmation = null
        mutable.value = NoraInstallSignal.Awaiting
        return Intent(context, NoraInstallResultReceiver::class.java).setAction(RESULT_ACTION)
            .setData(Uri.fromParts("nora-install", token, null))
    }

    @Synchronized fun abortedBeforeCommit(context: Context, id: Int) {
        if (lease?.sessionId == id) finish(context, NoraInstallSignal.Failed)
        // The staging caller itself abandons this never-committed session.
    }

    @Synchronized fun abandonUnpresented(context: Context) {
        val active = lease ?: return
        if (active.phase == NoraInstallPhase.Presented) return
        finish(context, NoraInstallSignal.Restage)
        revokeOwn(context, active.sessionId)
    }

    @Synchronized fun revokeBeta(context: Context) {
        val active = lease
        if (active?.beta == true && active.phase != NoraInstallPhase.Presented) {
            finish(context, NoraInstallSignal.Cancelled)
            revokeOwn(context, active.sessionId)
        }
        val preferences = channel(context)
        val old = preferences.getInt(OLD_BETA_SESSION, -1)
        if (old >= 0 && preferences.edit().remove(OLD_BETA_SESSION).commit()) revokeOwn(context, old)
    }

    @Synchronized fun receive(context: Context, result: Intent) {
        if (result.action != RESULT_ACTION || result.data?.scheme != "nora-install") return
        val active = lease ?: return // A cold callback never restores executable data from disk.
        val id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val allowed = betaEnabled(context)
        if (!active.accepts(id, result.data?.schemeSpecificPart, SystemClock.elapsedRealtime(), allowed)) {
            // After an already presented OS UI, wait for Android's observed package outcome.
            return
        }
        if (!result.hasExtra(PackageInstaller.EXTRA_STATUS)) return
        val status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ready = active.ready() ?: return
                @Suppress("DEPRECATION")
                val requested = if (Build.VERSION.SDK_INT >= 33)
                    result.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else result.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                val trusted = requested?.let { trustedConfirmation(context, it, id) }
                if (trusted == null) {
                    finish(context, NoraInstallSignal.Failed)
                    revokeOwn(context, id)
                    Log.w("NoraProxyInstall", "confirmation_target_rejected")
                    return
                }
                lease = ready
                confirmation = trusted
                mutable.value = NoraInstallSignal.Ready
            }
            PackageInstaller.STATUS_SUCCESS -> {
                // Receipt is not a version check; never label this callback as an installed upgrade.
                if (active.phase == NoraInstallPhase.Presented) finish(context, NoraInstallSignal.Finished)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> finish(context, NoraInstallSignal.Cancelled)
            else -> {
                finish(context, NoraInstallSignal.Failed)
                Log.w("NoraProxyInstall", "install_result_status=" + status.coerceIn(-100, 100))
            }
        }
    }

    private fun trustedConfirmation(context: Context, intent: Intent, id: Int): Intent? {
        val packageName = intent.component?.packageName ?: intent.`package` ?: return null
        if (!NoraInstallerIntentPolicy.canResolve(intent.action,
                intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1), id, packageName,
                context.packageName, intent.data != null || intent.selector != null || intent.clipData != null
            ) || (intent.`package` != null && intent.`package` != packageName)) return null
        // Resolve the package-scoped ACTION rather than blindly resolving a
        // supplied explicit Activity (which would bypass its intent filter).
        val target = Intent(ANDROID_CONFIRMATION_ACTION).setPackage(packageName)
        @Suppress("DEPRECATION")
        val activity = context.packageManager.resolveActivity(target,
            PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)?.activityInfo ?: return null
        val component = ComponentName(activity.packageName, activity.name)
        if (intent.component != null && intent.component != component) return null
        val flags = activity.applicationInfo.flags
        val trustedSystem = flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!NoraInstallerIntentPolicy.canOpen(packageName, activity.packageName, activity.exported, trustedSystem))
            return null
        return target.setComponent(component)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
    }

    /** Called directly from the visible app's Continue button, never by the receiver. */
    @Synchronized fun continueFrom(activity: Activity): Boolean {
        if (activity.isFinishing || activity.isDestroyed || !activity.hasWindowFocus()) return false
        val context = activity.applicationContext
        val active = lease ?: return false
        val next = active.present() ?: return false
        if (!active.accepts(active.sessionId, active.token, SystemClock.elapsedRealtime(), betaEnabled(context))) {
            abandonUnpresented(context)
            return false
        }
        val trusted = confirmation ?: return false
        if (!journal(context).edit().putBoolean(PRESENTED, true).commit()) return false
        lease = next
        confirmation = null
        mutable.value = NoraInstallSignal.Presented
        return try {
            activity.startActivity(trusted)
            true
        } catch (_: RuntimeException) {
            finish(context, NoraInstallSignal.Failed)
            revokeOwn(context, active.sessionId)
            Log.w("NoraProxyInstall", "confirmation_launch_failed")
            false
        }
    }

    private fun finish(context: Context, signal: NoraInstallSignal) {
        lease = null
        confirmation = null
        journal(context).edit().clear().commit()
        mutable.value = signal
    }
}

/** Explicit, manifest non-exported callback; handles state but never launches any intent. */
class NoraInstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching { NoraInstallBridge.receive(context.applicationContext, intent) }
            .onFailure { Log.w("NoraProxyInstall", "callback_rejected") }
    }
}
