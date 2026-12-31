"""Install foreground-only subscription and probe dispatch on the pinned Android runtime."""
from pathlib import Path


def _span(path, start, end, new=""):
    text = path.read_text(encoding="utf-8")
    a = text.index(start)
    b = text.index(end, a)
    path.write_text(text[:a] + new + text[b:], encoding="utf-8")


def apply_visit_overlay(src: Path, replace):
    root = src / "java/com/v2ray/ang"
    main = root / "ui/mobile/main/MainActivity.kt"
    replace(root / "AngApplication.kt", "        MmkvManager.initialize(this)",
            """        registerActivityLifecycleCallbacks(com.v2ray.ang.ui.main.NoraVisits)
        MmkvManager.initialize(this)""")
    replace(main, "    private val qrScanner =", """    internal fun noraModel() = mainViewModel

    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        if (requestCode >= 0) com.v2ray.ang.ui.main.NoraVisits.launchingResult(this)
    }

    private val qrScanner =""")
    # Keep WorkManager's old FQCN as a cancellation-only worker. No service entry point remains.
    manifest = src / "AndroidManifest.xml"
    service = '        <service\n            android:name=".service.SubscriptionUpdateService"'
    text = manifest.read_text(encoding="utf-8")
    start = text.index(service)
    end = text.index("</service>", start) + len("</service>")
    replace(manifest, text[start:end], "")
    # Remove the obsolete dispatcher and its call sites as well as the Android component.
    helper = root / "helper/MessageHelper.kt"
    _span(helper, "    /**\n     * Sends a message to the subscription service.",
          "    /**\n     * Sends a message with the specified action.")
    replace(helper, "import com.v2ray.ang.service.SubscriptionUpdateService\n", "")
    (root / "service/SubscriptionUpdateService.kt").unlink()
    manager = root / "handler/AngConfigManager.kt"
    # URL intents register the source. MainActivity's entry refresh handles the download.
    replace(manager, """            if (countSub > 0) {
                updateConfigViaSubAll()
            }
""", "")
    _span(manager, "    /**\n     * Updates the configuration via all subscriptions.",
          "    /**\n     * Updates the configuration via a subscription.")
    _foreground_http(root, replace)
    _advanced_subscriptions(root, replace)
    apply_endpoint_survey(root, replace)
    vm = root / "vm/MainViewModel.kt"
    # On a cold install the worker must see the complete database, never a partial file.
    replace(vm, "    private val initialPageReady = CompletableDeferred<Unit>()", """
    private val initialPageReady = CompletableDeferred<Unit>()
    private val noraAssets = CompletableDeferred<Unit>()
    internal suspend fun awaitNoraAssets() = noraAssets.await()""")
    replace(vm, "                initAssets()\n                syncSubscriptions()", """
                try { initAssets() } finally { noraAssets.complete(Unit) }
                syncSubscriptions()""")
    replace(vm, "    fun testAllRealPing(onlyTcp: Boolean = false) {\n        cancelAllPing()",
            """    fun testAllRealPing(onlyTcp: Boolean = false) {
        if (!com.v2ray.ang.ui.main.NoraVisits.available() || uiState.value.isTesting) return
        cancelPendingTestResults()""")
    replace(vm, "        startNoraActiveProbe(manual = false)", "        startNoraActiveProbe(manual = true)")
    replace(vm, "    internal fun startNoraActiveProbe(manual: Boolean) {",
            """    internal fun startNoraActiveProbe(manual: Boolean) {
        if (!com.v2ray.ang.ui.main.NoraVisits.available()) return""")


