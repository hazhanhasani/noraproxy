"""One independent exit lookup per genuine daemon tunnel generation."""
from pathlib import Path


def apply_auto_exit_overlay(src: Path, replace):
    root = src / "java/com/v2ray/ang"
    pkg = "com.v2ray.ang.ui.main"
    replace(root / "AppConfig.kt", "    const val MSG_MEASURE_DELAY_CANCEL = 62",
            "    const val MSG_MEASURE_DELAY_CANCEL = 62\n    const val MSG_NORA_EXIT_UPDATE = 63")
    http = root / "util/HttpUtil.kt"
    replace(http, "internal fun newUrlCall(request: UrlContentRequest): okhttp3.Call?",
            "internal fun newUrlCall(request: UrlContentRequest, automatic: Boolean = false): okhttp3.Call?")
    replace(http, "request.proxyPassword, followRedirects = true)\n        val requestBuilder = Request.Builder()",
            """request.proxyPassword, followRedirects = !automatic)
            .let { if (automatic) it.newBuilder().retryOnConnectionFailure(false).build() else it }
        val requestBuilder = Request.Builder()""")
    speed = root / "handler/SpeedtestManager.kt"
    replace(speed, "suspend fun getRemoteIPInfo()", "suspend fun getRemoteIPInfo(verifiedConfig: String? = null)")
    replace(speed, "        if (httpPort == 0) return null\n        val call = HttpUtil.newUrlCall(",
            f"""        if (httpPort == 0) return null
        if (verifiedConfig != null && !{pkg}.NoraExitRouteGuard.permits(verifiedConfig, httpPort, url)) return null
        val call = HttpUtil.newUrlCall(""")
    replace(speed, """                proxyPassword = proxyPassword
            )
        ) ?: return null
        val content =""", """                proxyPassword = proxyPassword
            ),
            automatic = verifiedConfig != null
        ) ?: return null
        if (verifiedConfig != null) call.timeout().timeout(8L, java.util.concurrent.TimeUnit.SECONDS)
        val content =""")
    core = root / "core/CoreServiceManager.kt"
    replace(core, "    private var activeProbeId: String? = null",
            f"""    private val noraAutoExit = {pkg}.NoraAutoExitSession()
    private val noraExitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var noraExitJob: kotlinx.coroutines.Job? = null
    private var activeProbeId: String? = null

    private fun sendNoraExit(service: Service) = synchronized(noraAutoExit) {{
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_NORA_EXIT_UPDATE,
            {pkg}.NoraExitUpdate(noraAutoExit.snapshot()))
    }}

    private fun clearNoraExit() = synchronized(noraAutoExit) {{
        noraExitJob?.cancel()
        noraExitJob = null
        noraAutoExit.clear()
        getService()?.let {{ sendNoraExit(it) }}
    }}

    private fun prepareNoraExit(guid: String) = synchronized(noraAutoExit) {{
        noraExitJob?.cancel()
        noraExitJob = null
        noraAutoExit.begin(guid)
    }}

    private fun startNoraExit(service: Service, ticket: {pkg}.NoraExitSnapshot, config: String) = synchronized(noraAutoExit) {{
        if (!isRunning() || !noraAutoExit.claim(ticket)) return@synchronized
        sendNoraExit(service)
        noraExitJob = noraExitScope.launch {{
            val endpoint = try {{
                SpeedtestManager.getRemoteIPInfo(config)
            }} catch (cancelled: CancellationException) {{
                throw cancelled
            }} catch (_: Exception) {{ null }}
            ensureActive()
            synchronized(noraAutoExit) {{
                if (isRunning() && noraAutoExit.complete(ticket, endpoint?.ipAddress, endpoint?.country) != null) {{
                    sendNoraExit(service)
                }}
            }}
        }}
    }}""")
    replace(core, "        coreController.startLoop(result.content, tunFd)",
            "        val exitTicket = prepareNoraExit(guid)\n        coreController.startLoop(result.content, tunFd)")
    replace(core, '        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")',
            '        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")\n'
            '        startNoraExit(service, exitTicket, result.content)')
    for prefix in ("", "Failed to reload core: "):
        anchor = f'            LogUtil.e(AppConfig.TAG, "StartCore-Manager: {prefix}$message", e)\n'
        replace(core, anchor + '            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)',
                anchor + '            clearNoraExit()\n'
                '            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)')
    replace(core, "    fun stopCoreLoop(): Boolean {\n        connectionTestScope",
            "    fun stopCoreLoop(): Boolean {\n        clearNoraExit()\n        connectionTestScope")
    replace(core, "            isReloading = true\n            connectionTestScope",
            "            isReloading = true\n            clearNoraExit()\n            connectionTestScope")
    replace(core, '                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, "")',
            '                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, "")\n'
            '                        sendNoraExit(serviceControl.getService())')
    contract = root / "ui/mobile/main/MainContract.kt"
    replace(contract, "    data class MeasureDelayCancelled(val requestId: String) : MainServiceEvent()",
            f"    data class MeasureDelayCancelled(val requestId: String) : MainServiceEvent()\n"
            f"    internal data class NoraExitChanged(val update: {pkg}.NoraExitUpdate) : MainServiceEvent()")
    vm = root / "vm/MainViewModel.kt"
    replace(vm, "                AppConfig.MSG_MEASURE_DELAY_CANCEL -> MainServiceEvent.MeasureDelayCancelled(requestId)",
            f"""                AppConfig.MSG_MEASURE_DELAY_CANCEL -> MainServiceEvent.MeasureDelayCancelled(requestId)
                AppConfig.MSG_NORA_EXIT_UPDATE -> safeIntent.serializable<{pkg}.NoraExitUpdate>("content")
                    ?.let {{ MainServiceEvent.NoraExitChanged(it) }}""")
    replace(vm, "    private var noraBulkIsReal = false",
            f"""    private val _noraExit = MutableStateFlow<{pkg}.NoraExitSnapshot?>(null)
    internal val noraExit = _noraExit.asStateFlow()
    private var noraBulkIsReal = false""")
    replace(vm, "            is MainServiceEvent.MeasureDelayResult -> {",
            """            is MainServiceEvent.NoraExitChanged -> {
                // A completed result is only rendered against the actual selected route.
                val snapshot = event.update.snapshot.takeIf { uiState.value.isRunning }
                if (_noraExit.value?.generation != snapshot?.generation) noraProbe.reset()
                _noraExit.value = snapshot
            }
            is MainServiceEvent.MeasureDelayResult -> {""")
    replace(vm, "        if (!running || clearTestingText) noraProbe.reset()",
            "        if (!running || clearTestingText) noraProbe.reset()\n"
            "        if (!running || clearTestingText) _noraExit.value = null")
