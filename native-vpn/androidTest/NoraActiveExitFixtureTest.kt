package com.v2ray.ang.ui.main

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Test-only seed, never part of any release APK. The production UI drives connection. */
@RunWith(AndroidJUnit4::class)
class NoraActiveExitFixtureTest {
    @Test fun seedTwoSyntheticSocksRoutes() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("app.noraproxy", app.packageName)
        assertTrue(app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertFalse("Instrumentation must not make live ad requests", BuildConfig.NORA_TAPSELL_ENABLED)
        assertTrue("No commercial placement in debug", BuildConfig.NORA_TAPSELL_INTERSTITIAL_ZONE_ID.isEmpty())
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        // Debug variant only; no advertising SDK completion or impression occurs.
        assertTrue(app.getSharedPreferences("nora_ad_fixture", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("simulate_missing_ad_completion", true).commit())
        assertTrue("No existing profiles may be overwritten", MmkvManager.decodeAllServerList().isEmpty())
        assertTrue(MmkvManager.decodeSubscriptions().none { it.subscription.url.isNotBlank() })
        val port = InstrumentationRegistry.getArguments().getString("fixturePort")?.toIntOrNull()
            ?: error("Missing fixture port")
        require(port in 1024..65535)
        val otherPort = InstrumentationRegistry.getArguments().getString("otherFixturePort")?.toIntOrNull()
            ?: error("Missing second fixture port")
        require(otherPort in 1024..65535 && otherPort != port)
        val imported = AngConfigManager.importBatchConfig(
            "socks5://127.0.0.1:$port#Exit-QA-A\nsocks5://127.0.0.1:$otherPort#Exit-QA-B", "", true)
        assertEquals(2, imported.first)
        assertEquals(0, imported.second)
        val profiles = MmkvManager.decodeAllServerList()
        assertEquals(2, profiles.size)
        val guid = profiles.single { MmkvManager.decodeServerConfig(it)?.remarks == "Exit-QA-A" }
        assertTrue(profiles.any { MmkvManager.decodeServerConfig(it)?.remarks == "Exit-QA-B" })
        MmkvManager.setSelectServer(guid)
        assertEquals(guid, MmkvManager.getSelectServer())
        // Exact immutable public synthetic fixture: no user IP or production
        // geo endpoint is used in this instrument. Native TLS is unchanged.
        assertTrue(MmkvManager.encodeSettings(AppConfig.PREF_IP_API_URL,
            "https://raw.githubusercontent.com/hazhanhasani/noraproxy/b2dcff802228dcf60ffc26705d3be0c82919ba1f/qa/xray-exit/fixture.json"))
    }
}
