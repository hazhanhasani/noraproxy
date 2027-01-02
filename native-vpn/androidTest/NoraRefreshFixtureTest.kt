package com.v2ray.ang.ui.main

import android.accessibilityservice.AccessibilityService
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.ui.mobile.server.ServerUiState
import com.v2ray.ang.ui.tv.server.TvOutboundDraft
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.google.gson.JsonParser
import com.tencent.mmkv.MMKV
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Separate test APK only. Never staged into main or release sources. */
@RunWith(AndroidJUnit4::class)
class NoraRefreshFixtureTest {
    @Test fun migrateLegacyMuxAndRestoreOldBackup() {
        val app = instrumentation.targetContext
        assertEquals("app.noraproxy", app.packageName)
        assertTrue(app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
        val profiles = MMKV.mmkvWithID("PROFILE_FULL_CONFIG", MMKV.MULTI_PROCESS_MODE)
        val settings = MMKV.mmkvWithID("SETTING", MMKV.MULTI_PROCESS_MODE)
        val raws = MMKV.mmkvWithID("SERVER_RAW", MMKV.MULTI_PROCESS_MODE)
        assertEquals(0L, profiles.count())
        val marker = "nora_legacy_mux_migration_v1"
        val keys = listOf("pref_mux_enabled", "pref_mux_concurrency", "pref_mux_xudp_concurrency", "pref_mux_xudp_quic")
        assertTrue(keys.none { settings.containsKey(it) })
        val folder = java.io.File(app.cacheDir, "nora-qa-old-backup-" + UUID.randomUUID())
        assertTrue(folder.mkdir())
        var ids: List<String> = emptyList()
        try {
            val uuid = UUID.nameUUIDFromBytes("nora-qa-mux".toByteArray(Charsets.UTF_8))
            val payload = "vless://$uuid@127.0.0.1:43020?encryption=none&type=tcp#Legacy-Mux"
            assertEquals(1, AngConfigManager.importBatchConfig(payload, "", true).first)
            ids = MmkvManager.decodeAllServerList()
            val id = ids.single()
            val beforeSelection = MmkvManager.getSelectServer()
            val beforeIndex = ids.toList()
            val raw = JsonParser.parseString(profiles.decodeString(id)).asJsonObject.apply {
                listOf("muxEnabled", "muxMaxInnerConns", "muxXudpMaxInnerConns", "muxXudpProxyUDP443",
                    "muxMaxReuseTimes", "muxXudpMaxReuseTimes", "noraLegacyMuxReview").forEach { remove(it) }
                addProperty("noraQaUnknownField", "preserve-original")
            }.toString()
            assertTrue(profiles.encode(id, raw))
            assertTrue(settings.encode(keys[0], true))
            assertTrue(settings.encode(keys[1], "8"))
            assertTrue(settings.encode(keys[2], "8"))
            assertTrue(settings.encode(keys[3], "reject"))
            settings.remove(marker)
            settings.sync()
            profiles.sync()
            assertTrue(MmkvManager.backupNoraToDirectory(folder.absolutePath) > 0)
            fun assertMigrated() {
                val migrated = checkNotNull(MmkvManager.decodeServerConfig(id))
                assertEquals(true, migrated.muxEnabled)
                assertEquals(128, migrated.muxMaxInnerConns)
                assertEquals(8, migrated.muxXudpMaxInnerConns)
                assertEquals("reject", migrated.muxXudpProxyUDP443)
                assertEquals(1024, migrated.muxMaxReuseTimes)
                assertEquals(1024, migrated.muxXudpMaxReuseTimes)
                assertEquals("preserve-original", JsonParser.parseString(profiles.decodeString(id)).asJsonObject.get("noraQaUnknownField").asString)
                assertEquals(beforeIndex, MmkvManager.decodeAllServerList())
                assertEquals(beforeSelection, MmkvManager.getSelectServer())
                assertEquals("complete", settings.decodeString(marker))
            }
            assertTrue(MmkvManager.ensureNoraMuxMigration())
            assertMigrated()
            val migratedBytes = profiles.decodeString(id)
            assertTrue(MmkvManager.ensureNoraMuxMigration())
            assertEquals(migratedBytes, profiles.decodeString(id))
            // A corrupted private journal must not silently proceed with new defaults.
            assertTrue(settings.encode(marker, "{bad"))
            assertFalse(MmkvManager.ensureNoraMuxMigration())
            assertFalse(CoreConfigManager.getV2rayConfig(app, id).status)
            assertFalse(CoreConfigManager.getV2rayConfig4Speedtest(app, id).status)
            assertEquals(migratedBytes, profiles.decodeString(id))
            // A restored old archive must migrate again before restarting the service.
            assertTrue(MmkvManager.restoreNoraBackup(folder.absolutePath))
            assertMigrated()
        } finally {
            ids.forEach { id -> MmkvManager.removeServer(id); raws.remove(id) }
            keys.forEach { settings.remove(it) }
            settings.remove(marker)
            assertTrue(MmkvManager.ensureNoraMuxMigration())
            folder.deleteRecursively()
        }
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
    }

    @Test fun legacyCustomConfigsUseNativeFlatRuntimeWithoutChangingRawStorage() {
        val app = instrumentation.targetContext
        assertEquals("app.noraproxy", app.packageName)
        assertTrue(app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
        val prefs = MMKV.mmkvWithID("SETTING", MMKV.MULTI_PROCESS_MODE)
        val oldMode = prefs.decodeString(AppConfig.PREF_MODE)
        val rawOutbound = """{"tag":"legacy-proxy","protocol":"socks","settings":{"servers":[{"address":"127.0.0.1","port":43021,"users":[{"user":"fixture","pass":"test-only"}]}]}}"""
        val full = """{"remarks":"Legacy fixture","inbounds":[],"outbounds":[$rawOutbound],"routing":{"rules":[]}}"""
        val ids = mutableListOf<String>()
        try {
            // No TUN, no external traffic: exercise the exact compiled Xray core
            // with a disposable loopback-only configuration.
            assertTrue(prefs.encode(AppConfig.PREF_MODE, "PROXY"))
            assertEquals(1, AngConfigManager.importBatchConfig(full, "", true).first)
            val guid = MmkvManager.decodeAllServerList().single()
            ids.add(guid)
            assertEquals(full, MmkvManager.decodeServerRaw(guid))
            val fullBuild = CoreConfigManager.getV2rayConfig(app, guid)
            val pingBuild = CoreConfigManager.getV2rayConfig4Speedtest(app, guid)
            assertTrue(fullBuild.errorMessage, fullBuild.status)
            assertTrue(pingBuild.errorMessage, pingBuild.status)
            for (build in listOf(fullBuild, pingBuild)) {
                val proxy = JsonParser.parseString(build.content).asJsonObject.getAsJsonArray("outbounds")[0].asJsonObject
                val flat = proxy.getAsJsonObject("settings")
                assertEquals("127.0.0.1", flat.get("address").asString)
                assertEquals("fixture", flat.get("user").asString)
                assertEquals("test-only", flat.get("pass").asString)
                assertFalse(flat.has("servers"))
            }
            com.v2ray.ang.core.CoreNativeManager.initCoreEnv(app)
            val core = libv2ray.Libv2ray.newCoreController(null)
            try {
                core.startLoop(fullBuild.content, 0)
                assertTrue(core.isRunning)
            } finally { core.stopLoop() }
            assertFalse(core.isRunning)
            assertEquals(full, MmkvManager.decodeServerRaw(guid))

            // Legacy Mux cannot silently be ignored by the upgraded Go core.
            val disputed = full.replace("\"protocol\":\"socks\"", "\"protocol\":\"socks\",\"mux\":{\"enabled\":true}")
            MmkvManager.encodeServerRaw(guid, disputed)
            for (build in listOf(CoreConfigManager.getV2rayConfig(app, guid), CoreConfigManager.getV2rayConfig4Speedtest(app, guid))) {
                assertFalse(build.status)
                assertTrue(build.content.isEmpty())
                assertEquals(NoraLegacyCustomConfig.Reason.MUX.message, build.errorMessage)
            }
            assertEquals(disputed, MmkvManager.decodeServerRaw(guid))
            MmkvManager.removeServer(guid)

            // Standalone custom outbounds must not lose nested settings during
            // import, or silently shorten the selected generated route.
            assertEquals(1, AngConfigManager.importBatchConfig(rawOutbound, "", true).first)
            val standalone = MmkvManager.decodeAllServerList().single()
            ids.add(standalone)
            assertEquals(rawOutbound, MmkvManager.decodeServerRaw(standalone))
            assertEquals("127.0.0.1", MmkvManager.decodeServerConfig(standalone)?.server)
            val output = CoreConfigManager.getV2rayConfig(app, standalone)
            assertTrue(output.errorMessage, output.status)
            val proxy = JsonParser.parseString(output.content).asJsonObject.getAsJsonArray("outbounds")
                .map { it.asJsonObject }.single { it.get("tag").asString == "proxy" }
            assertEquals("fixture", proxy.getAsJsonObject("settings").get("user").asString)
            val ambiguous = rawOutbound.replace("\"port\":43021", "\"port\":43021,\"unknown\":true")
            MmkvManager.encodeServerRaw(standalone, ambiguous)
            for (blocked in listOf(CoreConfigManager.getV2rayConfig(app, standalone), CoreConfigManager.getV2rayConfig4Speedtest(app, standalone))) {
                assertFalse(blocked.status)
                assertTrue(blocked.content.isEmpty())
                assertEquals(NoraLegacyCustomConfig.Reason.ENDPOINT.message, blocked.errorMessage)
            }
            assertEquals(ambiguous, MmkvManager.decodeServerRaw(standalone))
        } finally {
            val rawStorage = MMKV.mmkvWithID("SERVER_RAW", MMKV.MULTI_PROCESS_MODE)
            ids.forEach { MmkvManager.removeServer(it); rawStorage.remove(it) }
            rawStorage.sync()
            if (oldMode == null) prefs.remove(AppConfig.PREF_MODE) else prefs.encode(AppConfig.PREF_MODE, oldMode)
            prefs.sync()
        }
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
    }

    @Test fun reviewedMuxProfilesRemainVisibleAndEditorDraftsPreserveInputs() {
        val app = instrumentation.targetContext
        assertEquals("app.noraproxy", app.packageName)
        assertTrue(app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
        val uuid = UUID.nameUUIDFromBytes("nora-qa-review".toByteArray(Charsets.UTF_8))
        val payload = "vless://$uuid@127.0.0.1:43021?encryption=none&type=tcp#Review-Mux"
        assertEquals(1, AngConfigManager.importBatchConfig(payload, "", true).first)
        val guid = MmkvManager.decodeAllServerList().single()
        try {
            val profile = checkNotNull(MmkvManager.decodeServerConfig(guid)).apply {
                noraLegacyMuxReview = "UDP_BYPASS"
                muxEnabled = true
                muxMaxInnerConns = 128
                muxXudpMaxInnerConns = 8
                muxXudpProxyUDP443 = "reject"
                muxMaxReuseTimes = 1024
                muxXudpMaxReuseTimes = 2048
            }
            MmkvManager.encodeServerConfig(guid, profile)
            val actual = NoraRouteSelector.load("").single()
            assertEquals("UDP_BYPASS", actual.muxReview)
            assertFalse(actual.launchable)
            assertEquals(listOf(guid), NoraRouteSelector.locationsInOrder(listOf(actual)).map { it.guid })
            assertTrue(NoraRouteSelector.load("", launchableOnly = true).isEmpty())
            assertNull(NoraRouteSelector.forConnection(listOf(actual), null, guid))
            assertEquals(0, NoraRouteCounts.from(listOf(actual)).total)
            assertFalse(CoreConfigManager.getV2rayConfig(app, guid).status)
            assertFalse(CoreConfigManager.getV2rayConfig4Speedtest(app, guid).status)
            // A reviewed dependency must fail the entire selected route. A
            // skipped conversion would otherwise shorten the chain silently.
            val group = UUID.randomUUID().toString()
            val subscription = SubscriptionItem(remarks = "Review chain fixture", enabled = true)
            MmkvManager.encodeSubscription(group, subscription)
            try {
                assertEquals(1, AngConfigManager.importBatchConfig(
                    "vless://$uuid@127.0.0.1:43022?encryption=none&type=tcp#Allowed-Mux",
                    group, true).first)
                val permitted = MmkvManager.decodeServerList(group).single()
                assertTrue(CoreConfigManager.getV2rayConfig(app, permitted).status)
                assertTrue(CoreConfigManager.getV2rayConfig4Speedtest(app, permitted).status)
                subscription.prevProfile = profile.remarks
                MmkvManager.encodeSubscription(group, subscription)
                assertFalse(CoreConfigManager.getV2rayConfig(app, permitted).status)
                assertFalse(CoreConfigManager.getV2rayConfig4Speedtest(app, permitted).status)
                subscription.prevProfile = null
                MmkvManager.encodeSubscription(group, subscription)
                assertTrue(CoreConfigManager.getV2rayConfig(app, permitted).status)
            } finally {
                MmkvManager.removeSubscription(group)
            }
            instrumentation.runOnMainSync {
                val phone = ServerUiState.fromProfileItem(profile)
                phone.remarks = "Ordinary mobile edit"
                val unapproved = phone.toProfileItem(profile)
                assertEquals("UDP_BYPASS", unapproved.noraLegacyMuxReview)
                assertEquals(NoraMuxReviewPolicy.Resolution.Keep, unapproved.noraMuxResolution(false))
                phone.noraMuxTcpInput = "999999999999"
                assertNotNull(phone.noraMuxInput().inputIssue())
                phone.noraMuxTcpInput = "128"
                phone.noraMuxAcknowledged = true
                val choice = phone.toProfileItem(profile)
                assertEquals(NoraMuxReviewPolicy.Resolution.Clear, choice.noraMuxResolution(true))
                assertEquals("UDP_BYPASS", choice.noraLegacyMuxReview) // not cleared until actual save action
                phone.noraMuxUdpInput = "9"
                assertFalse(phone.noraMuxAcknowledged)
                val tv = TvOutboundDraft(profile)
                val ordinary = tv.toProfileItem(profile)
                assertEquals(listOf(128, 8, 1024, 2048), listOf(ordinary.muxMaxInnerConns,
                    ordinary.muxXudpMaxInnerConns, ordinary.muxMaxReuseTimes, ordinary.muxXudpMaxReuseTimes))
                assertEquals("UDP_BYPASS", ordinary.noraLegacyMuxReview)
                tv.noraMuxUdpInput.setTextAndPlaceCursorAtEnd("invalid")
                assertNotNull(tv.noraMuxInput().inputIssue())
                tv.noraMuxUdpInput.setTextAndPlaceCursorAtEnd("8")
                assertEquals(NoraMuxReviewPolicy.Resolution.Keep, tv.toProfileItem(profile).noraMuxResolution(false))
                assertEquals(NoraMuxReviewPolicy.Resolution.Clear, tv.toProfileItem(profile).noraMuxResolution(true))
                tv.noraMuxAcknowledged = true
                tv.noraMuxUdpInput.setTextAndPlaceCursorAtEnd("9")
                assertFalse(tv.noraMuxAcknowledged)
            }
        } finally {
            MmkvManager.removeServer(guid)
        }
        assertTrue(MmkvManager.decodeAllServerList().isEmpty())
    }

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
        // A successful batch replacement (not a mock or failed socket) must
        // preserve the local Mux decision across regenerated profile GUIDs.
        val oldGuid = MmkvManager.decodeServerList(group).single {
            MmkvManager.decodeServerConfig(it)?.remarks == "Local-155"
        }
        val original = checkNotNull(MmkvManager.decodeServerConfig(oldGuid)).apply {
            muxEnabled = true
            muxMaxInnerConns = 128
            muxXudpMaxInnerConns = 8
            muxXudpProxyUDP443 = "reject"
            muxMaxReuseTimes = 1024
            muxXudpMaxReuseTimes = 1024
        }
        MmkvManager.encodeServerConfig(oldGuid, original)
        val replaced = AngConfigManager.importBatchConfig(profiles, group, false)
        assertEquals(156, replaced.first)
        assertEquals(0, replaced.second)
        assertEquals(156, MmkvManager.decodeServerList(group).size)
        val refreshedGuid = MmkvManager.decodeServerList(group).single {
            MmkvManager.decodeServerConfig(it)?.remarks == "Local-155"
        }
        assertNotEquals(oldGuid, refreshedGuid)
        val refreshed = checkNotNull(MmkvManager.decodeServerConfig(refreshedGuid))
        assertEquals(true, refreshed.muxEnabled)
        assertEquals(128, refreshed.muxMaxInnerConns)
        assertEquals(8, refreshed.muxXudpMaxInnerConns)
        assertEquals("reject", refreshed.muxXudpProxyUDP443)
        assertEquals(1024, refreshed.muxMaxReuseTimes)
        assertEquals(1024, refreshed.muxXudpMaxReuseTimes)
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, group)
        assertEquals(group, MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, ""))
    }

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val count = "۱۵۶"
    private val cancel = "لغو به‌روزرسانی"
    private val ping = "پینگ"
    private val refresh = "به‌روزرسانی همه"

