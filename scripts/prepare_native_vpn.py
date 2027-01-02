#!/usr/bin/env python3
"""Build-time NoraProxy UI overlay onto PINNED upstream; preserve Xray routing."""
from pathlib import Path
import json
import re
import shutil
import subprocess

if __package__:
    from .nora_subscription_privacy import protect_subscription_refresh_logs
    from .nora_visit_overlay import apply_visit_overlay
    from .nora_auto_exit_overlay import apply_auto_exit_overlay
    from .nora_protocols import stage_protocols
    from .nora_geo_asset_tests import prepare_geo_asset_tests
    from .nora_theme_geo_overlay import prepare_nora_theme_geography
    from .nora_settings_overlay import apply_settings_overlay
    from .nora_advanced_overlay import apply_advanced_overlay
    from .nora_mux_review_overlay import apply_mux_review_overlay
    from .nora_mux_migration_overlay import apply_mux_migration_overlay
    from .nora_legacy_custom_overlay import apply_legacy_custom_overlay
else:
    from nora_subscription_privacy import protect_subscription_refresh_logs
    from nora_visit_overlay import apply_visit_overlay
    from nora_auto_exit_overlay import apply_auto_exit_overlay
    from nora_protocols import stage_protocols
    from nora_geo_asset_tests import prepare_geo_asset_tests
    from nora_theme_geo_overlay import prepare_nora_theme_geography
    from nora_settings_overlay import apply_settings_overlay
    from nora_advanced_overlay import apply_advanced_overlay
    from nora_mux_review_overlay import apply_mux_review_overlay
    from nora_mux_migration_overlay import apply_mux_migration_overlay
    from nora_legacy_custom_overlay import apply_legacy_custom_overlay

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = ROOT / "upstream"
APP = UPSTREAM / "V2rayNG" / "app"
SRC = APP / "src/main"
# v2rayNG 2.4.10 pre-release tag, 2026-12-31.
PIN = "e20a08af60cdf2fe6675421ddc7991f94b23e8e6"
PROTECTED = (
    "java/com/v2ray/ang/core/CoreServiceManager.kt",
    "java/com/v2ray/ang/core/CoreConfigManager.kt",
    "java/com/v2ray/ang/service/CoreVpnService.kt",
)

def replace(path, old, new):
    value = path.read_text(encoding="utf-8")
    if old not in value:
        raise SystemExit("Missing known pinned upstream anchor in " + str(path) + ": " + old[:90])
    path.write_text(value.replace(old, new, 1), encoding="utf-8")

def configure_nora_debug_build(gradle):
    # Disposable debug and instrumentation builds must never initialize the real
    # ad network or embed the production placement IDs. Release inherits defaults.
    replace(gradle, '    buildTypes {\n        release {',
            '    buildTypes {\n        debug {\n'
            '            versionNameSuffix = "-dev"\n'
            '            manifestPlaceholders["TapsellMediationAppKey"] = "00000000-0000-0000-0000-000000000000"\n'
            '            buildConfigField("boolean", "NORA_TAPSELL_ENABLED", "false")\n'
            '            buildConfigField("String", "NORA_TAPSELL_INTERSTITIAL_ZONE_ID", ' +
            json.dumps('""') + ')\n'
            '        }\n        release {')


def configure_kotlin_android_plugin(settings):
    # Resolve Kotlin plugins from their published modules without depending on
    # marker availability. Both versions still come from the pinned catalog.
    replace(settings, "pluginManagement {\n", """pluginManagement {
    resolutionStrategy {
        eachPlugin {
            requested.version?.let { version ->
                when (requested.id.id) {
                    "org.jetbrains.kotlin.android" ->
                        useModule("org.jetbrains.kotlin:kotlin-gradle-plugin:$version")
                    "org.jetbrains.kotlin.plugin.compose" ->
                        useModule("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$version")
                    else -> Unit
                }
            }
        }
    }
""")


def preserve_nora_ping_results(view_model):
    # The native test workers still perform the measurements and publish results.
    # Retain the last measured values while a fresh batch is in progress.
    source = view_model.read_text(encoding="utf-8")
    start = source.index("    fun testAllRealPing(onlyTcp: Boolean = false) {")
    end = source.index("    private fun cancelPendingTestResults()", start)
    old = source[start:end]
    first = old.index("        mutableServerGroupState(groupId).update")
    last = old.index("        val request = testRequests.beginBulk(groupId)", first)
    new = old[:first] + "        noraBulkIsReal = !onlyTcp\n" + old[last:]
    first = new.index("            withContext(ioDispatcher) {")
    last = new.index("            sendMsg2TestService(message, request.id)", first)
    new = new[:first] + new[last:]
    new += """    // One Xray worker batch for the enabled groups, independent of the selected tab.
    internal fun startNoraGlobalPing() {
        if (testRequests.bulk != null || uiState.value.isTesting) return
        cancelPendingTestResults()
        noraBulkIsReal = true
        val request = testRequests.beginBulk("")
        noraGlobalPingRequestId = request.id
        _noraGlobalPingTimedOut.value = false
        noraBatchTimeout.start(request.id)
        _noraGlobalPingProgress.value = 0
        val message = TestServiceMessage(
            key = AppConfig.MSG_MEASURE_CONFIG_START,
            onlyTcp = false,
            noraAllEnabledGroups = true
        )
        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }
        bulkTestJob = viewModelScope.launch { sendMsg2TestService(message, request.id) }
    }

"""
    replace(view_model, old, new)
    replace(view_model, "    private val testRequests = MainTestRequests()\n",
            "    private val testRequests = MainTestRequests()\n"
            "    private var noraBulkIsReal = false\n"
            "    private val noraBatchResults = mutableMapOf<String, Long>()\n"
            "    private val _noraCompletedProbe = MutableStateFlow<Triple<String, String, Map<String, Long>>?>(null)\n"
            "    internal val noraCompletedProbe = _noraCompletedProbe.asStateFlow()\n"
            "    internal val noraProbe = NoraActiveProbe(viewModelScope, onAbandoned = {\n"
            "        if (testRequests.bulk == null) resetTestStatus()\n"
            "    }, stopRequest = { requestId ->\n"
            "        MessageHelper.sendMsg2Service(app, AppConfig.MSG_MEASURE_DELAY_CANCEL, requestId)\n"
            "    })\n"
            "    private var noraGlobalPingRequestId: String? = null\n"
            "    private val _noraGlobalPingTimedOut = MutableStateFlow(false)\n"
            "    internal val noraGlobalPingTimedOut = _noraGlobalPingTimedOut.asStateFlow()\n"
            "    private val noraBatchTimeout = com.v2ray.ang.ui.main.NoraBatchTimeout(\n"
            "        viewModelScope, { SystemClock.elapsedRealtime() }, { id ->\n"
            "            if (id == noraGlobalPingRequestId && testRequests.bulk?.id == id) {\n"
            "                cancelAllPing()\n"
            "                _noraGlobalPingTimedOut.value = true\n"
            "            }\n"
            "        }\n"
            "    )\n"
            "    private val _noraGlobalPingProgress = MutableStateFlow<Int?>(null)\n"
            "    internal val noraGlobalPingProgress = _noraGlobalPingProgress.asStateFlow()\n"
            "    private val _noraGlobalPingCompletedAtMs = MutableStateFlow<Long?>(null)\n"
            "    internal val noraGlobalPingCompletedAtMs = _noraGlobalPingCompletedAtMs.asStateFlow()\n")
    replace(view_model, "                queueTestResult(event.result, request)\n",
            "                noraBatchTimeout.progress(request.id)\n"
            "                if (noraBulkIsReal) noraBatchResults[event.result.guid] = event.result.delayMillis\n"
            "                if (request.groupId.isNotEmpty()) queueTestResult(event.result, request)\n")
    replace(view_model,
            "                    _uiState.update { it.copy(status = MainStatus.TestProgress(event.progress)) }\n",
            "                    if (event.requestId == noraGlobalPingRequestId) {\n"
            "                        noraBatchTimeout.progress(event.requestId)\n"
            "                        val completed = event.progress.substringBefore('/').toIntOrNull()\n"
            "                        val total = event.progress.substringAfter('/', \"\").toIntOrNull()\n"
            "                        if (completed != null && total != null && total > 0 && completed in 0..total) {\n"
            "                            val percent = (completed.toLong() * 100 / total).toInt()\n"
            "                            _noraGlobalPingProgress.update { maxOf(it ?: 0, percent) }\n"
            "                        }\n"
            "                    } else {\n"
            "                        _uiState.update { it.copy(status = MainStatus.TestProgress(event.progress)) }\n"
            "                    }\n")
    replace(view_model, "        pendingTestResults.clear()\n    }\n\n    fun testCurrentServerRealPing()",
            "        pendingTestResults.clear()\n"
            "        noraBatchTimeout.stop()\n"
            "        noraBatchResults.clear()\n"
            "        noraGlobalPingRequestId = null\n"
            "        _noraGlobalPingProgress.value = null\n"
            "    }\n\n    fun testCurrentServerRealPing()")
    replace(view_model,
            "        if (!uiState.value.isRunning) return\n"
            "        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }\n"
            '        testCurrentServerRealPingService("")\n',
            """        startNoraActiveProbe(manual = false)
    }

    internal fun startNoraActiveProbe(manual: Boolean) {
        val state = uiState.value
        val guid = state.selectedGuid ?: return
        if (!state.isRunning || state.isTesting || testRequests.bulk != null ||
            noraPower.state.value.pending || noraSessionClock.value.isSwitching) return
        val requestId = java.util.UUID.randomUUID().toString()
        if (!noraProbe.begin(requestId, NoraProbeRoute(guid, state.selectedGroupId), manual)) return
        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }
        testCurrentServerRealPingService(requestId)
""")
    replace(view_model,
            "                _uiState.update { it.copy(isTesting = false, status = MainStatus.ConnectionTest(event.result)) }\n",
            "                val live = uiState.value\n"
            "                val route = live.selectedGuid?.let { NoraProbeRoute(it, live.selectedGroupId) }\n"
            "                if (!noraProbe.complete(event.requestId, route, event.result.delayMillis,\n"
            "                        SystemClock.elapsedRealtime())) return\n"
            "                _uiState.update { state ->\n"
            "                    if (testRequests.bulk != null) state\n"
            "                    else state.copy(isTesting = false, status = MainStatus.ConnectionTest(event.result))\n"
            "                }\n")
    replace(view_model,
            "                //if (testRequests.completeCurrent(event.requestId)) resetTestStatus()\n",
            "                noraProbe.cancel(event.requestId)\n")
    replace(view_model,
            "        if (testRequests.completeBulk(requestId) == null) return\n"
            "        // The service may have saved results that the UI hasn't flushed yet.\n"
            "        if (cancelled) cancelPendingTestResults()\n"
            "        resetTestStatus()\n        viewModelScope.launch(ioDispatcher)",
            "        val request = testRequests.completeBulk(requestId) ?: return\n"
            "        // A cancelled measurement is not a completed health report.\n"
            "        if (cancelled) cancelPendingTestResults()\n"
            "        if (!cancelled && noraBulkIsReal) {\n"
            "            _noraCompletedProbe.value = Triple(request.id, request.groupId, noraBatchResults.toMap())\n"
            "        }\n"
            "        if (request.id == noraGlobalPingRequestId) {\n"
            "            noraBatchTimeout.stop()\n"
            "            if (noraBatchResults.isNotEmpty()) {\n"
            "                _noraGlobalPingCompletedAtMs.value = System.currentTimeMillis()\n"
            "            }\n"
            "            noraGlobalPingRequestId = null\n"
            "            _noraGlobalPingProgress.value = null\n"
            "        }\n"
            "        noraBatchResults.clear()\n"
            "        resetTestStatus()\n        viewModelScope.launch(ioDispatcher)")
    replace(view_model,
            "        if (!running || clearTestingText) testRequests.invalidateCurrent()\n",
            "        if (!running || clearTestingText) testRequests.invalidateCurrent()\n"
            "        if (!running || clearTestingText) noraProbe.reset()\n"
            "        noraPower.observed(running)\n")
    replace(view_model,
            "                isRunning = running,\n                isTesting = testRequests.isTesting,",
            "                isRunning = running,\n"
            "                isTesting = testRequests.isTesting || noraProbe.state.value.measuring,")
    replace(view_model, "    fun cancelAllPing() {\n",
            "    fun cancelAllPing() {\n        noraProbe.reset()\n")
    replace(view_model, "    fun updateSelectedGuid(guid: String) {\n",
            "    fun updateSelectedGuid(guid: String) {\n"
            "        if (guid != uiState.value.selectedGuid) noraProbe.reset()\n")
    replace(view_model,
            "                    _uiState.update { it.copy(isTesting = false) }\n"
            "                }\n            }\n        }\n    }\n\n    // ---------- Factory",
            "                    noraProbe.cancel(requestId)\n"
            "                }\n            }\n        }\n    }\n\n    // ---------- Factory")

    add_nora_global_ping_progress(view_model.parent.parent)


