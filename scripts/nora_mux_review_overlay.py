"""Preserve an unresolved legacy Mux decision and reject it at the core boundary."""
from pathlib import Path


def apply_mux_review_overlay(app: Path, replace):
    base = app / "src/main/java/com/v2ray/ang"
    replace(base / "dto/entities/ProfileItem.kt",
            "    var browserDialerMode: String? = null,\n",
            """    var browserDialerMode: String? = null,
    // Persisted with the profile. A non-null value requires explicit user review.
    var noraLegacyMuxReview: String? = null,
""")
    profile = base / "dto/entities/ProfileItem.kt"
    replace(profile, "import com.v2ray.ang.AppConfig\n",
            "import com.v2ray.ang.AppConfig\n"
            "import com.v2ray.ang.ui.main.NoraMuxReviewPolicy\n")
    replace(profile, "    fun isGeckoObfs(): Boolean =\n", """    internal fun noraMuxSettings() = NoraMuxReviewPolicy.Settings(
        muxEnabled == true, muxMaxInnerConns, muxXudpMaxInnerConns, muxXudpProxyUDP443,
        muxMaxReuseTimes, muxXudpMaxReuseTimes,
    )

    internal fun noraMuxReason(): String? = noraLegacyMuxReview ?: NoraMuxReviewPolicy.issue(
        configType.name, network.orEmpty(), configType == EConfigType.VLESS && !flow.isNullOrEmpty(),
        noraMuxSettings(),
    )?.name

    internal fun noraMuxResolution(acknowledged: Boolean) = NoraMuxReviewPolicy.resolve(
        noraLegacyMuxReview, acknowledged, configType.name, network.orEmpty(),
        configType == EConfigType.VLESS && !flow.isNullOrEmpty(), noraMuxSettings(),
    )

    fun isGeckoObfs(): Boolean =
""")
    replace(base / "core/CoreOutboundBuilder.kt",
            "    fun convert(profileItem: ProfileItem): OutboundBean? {\n",
            """    fun convert(profileItem: ProfileItem): OutboundBean? {
        // Never silently fall back to a different transport policy.
        if (profileItem.noraMuxReason() != null) return null
""")
    # Upstream handleNormalResolvedOutbound skips null conversions and can
    # return status=true with only the template direct/block outbounds.
    # A proxy chain likewise mapNotNulls rejected hops. Reject the entire
    # analyzed route before any template, DNS or fallback is constructed.
    builder = base / "core/CoreConfigContextBuilder.kt"
    replace(builder, "        val config = MmkvManager.decodeServerConfig(guid) ?: return null\n",
            """        val config = MmkvManager.decodeServerConfig(guid) ?: return null
        require(config.noraMuxReason() == null) { "Nora Mux review required" }
""")
    manager = base / "core/CoreConfigManager.kt"
    replace(manager, "    private fun buildUnifiedConfig(configContext: CoreConfigContext): V2rayConfig {\n",
            """    private fun buildUnifiedConfig(configContext: CoreConfigContext): V2rayConfig {
        require(configContext.resolvedOutbounds.none { resolved ->
            resolved.entry.profile.noraMuxReason() != null ||
                resolved.resolvedEntries.any { it.profile.noraMuxReason() != null }
        }) { "Nora Mux review required for a route dependency" }
""")
    apply_mux_review_editor_state(base, replace)
    worker = base / "service/RealPingWorkerService.kt"
    replace(worker, "                    val endpoint = survey.measure(profile)\n",
            "                    if (profile.noraMuxReason() != null) return@launch\n"
            "                    val endpoint = survey.measure(profile)\n")
    apply_mux_refresh_storage(base, replace)
    test = app / "src/test/java/com/v2ray/ang/core/CoreOutboundBuilderMuxTest.kt"
    replace(test, "    @Test\n    fun vlessVisionFlowOnlyConfiguresXudpPool()", """    @Test
    fun noraRejectsExplicitInvalidMuxBeforeBuildingOrMeasuring() {
        for (invalid in listOf(
            profile().apply { muxEnabled = true; muxMaxInnerConns = -1 },
            profile().apply { muxEnabled = true; muxXudpMaxInnerConns = 32768 },
            profile().apply { muxEnabled = true; muxMaxReuseTimes = -1 },
            profile().apply { muxEnabled = true; muxXudpProxyUDP443 = "invalid" },
            profile().apply {
                muxEnabled = true; muxMaxInnerConns = 0; muxXudpMaxInnerConns = 0
                muxXudpProxyUDP443 = "reject"
            },
        )) {
            requireNotNull(invalid.noraMuxReason())
            assertNull(CoreOutboundBuilder.convert(invalid))
        }
    }

    @Test
    fun noraUnresolvedLegacyMuxCanNeverBuildOutbound() {
        for (type in listOf(EConfigType.VLESS, EConfigType.VMESS)) {
            for (review in listOf("UDP_BYPASS", "AMBIGUOUS_REFRESH", "unknown-future-reason")) {
                val pending = profile(type).apply {
                    noraLegacyMuxReview = review
                    muxEnabled = true
                }
                assertNull(CoreOutboundBuilder.convert(pending))
                assertNull(CoreOutboundBuilder.convert(pending.copy(muxEnabled = false)))
            }
        }
    }

    @Test
    fun noraLegacyMuxReviewRoundTripsAndClearedProfileCanConnect() {
        val original = profile(EConfigType.VLESS).apply {
            noraLegacyMuxReview = "AMBIGUOUS_REFRESH"
        }
        val restored = requireNotNull(JsonUtil.fromJsonSafe(JsonUtil.toJson(original), ProfileItem::class.java))
        assertEquals(original.noraLegacyMuxReview, restored.noraLegacyMuxReview)
        assertNull(CoreOutboundBuilder.convert(restored))
        restored.noraLegacyMuxReview = null
        restored.muxEnabled = false
        requireNotNull(CoreOutboundBuilder.convert(restored))
    }

    @Test
    fun vlessVisionFlowOnlyConfiguresXudpPool()""")

    replace(test, "fun xdriveAlwaysEnablesMuxAndDropsInvalidUdp443Policy()", "fun xdriveAlwaysEnablesMuxWhenFieldsAreValid()")
    replace(test, '                    muxMaxInnerConns = 0\n                    muxXudpProxyUDP443 = "skip"\n',
            '                    muxMaxInnerConns = 8\n')
    replace(test, "        assertEquals(32, mux[\"maxReuseTimes\"].asInt)\n    }",
            """        assertEquals(32, mux["maxReuseTimes"].asInt)
        val invalid = profile(EConfigType.VLESS).apply {
            network = NetworkType.XDRIVE.type
            xdriveService = "google-drive"
            muxEnabled = false
            muxMaxInnerConns = 0
            muxXudpProxyUDP443 = "skip"
            muxMaxReuseTimes = 32
        }
        assertNull(CoreOutboundBuilder.convert(invalid))
    }""")


