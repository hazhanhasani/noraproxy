package com.v2ray.ang.ui.main

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Separate test APK only. Never staged into main or release sources. */
@RunWith(AndroidJUnit4::class)
class NoraRefreshFixtureTest {
    @Test fun seedDisposableLoopbackSubscription() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        assertEquals("app.noraproxy", app.packageName)
        assertTrue("Only a debug APK may be seeded", app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertTrue("Only the disposable Android emulator is allowed", Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertTrue("Refusing to overwrite any existing profile", MmkvManager.decodeAllServerList().isEmpty())
        assertTrue("Refusing to overwrite any existing remote group", MmkvManager.decodeSubscriptions().none {
            it.subscription.url.isNotBlank()
        })
        val port = InstrumentationRegistry.getArguments().getString("fixturePort")?.toIntOrNull()
            ?: error("Missing localhost fixture port")
        require(port in 1024..65535)
        val group = "6a4fa171-7ae4-455f-893d-a93088b92816"
        MmkvManager.encodeSubscription(group, SubscriptionItem(
            remarks = "Nora QA 156",
            url = "http://127.0.0.1:$port/subscription",
            enabled = true,
            autoUpdate = false,
            lastUpdated = System.currentTimeMillis(),
            // Existing upstream per-record setting, only inside this synthetic
            // test record. No public import rule or TLS policy is changed.
            allowInsecureUrl = true
        ))
        val profiles = (0 until 156).joinToString("\n") { index ->
            val uuid = UUID.nameUUIDFromBytes("nora-qa-loopback-$index".toByteArray(Charsets.UTF_8))
            "vless://$uuid@127.0.0.1:${42000 + index}?encryption=none&type=tcp#Local-$index"
        }
        val imported = AngConfigManager.importBatchConfig(profiles, group, true)
        assertEquals(156, imported.first)
        assertEquals(0, imported.second)
        assertEquals(156, MmkvManager.decodeServerList(group).size)
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, group)
        assertEquals(group, MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, ""))
    }
}
