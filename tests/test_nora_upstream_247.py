"""Pin and integration contracts for the upstream 2.4.10 migration."""
from pathlib import Path
import os
import unittest
from scripts import prepare_native_vpn as overlay
from scripts import nora_signed_upgrade_catalog as catalog

ROOT = Path(__file__).resolve().parents[1]
PIN = 'e20a08af60cdf2fe6675421ddc7991f94b23e8e6'

class Upstream247Test(unittest.TestCase):
    def test_exact_pin_and_native_cache_move_together(self):
        workflow = (ROOT / '.github/workflows/native-vpn.yml').read_text()
        self.assertEqual(overlay.PIN, PIN)
        self.assertIn('ref: ' + PIN, workflow)
        self.assertIn('noraproxy-hevtun-2.4.10-e20a08a-ndk30-v1', workflow)
        self.assertNotIn('noraproxy-hevtun-2.4.7', workflow)
        self.assertIn('releases/download/v26.12.31/libv2ray.aar', workflow)
        self.assertIn('ref: 3cb2f5d29ed0d70e55749a41c2e5b4eedf4e8a75', workflow)
        asset_stage = (ROOT / 'native-vpn/xray-exit-source/stage_assets.py').read_text()
        self.assertIn('bb419960ebfc29fb876b533d8e2f232cb5b85c087bfe52fd22a4a5f57d45f99e', asset_stage)
        self.assertIn('638adcb458bdee798eb7983523a9fdbbd05469adcfd01b686604822340c19400', workflow)
        self.assertIn('needs: [openvpn-core, xray-exit-core]', workflow)
        self.assertIn('cp xray-exit-verified/libv2ray.aar upstream/V2rayNG/app/libs/libv2ray.aar', workflow)
        self.assertNotIn('Restore pinned libv2ray AAR cache', workflow)

    @unittest.skipUnless(os.environ.get('NORA_PREPARED_UPSTREAM'), 'requires staged upstream checkout')
    def test_latest_prepared_core_preserves_new_per_profile_mux_timeout_and_safe_file_picker(self):
        base = Path(os.environ['NORA_PREPARED_UPSTREAM']) / 'V2rayNG/app/src/main/java/com/v2ray/ang'
        settings = (base / 'ui/mobile/SettingsActivity.kt').read_text()
        self.assertIn('title_pref_real_ping_timeout', settings)
        self.assertNotIn('NoraEngineSection.Mux', settings)
        self.assertIn('profileItem.muxEnabled', (base / 'core/CoreOutboundBuilder.kt').read_text())
        self.assertIn('profileItem.muxMaxInnerConns?.takeIf { it >= 0 }', (base / 'core/CoreOutboundBuilder.kt').read_text())
        mux_test = Path(os.environ['NORA_PREPARED_UPSTREAM']) / 'V2rayNG/app/src/test/java/com/v2ray/ang/core/CoreOutboundBuilderMuxTest.kt'
        self.assertIn('noraExplicitZeroTcpDoesNotEnableDefaultPool', mux_test.read_text())
        for name in ('NoraMuxMigrationPolicy', 'NoraMuxProfileMigration', 'NoraMuxMigrationStore', 'NoraMuxSnapshotCodec', 'NoraMuxRefreshPolicy'):
            self.assertTrue((base / 'ui/main' / (name + '.kt')).is_file())
        self.assertIn('state.muxEnabled', (base / 'ui/mobile/server/BaseServerActivity.kt').read_text())
        self.assertIn('SettingsManager.getRealPingTimeout()', (base / 'core/CoreNativeManager.kt').read_text())
        activity = (base / 'ui/mobile/main/MainActivity.kt').read_text()
        self.assertIn('NoraImportCoordinator.acceptFile(this, mainViewModel, it)', activity)
        self.assertNotIn('mainViewModel.importConfigFile(it)', activity)

    @unittest.skipUnless(os.environ.get('NORA_PREPARED_UPSTREAM'), 'requires staged upstream checkout')
    def test_legacy_mux_review_survives_profile_parse_and_blocks_outbound(self):
        root = Path(os.environ['NORA_PREPARED_UPSTREAM']) / 'V2rayNG/app/src'
        profile = (root / 'main/java/com/v2ray/ang/dto/entities/ProfileItem.kt').read_text()
        core = (root / 'main/java/com/v2ray/ang/core/CoreOutboundBuilder.kt').read_text()
        tests = (root / 'test/java/com/v2ray/ang/core/CoreOutboundBuilderMuxTest.kt').read_text()
        self.assertIn('var noraLegacyMuxReview: String? = null', profile)
        convert = core.split('fun convert(profileItem: ProfileItem)', 1)[1].split('val outbound = when', 1)[0]
        self.assertIn('if (profileItem.noraMuxReason() != null) return null', convert)
        self.assertIn('noraMuxReason(): String? = noraLegacyMuxReview ?: NoraMuxReviewPolicy.issue(', profile)
        self.assertIn('noraUnresolvedLegacyMuxCanNeverBuildOutbound', tests)
        self.assertIn('noraLegacyMuxReviewRoundTripsAndClearedProfileCanConnect', tests)
        mobile = (root / 'main/java/com/v2ray/ang/ui/mobile/server/ServerUiState.kt').read_text()
        tv = (root / 'main/java/com/v2ray/ang/ui/tv/server/TvOutboundDraft.kt').read_text()
        self.assertIn('var noraLegacyMuxReview by mutableStateOf(noraLegacyMuxReview)', mobile)
        self.assertIn('noraLegacyMuxReview = initialConfig.noraMuxReason(),', mobile)
        self.assertIn('noraLegacyMuxReview = noraLegacyMuxReview,', mobile)
        self.assertIn('val noraLegacyMuxReview = initialConfig.noraMuxReason()', tv)
        self.assertIn('noraLegacyMuxReview = noraLegacyMuxReview,', tv)

    @unittest.skipUnless(os.environ.get('NORA_PREPARED_UPSTREAM'), 'requires staged upstream checkout')
    def test_mmkv_replacement_transfers_mux_before_publishing_indexes(self):
        base = Path(os.environ['NORA_PREPARED_UPSTREAM']) / 'V2rayNG/app/src/main/java/com/v2ray/ang'
        mmkv = (base / 'handler/MmkvManager.kt').read_text()
        replacement = mmkv.split('internal fun saveServerProfiles(', 1)[1].split('fun removeServer(', 1)[0]
        self.assertIn('NoraMuxRefreshPolicy.transferBatch(', replacement)
        self.assertLess(replacement.index('withProfileIndexLock'), replacement.index('NoraMuxRefreshPolicy.transferBatch('))
        self.assertLess(replacement.index('NoraMuxRefreshPolicy.transferBatch('), replacement.index('profileFullStorage.encode(guid,'))
        self.assertIn('preservedProfiles.forEach', replacement)
        self.assertIn('profiles = preservedProfiles,', replacement)
        fixture = (ROOT / 'native-vpn/androidTest/NoraRefreshFixtureTest.kt').read_text()
        self.assertIn('assertEquals(128, refreshed.muxMaxInnerConns)', fixture)
        self.assertIn('assertNotEquals(oldGuid, refreshedGuid)', fixture)

    @unittest.skipUnless(os.environ.get('NORA_PREPARED_UPSTREAM'), 'requires staged upstream checkout')
    def test_legacy_mux_migration_is_durable_and_guards_real_core_entrypoints(self):
        base = Path(os.environ['NORA_PREPARED_UPSTREAM']) / 'V2rayNG/app/src/main/java/com/v2ray/ang'
        mmkv = (base / 'handler/MmkvManager.kt').read_text()
        self.assertIn('NoraMuxSnapshotCodec.decode', mmkv)
        self.assertIn('fun ensureNoraMuxMigration(): Boolean = withProfileIndexLock', mmkv)
        self.assertIn('profileFullStorage.sync()', mmkv)
        self.assertIn('settingsStorage.sync()', mmkv)
        for key in ('pref_mux_enabled', 'pref_mux_concurrency', 'pref_mux_xudp_concurrency', 'pref_mux_xudp_quic'):
            self.assertIn(key, mmkv)
        app = (base / 'AngApplication.kt').read_text()
        self.assertLess(app.index('MmkvManager.initialize(this)'), app.index('MmkvManager.ensureNoraMuxMigration()'))
        self.assertLess(app.index('MmkvManager.ensureNoraMuxMigration()'), app.index('WorkManager.initialize('))
        core = (base / 'core/CoreConfigManager.kt').read_text()
        for signature in ('fun getV2rayConfig(context', 'fun getV2rayConfig4Speedtest(context'):
            body = core.split(signature, 1)[1].split('CoreConfigContextBuilder.build', 1)[0]
            self.assertIn('!MmkvManager.ensureNoraMuxMigration()', body)
        restore = (base / 'vm/BackupViewModel.kt').read_text()
        self.assertLess(restore.index('MmkvManager.restoreNoraBackup('), restore.index('SettingsChangeManager.makeRestartService()'))
        self.assertNotIn('MMKV.restoreAllFromDirectory(', restore)

    def test_new_stable_preserves_both_public_tracks(self):
        lanes = catalog.predecessor_lanes('0.3.8')
        self.assertEqual([(x.version, x.version_code, x.full) for x in lanes], [
            ('0.3.7', 4000258, True), ('0.3.7', 4000258, False),
            ('0.3.5-beta.1', 4000255, True), ('0.3.5-beta.1', 4000255, False)])
        self.assertEqual(lanes[0].sha256, '0cf3882a8a4ff59ef6561f6861c90fdda9ebd043e1d0ea7ad512966e449755db')
        self.assertEqual(lanes[1].sha256, '63244bba4860d4206beacc9af94705acd92dff5fc97e3bf49f766a2c22f3560a')

    def test_tv_update_uses_the_same_secure_nora_updater(self):
        source = (ROOT / 'scripts/prepare_native_vpn.py').read_text()
        self.assertIn('native-vpn/NoraTvUpdateActivity.kt', source)
        tv = (ROOT / 'native-vpn/NoraTvUpdateActivity.kt').read_text()
        for action in ('NoraUpdater(', 'updater::setBetaEnabled', 'updater.continueInstallation(',
                       'updater.cancelPendingInstallation()', 'updater.install()', 'updater.download()', 'updater.check()'):
            self.assertIn(action, tv)
        self.assertNotIn('CheckUpdateViewModel', tv)
        self.assertNotIn('openUri(', tv)

    def test_gallery_import_calls_public_bounded_qr_decoder(self):
        # 2.4.7 made the Bitmap overload private. Calling it from Nora's
        # Compose screen fails compilation; the public URI overload handles
        # image bounds and sampling, without allocating an extra bitmap.
        source = (ROOT / 'native-vpn/NoraMainScreen.kt').read_text()
        gallery = source.split('val galleryPicker =', 1)[1].split('val configFilePicker =', 1)[0]
        self.assertIn('QRCodeDecoder.syncDecodeQRCode(context.contentResolver, uri)', gallery)
        self.assertNotIn('BitmapFactory.decodeStream', gallery)
        self.assertIn('withContext(Dispatchers.IO)', gallery)
        self.assertIn('payload.length <= 65536', gallery)
        self.assertIn('onAction(MainAction.ImportBatchConfig(payload))', gallery)

    @unittest.skipUnless(os.environ.get('NORA_PREPARED_UPSTREAM'), 'requires staged upstream checkout')
    def test_route_enable_action_is_present_once_in_pashto(self):
        from xml.etree import ElementTree
        res = Path(os.environ['NORA_PREPARED_UPSTREAM']) / 'V2rayNG/app/src/main/res'
        catalog = ElementTree.parse(res / 'values-ps/strings.xml')
        entries = catalog.findall("./string[@name='routing_settings_enable_rule']")
        self.assertEqual([entry.text for entry in entries], ['قاعده فعالول'])

    @unittest.skipUnless(os.environ.get('NORA_PREPARED_UPSTREAM'), 'requires staged upstream checkout')
    def test_prepared_sources_preserve_new_upstream_fixes_and_nora_paths(self):
        import subprocess
        checkout = Path(os.environ['NORA_PREPARED_UPSTREAM'])
        base = checkout / 'V2rayNG/app/src/main/java/com/v2ray/ang'
        self.assertEqual(subprocess.check_output(['git', '-C', checkout, 'rev-parse', 'HEAD'], text=True).strip(), PIN)
        for path in ('core/CoreConfigManager.kt', 'core/CoreConfigContextBuilder.kt', 'core/CoreServiceManager.kt', 'dto/entities/RulesetItem.kt'):
            actual = (base / path).read_bytes()
            original = subprocess.check_output(['git', '-C', checkout, 'show', 'HEAD:V2rayNG/app/src/main/java/com/v2ray/ang/' + path])
            if path == 'core/CoreConfigManager.kt':
                # Preserve exact upstream routing/UID behavior apart from the two
                # explicit fail-closed migration checks and Mux review route dependency guard.
                for name in ('getV2rayConfig', 'getV2rayConfig4Speedtest'):
                    anchor = f"    fun {name}(context: Context, guid: String): ConfigResult {{\n        try {{\n".encode()
                    self.assertEqual(original.count(anchor), 1)
                    original = original.replace(anchor, anchor + b'            if (!MmkvManager.ensureNoraMuxMigration()) return ConfigResult(\n                status = false, guid = guid, errorMessage = "Nora legacy Mux migration is pending")\n', 1)
                anchor = b'    private fun buildUnifiedConfig(configContext: CoreConfigContext): V2rayConfig {\n'
                self.assertEqual(original.count(anchor), 1)
                original = original.replace(anchor, anchor + b"""        require(configContext.resolvedOutbounds.none { resolved ->
            resolved.entry.profile.noraMuxReason() != null ||
                resolved.resolvedEntries.any { it.profile.noraMuxReason() != null }
        }) { "Nora Mux review required for a route dependency" }
""", 1)
                import difflib, json
                delta = list(difflib.unified_diff(
                    original.decode().splitlines(keepends=True),
                    actual.decode().splitlines(keepends=True),
                    fromfile='pinned-with-mux-guards', tofile='prepared-with-custom-compatibility'))
                self.assertEqual(delta, json.loads((ROOT / 'tests/fixtures/core_custom_compatibility.expected.json').read_text()))
                continue
            if path == 'core/CoreConfigContextBuilder.kt':
                anchor = b'        val config = MmkvManager.decodeServerConfig(guid) ?: return null\n'
                self.assertEqual(original.count(anchor), 1)
                original = original.replace(anchor, anchor + b'        require(config.noraMuxReason() == null) { "Nora Mux review required" }\n', 1)
            if path == 'core/CoreServiceManager.kt':
                # Only allow the previously reviewed manual cancellation edits and the
                # independently reviewed, exact auto-exit lifecycle delta. All other
                # service bytes (including unchanged core startup/stop) are still checked.
                original = original.replace(b'    private val connectionTestScope =',
                    b'    private var activeProbeId: String? = null\n    private val connectionTestScope =', 1)
                original = original.replace(b'        connectionTestScope.launch {',
                    b'        activeProbeId = requestId\n        connectionTestScope.launch {', 1)
                original = original.replace(b'            if (time >= 0) {',
                    b'            ensureActive()\n            if (time > 0 && isRunning()) {', 1)
                original = original.replace(b'                AppConfig.MSG_MEASURE_DELAY -> {', b'''                AppConfig.MSG_MEASURE_DELAY_CANCEL -> {
                    if (activeProbeId != null && activeProbeId == intent.getStringExtra("content")) {
                        activeProbeId = null
                        connectionTestScope.coroutineContext.cancelChildren()
                    }
                }

                AppConfig.MSG_MEASURE_DELAY -> {''', 1)
                import difflib, json
                delta = list(difflib.unified_diff(
                    original.decode().splitlines(keepends=True),
                    actual.decode().splitlines(keepends=True),
                    fromfile='pinned-with-manual-probe', tofile='prepared-with-auto-exit'))
                self.assertEqual(delta, json.loads((ROOT / 'tests/fixtures/core_service_auto_exit.expected.json').read_text()))
            else:
                self.assertEqual(actual, original, path)
        core = (base / 'core/CoreConfigManager.kt').read_text()
        self.assertIn('resolveUids(packages).ifEmpty { return null }', core)
        self.assertIn('key.appliesToAllApps', core)
        import_manager = (base / 'handler/AngConfigManager.kt').read_text()
        self.assertIn('append = append || subid.isBlank()', import_manager)
        vm = (base / 'vm/MainViewModel.kt').read_text()
        self.assertIn('onTestsFinished(event.requestId, cancelled = true)', vm)
        self.assertIn('if (!cancelled && noraBulkIsReal)', vm)
        self.assertIn('if (cancelled) cancelPendingTestResults()', vm)
        self.assertIn('val cached = cacheMutex.withLock { groupDataCache[groupId] }', vm)
        for path in ('ui/mobile/main/MainActivity.kt', 'ui/tv/main/TvMainActivity.kt'):
            self.assertIn('NoraImportCoordinator.accept(this, mainViewModel, text)', (base / path).read_text())
        self.assertIn('add(indexOf(MainDestination.About), MainDestination.CheckUpdate)', (base / 'ui/tv/main/TvMainDrawer.kt').read_text())
        self.assertEqual((base / 'ui/tv/updates/TvCheckUpdateActivity.kt').read_text(), (ROOT / 'native-vpn/NoraTvUpdateActivity.kt').read_text())
        self.assertEqual((base / 'ui/main/MainScreen.kt').read_text(), (ROOT / 'native-vpn/NoraMainScreen.kt').read_text())

    @unittest.skipUnless(os.environ.get('NORA_PREPARED_UPSTREAM'), 'requires staged upstream checkout')
    def test_foreground_policy_reaches_android_entrypoints_and_workers(self):
        src = Path(os.environ['NORA_PREPARED_UPSTREAM']) / 'V2rayNG/app/src/main'
        base = src / 'java/com/v2ray/ang'
        updater = (base / 'handler/SubscriptionUpdater.kt').read_text()
        self.assertIn('cancelAllWorkByTag(AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME)', updater)
        self.assertIn('class UpdateTask', updater)
        for action in ('enqueue', 'PeriodicWorkRequest', 'updateConfigViaSub', 'sendMsg2SubscriptionService'):
            self.assertNotIn(action, updater)
        self.assertNotIn('SubscriptionUpdateService', (src / 'AndroidManifest.xml').read_text())
        self.assertFalse((base / 'service/SubscriptionUpdateService.kt').exists())
        self.assertNotIn('sendMsg2SubscriptionService', (base / 'helper/MessageHelper.kt').read_text())
        self.assertNotIn('updateConfigViaSubAll(', (base / 'handler/AngConfigManager.kt').read_text())
        self.assertIn('registerActivityLifecycleCallbacks(com.v2ray.ang.ui.main.NoraVisits)',
                      (base / 'AngApplication.kt').read_text())
        self.assertIn('NoraVisits.manual(viewModelScope)', (base / 'vm/SubscriptionUpdateViewModel.kt').read_text())
        for path in ('ui/mobile/compose/SubscriptionUpdateDialog.kt', 'ui/tv/subscription/TvSubscriptionUpdateDialog.kt'):
            self.assertNotIn('PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION', (base / path).read_text())
        for path in ('ui/mobile/SubEditActivity.kt', 'ui/tv/subscription/TvSubscriptionEditor.kt'):
            self.assertNotIn('R.string.sub_auto_update', (base / path).read_text())
        http = (base / 'util/HttpUtil.kt').read_text()
        self.assertLess(http.index('NoraVisits.register(visit, call)'), http.index('call.execute()'))
        self.assertIn('NoraVisits.unregister(call)', http)
        self.assertIn('NoraHttp.readBounded(response.body)', http)
        manager = (base / 'handler/AngConfigManager.kt').read_text()
        self.assertIn('NoraHttp.subscription(request)', manager)
        self.assertEqual(1, manager.count('HttpUtil.getUrlContentWithUserAgent('))
        self.assertIn('NoraHttp.exitBody(call)', (base / 'handler/SpeedtestManager.kt').read_text())
        core = (base / 'core/CoreServiceManager.kt').read_text()
        self.assertIn('activeProbeId == intent.getStringExtra("content")', core)
        self.assertIn('coreController.fetchNoraExitOnce(nativeGeneration, url)', core)
        self.assertIn('startNoraExit(service, exitTicket, coreController.noraExitGeneration())', core)
        self.assertNotIn('SpeedtestManager.getRemoteIPInfo()', core)
        self.assertNotIn('NoraExitRouteGuard', core)
        worker = (base / 'service/RealPingWorkerService.kt').read_text()
        self.assertIn('val endpoint = survey.measure(profile)', worker)
        self.assertIn('RealPingEvent.Result(guid, result, endpoint)', worker)
        self.assertIn('job.invokeOnCompletion { close() }', worker)
        vm = (base / 'vm/MainViewModel.kt').read_text()
        self.assertIn('sendMsg2Service(app, AppConfig.MSG_MEASURE_DELAY_CANCEL, requestId)', vm)
        self.assertIn('if (!cancelled) com.v2ray.ang.ui.main.NoraMeasurements.commit', vm)
        self.assertNotIn('noraProbe.acceptExit(event.requestId, route', vm)
