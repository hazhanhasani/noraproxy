package com.v2ray.ang.ui.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.util.Calendar as IcuCalendar
import android.icu.util.TimeZone as IcuTimeZone
import android.icu.util.ULocale
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val persianCalendarLocale by lazy { ULocale("en_US@calendar=persian") }

private fun resolveThemeAt(
    now: Long,
    includePersian: Boolean = true,
    zone: TimeZone = TimeZone.getDefault(),
    fix: NoraThemeForegroundFix? = null
): NoraThemePresentation {
    val civil = GregorianCalendar(zone).apply { timeInMillis = now }
    // The public ICU factory is available on API 24. The concrete PersianCalendar is not public.
    val persian = if (!includePersian) null else try {
        IcuCalendar.getInstance(IcuTimeZone.getTimeZone(zone.id), persianCalendarLocale)
            .takeIf { it.type == "persian" }?.apply { timeInMillis = now }
    } catch (_: RuntimeException) {
        null // Keep the civil-time fallback even if this device's ICU data is unavailable.
    }
    val clock = NoraThemeClock(
        month = civil.get(Calendar.MONTH) + 1,
        day = civil.get(Calendar.DAY_OF_MONTH),
        minuteOfDay = civil.get(Calendar.HOUR_OF_DAY) * 60 + civil.get(Calendar.MINUTE),
        persianMonth = persian?.let { it.get(IcuCalendar.MONTH) + 1 },
        persianDay = persian?.get(IcuCalendar.DAY_OF_MONTH)
    )
    val date = String.format(Locale.ROOT, "%04d-%02d-%02d", civil.get(Calendar.YEAR), clock.month, clock.day)
    return NoraThemePresentationResolver.resolve(clock, date, zone.id, now, SystemClock.elapsedRealtime(), fix)
}

internal data class NoraHomeAmbient(val presentation: NoraThemePresentation, val animate: Boolean) {
    val scene get() = presentation.scene
}

/** Runs only while the composed Home surface is foreground. Nothing persists or goes over the network. */
@Composable
internal fun rememberNoraHomeAmbient(
    visible: Boolean,
    foregroundFix: NoraThemeForegroundFix? = null
): NoraHomeAmbient {
    val context = LocalContext.current.applicationContext
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    // Discard any themed location immediately on hide or removal; never persist the fix.
    val effectiveFix = foregroundFix.takeIf { visible }
    // The first frame has a useful civil scene. Load ICU data off the main thread.
    var presentation by remember(effectiveFix) {
        mutableStateOf(resolveThemeAt(System.currentTimeMillis(), includePersian = false))
    }
    var powerSave by remember(power) { mutableStateOf(power?.isPowerSaveMode == true) }
    var clockRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(context, visible) {
        if (!visible) {
            onDispose { }
        } else {
            powerSave = power?.isPowerSaveMode == true
            val change = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    when (intent.action) {
                        PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> powerSave = power?.isPowerSaveMode == true
                        Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                        Intent.ACTION_DATE_CHANGED -> clockRevision++
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
            ContextCompat.registerReceiver(context, change, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { context.unregisterReceiver(change) }
        }
    }
    LaunchedEffect(visible, clockRevision, effectiveFix) {
        if (visible) {
            while (true) {
                val now = System.currentTimeMillis()
                presentation = withContext(Dispatchers.Default) { resolveThemeAt(now, fix = effectiveFix) }
                delay(60_000L - Math.floorMod(now, 60_000L))
            }
        }
    }
    return NoraHomeAmbient(presentation, animate = visible && !powerSave)
}