def add_nora_global_ping_progress(source_root):
    # Upstream event.text reports running / remaining, not completed / total.
    # Keep it unchanged in the notification and pass real batch counts to Nora.
    replace(source_root / "dto/RealPingEvent.kt",
            "    data class Progress(val text: String) : RealPingEvent()",
            "    data class Progress(val text: String, val completed: Int = 0, val total: Int = 0) : RealPingEvent()")
    worker = source_root / "service/RealPingWorkerService.kt"
    replace(worker,
            "    private val totalCount = AtomicInteger(0)\n",
            "    private val totalCount = AtomicInteger(0)\n"
            "    private val noraCompletedCount = AtomicInteger(0)\n")
    replace(worker,
            '                        onEvent(RealPingEvent.Progress("$left / $count"))',
            '                        onEvent(RealPingEvent.Progress("$left / $count", '
            'noraCompletedCount.incrementAndGet(), guids.size))')
    replace(source_root / "service/CoreTestService.kt",
            "                MessageHelper.sendMsg2UI(this, AppConfig.MSG_MEASURE_CONFIG_NOTIFY, event.text, requestId)",
            "                val progress = if (message.noraAllEnabledGroups) "
            '"${event.completed}/${event.total}" else event.text\n'
            "                MessageHelper.sendMsg2UI(this, AppConfig.MSG_MEASURE_CONFIG_NOTIFY, progress, requestId)")


def patch_subscription_identity(source_root):
    # Reuse the normal provider response for quota metadata and add an optional
    # per-host x-hwid to the existing subscription request. Never read hardware IDs.
    manager = source_root / "handler/AngConfigManager.kt"
    replace(manager,
            "            val requestHeaders = it.subscription.requestHeaders\n",
            "            val requestHeaders = com.v2ray.ang.ui.main.NoraSubscriptionIdentity.requestHeaders(url, it.subscription.requestHeaders)\n")

    usage_model = source_root / "dto/entities/SubscriptionUsageInfo.kt"
    replace(usage_model,
            "    val webPageUrl: String? = null,\n",
            "    val webPageUrl: String? = null,\n"
            "    val hasUpload: Boolean = false,\n"
            "    val hasDownload: Boolean = false,\n"
            "    val hasTotal: Boolean = false,\n"
            "    val hasExpire: Boolean = false,\n")

    parser = source_root / "handler/SubscriptionInfoParser.kt"
    replace(parser,
            "            expire = normalizeExpire(fields?.get(\"expire\") ?: 0),\n",
            "            expire = normalizeExpire(fields?.get(\"expire\") ?: 0),\n"
            "            hasUpload = fields?.containsKey(\"upload\") == true,\n"
            "            hasDownload = fields?.containsKey(\"download\") == true,\n"
            "            hasTotal = fields?.containsKey(\"total\") == true,\n"
            "            hasExpire = fields?.containsKey(\"expire\") == true,\n")

    parser_tests = APP / "src/test/java/com/v2ray/ang/handler/SubscriptionInfoParserTest.kt"
    replace(parser_tests,
            "        assertEquals(1893456000, info.expire)\n",
            "        assertEquals(1893456000, info.expire)\n"
            "        assertTrue(info.hasUpload)\n"
            "        assertTrue(info.hasDownload)\n"
            "        assertTrue(info.hasTotal)\n"
            "        assertTrue(info.hasExpire)\n")
    replace(parser_tests,
            "        assertEquals(0, info.expire)\n",
            "        assertEquals(0, info.expire)\n"
            "        assertTrue(info.hasUpload)\n"
            "        assertTrue(info.hasDownload)\n"
            "        assertTrue(info.hasTotal)\n"
            "        assertFalse(info.hasExpire)\n")


def bundle_release_notes(source, destination, version):
    """Ship complete curated notes even when GitHub is offline or the user skips a release."""
    notes = {}
    for path in source.glob("v*.fa.txt"):
        match = re.fullmatch(r"v((?:0|[1-9][0-9]{0,2})(?:\.(?:0|[1-9][0-9]{0,2})){2}(?:-beta\.[1-9][0-9]{0,8})?)\.fa\.txt", path.name)
        if match:
            notes[match[1]] = path.read_text(encoding="utf-8").strip()
    if not notes.get(version):
        raise SystemExit("Missing Persian release notes for " + version)
    destination.parent.mkdir(exist_ok=True, parents=True)
    destination.write_text(json.dumps(notes, ensure_ascii=False, sort_keys=True), encoding="utf-8")