def _foreground_http(root, replace):
    """Cancel actual sockets on stop, including redirects and the proxy-to-direct fallback."""
    manager = root / "handler/AngConfigManager.kt"
    visit = "com.v2ray.ang.ui.main.NoraVisits"
    _span(manager, "            var configText = try {\n                val httpPort = SettingsManager.getHttpPort()",
          "            if (configText.isEmpty()) {\n                return SubscriptionUpdateResult",
          f"""            val visit = {visit}.token()
            val request = UrlContentRequest(
                url = url, userAgent = userAgent, requestHeaders = requestHeaders, timeout = 15000,
                httpPort = SettingsManager.getHttpPort(), proxyUsername = proxyUsername, proxyPassword = proxyPassword
            )
            val configText = try {{
                com.v2ray.ang.ui.main.NoraHttp.subscription(request) {{ attempt, received ->
                    {visit}.checkToken(visit)
                    HttpUtil.getUrlContentWithUserAgent(attempt, captureUsageInfo, visit, received)
                }}
            }} catch (_: java.io.IOException) {{ "" }}
            {visit}.checkToken(visit)
""")
    for anchor in ('            val compatible = com.v2ray.ang.ui.main.NoraProfileFormats.subscriptionBody',
                   '            val count = parseConfigViaSub(compatible, it.guid, false)'):
        replace(manager, anchor, f"            {visit}.checkToken(visit)\n" + anchor)
    replace(manager, '        } catch (_: Exception) {\n            LogUtil.e(AppConfig.TAG, "Subscription refresh failed")',
            '''        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            LogUtil.e(AppConfig.TAG, "Subscription refresh failed")''')
    http = root / "util/HttpUtil.kt"
    replace(http, "        onResponseHeaders: ((Headers) -> Unit)? = null",
            "        onResponseHeaders: ((Headers) -> Unit)? = null,\n"
            "        visit: Long? = null,\n        received: () -> Unit = {}")
    replace(http, '                    LogUtil.d(AppConfig.TAG, "Adding custom header: $key")\n', '')
    # A read timeout limits idle reads, not a slow trickle. One monotonic
    # absolute deadline covers the entire attempt, including every redirect.
    replace(http, "        val maxRedirects = 3",
            """        val maxRedirects = 3
        val subscriptionDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS
            .toNanos(request.timeout.toLong().coerceIn(1L, 30_000L))""")
    old = "            client.newCall(requestBuilder.build()).execute().use { response ->\n                when {"
    replace(http, old, f"""            val call = client.newCall(requestBuilder.build())
            call.timeout().deadlineNanoTime(subscriptionDeadline)
            if (visit != null) {visit}.register(visit, call)
            try {{
                call.execute().use {{ response ->
                received()
                when {{""")
    replace(http, '                        return response.body?.string() ?: ""',
            '                        return com.v2ray.ang.ui.main.NoraHttp.readBounded(response.body)')
    replace(http, '            }\n        }\n        throw IOException("Too many redirects")',
            f'''                }}
            }} finally {{
                if (visit != null) {visit}.unregister(call)
            }}
        }}
        throw IOException("Too many redirects")''')
    _active_probe_http(root, http, replace)


def _active_probe_http(root, http, replace):
    """Cancel only the daemon probe belonging to the departing visit, never its VPN session."""
    replace(http, "    fun getUrlContent(request: UrlContentRequest): String? {",
            "    internal fun newUrlCall(request: UrlContentRequest): okhttp3.Call? {")
    replace(http, "        try {\n            client.newCall(requestBuilder.build()).execute().use { response ->",
            """        return client.newCall(requestBuilder.build())
    }

    fun getUrlContent(request: UrlContentRequest): String? {
        try {
            newUrlCall(request)?.execute()?.use { response ->""")
    replace(http, "                return response.body?.string()", "                return response.body.string()")
    speed = root / "handler/SpeedtestManager.kt"
    replace(speed, "    fun getRemoteIPInfo()", "    suspend fun getRemoteIPInfo()")
    replace(speed, "val content = HttpUtil.getUrlContent(", "val call = HttpUtil.newUrlCall(")
    replace(speed, "        val ipInfo = JsonUtil.fromJsonSafe(content,",
            """        val content = com.v2ray.ang.ui.main.NoraHttp.exitBody(call) ?: return null
        val ipInfo = JsonUtil.fromJsonSafe(content,""")
    core = root / "core/CoreServiceManager.kt"
    replace(core, "    private val connectionTestScope =",
            "    private var activeProbeId: String? = null\n    private val connectionTestScope =")
    replace(core, "        connectionTestScope.launch {",
            "        activeProbeId = requestId\n        connectionTestScope.launch {")
    replace(core, "            if (time >= 0) {\n                val endpoint = SpeedtestManager.getRemoteIPInfo()",
            """            ensureActive()
            if (time > 0 && isRunning()) {
                val endpoint = SpeedtestManager.getRemoteIPInfo()""")
    replace(core, "                AppConfig.MSG_MEASURE_DELAY -> {",
            """                AppConfig.MSG_MEASURE_DELAY_CANCEL -> {
                    if (activeProbeId != null && activeProbeId == intent.getStringExtra("content")) {
                        activeProbeId = null
                        connectionTestScope.coroutineContext.cancelChildren()
                    }
                }

                AppConfig.MSG_MEASURE_DELAY -> {""")


