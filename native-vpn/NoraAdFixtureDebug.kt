package com.v2ray.ang.ui.main

import android.app.Activity
import android.content.Context
import android.os.Build
import android.util.Log
import com.v2ray.ang.BuildConfig

/** Synthetic missing completion, available only to the isolated Android QA APK. */
internal object NoraAdFixture {
    fun enabled(activity: Activity?): Boolean = BuildConfig.DEBUG &&
        !BuildConfig.NORA_TAPSELL_ENABLED && BuildConfig.NORA_TAPSELL_INTERSTITIAL_ZONE_ID.isEmpty() &&
        Build.HARDWARE in setOf("ranchu", "goldfish") && activity != null && activity.packageName == "app.noraproxy" &&
        activity.getSharedPreferences("nora_ad_fixture", Context.MODE_PRIVATE)
            .getBoolean("simulate_missing_ad_completion", false)
    fun pending() { Log.i("NoraAdFixture", "synthetic completion pending") }
    fun released(activity: Activity?) {
        if (enabled(activity)) Log.i("NoraAdFixture", "synthetic completion released")
    }
}
