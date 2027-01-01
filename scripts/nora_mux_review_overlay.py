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
    replace(base / "core/CoreOutboundBuilder.kt",
            "    fun convert(profileItem: ProfileItem): OutboundBean? {\n",
            """    fun convert(profileItem: ProfileItem): OutboundBean? {
        // Never silently fall back to a different transport policy.
        if (profileItem.noraLegacyMuxReview != null) return null
""")
    apply_mux_review_editor_state(base, replace)
    apply_mux_refresh_storage(base, replace)
    test = app / "src/test/java/com/v2ray/ang/core/CoreOutboundBuilderMuxTest.kt"
    replace(test, "    @Test\n    fun vlessVisionFlowOnlyConfiguresXudpPool()", """    @Test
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


def apply_mux_review_editor_state(base: Path, replace):
    # Both editor savers serialize the draft against a fresh ProfileItem. Keep
    # the review reason through that lifecycle and ordinary edits until an
    # explicit review action is implemented.
    mobile = base / "ui/mobile/server/ServerUiState.kt"
    replace(mobile,
            "    isFetchingCert: Boolean = false\n",
            "    isFetchingCert: Boolean = false,\n    noraLegacyMuxReview: String? = null\n")
    replace(mobile,
            "    var muxEnabled by mutableStateOf(muxEnabled)\n",
            "    var muxEnabled by mutableStateOf(muxEnabled)\n"
            "    var noraLegacyMuxReview by mutableStateOf(noraLegacyMuxReview)\n")
    replace(mobile,
            "            muxEnabled = muxEnabled,\n",
            "            muxEnabled = muxEnabled,\n"
            "            noraLegacyMuxReview = noraLegacyMuxReview,\n")
    replace(mobile,
            "                muxEnabled = initialConfig.muxEnabled == true,\n",
            "                muxEnabled = initialConfig.muxEnabled == true,\n"
            "                noraLegacyMuxReview = initialConfig.noraLegacyMuxReview,\n")

    tv = base / "ui/tv/server/TvOutboundDraft.kt"
    replace(tv,
            "    val configType = initialConfig.configType\n",
            "    val configType = initialConfig.configType\n"
            "    private val noraLegacyMuxReview = initialConfig.noraLegacyMuxReview\n")
    replace(tv,
            "            configType = configType,\n",
            "            configType = configType,\n"
            "            noraLegacyMuxReview = noraLegacyMuxReview,\n")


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