def _advanced_subscriptions(root, replace):
    # All advanced actions go through the same admission and profile locks, including TV.
    vm = root / "vm/SubscriptionUpdateViewModel.kt"
    replace(vm, "import android.app.Application", """import android.app.Application
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.ui.main.NoraVisits
import com.v2ray.ang.ui.main.NoraForegroundSubscriptions
import com.v2ray.ang.ui.main.NoraGroupRefreshSource""")
    _span(vm, "        launchLoading {", "                when {", """        updateSelected(subId?.let { setOf(it) }, onLoadingStateChanged, onUpdated)
    }

    private fun updateSelected(ids: Set<String>?, onLoadingStateChanged: ((Boolean) -> Unit)?, onUpdated: (() -> Unit)?) {
        val admitted = NoraVisits.manual(viewModelScope) {
            _isLoading.value = true
            onLoadingStateChanged?.invoke(true)
            try {
                val result = NoraForegroundSubscriptions.refresh(app, NoraGroupRefreshSource.Manual, ids)
                    ?: return@manual
""")
    replace(vm, "                    SettingsChangeManager.makeSetupGroupTab()",
            "                    SettingsChangeManager.makeSetupGroupTab()\n                    NoraForegroundSubscriptions.imported()")
    replace(vm, "                onLoadingStateChanged?.invoke(false)\n            }\n        }",
            """                _isLoading.value = false
                onLoadingStateChanged?.invoke(false)
            }
        }
        if (!admitted) toast(R.string.toast_failure)""")
    _span(vm, "        SettingsChangeManager.makeSetupGroupTab()\n        MessageHelper.sendMsg2SubscriptionService",
          "\n    }\n}", "        updateSelected(subIds.toSet(), null, onUpdated)")
    dialog = root / "ui/mobile/compose/SubscriptionUpdateDialog.kt"
    _span(dialog, "    var updateSubscription by", "    val subscriptions =")
    _span(dialog, "                    HorizontalDivider(modifier", "\n            }\n        },\n        confirmButton", "                }")
    replace(dialog, "subCache.subscription.remarks.ifEmpty { subCache.subscription.url }",
            "subCache.subscription.remarks.ifEmpty { stringResource(R.string.title_sub_setting) }")
    editor = root / "ui/mobile/SubEditActivity.kt"
    _span(editor, "    var autoUpdate by", "    var allowInsecureUrl by")
    _span(editor, "        subItem.autoUpdate =", "        subItem.prevProfile")
    _span(editor, "                        val intervalErr =", "                        isRemarksError")
    replace(editor, "                        isUpdateIntervalError = intervalErr\n", "")
    replace(editor, "remarksErr || urlErr || intervalErr", "remarksErr || urlErr")
    _span(editor, "                SettingsSwitchItem(\n                    title = stringResource(R.string.sub_auto_update)",
          "\n            }\n            NoraAdvancedGroup(NoraAdvancedSection.SubscriptionTransport)", "\n")
    tv = root / "ui/tv/subscription"
    replace(tv / "TvSubSettingActivity.kt", "updater.viewModelScope.launch(tvSubscriptionUpdateIo)", "updater.viewModelScope.launch")
    dialog = tv / "TvSubscriptionUpdateDialog.kt"
    _span(dialog, "private enum class UpdateOption", "@Composable")
    replace(dialog, "    onChange: (String, Boolean) -> Unit,\n", "")
    replace(tv / "TvSubscriptionList.kt", "TvSubscriptionUpdateDialog(getUpdatableSubscriptions, onSetUpdateOption,",
            "TvSubscriptionUpdateDialog(getUpdatableSubscriptions,")
    replace(dialog, "// OK reads the persisted options after all preceding switch changes have been written.\n", "")
    _span(dialog, "    var selected by rememberSaveable", "    val ids = selectedIds", """    LaunchedEffect(Unit) {
        val eligible = withContext(tvSubscriptionUpdateIo) { getUpdatableSubscriptions() }
        if (selectedIds == null) selectedIds = eligible.map { it.guid }
        subscriptions = eligible
    }
""")
    replace(dialog, "subscriptions.map { it.guid } + activeOptions", "subscriptions.map { it.guid }")
    replace(dialog, "subscription.remarks.ifEmpty { subscription.url }",
            "subscription.remarks.ifEmpty { stringResource(R.string.title_sub_setting) }")
    _span(dialog, "            if (subscriptions.isNotEmpty()) HorizontalDivider", "        }\n    }, confirmButton")
    editor = tv / "TvSubscriptionEditor.kt"
    replace(editor, "Control.AutoUpdate, Control.Interval, Control.Insecure", "Control.Insecure")
    _span(editor, "            switch(Control.AutoUpdate,", "            switch(Control.Insecure,")


