package com.v2ray.ang.ui.main

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast

/**
 * Only the pending (not yet user-approved) Android session is revocable. Keep its ID
 * in private preferences so an old callback cannot reopen confirmation after opt-out.
 */
internal object NoraBetaInstall {
    const val PREFERENCES = "nora_updates"
    const val OPT_IN = "beta_updates_opt_in"
    const val EXTRA_BETA = "app.noraproxy.update.beta"
    const val EXTRA_SESSION = "app.noraproxy.update.session"
    private const val PENDING = "pending_beta_package_session"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized fun track(context: Context, id: Int) {
        val prefs = prefs(context)
        check(prefs.getBoolean(OPT_IN, false)) { "دریافت نسخهٔ بتا خاموش است." }
        val old = prefs.getInt(PENDING, -1)
        if (old >= 0 && old != id) abandon(context, old)
        check(prefs.edit().putInt(PENDING, id).commit()) { "ثبت امن درخواست نصب انجام نشد." }
    }

    @Synchronized fun allowed(context: Context, id: Int): Boolean =
        id >= 0 && prefs(context).let { it.getBoolean(OPT_IN, false) && it.getInt(PENDING, -1) == id }

    @Synchronized fun clear(context: Context, id: Int) {
        val prefs = prefs(context)
        if (prefs.getInt(PENDING, -1) == id) prefs.edit().remove(PENDING).apply()
    }

    @Synchronized fun revoke(context: Context) {
        val prefs = prefs(context)
        val id = prefs.getInt(PENDING, -1)
        prefs.edit().remove(PENDING).apply()
        if (id >= 0) abandon(context, id)
    }

    private fun abandon(context: Context, id: Int) {
        runCatching { context.packageManager.packageInstaller.abandonSession(id) }
    }
}

/**
 * Explicit, non-exported system installation status callback.
 *
 * With PendingIntent.getActivity the OEM returns to a foreground Activity;
 * a STATUS_PENDING_USER_ACTION intent can then launch Android's trusted
 * confirmation UI. We never install without user consent.
 */
class NoraInstallResultActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleStatus(intent)
        finish()
    }

    private fun handleStatus(result: Intent?) {
        if (result == null) return
        val beta = result.getBooleanExtra(NoraBetaInstall.EXTRA_BETA, false)
        val sessionId = result.getIntExtra(NoraBetaInstall.EXTRA_SESSION, -1)
        val status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (beta && !NoraBetaInstall.allowed(this, sessionId)) return
        if (beta && status != PackageInstaller.STATUS_PENDING_USER_ACTION) NoraBetaInstall.clear(this, sessionId)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmation = if (Build.VERSION.SDK_INT >= 33) {
                    result.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    result.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                if (confirmation == null) {
                    showError("تأیید نصب از طرف اندروید دریافت نشد.")
                    return
                }
                try {
                    confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(confirmation)
                } catch (error: Exception) {
                    Log.e("NoraProxyInstall", "Unable to open Android installer", error)
                    showError("صفحه تأیید نصب باز نشد. از تنظیمات اجازه نصب بدهید.")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(this, "NoraProxy با موفقیت به‌روزرسانی شد.", Toast.LENGTH_LONG).show()
            }
            else -> {
                val reason = result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    .orEmpty().take(130)
                Log.e("NoraProxyInstall", "Android install failure status=$status: $reason")
                showError(
                    if (reason.isBlank()) "خطای نصب اندروید (کد $status)"
                    else "خطای نصب اندروید: $reason"
                )
            }
        }
    }

    private fun showError(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }
}