    private data class VisibleNode(val label: String, val click: AccessibilityNodeInfo?, val bottom: Int,
        val selected: Boolean, val enabled: Boolean, val actions: List<Int>)
    private fun visibleNodes(): List<VisibleNode> {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return emptyList()
        val rows = mutableListOf<VisibleNode>()
        fun walk(node: AccessibilityNodeInfo, ancestor: AccessibilityNodeInfo?) {
            val control = if (!node.isEnabled) null else if (node.isClickable) node else ancestor
            if (node.packageName?.toString() == "app.noraproxy" && node.isVisibleToUser) {
                val bounds = Rect().also { node.getBoundsInScreen(it) }
                for (label in listOfNotNull(node.text?.toString(), node.contentDescription?.toString())) {
                    rows += VisibleNode(label, control, bounds.bottom, node.isSelected, node.isEnabled, node.actionList.map { it.id })
                }
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { walk(it, control) }
            }
        }
        walk(root, null)
        return rows
    }

    private fun await(description: String, timeoutMs: Long = 8_000, probe: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        do {
            if (probe()) return
            SystemClock.sleep(80)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Timed out: $description")
    }

    private fun control(rows: List<VisibleNode>, title: String): AccessibilityNodeInfo? =
        rows.filter { it.label == title && it.click != null }.maxByOrNull { it.bottom }?.click

    private fun click(node: AccessibilityNodeInfo, title: String) {
        assertTrue("Real accessibility action failed: $title",
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun clickVisible(title: String) {
        var evidence = ""
        try {
            await("enabled $title") {
                var rows = visibleNodes()
                var node = control(rows, title)
                // Android's accessibility client may retain the prior selected tab after
                // the same Compose node is reused. Requery the real platform window;
                // do not synthesize a click on a disabled or non-clickable node.
                if (node == null && rows.any { it.label == title } && Build.VERSION.SDK_INT >= 34) {
                    val before = rows.filter { it.label == title }.map { "selected=${it.selected}:enabled=${it.enabled}:actions=${it.actions}" }
                    if (instrumentation.uiAutomation.clearCache()) {
                        rows = visibleNodes()
                        node = control(rows, title)
                        if (node != null) println("Fresh accessibility cache restored action $title: $before")
                    }
                }
                if (node == null) {
                    val root = instrumentation.uiAutomation.rootInActiveWindow
                    evidence = "window=${root?.packageName} class=${root?.className} " +
                        "matching=${rows.filter { title in it.label }.map { "${it.label}:clickable=${it.click != null}:bottom=${it.bottom}:selected=${it.selected}:enabled=${it.enabled}:actions=${it.actions}" }} " +
                        "controls=${rows.takeLast(28).map { "${it.label}:clickable=${it.click != null}:bottom=${it.bottom}" }}"
                    return@await false
                }
                click(node, title)
                true
            }
        } catch (failure: AssertionError) {
            throw AssertionError("Navigation $title: $evidence", failure)
        }
    }

    private fun fixtureState(port: Int, path: String): String {
        require(path in setOf("qa-state", "qa-ping"))
        val connection = URL("http://127.0.0.1:$port/$path")
            .openConnection(Proxy.NO_PROXY) as HttpURLConnection
        connection.connectTimeout = 1_000
        connection.readTimeout = 1_000
        connection.instanceFollowRedirects = false
        try {
            assertEquals(200, connection.responseCode)
            return connection.inputStream.bufferedReader(Charsets.US_ASCII).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun socketState(port: Int): Pair<Int, Int> {
        val counts = fixtureState(port, "qa-state").split(",")
        assertEquals(2, counts.size)
        return counts[0].toInt() to counts[1].toInt()
    }

    private fun pingConnections(port: Int) = fixtureState(port, "qa-ping").toInt()

    private fun modelAt(stage: Stage): MainViewModel? {
        var vm: MainViewModel? = null
        instrumentation.runOnMainSync {
            vm = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage)
                .filterIsInstance<MainActivity>().singleOrNull()?.noraModel()
        }
        return vm
    }

    private fun currentModel(): MainViewModel =
        checkNotNull(modelAt(Stage.RESUMED)) { "MainActivity is not resumed" }

    private fun launchMain() {
        val command = "am start -n app.noraproxy/com.v2ray.ang.ui.mobile.main.MainActivity " +
            "-a android.intent.action.MAIN -c android.intent.category.LAUNCHER"
        val launchResult = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText() }
        assertFalse("Unable to start main activity", "Error:" in launchResult)
    }

    private fun verifyBackgroundReturn(port: Int, expected: Pair<Int, Int>) {
        val vm = currentModel()
        val pings = pingConnections(port)
        assertTrue("HOME action did not run",
            instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
        await("same main activity stopped, not finished") { modelAt(Stage.STOPPED) === vm }
        assertEquals("Unexpected background HTTP request", expected, socketState(port))
        launchMain()
        await("same main ViewModel resumed") {
            assertEquals("Returning to running app triggered another refresh", expected, socketState(port))
            modelAt(Stage.RESUMED) === vm
        }
        // The existing locations tab must still expose the cached list after each resume.
        // Re-selecting an already-selected tab is not part of the app-switch journey.
        try {
            await("cached individual locations after returning") { hasCachedLocations(visibleNodes()) }
        } catch (failure: AssertionError) {
            val window = instrumentation.uiAutomation.rootInActiveWindow?.packageName
            val labels = visibleNodes().map { it.label }.take(35)
            throw AssertionError("Resumed UI window=$window labels=$labels socket=${socketState(port)} " +
                "pings=${pingConnections(port)}", failure)
        }
        val deadline = SystemClock.elapsedRealtime() + 3_000
        do {
            assertEquals("Returning to running app triggered another refresh", expected, socketState(port))
            assertEquals("Returning to running app launched another real ping", pings, pingConnections(port))
            assertFalse("Returning to running app started an automatic ping", vm.uiState.value.isTesting)
            assertFalse("Returning to running app started an automatic refresh", NoraForegroundSubscriptions.running.value)
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
    }

    private fun modelEvidence(vm: MainViewModel): String {
        val assets = runBlocking { withTimeoutOrNull(100) { vm.awaitNoraAssets(); true } ?: false }
        return "assets=$assets available=${NoraVisits.available()} busy=${NoraVisits.busy.value} " +
            "refresh=${NoraForegroundSubscriptions.running.value} profiles=${NoraForegroundSubscriptions.hasPingProfiles()} " +
            "testing=${vm.uiState.value.isTesting} progress=${vm.noraGlobalPingProgress.value} " +
            "completed=${vm.noraGlobalPingCompletedAtMs.value != null} timeout=${vm.noraGlobalPingTimedOut.value} " +
            "power=${vm.noraPower.state.value.pending} permission=${vm.noraPermissionPending.value} " +
            "switching=${vm.noraSessionClock.value.isSwitching}"
    }

    private fun hasCachedLocations(rows: List<VisibleNode>): Boolean =
        rows.any { "$count لوکیشن" == it.label } && rows.any { "کشور نامشخص" in it.label }

    private fun searchLocation(query: String) {
        await("editable location search") {
            val root = instrumentation.uiAutomation.rootInActiveWindow ?: return@await false
            fun editable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.isVisibleToUser && node.isEnabled && node.isEditable &&
                    node.packageName?.toString() == "app.noraproxy") return node
                for (index in 0 until node.childCount) {
                    node.getChild(index)?.let { editable(it) }?.let { return it }
                }
                return null
            }
            val field = editable(root) ?: return@await false
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
            }
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }
    }

    private fun closeLiveRequest(port: Int, attempt: Int, node: AccessibilityNodeInfo) {
        assertEquals("Socket must be open before user taps cancel", attempt to (attempt - 1), socketState(port))
        click(node, cancel)
        await("real socket closure $attempt", 5_000) { socketState(port) == (attempt to attempt) }
    }

    private fun verifyCachedSubscription() {
        await("cached group and restored pre-refresh status") {
            val rows = visibleNodes()
            val ready = control(rows, refresh) != null
            val cached = rows.any { "$count کانفیگ" in it.label }
            if (!ready || !cached) return@await false
            val failed = listOf("دریافت اشتراک ناموفق", "پاسخ ناقص یا ناسازگار بود",
                "کانفیگ قابل استفاده پیدا نشد", "آخرین تلاش ناموفق بود")
            assertFalse("Subscription failed instead of cancelling",
                rows.any { row -> failed.any { it in row.label } })
            true
        }
    }

    @Test fun exerciseLiveRefresh() {
        val app = instrumentation.targetContext
        assertEquals("app.noraproxy", app.packageName)
        assertTrue(app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val port = InstrumentationRegistry.getArguments().getString("fixturePort")?.toIntOrNull()
            ?: error("Missing fixture port")
        require(port in 1024..65535)
        val group = "6a4fa171-7ae4-455f-893d-a93088b92816"
        assertEquals(156, MmkvManager.decodeServerList(group).size)
        assertEquals("http://127.0.0.1:$port/subscription", MmkvManager.decodeSubscription(group)?.url)
        assertEquals(0 to 0, socketState(port))
        // A genuine cold Activity launch starts the first refresh.
        val started = SystemClock.elapsedRealtime()
        launchMain()
        clickVisible("لوکیشن‌ها")
        val entered = SystemClock.elapsedRealtime() - started
        // Track the exact labels seen in a single accessibility snapshot.
        // On failure retain only synthetic timing/semantics and current model
        // state: distinguish an actual timeout from a stale/slow UI snapshot.
        var evidence = ""
        var attempts = 0
        try {
            await("156 cached routes and active cancellation during first request", 12_000) {
                val beforeSnapshot = SystemClock.elapsedRealtime()
                val rows = visibleNodes()
                val snapshotMs = SystemClock.elapsedRealtime() - beforeSnapshot
                val action = control(rows, cancel)
                val saved = hasCachedLocations(rows)
                val socket = socketState(port)
                attempts++
                evidence = "cached=$saved cancel=${action != null} ping=${control(rows, ping) != null} socket=$socket " +
                    "enteredMs=$entered snapshotMs=$snapshotMs elapsedMs=${SystemClock.elapsedRealtime() - started} " +
                    "attempts=$attempts cancelNodes=${rows.filter { cancel in it.label }.map { "enabled=${it.enabled}:actions=${it.actions}" }} " +
                    "pingNodes=${rows.filter { it.label == ping }.map { "enabled=${it.enabled}:actions=${it.actions}" }}"
                if (!saved || action == null || socket != (1 to 0)) return@await false
                assertNull("Ping must be disabled while refresh is running", control(rows, ping))
                closeLiveRequest(port, 1, action)
                true
            }
        } catch (failure: AssertionError) {
            val model = runCatching { modelEvidence(currentModel()) }.getOrElse { "unavailable" }
            throw AssertionError("Cold refresh UI evidence: $evidence model=[$model]", failure)
        }
        await("cached locations and available ping after cancellation") {
            val rows = visibleNodes()
            hasCachedLocations(rows) && control(rows, ping) != null
        }
        assertEquals("Navigation duplicated refresh", 1 to 1, socketState(port))
        // App switch (not task removal or process death) must never be treated as a cold entry.
        repeat(2) { verifyBackgroundReturn(port, 1 to 1) }
        await("cached individual locations after returning") { hasCachedLocations(visibleNodes()) }
        // The last distinct config remains directly searchable, not hidden behind a country card.
        searchLocation("Local-155")
        await("exact config and individual result count") {
            val rows = visibleNodes()
            rows.any { it.label == "۱ لوکیشن" } && rows.any { it.label == "Local-155" }
        }
        searchLocation("")
        await("all individual routes restored") { hasCachedLocations(visibleNodes()) }
        assertEquals("Searching triggered network work", 1 to 1, socketState(port))
        assertEquals("Searching triggered real ping", 0, pingConnections(port))
        clickVisible("اشتراک")
        verifyCachedSubscription()
        clickVisible(refresh)
        await("manual refresh opened a second live socket") {
            val action = control(visibleNodes(), cancel)
            if (action == null || socketState(port) != (2 to 1)) return@await false
            closeLiveRequest(port, 2, action)
            true
        }
        verifyCachedSubscription()
        clickVisible("لوکیشن‌ها")
        await("cached locations after manual cancellation") { hasCachedLocations(visibleNodes()) }
        assertEquals("Entry or refresh unexpectedly measured a route", 0, pingConnections(port))
        val vm = currentModel()
        val previousCompleted = vm.noraGlobalPingCompletedAtMs.value
        val before = modelEvidence(vm)
        clickVisible(ping)
        var uiSeen = false
        var modelSeen = false
        val startedAt = SystemClock.elapsedRealtime()
        try {
            await("manual ping starts real TCP measurement and shows progress", 24_000) {
                val rows = visibleNodes()
                uiSeen = uiSeen || rows.any { row ->
                    listOf("در حال سنجش؛ نمایش آخرین نتیجه", "آخرین سنجش:", "پیشرفت سنجش:",
                        "توقف").any { it in row.label }
                }
                modelSeen = modelSeen || vm.noraGlobalPingProgress.value != null ||
                    vm.noraGlobalPingCompletedAtMs.value != previousCompleted
                assertEquals("Manual ping caused another subscription request", 2 to 2, socketState(port))
                pingConnections(port) > 0 && uiSeen && modelSeen
            }
        } catch (failure: AssertionError) {
            throw AssertionError("Manual ping evidence: before=[$before] after=[${modelEvidence(vm)}] " +
                "ui=$uiSeen model=$modelSeen tcp=${pingConnections(port)} elapsed=${SystemClock.elapsedRealtime() - startedAt}", failure)
        }
        val deadline = SystemClock.elapsedRealtime() + 3_000
        do {
            assertEquals("Manual ping caused another subscription request", 2 to 2, socketState(port))
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        assertEquals(156, MmkvManager.decodeServerList(group).size)
    }
}