def prepare():
    revision = subprocess.check_output(
        ["git", "-C", str(UPSTREAM), "rev-parse", "HEAD"], text=True
    ).strip()
    if revision != PIN:
        raise SystemExit("Refusing unverified upstream revision: " + revision)
    for name in PROTECTED:
        if not (SRC / name).is_file():
            raise SystemExit("Missing original native VPN runtime: " + name)

    protect_subscription_refresh_logs(SRC / "java/com/v2ray/ang/handler/AngConfigManager.kt")
    replace(SRC / "java/com/v2ray/ang/handler/AngConfigManager.kt",
            "            val count = parseConfigViaSub(configText, it.guid, false)",
            """            val compatible = com.v2ray.ang.ui.main.NoraProfileFormats.subscriptionBody(configText)
                ?: return SubscriptionUpdateResult(failureCount = 1)
            val count = parseConfigViaSub(compatible, it.guid, false)""")
    root = SRC / "java/com/v2ray/ang"
    replace(root / "dto/SubscriptionUpdateResult.kt",
            "    val skipCount: Int = 0",
            "    val refreshFailure: String? = null, // Nora: fixed internal category only\n    val skipCount: Int = 0")
    replace(root / "handler/AngConfigManager.kt",
            """            if (configText.isEmpty()) {
                return SubscriptionUpdateResult(failureCount = 1)
            }""",
            """            if (configText.isEmpty()) {
                return SubscriptionUpdateResult(failureCount = 1, refreshFailure = "unavailable")
            }""")
    replace(root / "handler/AngConfigManager.kt",
            """                ?: return SubscriptionUpdateResult(failureCount = 1)
            val count = parseConfigViaSub(compatible, it.guid, false)""",
            """                ?: return SubscriptionUpdateResult(failureCount = 1, refreshFailure = "unsupported")
            // Validate every share row before upstream can replace the existing list.
            // Verify unfiltered rows; an intentional user filter is not corruption.
            val shareText = Base64Util.decode(compatible).takeIf { "://" in it } ?: compatible
            val rows = shareText.lineSequence().filter { it.isNotBlank() }.distinct().toList()
            val first = shareText.trimStart()
            if (!first.startsWith("{") && !first.startsWith("[") && rows.any { "://" in it }) {
                val (v2raynRows, simpleRows) = rows.partition { it.startsWith(AppConfig.V2RAYNFMTS, ignoreCase = true) }
                val accepted = simpleRows.count { row -> parseConfig(row, it.guid, null) != null } +
                    V2rayNFmt.parse(v2raynRows, it.guid).size
                if (!com.v2ray.ang.ui.main.NoraGroupRefreshStatus.completeShareList(rows.size, accepted)) {
                    return SubscriptionUpdateResult(failureCount = 1, refreshFailure = "incomplete")
                }
            }
            val count = parseConfigViaSub(compatible, it.guid, false)""")
    replace(root / "handler/AngConfigManager.kt",
            """                // Got response but no valid configs parsed
                return SubscriptionUpdateResult(failureCount = 1)""",
            """                // Got response but no valid configs parsed
                return SubscriptionUpdateResult(failureCount = 1, refreshFailure = "unsupported")""")
    patch_subscription_identity(SRC / "java/com/v2ray/ang")
    prepare_geo_asset_tests(APP)
    prepare_nora_theme_geography(SRC)

    copies = (
        ("native-vpn/NoraCommunityInvite.kt", "java/com/v2ray/ang/ui/main/NoraCommunityInvite.kt"),
        ("native-vpn/assets/nora_community_aurora.webp", "res/drawable-nodpi/nora_community_aurora.webp"),
        ("native-vpn/res/nora_report.xml", "res/drawable/nora_report.xml"),
        ("native-vpn/res/nora_widget.xml", "res/drawable/nora_widget.xml"),
        ("native-vpn/NoraTvUpdateActivity.kt", "java/com/v2ray/ang/ui/tv/updates/TvCheckUpdateActivity.kt"),
        ("native-vpn/NoraReleaseNotes.kt", "java/com/v2ray/ang/ui/main/NoraReleaseNotes.kt"),
        ("native-vpn/NoraReleasePolicy.kt", "java/com/v2ray/ang/ui/main/NoraReleasePolicy.kt"),
        ("native-vpn/NoraReleaseFeed.kt", "java/com/v2ray/ang/ui/main/NoraReleaseFeed.kt"),
        ("native-vpn/NoraProfileFormats.kt", "java/com/v2ray/ang/ui/main/NoraProfileFormats.kt"),
        ("native-vpn/NoraConnectionTools.kt", "java/com/v2ray/ang/ui/main/NoraConnectionTools.kt"),
        ("native-vpn/NoraVisuals.kt", "java/com/v2ray/ang/ui/main/NoraVisuals.kt"),
        ("native-vpn/NoraDynamicThemeResolver.kt", "java/com/v2ray/ang/ui/main/NoraDynamicThemeResolver.kt"),
        ("native-vpn/NoraThemeAstronomy.kt", "java/com/v2ray/ang/ui/main/NoraThemeAstronomy.kt"),
        ("native-vpn/NoraThemeGeography.kt", "java/com/v2ray/ang/ui/main/NoraThemeGeography.kt"),
        ("native-vpn/NoraThemeLayers.kt", "java/com/v2ray/ang/ui/main/NoraThemeLayers.kt"),
        ("native-vpn/NoraThemeRuntime.kt", "java/com/v2ray/ang/ui/main/NoraThemeRuntime.kt"),
        ("native-vpn/NoraThemeParticles.kt", "java/com/v2ray/ang/ui/main/NoraThemeParticles.kt"),
        ("native-vpn/NoraDynamicThemeAndroid.kt", "java/com/v2ray/ang/ui/main/NoraDynamicThemeAndroid.kt"),
        ("native-vpn/NoraDynamicThemeVisuals.kt", "java/com/v2ray/ang/ui/main/NoraDynamicThemeVisuals.kt"),
        ("native-vpn/NoraThemeManifestValidator.kt", "java/com/v2ray/ang/ui/main/NoraThemeManifestValidator.kt"),
        ("native-vpn/NoraThemeManifestRepository.kt", "java/com/v2ray/ang/ui/main/NoraThemeManifestRepository.kt"),
        ("native-vpn/assets/font/vazirmatn_regular.ttf", "res/font/vazirmatn_regular.ttf"),
        ("native-vpn/assets/font/vazirmatn_medium.ttf", "res/font/vazirmatn_medium.ttf"),
        ("native-vpn/assets/font/vazirmatn_bold.ttf", "res/font/vazirmatn_bold.ttf"),
        ("native-vpn/assets/font/Vazirmatn-OFL.txt", "assets/licenses/Vazirmatn-OFL.txt"),
        ("native-vpn/NoraMainScreen.kt",
         "java/com/v2ray/ang/ui/main/MainScreen.kt"),
        ("native-vpn/NoraSettingsSearch.kt",
         "java/com/v2ray/ang/ui/main/NoraSettingsSearch.kt"),
        ("native-vpn/NoraEngineSettings.kt", "java/com/v2ray/ang/ui/main/NoraEngineSettings.kt"),
        ("native-vpn/NoraAdvancedDestination.kt", "java/com/v2ray/ang/ui/main/NoraAdvancedDestination.kt"),
        ("native-vpn/NoraAdvancedHub.kt",
         "java/com/v2ray/ang/ui/main/NoraAdvancedHub.kt"),
        ("native-vpn/NoraAdvancedProfiles.kt",
         "java/com/v2ray/ang/ui/main/NoraAdvancedProfiles.kt"),
        ("native-vpn/NoraSelectionGoal.kt",
         "java/com/v2ray/ang/ui/main/NoraSelectionGoal.kt"),
        ("native-vpn/NoraWidgetProvider.kt",
         "java/com/v2ray/ang/receiver/WidgetProvider.kt"),
        ("native-vpn/res/layout/widget_switch.xml", "res/layout/widget_switch.xml"),
        ("native-vpn/res/xml/app_widget_provider.xml", "res/xml/app_widget_provider.xml"),
        ("native-vpn/NoraRemoteAds.kt",
         "java/com/v2ray/ang/ui/main/NoraRemoteAds.kt"),
        ("native-vpn/NoraRouteSelector.kt",
         "java/com/v2ray/ang/ui/main/NoraRouteSelector.kt"),
        ("native-vpn/NoraSubscriptionUsage.kt",
         "java/com/v2ray/ang/ui/main/NoraSubscriptionUsage.kt"),
        ("native-vpn/NoraSubscriptionIdentity.kt",
         "java/com/v2ray/ang/ui/main/NoraSubscriptionIdentity.kt"),
        ("native-vpn/NoraSubscriptionAlerts.kt",
         "java/com/v2ray/ang/ui/main/NoraSubscriptionAlerts.kt"),
        ("native-vpn/NoraSubscriptionGroups.kt",
         "java/com/v2ray/ang/ui/main/NoraSubscriptionGroups.kt"),
        ("native-vpn/NoraSubscriptionImport.kt",
         "java/com/v2ray/ang/ui/main/NoraSubscriptionImport.kt"),
        ("native-vpn/NoraImportCoordinator.kt",
         "java/com/v2ray/ang/ui/main/NoraImportCoordinator.kt"),
        ("native-vpn/NoraGeoIp.kt", "java/com/v2ray/ang/ui/main/NoraGeoIp.kt"),
        ("native-vpn/NoraHttp.kt", "java/com/v2ray/ang/ui/main/NoraHttp.kt"),
        ("native-vpn/NoraEndpoint.kt", "java/com/v2ray/ang/ui/main/NoraEndpoint.kt"),
        ("native-vpn/NoraVisits.kt", "java/com/v2ray/ang/ui/main/NoraVisits.kt"),
        ("native-vpn/NoraSubscriptionUpdater.kt", "java/com/v2ray/ang/handler/SubscriptionUpdater.kt"),
        ("native-vpn/NoraForegroundRefresh.kt",
         "java/com/v2ray/ang/ui/main/NoraForegroundRefresh.kt"),
        ("native-vpn/NoraSmartEngine.kt",
         "java/com/v2ray/ang/ui/main/NoraSmartEngine.kt"),
        ("native-vpn/NoraRouteHealth.kt",
         "java/com/v2ray/ang/ui/main/NoraRouteHealth.kt"),
        ("native-vpn/NoraSelectionPolicy.kt",
         "java/com/v2ray/ang/ui/main/NoraSelectionPolicy.kt"),
        ("native-vpn/NoraPowerController.kt",
         "java/com/v2ray/ang/ui/main/NoraPowerController.kt"),
        ("native-vpn/NoraAutoExit.kt", "java/com/v2ray/ang/ui/main/NoraAutoExit.kt"),
        ("native-vpn/NoraExitRouteGuard.kt", "java/com/v2ray/ang/ui/main/NoraExitRouteGuard.kt"),
        ("native-vpn/NoraActiveProbe.kt",
         "java/com/v2ray/ang/ui/main/NoraActiveProbe.kt"),
        ("native-vpn/NoraConnectionPhase.kt",
         "java/com/v2ray/ang/ui/main/NoraConnectionPhase.kt"),
        ("native-vpn/NoraConnectionDiagnostics.kt",
         "java/com/v2ray/ang/ui/main/NoraConnectionDiagnostics.kt"),
        ("native-vpn/NoraMuxMigrationPolicy.kt", "java/com/v2ray/ang/ui/main/NoraMuxMigrationPolicy.kt"),
        ("native-vpn/NoraMuxReviewPolicy.kt", "java/com/v2ray/ang/ui/main/NoraMuxReviewPolicy.kt"),
        ("native-vpn/NoraLegacyCustomConfig.kt", "java/com/v2ray/ang/ui/main/NoraLegacyCustomConfig.kt"),
        ("native-vpn/NoraMuxProfileMigration.kt", "java/com/v2ray/ang/ui/main/NoraMuxProfileMigration.kt"),
        ("native-vpn/NoraMuxMigrationStore.kt", "java/com/v2ray/ang/ui/main/NoraMuxMigrationStore.kt"),
        ("native-vpn/NoraMuxSnapshotCodec.kt", "java/com/v2ray/ang/ui/main/NoraMuxSnapshotCodec.kt"),
        ("native-vpn/NoraMuxRefreshPolicy.kt", "java/com/v2ray/ang/ui/main/NoraMuxRefreshPolicy.kt"),
        ("native-vpn/NoraNetworkDiagnostics.kt",
         "java/com/v2ray/ang/ui/main/NoraNetworkDiagnostics.kt"),
        ("native-vpn/NoraBugReportPolicy.kt", "java/com/v2ray/ang/ui/main/NoraBugReportPolicy.kt"),
        ("native-vpn/NoraReportCenter.kt", "java/com/v2ray/ang/ui/main/NoraReportCenter.kt"),
        ("native-vpn/NoraBugReports.kt", "java/com/v2ray/ang/ui/main/NoraBugReports.kt"),
        ("native-vpn/NoraSessionClock.kt",
         "java/com/v2ray/ang/ui/main/NoraSessionClock.kt"),
        ("native-vpn/NoraConnectionHistory.kt",
         "java/com/v2ray/ang/ui/main/NoraConnectionHistory.kt"),
        ("native-vpn/NoraUpdater.kt",
         "java/com/v2ray/ang/ui/main/NoraUpdater.kt"),
        ("native-vpn/NoraTapsellAds.kt",
         "java/com/v2ray/ang/ui/main/NoraTapsellAds.kt"),
        ("native-vpn/NoraInstallFlow.kt", "java/com/v2ray/ang/ui/main/NoraInstallFlow.kt"),
        ("native-vpn/NoraInstallResultReceiver.kt",
         "java/com/v2ray/ang/ui/main/NoraInstallResultReceiver.kt"),
        ("native-vpn/assets/nora_icon.jpg",
         "res/drawable/nora_brand.jpg"),
        ("native-vpn/res/nora_provider_paths.xml",
         "res/xml/nora_provider_paths.xml"),
        ("native-vpn/res/nora_tab_home.xml", "res/drawable/nora_tab_home.xml"),
        ("native-vpn/res/nora_tab_locations.xml", "res/drawable/nora_tab_locations.xml"),
        ("native-vpn/res/nora_tab_subscription.xml", "res/drawable/nora_tab_subscription.xml"),
        ("native-vpn/res/nora_tab_settings.xml", "res/drawable/nora_tab_settings.xml"),
        ("native-vpn/res/nora_status.xml", "res/drawable/nora_status.xml"),
        ("app/src/main/res/drawable/ic_launcher.xml",
         "res/drawable/nora_launcher.xml"),
    )
    for from_name, to_name in copies:
        to = SRC / to_name
        to.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / from_name, to)

    # Fixture implementation is compiled only into its matching build type.
    for variant, name in (("debug", "NoraAdFixtureDebug.kt"), ("release", "NoraAdFixtureRelease.kt")):
        target = APP / "src" / variant / "java/com/v2ray/ang/ui/main/NoraAdFixture.kt"
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / "native-vpn" / name, target)

    apply_settings_overlay(SRC / "java/com/v2ray/ang/ui/mobile/SettingsActivity.kt")

    # Keep real advanced profile UI on the current group, not page zero.
    replace(SRC / "java/com/v2ray/ang/ui/mobile/main/component/MainScreen.kt",
            "        initialPage = 0,\n",
            "        initialPage = groups.indexOfFirst { it.id == uiState.selectedGroupId }.coerceAtLeast(0),\n")
    replace(SRC / "java/com/v2ray/ang/ui/mobile/main/component/MainDrawer.kt",
            "    MainDestination.Promotion,\n", "")

    for test_name in ("NoraLegacyCustomConfigTest.kt", "NoraMuxReviewPolicyTest.kt", "NoraMuxMigrationPolicyTest.kt", "NoraMuxProfileMigrationTest.kt", "NoraMuxMigrationStoreTest.kt", "NoraMuxSnapshotCodecTest.kt", "NoraMuxRefreshPolicyTest.kt", "EmbeddedOpenTunPlanTest.kt", "NativeTunnelTest.kt", "NoraReleasePolicyTest.kt", "NoraReleaseFeedTest.kt", "NoraInstallFlowTest.kt", "NoraProfileFormatsTest.kt", "NoraConnectionToolsTest.kt", "NoraSubscriptionUsageTest.kt", "NoraSubscriptionIdentityTest.kt", "NoraSubscriptionAlertsTest.kt", "NoraImportRouterTest.kt", "NoraForegroundRefreshTest.kt", "NoraGeoIpTest.kt", "NoraHttpTest.kt", "NoraRouteSelectorTest.kt", "NoraRouteHealthTest.kt", "NoraSmartEngineTest.kt", "NoraSelectionPolicyTest.kt", "NoraConnectionPhaseTest.kt", "NoraPowerControllerTest.kt", "NoraSettingsSearchTest.kt", "NoraActiveProbeTest.kt", "NoraConnectionDiagnosticsTest.kt", "NoraNetworkDiagnosticsTest.kt", "NoraBugReportPolicyTest.kt", "NoraSessionClockTest.kt", "NoraConnectionHistoryTest.kt", "NoraSelectionGoalTest.kt", "NoraDynamicThemeResolverTest.kt", "NoraThemeManifestAcceptanceTest.kt", "NoraThemeAstronomyTest.kt", "NoraThemeGeographyTest.kt", "NoraAutoExitTest.kt", "NoraExitRouteGuardTest.kt"):
        test_source = ROOT / "native-vpn/tests" / test_name
        test_target = APP / "src/test/java/com/v2ray/ang/ui/main" / test_name
        test_target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(test_source, test_target)

    # Tapsell Mediation 1.4 introduces explicit manual initialization. Use
    # the supported flag so SDK traffic stays disabled until real keys exist.
    settings = UPSTREAM / "V2rayNG" / "settings.gradle.kts"
    configure_kotlin_android_plugin(settings)
    replace(settings, '        mavenCentral()\\n        maven { url = uri("https://jitpack.io") }'.replace('\\n', '\n'),
            '        mavenCentral()\\n        maven { url = uri("https://maven.tapsell.ir") }\\n        maven { url = uri("https://jitpack.io") }'.replace('\\n', '\n'))
    import os
    app_id = os.getenv("NORA_TAPSELL_APP_ID", "").strip()
    zone = os.getenv("NORA_TAPSELL_INTERSTITIAL_ZONE_ID", "").strip()
    allowed = re.compile(r"^[a-zA-Z0-9_-]{4,128}$")
    enabled = bool(allowed.fullmatch(app_id) and allowed.fullmatch(zone))
    # Fail closed for main-branch published releases. A production APK
    # must never silently embed NORA_TAPSELL_ENABLED=false when the owner
    # has explicitly enabled monetization in GitHub Secrets.
    if os.getenv("NORA_REQUIRE_TAPSELL", "").lower() == "true" and not enabled:
        raise SystemExit(
            "Tapsell app ID and interstitial zone ID are missing or invalid. "
            "Set NORA_TAPSELL_APP_ID and NORA_TAPSELL_INTERSTITIAL_ZONE_ID "
            "as GitHub Actions repository secrets. No APK will be published."
        )
    # IDs missing -> no ad requests in opt-out/dev builds; no test ads.
    safe_app_id = app_id if enabled else "00000000-0000-0000-0000-000000000000"
    safe_zone = zone if enabled else ""
    gradle = APP / "build.gradle.kts"
    # Newer upstream snapshots already pin NDK_VERSION in Gradle; older ones need the explicit pin.
    if "ndkVersion =" not in gradle.read_text(encoding="utf-8"):
        replace(gradle, '    compileSdk {', '    ndkVersion = "30.0.16248370"\n    compileSdk {')
    replace(gradle, 'applicationId = "com.v2ray.ang"', 'applicationId = "app.noraproxy"')
    report_url = os.getenv("NORA_BUG_REPORT_ENDPOINT", "").strip()
    if report_url and not re.fullmatch(
            r"https://(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+"
            r"[a-zA-Z]{2,63}(?::443)?/v1/bug-reports", report_url):
        raise SystemExit("NORA_BUG_REPORT_ENDPOINT must be the approved HTTPS report URL")
    config = (
        '        manifestPlaceholders["TapsellMediationAppKey"] = "' + safe_app_id + '"\n'
        '        buildConfigField("boolean", "NORA_TAPSELL_ENABLED", "' +
        str(enabled).lower() + '")\n'
        '        buildConfigField("String", "NORA_TAPSELL_INTERSTITIAL_ZONE_ID", ' +
        json.dumps('"' + safe_zone + '"') + ')\n'
        '        buildConfigField("String", "NORA_BUG_REPORT_ENDPOINT", ' +
        json.dumps('"' + report_url + '"') + ')\n'
    )
    replace(gradle, '        applicationId = "app.noraproxy"',
            '        applicationId = "app.noraproxy"\\n'.replace('\\n', '\n') + config)
    with gradle.open("a", encoding="utf-8") as stream:
        stream.write("""
// NoraProxy opt-in Tapsell interstitial mediation.
dependencies {
    implementation("ir.tapsell:tapsell:1.4.0-alpha04")
    implementation("ir.tapsell.mediation.adapter:legacy:1.4.0-alpha04")
    // Restore Guava actual API: the mediation SDK brings an empty ListenableFuture stub.
    implementation("com.google.guava:guava:33.4.8-android")
}
""")
    print("Tapsell integration: " + ("enabled" if enabled else "disabled (no real IDs)"))
    replace(gradle, 'versionCode = 770', 'versionCode = 268')
    replace(gradle, 'versionName = "2.4.10"', 'versionName = "0.4.3-beta.1"')
    bundle_release_notes(ROOT / "release-notes", SRC / "assets/nora_changes.json",
                         re.search(r'^\s*versionName = "([0-9.]+(?:-beta\.[1-9][0-9]{0,8})?)"', gradle.read_text(), re.M)[1])
    # Keep debug installs below release installs on both upstream Gradle DSLs.
    legacy_version_code_anchor = '(1000000 * versionCodes[abi]!!).plus(variant.versionCode)'
    if legacy_version_code_anchor in gradle.read_text(encoding="utf-8"):
        replace(gradle, legacy_version_code_anchor,
                legacy_version_code_anchor +
                '.plus(if (variant.buildType.name == "release") 1 else 0)')
    else:
        replace(gradle,
                '            output.versionCode.set(\n'
                '                if (isFdroid) 5_000_000 + 100 * baseVersionCode + abiVersionCode\n'
                '                else 4_000_000 + baseVersionCode\n'
                '            )',
                '            val releaseVersionOffset = if (variant.buildType == "release") 1 else 0\n'
                '            output.versionCode.set(\n'
                '                if (isFdroid) 5_000_000 + 100 * baseVersionCode + abiVersionCode + releaseVersionOffset\n'
                '                else 4_000_000 + baseVersionCode + releaseVersionOffset\n'
                '            )')
    configure_nora_debug_build(gradle)
    # Both F-Droid and Play Store output names must use NoraProxy.
    output_names = gradle.read_text(encoding="utf-8")
    if "v2rayNG_" not in output_names:
        raise SystemExit("Upstream APK output name anchor is missing.")
    gradle.write_text(output_names.replace("v2rayNG_", "NoraProxy_"), encoding="utf-8")

    # Android resolves values-fa/strings.xml for Persian phones; overriding
    # only values/strings.xml leaves the launcher named v2rayNG on MIUI.
    found_app_names = 0
    for strings in sorted((SRC / "res").glob("values*/strings.xml")):
        current = strings.read_text(encoding="utf-8")
        # The pinned 2.4.7 Pashto catalog lacks the route enable action.
        if strings.parent.name == "values-ps" and 'name="routing_settings_enable_rule"' not in current:
            current = current.replace("</resources>",
                '    <string name="routing_settings_enable_rule">قاعده فعالول</string>\n</resources>')
        old_name = '<string name="app_name" translatable="false">v2rayNG</string>'
        if old_name in current:
            current = current.replace(old_name,
                '<string name="app_name" translatable="false">NoraProxy</string>')
            found_app_names += 1

        # Keep the Quick Settings entry recognizable in every Android locale.
        tile_pattern = r'<string name="app_tile_name"[^>]*>.*?</string>'
        tile_label = '<string name="app_tile_name">NoraProxy</string>'
        if re.search(tile_pattern, current, flags=re.DOTALL):
            current = re.sub(tile_pattern, tile_label, current, count=1, flags=re.DOTALL)
        else:
            current = current.replace("</resources>", f"    {tile_label}\n</resources>")
        channel_pattern = r'(<string name="notification_channel_service"[^>]*>).*?(</string>)'
        channel_label = "سرویس نورا" if strings.parent.name == "values-fa" else "NoraProxy service"
        current = re.sub(channel_pattern, lambda match: match.group(1) + channel_label + match.group(2),
                         current, count=1, flags=re.DOTALL)
        strings.write_text(current, encoding="utf-8")
    if found_app_names == 0:
        raise SystemExit("Unable to find localized upstream app labels.")

    # F-Droid overrides the main app label in its own source set.
    fdroid_strings = APP / "src/fdroid/res/values/strings.xml"
    replace(fdroid_strings,
            '<string name="app_name" translatable="false">v2rayNG (F-Droid)</string>',
            '<string name="app_name" translatable="false">NoraProxy</string>')

    # Dynamic shortcuts are shipped inside the APK, but upstream hard-codes
    # its original applicationId. Retarget each distribution to Nora's real ID.
    shortcut_sources = (
        (SRC / "res/xml/shortcuts.xml", 'android:targetPackage="com.v2ray.ang"',
         'android:targetPackage="app.noraproxy"'),
        (APP / "src/fdroid/res/xml/shortcuts.xml", 'android:targetPackage="com.v2ray.ang.fdroid"',
         'android:targetPackage="app.noraproxy.fdroid"'),
    )
    for shortcuts, old_shortcut_target, nora_shortcut_target in shortcut_sources:
        shortcut_text = shortcuts.read_text(encoding="utf-8")
        if shortcut_text.count(old_shortcut_target) != 4:
            raise SystemExit("Expected four upstream shortcut targets in " + str(shortcuts))
        shortcuts.write_text(
            shortcut_text.replace(old_shortcut_target, nora_shortcut_target),
            encoding="utf-8"
        )

    # Keep About/help destinations inside NoraProxy and prevent upstream
    # v2rayNG update/promotion links from appearing in the standalone app.
    app_config = SRC / "java/com/v2ray/ang/AppConfig.kt"
    replace(app_config, 'const val APP_URL = "$GITHUB_URL/2dust/v2rayNG"',
            'const val APP_URL = "$GITHUB_URL/hazhanhasani/noraproxy"')
    replace(app_config, 'const val APP_WIKI_MODE = "$APP_URL/wiki/Mode"',
            'const val APP_WIKI_MODE = "$APP_URL/blob/main/docs/NATIVE-VPN.md"')
    replace(app_config, 'const val APP_PRIVACY_POLICY = "$GITHUB_RAW_URL/2dust/v2rayNG/master/CR.md"',
            'const val APP_PRIVACY_POLICY = "$APP_URL/blob/main/docs/PRIVACY.md"')

    main_drawer = SRC / "java/com/v2ray/ang/ui/mobile/main/component/MainDrawer.kt"
    replace(main_drawer,
            '    MainDestination.Logcat,\n'
            '    MainDestination.CheckUpdate,\n'
            '    MainDestination.BackupRestore,\n'
            '    MainDestination.About',
            '    MainDestination.Logcat,\n'
            '    MainDestination.BackupRestore,\n'
            '    MainDestination.About')

    # TV has a dedicated update screen in 2.4.7. Keep this destination TV-only
    # and point it to the same verified Nora installer as the phone.
    tv_drawer = SRC / "java/com/v2ray/ang/ui/tv/main/TvMainDrawer.kt"
    replace(tv_drawer, 'import com.v2ray.ang.ui.mobile.main.component.drawerItems\n',
            'import com.v2ray.ang.ui.mobile.main.component.drawerItems as mobileDrawerItems\n')
    replace(tv_drawer, 'private val V2rayNgFontFamily',
            'private val drawerItems = mobileDrawerItems.toMutableList().apply {\n'
            '    add(indexOf(MainDestination.About), MainDestination.CheckUpdate)\n'
            '}\n\nprivate val V2rayNgFontFamily')
    replace(app_config, 'const val TG_CHANNEL_URL = "https://t.me/github_2dust"',
            'const val TG_CHANNEL_URL = "https://t.me/noraproxy"')
    replace(app_config, 'const val APP_API_URL = "https://api.github.com/repos/2dust/v2rayNG/releases"',
            'const val APP_API_URL = "https://api.github.com/repos/hazhanhasani/noraproxy/releases"')

    main_activity = SRC / "java/com/v2ray/ang/ui/mobile/main/MainActivity.kt"
    replace(main_activity, 'import com.v2ray.ang.ui.mobile.CheckUpdateActivity\n', '')
    replace(main_activity,
            'MainDestination.CheckUpdate -> Intent(this, CheckUpdateActivity::class.java)',
            'MainDestination.CheckUpdate -> Intent(this, AboutActivity::class.java)')
    replace(main_activity,
            'MainDestination.Promotion -> {\n'
            '                Utils.openUri(\n'
            '                    this,\n'
            '                    "${Base64Util.decode(AppConfig.APP_PROMOTION_URL)}?t=${System.currentTimeMillis()}"\n'
            '                )\n'
            '                return\n'
            '            }',
            'MainDestination.Promotion -> Intent(this, AboutActivity::class.java)')

    about_activity = SRC / "java/com/v2ray/ang/ui/mobile/AboutActivity.kt"
    replace(about_activity, 'import android.content.Intent\n', '')
    replace(about_activity, 'import com.v2ray.ang.ui.TranslatorsActivity\n', '')
    replace(about_activity,
            '            onTranslatorsClick = {\n'
            '                startActivity(Intent(this, TranslatorsActivity::class.java))\n'
            '            }\n',
            '')
    replace(about_activity,
            '    onBackClick: () -> Unit,\n'
            '    onTranslatorsClick: () -> Unit\n',
            '    onBackClick: () -> Unit\n')
    replace(about_activity,
            '            SettingsMenuItem(\n'
            '                icon = painterResource(R.drawable.ic_translate_24dp),\n'
            '                title = stringResource(R.string.title_translators),\n'
            '                onClick = onTranslatorsClick\n'
            '            )\n',
            '')
    replace(about_activity,
            '            SettingsMenuItem(\n'
            '                icon = painterResource(R.drawable.ic_telegram_24dp),\n'
            '                title = stringResource(R.string.title_tg_channel),\n'
            '                onClick = { viewModel.openTelegramChannelUrl(context) }\n'
            '            )\n',
            '')

    apply_advanced_overlay(SRC / "java/com/v2ray/ang/ui/mobile")

    manifest = SRC / "AndroidManifest.xml"
    if 'android.permission.ACCESS_COARSE_LOCATION' not in manifest.read_text():
        replace(manifest, '<application', '<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />\n    <application')
    theme_assets = SRC / 'assets/nora-theme'
    theme_assets.mkdir(parents=True, exist_ok=True)
    for name in ('service.txt', 'events.txt', 'areas.gz'):
        shutil.copyfile(ROOT / 'design/nora-dynamic-themes/runtime' / name, theme_assets / name)

    # Brand the inherited v2rayNG Quick Settings tile while retaining its
    # original LauncherManager toggle path and VPN service implementation.
    tile_service = SRC / "java/com/v2ray/ang/service/QSTileService.kt"
    replace(tile_service,
            '        qsTile?.icon = Icon.createWithResource(applicationContext, R.drawable.ic_stat_name)\n'
            '        if (state == Tile.STATE_INACTIVE) {\n'
            '            qsTile?.state = Tile.STATE_INACTIVE\n'
            '            qsTile?.label = getString(R.string.app_name)\n'
            '        } else if (state == Tile.STATE_ACTIVE) {\n'
            '            qsTile?.state = Tile.STATE_ACTIVE\n'
            '            qsTile?.label = CoreServiceManager.getRunningServerName()\n'
            '        }\n',
            '        qsTile?.icon = Icon.createWithResource(applicationContext, R.drawable.nora_status)\n'
            '        qsTile?.label = getString(R.string.app_name)\n'
            '        if (state == Tile.STATE_INACTIVE) {\n'
            '            qsTile?.state = Tile.STATE_INACTIVE\n'
            '        } else if (state == Tile.STATE_ACTIVE) {\n'
            '            qsTile?.state = Tile.STATE_ACTIVE\n'
            '        }\n')

    # Customize only notification UI, without modifying VpnService/Xray.
    notification = SRC / "java/com/v2ray/ang/handler/NotificationManager.kt"
    helper = SRC / "java/com/v2ray/ang/helper/NotificationHelper.kt"
    for source in (notification, helper):
        current = source.read_text(encoding="utf-8")
        if "R.drawable.ic_stat_name" not in current:
            raise SystemExit("Upstream notification icon anchor changed: " + str(source))
        for original in ("ic_stat_name", "ic_stat_proxy", "ic_stat_direct"):
            current = current.replace("R.drawable." + original,
                                      "R.drawable.nora_status")
        if source == notification:
            old_title = "currentConfig?.remarks ?: service.getString(R.string.app_name)"
            if old_title not in current:
                raise SystemExit("Upstream notification title anchor changed")
            current = current.replace(old_title, '"NoraProxy"')
            current = current.replace(
                '.setContentTitle("NoraProxy")',
                '.setContentTitle("NoraProxy")\n'
                '            .setContentText("اتصال امن فعال است")', 1)
        source.write_text(current, encoding="utf-8")

    replace(manifest, 'android:allowBackup="true"', 'android:allowBackup="false"')
    replace(manifest,
            'android:icon="@mipmap/ic_launcher"',
            'android:icon="@drawable/nora_brand"\n'
            '        android:roundIcon="@drawable/nora_brand"')
    replace(manifest,
            'android:label="@string/app_name"',
            'android:label="NoraProxy"')
    replace(manifest,
            'android:icon="@drawable/ic_stat_name"',
            'android:icon="@drawable/nora_status"')
    replace(manifest, '    </application>',
            '        <meta-data android:name="ir.tapsell.mediation.AUTO_INIT" '
            'android:value="false" />\\n'.replace('\\n', '\n') + '    </application>')
    replace(manifest,
            '<uses-permission android:name="android.permission.INTERNET" />',
            '<uses-permission android:name="android.permission.INTERNET" />\n'
            '    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />\n'
            '    <queries>\n'
            '        <intent><action android:name="android.content.pm.action.CONFIRM_INSTALL" /></intent>\n'
            '    </queries>')
    marker = (
        '        <activity\n'
        '            android:name=".ui.UrlSchemeActivity"\n'
        '            android:exported="true">'
    )
    replacement = marker + (
        '\n            <intent-filter>\n'
        '                <action android:name="android.intent.action.VIEW" />\n'
        '                <category android:name="android.intent.category.BROWSABLE" />\n'
        '                <category android:name="android.intent.category.DEFAULT" />\n'
        '                <data android:scheme="noraproxy" android:host="setup" />\n'
        '            </intent-filter>'
    )
    replace(manifest, marker, replacement)

    provider = (
        '        <provider\n'
        '            android:name="androidx.core.content.FileProvider"\n'
        '            android:authorities="app.noraproxy.updates"\n'
        '            android:exported="false"\n'
        '            android:grantUriPermissions="true">\n'
        '            <meta-data android:name="android.support.FILE_PROVIDER_PATHS"\n'
        '                android:resource="@xml/nora_provider_paths" />\n'
        '        </provider>\n'
    )
    callback_receiver = (
        '        <receiver\n'
        '            android:name=".ui.main.NoraInstallResultReceiver"\n'
        '            android:exported="false" />\n'
    )
    replace(manifest, '    </application>',
            callback_receiver + provider + '    </application>')

    view_model = SRC / "java/com/v2ray/ang/vm/MainViewModel.kt"
    preserve_nora_ping_results(view_model)
    # Send a scope flag instead of thousands of GUIDs through Android Binder.
    replace(SRC / "java/com/v2ray/ang/dto/TestServiceMessage.kt",
            "    val onlyTcp: Boolean = false\n",
            "    val onlyTcp: Boolean = false,\n"
            "    val noraAllEnabledGroups: Boolean = false\n")
    replace(SRC / "java/com/v2ray/ang/service/CoreTestService.kt",
            "        val guidsList = when {\n",
            "        val guidsList = when {\n"
            "            message.noraAllEnabledGroups -> "
            "com.v2ray.ang.ui.main.NoraForegroundSubscriptions.allPingGuids()\n")
    replace(view_model,
            'import android.graphics.Bitmap\n',
            'import android.graphics.Bitmap\n'
            'import android.os.SystemClock\n')
    replace(view_model,
            'import com.v2ray.ang.ui.mobile.main.MainAction\n',
            'import com.v2ray.ang.ui.main.NoraSessionClock\n'
            'import com.v2ray.ang.ui.main.NoraConnectionIssue\n'
            'import com.v2ray.ang.ui.main.NoraPowerController\n'
            'import com.v2ray.ang.ui.main.NoraActiveProbe\n'
            'import com.v2ray.ang.ui.main.NoraProbeRoute\n'
            'import com.v2ray.ang.ui.main.NoraBugReports\n'
            'import com.v2ray.ang.ui.mobile.main.MainAction\n')
    replace(view_model,
            'import kotlinx.coroutines.currentCoroutineContext\n',
            'import kotlinx.coroutines.currentCoroutineContext\n'
            'import kotlinx.coroutines.delay as noraDelay\n')
    replace(view_model,
            '    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()\n',
            '    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()\n'
            '    internal val noraPermissionPending = MutableStateFlow(false)\n'
            """    internal val noraPower = NoraPowerController(
        scope = viewModelScope,
        readRunning = { uiState.value.isRunning },
        queryService = { MessageHelper.sendMsg2Service(app, AppConfig.MSG_REGISTER_CLIENT, "") },
        report = { issue ->
            viewModelScope.launch { runCatching { NoraBugReports.recordIssue(app, issue) } }
        }
    )
    internal fun recordNoraStartFailure(issue: NoraConnectionIssue) = noraPower.failed(issue)
"""
            '    private val _noraSessionClock = MutableStateFlow(NoraSessionClock())\n'
            '    internal val noraSessionClock = _noraSessionClock.asStateFlow()\n'
            '\n'
            '    internal fun beginNoraHandoff(manual: Boolean): Boolean {\n'
            '        if (!uiState.value.isRunning || _noraSessionClock.value.isSwitching) return false\n'
            '        val now = SystemClock.elapsedRealtime()\n'
            '        val pending = _noraSessionClock.value.observeRunning(now).beginAutomaticHandoff(now)\n'
            '        if (!pending.isSwitching) return false\n'
            '        _noraSessionClock.value = pending\n'
            '        viewModelScope.launch {\n'
            '            noraDelay(NoraSessionClock.HANDOFF_TIMEOUT_MS)\n'
            '            val handoffCheckAt = SystemClock.elapsedRealtime()\n'
            '            if (_noraSessionClock.value.failedHandoff(handoffCheckAt)) {\n'
            '                recordNoraStartFailure(if (manual) NoraConnectionIssue.CONFIRMATION_TIMEOUT\n'
            '                    else NoraConnectionIssue.AUTO_RECOVERY_FAILED)\n'
            '            }\n'
            '            _noraSessionClock.update { it.expireHandoff(handoffCheckAt) }\n'
            '        }\n'
            '        return true\n'
            '    }\n')
    replace(view_model,
            '    private fun handleServiceEvent(event: MainServiceEvent) {\n',
            '    private fun handleServiceEvent(event: MainServiceEvent) {\n'
            '        val noraNow = SystemClock.elapsedRealtime()\n'
            '        _noraSessionClock.update { clock ->\n'
            '            when (event) {\n'
            '                MainServiceEvent.StateRunning -> clock.observeRunning(noraNow)\n'
            '                MainServiceEvent.StateStartSuccess -> clock.observeRunning(noraNow, confirmedStart = true)\n'
            '                MainServiceEvent.StateNotRunning, MainServiceEvent.StateStopSuccess -> clock.observeStopped(noraNow)\n'
            '                is MainServiceEvent.StateStartFailure -> clock.observeFailure()\n'
            '                else -> clock\n'
            '            }\n'
            '        }\n')
    replace(view_model,
            '            is MainServiceEvent.StateStartFailure -> {\n',
            '            is MainServiceEvent.StateStartFailure -> {\n'
            '                recordNoraStartFailure(NoraConnectionIssue.NATIVE_START_FAILED)\n')

    replace(view_model,
            '    private fun getSubscriptions(): List<SubscriptionCache> {',
            '    internal fun getSubscriptions(): List<SubscriptionCache> {')

    launcher = SRC / "java/com/v2ray/ang/core/LauncherManager.kt"
    replace(launcher,
            'object LauncherManager {\n',
            'object LauncherManager {\n'
            '    private class NoraLaunchRejection(val resourceId: Int, message: String) : IllegalStateException(message)\n')
    replace(launcher,
            '    fun startService(context: Context, guid: String? = null) {\n',
            '    fun startService(context: Context, guid: String? = null, onFailure: ((Int?) -> Unit)? = null) {\n')
    for indentation, resource in ((16, 'app_tile_first_use'), (16, 'toast_config_file_invalid'), (12, 'toast_config_file_invalid')):
        lead = ' ' * indentation
        replace(launcher,
                f'{lead}error(context.getString(R.string.{resource}))\n',
                f'{lead}throw NoraLaunchRejection(R.string.{resource}, context.getString(R.string.{resource}))\n')
    replace(launcher,
            '            context.toast(e.message ?: e.javaClass.simpleName)\n'
            '        }\n'
            '    }\n\n'
            '    fun stopService',
            '            context.toast(e.message ?: e.javaClass.simpleName)\n'
            '            onFailure?.invoke((e as? NoraLaunchRejection)?.resourceId)\n'
            '        }\n'
            '    }\n\n'
            '    fun stopService')

    activity = SRC / "java/com/v2ray/ang/ui/mobile/main/MainActivity.kt"
    replace(activity,
            'import com.v2ray.ang.ui.mobile.main.component.MainScreen\n',
            'import com.v2ray.ang.ui.main.MainScreen\n'
            'import com.v2ray.ang.ui.main.NoraImportCoordinator\n'
            'import com.v2ray.ang.ui.main.NoraConnectionIssue\n'
            'import com.v2ray.ang.extension.toastError\n')
    replace(activity,
            '            toast(R.string.title_file_chooser)\n'
            '            return\n',
            '            toast(R.string.title_file_chooser)\n'
            '            mainViewModel.recordNoraStartFailure(NoraConnectionIssue.NO_USABLE_ROUTE)\n'
            '            return\n')
    replace(activity,
            '        LauncherManager.startService(this)\n',
            '        if (!mainViewModel.noraPower.dispatched(true)) return\n'
            '        LauncherManager.startService(this) { resource ->\n'
            '            mainViewModel.recordNoraStartFailure(when (resource) {\n'
            '                R.string.app_tile_first_use -> NoraConnectionIssue.NO_USABLE_ROUTE\n'
            '                R.string.toast_config_file_invalid -> NoraConnectionIssue.INVALID_CONFIG\n'
            '                else -> NoraConnectionIssue.NATIVE_START_FAILED\n'
            '            })\n'
            '        }\n')
    replace(activity,
            '    private fun handleFabAction() {\n'
            '        if (mainViewModel.uiState.value.isRunning) {\n'
            '            LauncherManager.stopService(this)\n',
            '    private fun handleFabAction() {\n'
            '        if (mainViewModel.noraPermissionPending.value || mainViewModel.noraPower.state.value.pending) return\n'
            '        if (mainViewModel.uiState.value.isRunning) {\n'
            '            if (mainViewModel.noraPower.dispatched(false)) LauncherManager.stopService(this)\n')
    replace(activity,
            '            if (it.resultCode == RESULT_OK) startV2Ray()\n',
            '            mainViewModel.noraPermissionPending.value = false\n'
            '            if (it.resultCode == RESULT_OK) startV2Ray() else {\n'
            '                mainViewModel.recordNoraStartFailure(NoraConnectionIssue.PERMISSION_DENIED)\n'
            '                toastError("اجازه اتصال VPN صادر نشد")\n'
            '            }\n')
    replace(activity,
            '        val intent = VpnService.prepare(this)\n',
            '        val intent = try { VpnService.prepare(this) } catch (_: RuntimeException) {\n'
            '            mainViewModel.recordNoraStartFailure(NoraConnectionIssue.PERMISSION_DIALOG_FAILED)\n'
            '            toastError("درخواست مجوز VPN باز نشد؛ دوباره تلاش کنید")\n'
            '            return\n'
            '        }\n')
    replace(activity,
            '        if (intent == null) startV2Ray() else requestVpnPermission.launch(intent)\n',
            '        if (intent == null) startV2Ray() else {\n'
            '            mainViewModel.noraPermissionPending.value = true\n'
            '            try {\n'
            '                requestVpnPermission.launch(intent)\n'
            '            } catch (_: RuntimeException) {\n'
            '                mainViewModel.noraPermissionPending.value = false\n'
            '                mainViewModel.recordNoraStartFailure(NoraConnectionIssue.PERMISSION_DIALOG_FAILED)\n'
            '                toastError("درخواست مجوز VPN باز نشد؛ دوباره تلاش کنید")\n'
            '            }\n'
            '        }\n')
    replace(activity,
            '            LauncherManager.restartService(this)\n'
            '        }\n'
            '    }\n\n'
            '    override fun onKeyDown',
            '            if (mainViewModel.uiState.value.isRunning) LauncherManager.restartService(this)\n'
            '        }\n'
            '    }\n\n'
            '    override fun onKeyDown')

    # Every user-facing import goes through the same selected-group routing.
    # Upstream's default ImportBatchConfig creates a new "import sub" group
    # for URLs, which is not the intended NoraProxy behavior.
    replace(activity,
            '            is MainAction.ImportManually -> importManually(action.type)',
            '            is MainAction.ImportBatchConfig -> '
            'NoraImportCoordinator.accept(this, mainViewModel, action.configText)\n'
            '            is MainAction.ImportManually -> importManually(action.type)')
    replace(activity,
            'mainViewModel.onAction(MainAction.ImportBatchConfig(text))',
            'NoraImportCoordinator.accept(this, mainViewModel, text)')
    replace(activity,
            'FileChooserHelper(this, onFileSelected = { mainViewModel.importConfigFile(it) })',
            'FileChooserHelper(this, onFileSelected = { NoraImportCoordinator.acceptFile(this, mainViewModel, it) })')

    tv_activity = SRC / "java/com/v2ray/ang/ui/tv/main/TvMainActivity.kt"
    replace(tv_activity, 'mainViewModel.onAction(MainAction.ImportBatchConfig(text))',
            'com.v2ray.ang.ui.main.NoraImportCoordinator.accept(this, mainViewModel, text)')

    scheme = SRC / "java/com/v2ray/ang/vm/UrlSchemeViewModel.kt"
    replace(scheme, 'import com.v2ray.ang.util.LogUtil\n',
            'import com.v2ray.ang.util.LogUtil\n'
            'import com.v2ray.ang.ui.main.NoraImportRouter\n')
    replace(scheme, '            val uri = source.data\n',
            '            val uri = source.data\n'
            '            val noraSetup = source.action == Intent.ACTION_VIEW &&\n'
            '                uri?.scheme == "noraproxy" && uri.host == "setup"\n')
    replace(scheme, '                    "install-config", "install-sub" -> uri.getQueryParameter("url")\n',
            '                    "setup" -> uri.getQueryParameter("url").takeIf { noraSetup }\n'
            '                    "install-config", "install-sub" -> uri.getQueryParameter("url")\n')
    replace(scheme, '            if (text.isNullOrEmpty()) {\n',
            '            if (text.isNullOrEmpty() || (noraSetup && NoraImportRouter.validateUrl(text) != null)) {\n')
    replace(scheme, '                    URLDecoder.decode(text, "UTF-8")\n',
            '                    if (noraSetup) text else URLDecoder.decode(text, "UTF-8")\n')
    replace(scheme, '            toast(if (imported)',
            '            if (noraSetup && imported) {\n'
            '                val seller = uri?.getQueryParameter("seller").orEmpty().take(80)\n'
            '                if (seller.isNotBlank()) {\n'
            '                    app.getSharedPreferences("nora_brand", android.content.Context.MODE_PRIVATE)\n'
            '                        .edit().putString("seller", seller).apply()\n'
            '                }\n'
            '            }\n'
            '            toast(if (imported)')

    # Use the existing Mockito artifact as a startup agent on Java 21. Dynamic
    # self-attachment is unavailable in some CI sandboxes.
    with gradle.open("a", encoding="utf-8") as build:
        build.write("""
val noraMockitoAgent by configurations.creating
dependencies {
    noraMockitoAgent(libs.mockito.core) { isTransitive = false }
}
tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(org.gradle.process.CommandLineArgumentProvider {
        listOf("-javaagent:${noraMockitoAgent.singleFile.absolutePath}")
    })
}
""")
    apply_visit_overlay(SRC, replace)
    apply_auto_exit_overlay(SRC, replace)
    stage_protocols(ROOT, SRC, gradle, replace)
    # Unlike a missing field, zero explicitly disables TCP multiplexing in
    # the pinned core. Keep the separately enforced XDrive fallback unchanged.
    replace(SRC / "java/com/v2ray/ang/core/CoreOutboundBuilder.kt",
            "profileItem.muxMaxInnerConns?.takeIf { it > 0 }",
            "profileItem.muxMaxInnerConns?.takeIf { it >= 0 }")
    replace(APP / "src/test/java/com/v2ray/ang/core/CoreOutboundBuilderMuxTest.kt",
            "    @Test\n    fun vlessVisionFlowOnlyConfiguresXudpPool()",
            """    @Test
    fun noraExplicitZeroTcpDoesNotEnableDefaultPool() {
        val fields = requireNotNull(mux(profile().apply {
            muxEnabled = true
            muxMaxInnerConns = 0
            muxXudpMaxInnerConns = 7
        }))
        assertEquals(0, fields["maxInnerConns"].asInt)
        assertEquals(7, fields["xudpMaxInnerConns"].asInt)
    }

    @Test
    fun vlessVisionFlowOnlyConfiguresXudpPool()""")
    apply_mux_review_overlay(APP, replace)
    apply_mux_migration_overlay(APP, replace)
    apply_legacy_custom_overlay(APP, replace)
    print("Prepared NoraProxy v0.4.3-beta.1 over v2rayNG 2.4.10 (upstream e20a08a), package app.noraproxy")

if __name__ == "__main__":
    prepare()