def apply_endpoint_survey(root, replace):
    """Reuse each worker's preflight socket. Only the outbound Xray result affects its score."""
    ui = "com.v2ray.ang.ui.main"
    replace(root / "dto/RealPingEvent.kt", "val delayMillis: Long) : RealPingEvent()",
            f"val delayMillis: Long, val endpoint: {ui}.NoraEndpoint? = null) : RealPingEvent()")
    replace(root / "dto/RealPingResult.kt", "    val delayMillis: Long,",
            f"    val delayMillis: Long,\n    val endpoint: {ui}.NoraEndpoint? = null,")
    worker = root / "service/RealPingWorkerService.kt"
    replace(worker, "private val concurrency = SettingsManager.getRealPingConcurrency()",
            "private val concurrency = SettingsManager.getRealPingConcurrency().coerceIn(1, 32)")
    replace(worker, "    private val job = SupervisorJob()", f"""    private val survey = {ui}.NoraEndpointSurvey(context)
    private val job = SupervisorJob()""")
    replace(worker, "import kotlinx.coroutines.isActive",
            "import kotlinx.coroutines.isActive\nimport kotlinx.coroutines.ensureActive")
    replace(worker, "    fun start() {", """    init { job.invokeOnCompletion { close() } }

    fun start() {""")
    replace(worker, """                    val result = if (onlyTcp) startTcping(guid) else startRealPing(guid)
                    if (scope.isActive) {
                        onEvent(RealPingEvent.Result(guid, result))""",
            """                    val profile = MmkvManager.decodeServerConfig(guid) ?: return@launch
                    val endpoint = survey.measure(profile)
                    ensureActive()
                    val result = if (onlyTcp) endpoint?.tcpMs ?: return@launch
                        else startRealPing(guid, profile)
                    if (scope.isActive) {
                        onEvent(RealPingEvent.Result(guid, result, endpoint))""")
    replace(worker, "            } finally {\n                close()",
            "            } finally {\n                job.complete()")
    _span(worker, "    private suspend fun startRealPing", "        val configResult =",
          """    private suspend fun startRealPing(guid: String, config: com.v2ray.ang.dto.entities.ProfileItem): Long {
        val retFailure = -1L
""")
    _span(worker, "    private fun startTcping(", "\n}")
    replace(root / "service/CoreTestService.kt", "RealPingResult(event.guid, event.delayMillis)",
            "RealPingResult(event.guid, event.delayMillis, event.endpoint)")
    vm = root / "vm/MainViewModel.kt"
    replace(vm, "    private val noraBatchResults =", f"""    private val noraEndpoints = mutableMapOf<String, {ui}.NoraEndpoint>()
    private val noraBatchResults =""")
    replace(vm, "                noraBatchTimeout.progress(request.id)",
            """                event.result.endpoint?.let { noraEndpoints[event.result.guid] = it }
                noraBatchTimeout.progress(request.id)""")
    replace(vm, "        if (!cancelled && noraBulkIsReal) {",
            f"""        if (!cancelled) {ui}.NoraMeasurements.commit(noraEndpoints)
        noraEndpoints.clear()
        if (!cancelled && noraBulkIsReal) {{""")
    replace(vm, "        pendingTestResults.clear()\n        noraBatchTimeout.stop()",
            "        pendingTestResults.clear()\n        noraEndpoints.clear()\n        noraBatchTimeout.stop()")
    replace(vm, "                if (!noraProbe.complete(event.requestId, route, event.result.delayMillis,",
            """                if (event.result.ipAddress != null || event.result.country != null) {
                    noraProbe.acceptExit(event.requestId, route, event.result.ipAddress, event.result.country)
                    return
                }
                if (!noraProbe.complete(event.requestId, route, event.result.delayMillis,""")
