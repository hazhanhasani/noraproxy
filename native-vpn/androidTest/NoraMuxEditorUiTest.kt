package com.v2ray.ang.ui.main

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tencent.mmkv.MMKV
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.server.ServerVlessActivity
import com.v2ray.ang.ui.tv.server.TvOutboundEditorActivity
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Opens the actual mobile/TV activities and invokes their Compose UI actions.
 * APK is test-only; the test does not use a physical TV or real account data. */
@RunWith(AndroidJUnit4::class)
class NoraMuxEditorUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val profiles get() = MMKV.mmkvWithID("PROFILE_FULL_CONFIG", MMKV.MULTI_PROCESS_MODE)
    private data class Labels(val tcp: String, val ack: String, val save: String, val back: String)

    private fun open(guid: String, tv: Boolean): ActivityScenario<Activity> {
        val intent = if (tv) TvOutboundEditorActivity.createIntent(
            app, EConfigType.VLESS, guid, "", true, false
        ) else Intent(app, ServerVlessActivity::class.java).apply {
            putExtra("guid", guid)
            putExtra("isRunning", false)
        }
        return ActivityScenario.launch<Activity>(intent)
    }

    private fun labels(scenario: ActivityScenario<Activity>): Labels {
        lateinit var value: Labels
        scenario.onActivity { activity ->
            value = Labels(activity.getString(R.string.server_lab_mux_max_inner_conns),
                activity.getString(R.string.nora_mux_review_ack),
                activity.getString(R.string.acc_save), activity.getString(R.string.acc_back))
        }
        return value
    }

    private fun acknowledge(labels: Labels) {
        compose.onNode(hasText(labels.ack) and hasClickAction())
            .performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun editTcp(labels: Labels, tv: Boolean, old: String, new: String) {
        if (tv) {
            val passive = hasContentDescription(labels.tcp) and hasClickAction()
            if (compose.onAllNodes(passive).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNode(passive).performScrollTo().assertIsDisplayed().performClick()
            }
        }
        // Only the real editable numeric field with the seeded input is selected.
        val editable = hasSetTextAction() and hasText(old)
        compose.onNode(editable).performScrollTo().assertIsDisplayed().performTextReplacement(new)
        compose.onNode(hasSetTextAction() and hasText(new)).assertExists()
    }

    private fun exitEditor(scenario: ActivityScenario<Activity>, action: String) {
        compose.onNodeWithContentDescription(action).assertIsDisplayed().performClick()
        val deadline = SystemClock.elapsedRealtime() + 8_000
        while (scenario.state != Lifecycle.State.DESTROYED && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(80)
        }
        assertEquals("Actual editor did not finish", Lifecycle.State.DESTROYED, scenario.state)
    }

    private fun exercise(tv: Boolean) {
        assertEquals("app.noraproxy", app.packageName)
        assertTrue(app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
        val uuid = UUID.nameUUIDFromBytes("nora-ui-mux-review".toByteArray(Charsets.UTF_8))
        val config = "vless://$uuid@127.0.0.1:43023?encryption=none&type=tcp#Editor-Review"
        assertEquals(1, AngConfigManager.importBatchConfig(config, "", true).first)
        val guid = MmkvManager.decodeAllServerList().single()
        try {
            val initial = checkNotNull(MmkvManager.decodeServerConfig(guid)).apply {
                noraLegacyMuxReview = "UDP_BYPASS"
                muxEnabled = true
                muxMaxInnerConns = 128
                muxXudpMaxInnerConns = 8
                muxMaxReuseTimes = 1024
                muxXudpMaxReuseTimes = 2048
                muxXudpProxyUDP443 = "reject"
            }
            MmkvManager.encodeServerConfig(guid, initial)
            MmkvManager.setSelectServer(guid)
            val original = profiles.decodeString(guid)
            assertFalse(CoreConfigManager.getV2rayConfig(app, guid).status)
            open(guid, tv).use { scenario ->
                val labels = labels(scenario)
                compose.onNodeWithText("نیازمند بازبینی تنظیمات چندگانه")
                    .performScrollTo().assertIsDisplayed()
                acknowledge(labels)
                // Acknowledgment alone has no persisted effect: back/cancel.
                exitEditor(scenario, labels.back)
                assertEquals(original, profiles.decodeString(guid))
                println("Actual ${if (tv) "TV" else "mobile"} editor: cancel preserved exact stored profile.")
            }
            open(guid, tv).use { scenario ->
                val labels = labels(scenario)
                acknowledge(labels)
                // A real edit invalidates the acknowledgment. Invalid raw text
                // must not be coerced silently or saved as an apparently valid route.
                editTcp(labels, tv, "128", "999999")
                compose.onNodeWithText(NoraMuxReviewPolicy.issueText(NoraMuxReviewPolicy.Issue.POOL_RANGE))
                    .performScrollTo().assertIsDisplayed()
                compose.onNodeWithContentDescription(labels.save).assertIsDisplayed().performClick()
                compose.waitForIdle()
                assertEquals(Lifecycle.State.RESUMED, scenario.state)
                assertEquals(original, profiles.decodeString(guid))
                editTcp(labels, tv, "999999", "129")
                // Saving valid fields without fresh confirmation retains review.
                exitEditor(scenario, labels.save)
                val saved = checkNotNull(MmkvManager.decodeServerConfig(guid))
                assertEquals(129, saved.muxMaxInnerConns)
                assertEquals("UDP_BYPASS", saved.noraLegacyMuxReview)
                assertFalse(CoreConfigManager.getV2rayConfig(app, guid).status)
                assertEquals(guid, MmkvManager.getSelectServer())
                println("Actual ${if (tv) "TV" else "mobile"} editor: invalid input blocked; edit invalidated acknowledgment.")
            }
            open(guid, tv).use { scenario ->
                val labels = labels(scenario)
                acknowledge(labels)
                exitEditor(scenario, labels.save)
                val saved = checkNotNull(MmkvManager.decodeServerConfig(guid))
                assertNull(saved.noraLegacyMuxReview)
                assertEquals(listOf(129, 8, 1024, 2048), listOf(saved.muxMaxInnerConns,
                    saved.muxXudpMaxInnerConns, saved.muxMaxReuseTimes, saved.muxXudpMaxReuseTimes))
                assertEquals("reject", saved.muxXudpProxyUDP443)
                assertEquals(listOf(guid), MmkvManager.decodeAllServerList())
                assertEquals(guid, MmkvManager.getSelectServer())
                assertTrue(CoreConfigManager.getV2rayConfig(app, guid).status)
                assertTrue(CoreConfigManager.getV2rayConfig4Speedtest(app, guid).status)
                println("Actual ${if (tv) "TV" else "mobile"} editor: explicit save cleared review and kept exact GUID.")
            }
        } finally {
            MmkvManager.removeServer(guid)
        }
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
    }

    @Test fun mobileReviewSave() = exercise(false)
    @Test fun tvReviewSave() = exercise(true)
}
