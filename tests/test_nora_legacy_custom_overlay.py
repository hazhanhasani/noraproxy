"""The runtime adapters must preserve both stored raw forms and fail closed."""
import os
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class LegacyCustomOverlayTest(unittest.TestCase):
    def test_device_regression_is_executed_before_user_path_fixture(self):
        harness = (ROOT / "scripts/nora_refresh_emulator_qa.py").read_text()
        self.assertLess(harness.index('"legacyCustomConfigsUseNativeFlatRuntimeWithoutChangingRawStorage"'),
                        harness.index('"seedDisposableLoopbackSubscription"'))
        test = (ROOT / "native-vpn/androidTest/NoraRefreshFixtureTest.kt").read_text()
        self.assertIn("core.startLoop(fullBuild.content, 0)", test)
        self.assertIn("assertEquals(full, MmkvManager.decodeServerRaw(guid))", test)
        self.assertIn("assertEquals(ambiguous, MmkvManager.decodeServerRaw(standalone))", test)

    @unittest.skipUnless(os.environ.get("NORA_PREPARED_UPSTREAM"), "requires exact staged upstream")
    def test_both_raw_forms_only_prepare_at_runtime_and_never_return_partial_route(self):
        base = Path(os.environ["NORA_PREPARED_UPSTREAM"]) / "V2rayNG/app/src/main/java/com/v2ray/ang"
        manager = (base / "core/CoreConfigManager.kt").read_text()
        full = manager.split("private fun buildV2rayCustomConfig",1)[1].split("private fun buildUnifiedConfig",1)[0]
        self.assertIn("NoraLegacyCustomConfig.prepare(raw)", full)
        self.assertNotIn("ConfigResult(true, configContext.guid, raw)", full)
        self.assertNotIn("encodeServerRaw", full)
        self.assertEqual(full.count("ConfigResult(true, configContext.guid, json.toString())"), 2)
        outbound = manager.split("private fun convertProfile2Outbound",1)[1].split("//endregion",1)[0]
        self.assertIn("NoraLegacyCustomConfig.prepareOutbound(raw)", outbound)
        self.assertIn("NoraLegacyCustomConfig.retainsFields(prepared, encoded)", outbound)
        self.assertNotIn("return null", outbound)
        self.assertNotIn("encodeServerRaw", outbound)
        self.assertEqual(manager.count("catch (blocked: NoraLegacyCustomConfig.Blocked)"), 2)
        fmt = (base / "fmt/CustomOutboundFmt.kt").read_text()
        self.assertIn("return Pair(config, str)", fmt)
        self.assertNotIn("toJsonPretty", fmt)

    @unittest.skipUnless(os.environ.get("NORA_PREPARED_UPSTREAM"), "requires exact staged upstream")
    def test_upstream_import_tests_assert_preserved_raw_and_reject_empty_protocol(self):
        base = Path(os.environ["NORA_PREPARED_UPSTREAM"]) / "V2rayNG/app/src/test/java/com/v2ray/ang"
        tests = (base / "fmt/CustomOutboundFmtTest.kt").read_text()
        self.assertIn("fun parseCustomOutboundJsonPreservesExactOriginal()", tests)
        self.assertIn("fun parseEmptyOutboundJsonRejectsMissingProtocol()", tests)
        self.assertIn("fun parseLegacyOutboundPreservesRawAndExtractsEndpoint()", tests)
        self.assertIn("fun parseReviewRequiredOutboundPreservesRaw()", tests)
        self.assertIn("assertEquals(json, rawOutbound)", tests)
        self.assertIn("assertThrows(IllegalArgumentException::class.java)", tests)
        self.assertNotIn("AppConfig.TAG_PROXY", tests)
