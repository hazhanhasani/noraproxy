"""Keep old full/custom-outbound raw config bytes; adapt only at Xray build time."""
from pathlib import Path


def apply_legacy_custom_overlay(app: Path, replace):
    base = app / "src/main/java/com/v2ray/ang"
    manager = base / "core/CoreConfigManager.kt"
    replace(manager, "import com.v2ray.ang.AppConfig\n",
            "import com.v2ray.ang.AppConfig\nimport com.v2ray.ang.ui.main.NoraLegacyCustomConfig\n")
    replace(manager, """
        val result = ConfigResult(true, configContext.guid, raw)

        val json = JsonUtil.parseString(raw)?.takeIf { it.isJsonObject }?.asJsonObject ?: return result
""", """
        val json = when (val prepared = NoraLegacyCustomConfig.prepare(raw)) {
            is NoraLegacyCustomConfig.Ready -> prepared.value
            is NoraLegacyCustomConfig.Review -> return ConfigResult(
                status = false, guid = configContext.guid, errorMessage = prepared.reason.message)
        }
""")
    # Custom outbound review failures return localized, sanitized errors.
    for detail in ("Failed to get V2ray config", "Failed to get V2ray config for speedtest"):
        anchor = '        } catch (e: Exception) {\n            LogUtil.e(AppConfig.TAG, "' + detail + '", e)'
        replace(manager, anchor, '        } catch (blocked: NoraLegacyCustomConfig.Blocked) {\n'
                '            return ConfigResult(status = false, guid = guid, errorMessage = blocked.reason.message)\n'
                + anchor)
    # Never return the original, now-incompatible raw bytes as a fallback.
    for _ in range(2):
        replace(manager,
                'return JsonUtil.toJsonPretty(json)?.let { ConfigResult(true, configContext.guid, it) } ?: result',
                'return ConfigResult(true, configContext.guid, json.toString())')
    replace(manager, """        if (entry.profile.configType == EConfigType.CUSTOM_OUTBOUND) {
            MmkvManager.decodeServerRaw(entry.guid)?.let {
                return JsonUtil.fromJsonSafe(it, V2rayConfig.OutboundBean::class.java)
            }
            return null

        }
""", """        if (entry.profile.configType == EConfigType.CUSTOM_OUTBOUND) {
            val raw = MmkvManager.decodeServerRaw(entry.guid)
                ?: throw NoraLegacyCustomConfig.Blocked(NoraLegacyCustomConfig.Reason.INVALID)
            val prepared = when (val outcome = NoraLegacyCustomConfig.prepareOutbound(raw)) {
                is NoraLegacyCustomConfig.Ready -> outcome.value
                is NoraLegacyCustomConfig.Review -> throw NoraLegacyCustomConfig.Blocked(outcome.reason)
            }
            // A null conversion would silently shorten a proxy chain or leave
            // only template direct routes. Reject the entire selected plan.
            val outbound = runCatching {
                JsonUtil.fromJson(prepared.toString(), V2rayConfig.OutboundBean::class.java)
            }.getOrNull() ?: throw NoraLegacyCustomConfig.Blocked(NoraLegacyCustomConfig.Reason.INVALID)
            val encoded = runCatching { JsonUtil.toJsonPretty(outbound) }.getOrNull()
                ?.let { runCatching { com.google.gson.JsonParser.parseString(it) }.getOrNull() }
                ?: throw NoraLegacyCustomConfig.Blocked(NoraLegacyCustomConfig.Reason.INVALID)
            if (!NoraLegacyCustomConfig.retainsFields(prepared, encoded))
                throw NoraLegacyCustomConfig.Blocked(NoraLegacyCustomConfig.Reason.ENDPOINT)
            return outbound
        }
""")
    # VMess experiments is a genuine field in both pinned versions, not an
    # ignored legacy option. Preserve it in the runtime typed model too.
    model = base / "dto/V2rayConfig.kt"
    replace(model, "            var security: String? = null,\n            var encryption: String? = null,",
            "            var security: String? = null,\n            var experiments: String? = null,\n            var encryption: String? = null,")
    fmt = base / "fmt/CustomOutboundFmt.kt"
    replace(fmt, "import com.v2ray.ang.AppConfig\n",
            "import com.v2ray.ang.ui.main.NoraLegacyCustomConfig\nimport com.google.gson.JsonParser\n")
    replace(fmt, """        val outbound = JsonUtil.fromJson(str, V2rayConfig.OutboundBean::class.java)

        config.remarks = outbound?.tag ?: System.currentTimeMillis().toString()
        config.server = outbound?.getServerAddress()
        config.serverPort = outbound?.getServerPort()?.toString()

        outbound?.tag = AppConfig.TAG_PROXY
        val rawOutbound = outbound?.let { JsonUtil.toJsonPretty(it) } ?: ""
        return Pair(config, rawOutbound)
""", """        val original = runCatching { JsonParser.parseString(str).asJsonObject }.getOrNull()
            ?: error(NoraLegacyCustomConfig.Reason.INVALID.message)
        val protocol = original.get("protocol")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        require(!protocol.isNullOrBlank()) { NoraLegacyCustomConfig.Reason.INVALID.message }
        // Only use the prepared copy for metadata; the raw import is preserved
        // verbatim even if it requires review. The runtime sets the route tag.
        val prepared = NoraLegacyCustomConfig.prepareOutbound(str) as? NoraLegacyCustomConfig.Ready
        val outbound = prepared?.let { runCatching {
            JsonUtil.fromJson(it.value.toString(), V2rayConfig.OutboundBean::class.java)
        }.getOrNull() }
        config.remarks = original.get("tag")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString ?: System.currentTimeMillis().toString()
        config.server = outbound?.getServerAddress()
        config.serverPort = outbound?.getServerPort()?.toString()
        return Pair(config, str)
""")
