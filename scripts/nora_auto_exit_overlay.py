"""One independent exit lookup per genuine daemon tunnel generation."""
from pathlib import Path


def apply_auto_exit_overlay(src: Path, replace):
    root = src / "java/com/v2ray/ang"
    pkg = "com.v2ray.ang.ui.main"
    replace(root / "AppConfig.kt", "    const val MSG_MEASURE_DELAY_CANCEL = 62",
            "    const val MSG_MEASURE_DELAY_CANCEL = 62\n    const val MSG_NORA_EXIT_UPDATE = 63")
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

    private fun startNoraExit(service: Service, ticket: {pkg}.NoraExitSnapshot, nativeGeneration: Long) = synchronized(noraAutoExit) {{
        if (!isRunning() || !noraAutoExit.claim(ticket)) return@synchronized
        sendNoraExit(service)
        noraExitJob = noraExitScope.launch {{
            val response = try {{
                ensureActive()
                val url = MmkvManager.decodeSettingsString(AppConfig.PREF_IP_API_URL)
                    .takeIf {{ !it.isNullOrBlank() }} ?: AppConfig.IP_API_URL
                if (nativeGeneration > 0) coreController.fetchNoraExitOnce(nativeGeneration, url) else null
            }} catch (cancelled: CancellationException) {{
                throw cancelled
            }} catch (_: Exception) {{ null }}
            ensureActive()
            synchronized(noraAutoExit) {{
                if (isRunning() && noraAutoExit.completeNative(ticket, response) != null) {{
                    sendNoraExit(service)
                }}
            }}
        }}
    }}""")
    replace(core, "        coreController.startLoop(result.content, tunFd)",
            "        val exitTicket = prepareNoraExit(guid)\n        coreController.startLoop(result.content, tunFd)")
    replace(core, '        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")',
            '        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")\n'
            '        startNoraExit(service, exitTicket, coreController.noraExitGeneration())')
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
    # Explicit manual delay must not implicitly run another IP request or
    # surface a legacy unverifiable exit. Keep the primary delay result.
    start = "            ensureActive()\n            if (time > 0 && isRunning()) {\n                val endpoint = SpeedtestManager.getRemoteIPInfo()"
    ending = "        }.invokeOnCompletion { cause ->"
    data = core.read_text(encoding="utf-8")
    a = data.index(start)
    b = data.index(ending, a)
    if "val fullResult = ConnectionTestResult(" not in data[a:b]:
        raise ValueError("unexpected manual delay result structure")
    core.write_text(data[:a] + data[b:], encoding="utf-8")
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
    replace(vm, """                if (event.result.ipAddress != null || event.result.country != null) {
                    noraProbe.acceptExit(event.requestId, route, event.result.ipAddress, event.result.country)
                    return
                }""", """                // Only generation-bound native egress may establish exit country.
                if (event.result.ipAddress != null || event.result.country != null) return""")
    replace(vm, "        if (!running || clearTestingText) noraProbe.reset()",
            "        if (!running || clearTestingText) noraProbe.reset()\n"
            "        if (!running || clearTestingText) _noraExit.value = null")