def apply_mux_review_editor_state(base: Path, replace):
    # Raw editor inputs and the persisted marker are retained separately.
    # Neither a rotation nor an ordinary edit is approval to change routing.
    mobile = base / "ui/mobile/server/ServerUiState.kt"
    replace(mobile,
            "import com.v2ray.ang.dto.entities.ProfileItem\n",
            "import com.v2ray.ang.dto.entities.ProfileItem\n"
            "import com.v2ray.ang.ui.main.NoraMuxReviewPolicy\n")
    replace(mobile,
            "    isFetchingCert: Boolean = false\n",
            "    isFetchingCert: Boolean = false,\n    noraLegacyMuxReview: String? = null,\n    private val noraMuxOriginalEnabled: Boolean? = null\n")
    replace(mobile, """    var muxMaxInnerConns by mutableStateOf(muxMaxInnerConns)
    var muxXudpMaxInnerConns by mutableStateOf(muxXudpMaxInnerConns)
    var muxXudpProxyUDP443 by mutableStateOf(muxXudpProxyUDP443)
    var muxMaxReuseTimes by mutableStateOf(muxMaxReuseTimes)
    var muxXudpMaxReuseTimes by mutableStateOf(muxXudpMaxReuseTimes)
""", """    var noraMuxTcpInput by mutableStateOf(muxMaxInnerConns.toString())
    var noraMuxUdpInput by mutableStateOf(muxXudpMaxInnerConns.toString())
    var muxXudpProxyUDP443 by mutableStateOf(muxXudpProxyUDP443)
    var noraMuxTcpReuseInput by mutableStateOf(muxMaxReuseTimes?.toString().orEmpty())
    var noraMuxUdpReuseInput by mutableStateOf(muxXudpMaxReuseTimes?.toString().orEmpty())
    var noraLegacyMuxReview by mutableStateOf(noraLegacyMuxReview)
    private var noraMuxAcknowledgment by mutableStateOf<Triple<NoraMuxReviewPolicy.Raw, String, String>?>(null)
    var noraMuxAcknowledged: Boolean
        get() = noraMuxAcknowledgment == Triple(noraMuxInput(), network, flow)
        set(value) { noraMuxAcknowledgment = if (value) Triple(noraMuxInput(), network, flow) else null }

    internal fun noraMuxInput() = NoraMuxReviewPolicy.Raw(
        muxEnabled, noraMuxTcpInput, noraMuxUdpInput, muxXudpProxyUDP443,
        noraMuxTcpReuseInput, noraMuxUdpReuseInput,
    )
""")
    replace(mobile, "        return initialConfig.copy(\n", "        val mux = noraMuxInput().settings()\n        return initialConfig.copy(\n")
    replace(mobile, """            muxEnabled = muxEnabled,
            muxMaxInnerConns = muxMaxInnerConns,
            muxXudpMaxInnerConns = muxXudpMaxInnerConns,
            muxXudpProxyUDP443 = muxXudpProxyUDP443,
            muxMaxReuseTimes = muxMaxReuseTimes,
            muxXudpMaxReuseTimes = muxXudpMaxReuseTimes,
""", """            muxEnabled = if (!mux.enabled && noraMuxOriginalEnabled == null && !noraMuxAcknowledged) null else mux.enabled,
            noraLegacyMuxReview = noraLegacyMuxReview,
            muxMaxInnerConns = mux.tcp,
            muxXudpMaxInnerConns = mux.udp,
            muxXudpProxyUDP443 = mux.udp443,
            muxMaxReuseTimes = mux.tcpReuse,
            muxXudpMaxReuseTimes = mux.udpReuse,
""")
    replace(mobile, "                muxEnabled = initialConfig.muxEnabled == true,\n",
            "                muxEnabled = initialConfig.muxEnabled == true,\n"
            "                noraLegacyMuxReview = initialConfig.noraMuxReason(),\n"
            "                noraMuxOriginalEnabled = initialConfig.muxEnabled,\n")
    replace(mobile, """                muxXudpProxyUDP443 = initialConfig.muxXudpProxyUDP443
                    ?.takeIf { it == "reject" || it == "allow" || it == "skip" }.orEmpty(),
""", """                muxXudpProxyUDP443 = initialConfig.muxXudpProxyUDP443.orEmpty(),
""")
    replace(mobile, """                pinnedCA256 = initialConfig.pinnedCA256 ?: ""
            )
""", """                pinnedCA256 = initialConfig.pinnedCA256 ?: ""
            ).apply {
                noraMuxTcpInput = initialConfig.muxMaxInnerConns?.toString().orEmpty()
                noraMuxUdpInput = initialConfig.muxXudpMaxInnerConns?.toString().orEmpty()
            }
""")
    replace(mobile, """            save = { listOf(JsonUtil.toJson(it.draftSnapshot()), it.mtu, it.kcpMtu, it.kcpTti) },
            restore = { (json, mtuText, kcpMtuText, kcpTtiText) ->
""", """            save = { listOf(JsonUtil.toJson(it.draftSnapshot()), it.mtu, it.kcpMtu, it.kcpTti,
                it.noraMuxTcpInput, it.noraMuxUdpInput, it.noraMuxTcpReuseInput,
                it.noraMuxUdpReuseInput, it.noraMuxAcknowledged.toString()) },
            restore = { saved ->
                val (json, mtuText, kcpMtuText, kcpTtiText) = saved
""")
    replace(mobile, "                        kcpTti = kcpTtiText\n",
            """                        kcpTti = kcpTtiText
                        noraMuxTcpInput = saved.getOrNull(4) ?: noraMuxTcpInput
                        noraMuxUdpInput = saved.getOrNull(5) ?: noraMuxUdpInput
                        noraMuxTcpReuseInput = saved.getOrNull(6) ?: noraMuxTcpReuseInput
                        noraMuxUdpReuseInput = saved.getOrNull(7) ?: noraMuxUdpReuseInput
                        noraMuxAcknowledged = saved.getOrNull(8) == "true"
""")
    form = base / "ui/mobile/server/BaseServerActivity.kt"
    replace(form, "import androidx.compose.material3.Icon\n",
            "import androidx.compose.material3.Icon\nimport androidx.compose.material3.MaterialTheme\n")
    replace(form, "import com.v2ray.ang.dto.entities.ProfileItem\n",
            "import com.v2ray.ang.dto.entities.ProfileItem\nimport com.v2ray.ang.ui.main.NoraMuxReviewPolicy\n")
    replace(form, """            SettingsSwitchItem(
                title = stringResource(R.string.server_lab_mux_enabled),
""", """            state.noraLegacyMuxReview?.let { reason ->
                Text("نیازمند بازبینی تنظیمات چندگانه", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
                Text(NoraMuxReviewPolicy.reasonText(reason),
                    modifier = Modifier.padding(horizontal = 16.dp))
                Text("تا تأیید و ذخیرهٔ تنظیمات سازگار، اتصال و پینگ غیرفعال است.",
                    modifier = Modifier.padding(horizontal = 16.dp))
            }
            SettingsSwitchItem(
                title = stringResource(R.string.server_lab_mux_enabled),
""")
    replace(form, """            if (state.muxEnabled) {
                FormTextField(
                    label = stringResource(R.string.server_lab_mux_max_inner_conns),
                    value = state.muxMaxInnerConns.toString(),
                    onValueChange = {
                        state.muxMaxInnerConns = it.toIntOrNull()
                            ?: AppConfig.DEFAULT_MUX_MAX_INNER_CONNS.toInt()
                    },
                    keyboardType = KeyboardType.Number
                )
""", """            if (state.network == NetworkType.XDRIVE.type) {
                Text("در XDrive فعال‌بودن چندگانه الزامی است.", modifier = Modifier.padding(horizontal = 16.dp))
            }
            if (state.muxEnabled || state.network == NetworkType.XDRIVE.type) {
                FormTextField(
                    label = stringResource(R.string.server_lab_mux_max_inner_conns),
                    value = state.noraMuxTcpInput,
                    onValueChange = { state.noraMuxTcpInput = it; state.noraMuxAcknowledged = false },
                    supportingText = "خالی: مقدار پیش‌فرض هسته",
                    keyboardType = KeyboardType.Number
                )
""")
    replace(form, "value = state.muxMaxReuseTimes?.toString().orEmpty(),\n                    onValueChange = { state.muxMaxReuseTimes = it.toIntOrNull() },",
            "value = state.noraMuxTcpReuseInput,\n                    onValueChange = { state.noraMuxTcpReuseInput = it; state.noraMuxAcknowledged = false },")
    replace(form, """                    value = state.muxXudpMaxInnerConns.toString(),
                    onValueChange = {
                        state.muxXudpMaxInnerConns = it.toIntOrNull()
                            ?: AppConfig.DEFAULT_MUX_XUDP_MAX_INNER_CONNS.toInt()
                    },
""", """                    value = state.noraMuxUdpInput,
                    onValueChange = { state.noraMuxUdpInput = it; state.noraMuxAcknowledged = false },
                    supportingText = "خالی: مقدار پیش‌فرض هسته",
""")
    replace(form, "value = state.muxXudpMaxReuseTimes?.toString().orEmpty(),\n                    onValueChange = { state.muxXudpMaxReuseTimes = it.toIntOrNull() },",
            "value = state.noraMuxUdpReuseInput,\n                    onValueChange = { state.noraMuxUdpReuseInput = it; state.noraMuxAcknowledged = false },")
    replace(form, """                    listOf("reject", "allow", "skip"),
                    { state.muxXudpProxyUDP443 = it }
                )
            }
""", """                    if (state.network == NetworkType.XDRIVE.type) listOf("reject", "allow")
                    else listOf("reject", "allow", "skip"),
                    { state.muxXudpProxyUDP443 = it; state.noraMuxAcknowledged = false }
                )
            }
            state.noraMuxInput().inputIssue()?.let {
                Text(NoraMuxReviewPolicy.issueText(it), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp))
            }
            if (state.noraLegacyMuxReview != null) {
                SettingsSwitchItem(
                    title = stringResource(R.string.nora_mux_review_ack),
                    summary = "تنها پس از ذخیره و اعتبارسنجی، این کانفیگ دوباره قابل استفاده خواهد بود.",
                    checked = state.noraMuxAcknowledged,
                    onCheckedChange = { state.noraMuxAcknowledged = it }
                )
            }
""")
    replace(form, "onCheckedChange = { state.muxEnabled = it }",
            "onCheckedChange = { state.muxEnabled = it; state.noraMuxAcknowledged = false }")

    vm = base / "vm/ServerViewModel.kt"
    replace(vm, "import com.v2ray.ang.dto.entities.ProfileItem\n",
            "import com.v2ray.ang.dto.entities.ProfileItem\nimport com.v2ray.ang.ui.main.NoraMuxReviewPolicy\n")
    replace(vm, """        val config = state.toProfileItem(initialConfig)
        if (!validateCommonConfig(state, config)) return false
""", """        state.noraMuxInput().inputIssue()?.let { toast(NoraMuxReviewPolicy.issueText(it)); return false }
        val config = state.toProfileItem(initialConfig)
        when (val review = config.noraMuxResolution(state.noraMuxAcknowledged)) {
            NoraMuxReviewPolicy.Resolution.Keep -> Unit
            NoraMuxReviewPolicy.Resolution.Clear -> config.noraLegacyMuxReview = null
            is NoraMuxReviewPolicy.Resolution.Invalid -> {
                toast(NoraMuxReviewPolicy.issueText(review.issue)); return false
            }
        }
        if (!validateCommonConfig(state, config)) return false
""")

    tv = base / "ui/tv/server/TvOutboundDraft.kt"
    replace(tv, "import com.v2ray.ang.dto.entities.ProfileItem\n",
            "import com.v2ray.ang.dto.entities.ProfileItem\nimport com.v2ray.ang.ui.main.NoraMuxReviewPolicy\n")
    replace(tv, "    val configType = initialConfig.configType\n", """    val configType = initialConfig.configType
    val noraLegacyMuxReview = initialConfig.noraMuxReason()
    private val noraMuxOriginalEnabled = initialConfig.muxEnabled
    private var noraMuxAcknowledgment by mutableStateOf<Triple<NoraMuxReviewPolicy.Raw, String, String>?>(null)
    var noraMuxAcknowledged: Boolean
        get() = noraMuxAcknowledgment == Triple(noraMuxInput(), network, flow)
        set(value) { noraMuxAcknowledgment = if (value) Triple(noraMuxInput(), network, flow) else null }
    var muxEnabled by mutableStateOf(initialConfig.muxEnabled == true)
    val noraMuxTcpInput = TextFieldState(initialConfig.muxMaxInnerConns?.toString().orEmpty())
    val noraMuxUdpInput = TextFieldState(initialConfig.muxXudpMaxInnerConns?.toString().orEmpty())
    val noraMuxTcpReuseInput = TextFieldState(initialConfig.muxMaxReuseTimes?.toString().orEmpty())
    val noraMuxUdpReuseInput = TextFieldState(initialConfig.muxXudpMaxReuseTimes?.toString().orEmpty())
    var muxXudpProxyUDP443 by mutableStateOf(initialConfig.muxXudpProxyUDP443.orEmpty())
    fun noraMuxInput() = NoraMuxReviewPolicy.Raw(
        muxEnabled, noraMuxTcpInput.text.toString(), noraMuxUdpInput.text.toString(),
        muxXudpProxyUDP443, noraMuxTcpReuseInput.text.toString(), noraMuxUdpReuseInput.text.toString(),
    )
""")
    replace(tv, "        return initialConfig.copy(\n            configType = configType,\n",
            """        val mux = noraMuxInput().settings()
        return initialConfig.copy(
            configType = configType,
            noraLegacyMuxReview = noraLegacyMuxReview,
            muxEnabled = if (!mux.enabled && noraMuxOriginalEnabled == null && !noraMuxAcknowledged) null else mux.enabled,
            muxMaxInnerConns = mux.tcp,
            muxXudpMaxInnerConns = mux.udp,
            muxXudpProxyUDP443 = mux.udp443,
            muxMaxReuseTimes = mux.tcpReuse,
            muxXudpMaxReuseTimes = mux.udpReuse,
""")
    replace(tv, '                    "mtu" to draft.mtu.text.toString(),\n',
            '''                    "noraMuxTcpInput" to draft.noraMuxTcpInput.text.toString(),
                    "noraMuxUdpInput" to draft.noraMuxUdpInput.text.toString(),
                    "noraMuxTcpReuseInput" to draft.noraMuxTcpReuseInput.text.toString(),
                    "noraMuxUdpReuseInput" to draft.noraMuxUdpReuseInput.text.toString(),
                    "noraMuxAcknowledged" to draft.noraMuxAcknowledged,
                    "mtu" to draft.mtu.text.toString(),
''')
    replace(tv, '                        mtu.setTextAndPlaceCursorAtEnd(saved["mtu"] as String)\n',
            '''                        (saved["noraMuxTcpInput"] as? String)?.let(noraMuxTcpInput::setTextAndPlaceCursorAtEnd)
                        (saved["noraMuxUdpInput"] as? String)?.let(noraMuxUdpInput::setTextAndPlaceCursorAtEnd)
                        (saved["noraMuxTcpReuseInput"] as? String)?.let(noraMuxTcpReuseInput::setTextAndPlaceCursorAtEnd)
                        (saved["noraMuxUdpReuseInput"] as? String)?.let(noraMuxUdpReuseInput::setTextAndPlaceCursorAtEnd)
                        noraMuxAcknowledged = saved["noraMuxAcknowledged"] == true
                        mtu.setTextAndPlaceCursorAtEnd(saved["mtu"] as String)
''')
    tv_fields = base / "ui/tv/server/TvOutboundProtocolFields.kt"
    replace(tv_fields, "import com.v2ray.ang.enums.NetworkType\n",
            "import com.v2ray.ang.enums.NetworkType\nimport com.v2ray.ang.ui.main.NoraMuxReviewPolicy\n")
    replace(tv_fields, "    TransportFields(state)\n    SecurityFields(state, fetchFingerprint)\n",
            """    if (state.configType in setOf(EConfigType.VLESS, EConfigType.VMESS)) {
        state.noraLegacyMuxReview?.let {
            Text("نیازمند بازبینی تنظیمات چندگانه", color = MaterialTheme.colorScheme.error)
            Text(NoraMuxReviewPolicy.reasonText(it))
            Text("تا تأیید و ذخیرهٔ تنظیمات سازگار، اتصال و پینگ غیرفعال است.")
        }
        Toggle(R.string.server_lab_mux_enabled, state.muxEnabled) {
            state.muxEnabled = it
            state.noraMuxAcknowledged = false
        }
        if (state.network == NetworkType.XDRIVE.type) Text("در XDrive فعال‌بودن چندگانه الزامی است.")
        if (state.muxEnabled || state.network == NetworkType.XDRIVE.type) {
            Input(R.string.server_lab_mux_max_inner_conns, state.noraMuxTcpInput, numeric = true)
            Input(R.string.server_lab_mux_max_reuse_times, state.noraMuxTcpReuseInput, numeric = true)
            Input(R.string.server_lab_mux_xudp_max_inner_conns, state.noraMuxUdpInput, numeric = true)
            Input(R.string.server_lab_mux_xudp_max_reuse_times, state.noraMuxUdpReuseInput, numeric = true)
            Choice(R.string.server_lab_mux_xudp_proxy_udp443, state.muxXudpProxyUDP443,
                if (state.network == NetworkType.XDRIVE.type) listOf("reject", "allow") else listOf("reject", "allow", "skip")) {
                state.muxXudpProxyUDP443 = it
                state.noraMuxAcknowledged = false
            }
        }
        state.noraMuxInput().inputIssue()?.let { Text(NoraMuxReviewPolicy.issueText(it), color = MaterialTheme.colorScheme.error) }
        if (state.noraLegacyMuxReview != null) {
            Toggle(R.string.nora_mux_review_ack, state.noraMuxAcknowledged) { state.noraMuxAcknowledged = it }
        }
    }
    TransportFields(state)
    SecurityFields(state, fetchFingerprint)
""")
    editor = base / "ui/tv/server/TvOutboundEditor.kt"
    replace(editor, "import com.v2ray.ang.dto.entities.ProfileItem\n",
            "import com.v2ray.ang.dto.entities.ProfileItem\nimport com.v2ray.ang.ui.main.NoraMuxReviewPolicy\n")
    replace(editor, "    var fetching by remember { mutableStateOf(false) }\n",
            "    var fetching by remember { mutableStateOf(false) }\n    var muxError by remember { mutableStateOf<String?>(null) }\n")
    replace(editor, """    fun saveDraft() {
        val error = onSave(draft.toProfileItem(initial))
""", """    fun saveDraft() {
        muxError = null
        draft.noraMuxInput().inputIssue()?.let {
            muxError = NoraMuxReviewPolicy.issueText(it)
            return
        }
        val config = draft.toProfileItem(initial)
        when (val review = config.noraMuxResolution(draft.noraMuxAcknowledged)) {
            NoraMuxReviewPolicy.Resolution.Keep -> Unit
            NoraMuxReviewPolicy.Resolution.Clear -> config.noraLegacyMuxReview = null
            is NoraMuxReviewPolicy.Resolution.Invalid -> {
                muxError = NoraMuxReviewPolicy.issueText(review.issue)
                return
            }
        }
        val error = onSave(config)
""")
    replace(editor, "            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())\n",
            """            muxError?.let { Text(it, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 48.dp, vertical = 8.dp)) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
""")

    # base: app/src/main/java/com/v2ray/ang; main is parents[3].
    res = base.parents[3] / "res"
    for folder, label in (("values", "I reviewed the Mux settings"), ("values-fa", "تنظیمات چندگانه را بررسی و تأیید کردم")):
        replace(res / folder / "strings.xml", "</resources>", f'    <string name="nora_mux_review_ack">{label}</string>\n</resources>')

