package com.v2ray.ang.ui.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.util.Calendar as IcuCalendar
import android.icu.util.TimeZone as IcuTimeZone
import android.icu.util.ULocale
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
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
import android.location.LocationManager
import android.app.ActivityManager
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val persianCalendarLocale by lazy { ULocale("en_US@calendar=persian") }

private fun resolveThemeAt(
    now: Long,
    includePersian: Boolean = true,
    zone: TimeZone = TimeZone.getDefault(),
    fix: NoraThemeForegroundFix? = null,
    calendar: NoraCalendarEngine? = null,
    manifest: NoraThemeManifest? = null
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
    val base = NoraThemePresentationResolver.resolve(clock, date, zone.id, now, SystemClock.elapsedRealtime(), fix)
    val epoch = Math.floorDiv(now + zone.getOffset(now), 86_400_000L).toInt()
    val lastTuesday = civil.get(Calendar.DAY_OF_WEEK) == Calendar.TUESDAY && clock.persianMonth == 12 &&
        persian != null && (persian.getActualMaximum(IcuCalendar.DAY_OF_MONTH) - persian.get(IcuCalendar.DAY_OF_MONTH)) in 1..7
    val layer = calendar?.resolve(clock,epoch,lastTuesday,base.location,manifest,now) ?: return base
    val scene = base.scene.copy(
        season = when (layer.scene) {
            "spring" -> NoraThemeSeason.SPRING
            "summer" -> NoraThemeSeason.SUMMER
            "autumn" -> NoraThemeSeason.AUTUMN
            "winter" -> NoraThemeSeason.WINTER
            else -> base.scene.season
        },
        occasion = when (layer.scene) {
            "yalda" -> NoraThemeOccasion.YALDA
            "nowruz" -> NoraThemeOccasion.NOWRUZ
            "new-year" -> NoraThemeOccasion.GREGORIAN_NEW_YEAR
            else -> if (layer.id == null) base.scene.occasion else NoraThemeOccasion.NONE
        })
    return base.copy(scene = scene, layer = layer)
}

internal data class NoraHomeAmbient(val presentation: NoraThemePresentation, val animate: Boolean,
    val weather: String?, val image: ImageBitmap?, val consent: Int, val decide: (Int) -> Unit) {
    val scene get() = presentation.scene
}

/** Owns all asynchronous work above the tabs. Never reconstructs the VPN models. */
@Composable
internal fun rememberNoraHomeAmbient(
    appVisible: Boolean
): NoraHomeAmbient {
    val context = LocalContext.current.applicationContext
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visible = appVisible && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val remote = remember(context) { NoraRemoteThemeManager(context) }
    val service = remember(context) { NoraThemeLocationService(context) }
    val calendar = remember(context) { lazy { NoraCalendarEngine(context.assets.open("nora-theme/events.txt")) } }
    var consent by remember { mutableIntStateOf(NoraThemeConsent.LOADING) }
    LaunchedEffect(context) {
        consent = withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences("nora-ambient", 0)
            NoraThemeConsent.restore(prefs.getBoolean("asked", false), prefs.getBoolean("requested", false))
        }
    }
    var locationRevision by remember { mutableIntStateOf(0) }
    var effectiveFix by remember(visible, locationRevision) { mutableStateOf<NoraThemeForegroundFix?>(null) }
    var manifest by remember { mutableStateOf<NoraThemeManifest?>(null) }
    var presentation by remember(visible,locationRevision) {
        mutableStateOf(resolveThemeAt(System.currentTimeMillis(), includePersian = false))
    }
    val lowRam = remember { context.getSystemService(ActivityManager::class.java)?.isLowRamDevice != false }
    var allowMotion by remember(visible, lowRam) { mutableStateOf(false) }
    DisposableEffect(context, visible, lowRam) {
        if (!visible || lowRam) {
            onDispose { }
        } else {
            val resolver = context.contentResolver
            fun syncMotionPreference() {
                allowMotion = runCatching {
                    val scale = Settings.Global.getFloat(resolver,
                        Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                    scale.isFinite() && scale > 0f
                }.getOrDefault(false)
            }
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = syncMotionPreference()
            }
            val observing = runCatching {
                resolver.registerContentObserver(
                    Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
            }.isSuccess
            if (observing) syncMotionPreference()
            onDispose { if (observing) resolver.unregisterContentObserver(observer) }
        }
    }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        manifest = withContext(Dispatchers.IO) { runCatching { remote.cached() }.getOrNull() }
        while (true) {
            manifest = withContext(Dispatchers.IO) { runCatching { remote.refresh() }.getOrNull() }
            delay(60_000)
        }
    }
    LaunchedEffect(visible, consent, locationRevision) {
        if (!visible || !NoraThemeConsent.mayLocate(consent)) return@LaunchedEffect
        while (true) {
            effectiveFix = withContext(Dispatchers.IO) { runCatching { service.read() }.getOrNull() }
            delay(if (effectiveFix == null) 120_000L else 480_000L)
        }
    }
    val cell = effectiveFix?.let { NoraWeatherPolicy.cell(it.latitude, it.longitude) }
    var weather by remember(cell) { mutableStateOf<NoraThemeWeather?>(null) }
    LaunchedEffect(cell, visible) {
        if (cell == null || !visible) return@LaunchedEffect
        while (service.available()) {
            val result = withContext(Dispatchers.IO) { runCatching { remote.weather(cell) }.getOrNull() }
            weather = if (service.available()) result else null
            delay(((result?.until ?: 0L) - System.currentTimeMillis()).coerceIn(300_000L, 3_600_000L))
            weather = null
        }
    }
    var image by remember(presentation.layer.asset) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(presentation.layer.asset, manifest, visible) {
        val hash = presentation.layer.asset
        image = if (visible && hash != null) withContext(Dispatchers.IO) {
            runCatching { remote.image(hash) }.getOrNull()
        } else null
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
                        LocationManager.MODE_CHANGED_ACTION, LocationManager.PROVIDERS_CHANGED_ACTION -> locationRevision++
                        PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> powerSave = power?.isPowerSaveMode == true
                        Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                        Intent.ACTION_DATE_CHANGED -> clockRevision++
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(LocationManager.MODE_CHANGED_ACTION)
                addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
            ContextCompat.registerReceiver(context, change, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { context.unregisterReceiver(change) }
        }
    }
    LaunchedEffect(visible, clockRevision, effectiveFix, manifest, weather) {
        if (visible) {
            while (true) {
                val now = System.currentTimeMillis()
                if (effectiveFix != null && !service.available()) effectiveFix = null
                val fix = effectiveFix
                presentation = withContext(Dispatchers.Default) {
                    resolveThemeAt(now, fix = fix, calendar = runCatching { calendar.value }.getOrNull(), manifest = manifest)
                }
                var wake = now + 60_000L - Math.floorMod(now, 60_000L)
                fun consider(t: Long?) { if (t != null && t > now && t < wake) wake = t }
                manifest?.rules?.forEach { consider(it.startsAt); consider(it.endsAt) }
                consider(manifest?.expiresAt)
                consider(weather?.until)
                if ((weather?.until ?: Long.MAX_VALUE) <= now) weather = null
                delay((wake - System.currentTimeMillis()).coerceAtLeast(10L))
            }
        }
    }
    val effect = weather?.takeIf { visible && it.until > System.currentTimeMillis() &&
        presentation.layer.weather && effectiveFix != null }?.effect
    return NoraHomeAmbient(presentation, visible && allowMotion && !powerSave && presentation.layer.effect != "still",
        effect, image, consent) { consent = it }
}
