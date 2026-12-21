package com.v2ray.ang.ui.main

import android.Manifest
import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v2ray.ang.BuildConfig
import kotlinx.coroutines.delay

/** Preview-build only. Existing users and shipping releases do not see a permission prompt. */
@Composable
internal fun rememberNoraThemeLocationPreview(canIntroduce: Boolean): NoraThemeForegroundFix? {
    if (!BuildConfig.DEBUG || !NORA_THEME_LOCATION_QA) return null
    val context = LocalContext.current.applicationContext
    val device = remember(context) { NoraThemeDeviceLocation(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val preferences = remember(context) { context.getSharedPreferences("nora_theme_welcome", Context.MODE_PRIVATE) }
    var attempted by remember(preferences) { mutableStateOf(preferences.getBoolean("attempted", false)) }
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED) }
    var allowed by remember(device) { mutableStateOf(false) }
    var fix by remember { mutableStateOf<NoraThemeForegroundFix?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted && device.allowed()
        if (!allowed) fix = null
    }

    DisposableEffect(lifecycle, device) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allowed = device.allowed()
                resumed = true
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                resumed = false
                allowed = false
                fix = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            fix = null
        }
    }

    LaunchedEffect(resumed, attempted, allowed) {
        if (resumed && attempted && allowed) {
            fun isResumed() = lifecycle.currentState == Lifecycle.State.RESUMED
            val acquired = NoraThemeLocationPolicy.sample(::isResumed, device::allowed, SystemClock::elapsedRealtime) {
                device.acquire()
            }
            fix = acquired?.takeIf { isResumed() && device.allowed() }
            // No periodic provider request. Observe only the in-memory result while displayed.
            while (fix != null) {
                delay(NoraThemeLocationPolicy.REVIEW_FIX_MS)
                if (!isResumed() || !device.allowed() ||
                    !NoraThemeGeography.isUsable(fix, SystemClock.elapsedRealtime())
                ) fix = null
            }
        }
    }

    fun finishWelcome() {
        preferences.edit().putBoolean("attempted", true).apply()
        attempted = true
    }

    if (resumed && canIntroduce && !attempted) {
        AlertDialog(
            onDismissRequest = ::finishWelcome,
            title = { Text("تم‌های پویای نورا") },
            text = {
                Text(
                    "نورا از موقعیت تقریبی فقط هنگام نمایش صفحهٔ خانه و برای هماهنگ‌کردن ظاهر با منطقه و نور روز استفاده می‌کند. " +
                        "نورا موقعیت را ذخیره یا ارسال نمی‌کند؛ سرویس موقعیت Android ممکن است برای تعیین آن از شبکه استفاده کند. " +
                        "آب‌وهوای زنده در این نسخه فعال نیست. ادامه بدون موقعیت روی اتصال و امکانات برنامه اثری ندارد."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (lifecycle.currentState == Lifecycle.State.RESUMED) {
                        finishWelcome()
                        if (device.allowed()) allowed = true
                        else request.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                }) { Text("ادامه با موقعیت تقریبی") }
            },
            dismissButton = { TextButton(onClick = ::finishWelcome) { Text("ادامه بدون موقعیت") } }
        )
    }

    return fix.takeIf { resumed && attempted && allowed && device.allowed() }
}