def apply_mux_refresh_storage(base: Path, replace):
    mmkv = base / "handler/MmkvManager.kt"
    replace(mmkv,
            "import com.v2ray.ang.util.JsonUtil\n",
            "import com.v2ray.ang.util.JsonUtil\n"
            "import com.v2ray.ang.ui.main.NoraMuxRefreshPolicy\n")
    # Use decoded, normalized ProfileItem JSON, rather than comparing stale
    # serialization defaults. Keep the independent raw configuration key.
    # This runs within the existing cross-process group replacement lock.
    anchor = "            val replacementSelection = ProfileReplacement.findSelectedReplacement(\n"
    replace(mmkv, anchor, """            val preservedProfiles = if (append) profiles else {
                val previous = replacedServers.mapNotNull { guid ->
                    decodeServerConfig(guid)?.let { profile ->
                        NoraMuxRefreshPolicy.Row(JsonUtil.toJson(profile), serverRawStorage.decodeString(guid))
                    }
                }
                val transferred = NoraMuxRefreshPolicy.transferBatch(
                    previous,
                    profiles.mapValues { (guid, profile) ->
                        NoraMuxRefreshPolicy.Row(JsonUtil.toJson(profile), rawConfigs[guid])
                    },
                )
                profiles.mapValues { (guid, original) ->
                    transferred[guid]?.let { json ->
                        requireNotNull(JsonUtil.fromJsonSafe(json, ProfileItem::class.java))
                    } ?: original
                }
            }
""" + anchor)
    replace(mmkv,
            "                profiles = profiles,\n                currentSelection = previousSelection,",
            "                profiles = preservedProfiles,\n                currentSelection = previousSelection,")
    replace(mmkv,
            "            profiles.forEach { (guid, profile) ->\n",
            "            preservedProfiles.forEach { (guid, profile) ->\n")
    replace(mmkv,
            "                    profiles = profiles.values,\n",
            "                    profiles = preservedProfiles.values,\n")
    replace(mmkv,
            "            profiles.keys.forEach { guid ->\n",
            "            preservedProfiles.keys.forEach { guid ->\n")
