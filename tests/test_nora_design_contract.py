"""Static UI and privacy contracts for the NoraProxy Android app.

Build and instrumented device QA are still required. These tests prevent
accidental loss of working VPN callbacks and unsafe remote ad behavior.
"""
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "native-vpn" / "NoraMainScreen.kt"
ADS = ROOT / "native-vpn" / "NoraRemoteAds.kt"
MANIFEST = ROOT / "assets" / "ads" / "manifest.json"
PREPARE = ROOT / "scripts" / "prepare_native_vpn.py"


class NoraDesignContractTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ui = MAIN.read_text(encoding="utf-8")
        cls.home = cls.ui.split("private fun NoraHomeContent(", 1)[1].split(
            "@Composable\nprivate fun NoraInfoTile(", 1
        )[0]
        cls.selector = MAIN.with_name("NoraRouteSelector.kt").read_text(encoding="utf-8")
        cls.ads = ADS.read_text(encoding="utf-8")
        cls.visuals = MAIN.with_name("NoraVisuals.kt").read_text(encoding="utf-8")

    def test_beta_update_opt_in_revokes_stale_candidates_and_confirmation(self):
        updater = MAIN.with_name("NoraUpdater.kt").read_text(encoding="utf-8")
        callback = MAIN.with_name("NoraInstallResultReceiver.kt").read_text(encoding="utf-8")
        notes = MAIN.with_name("NoraReleaseNotes.kt").read_text(encoding="utf-8")
        self.assertIn("getBoolean(NoraBetaInstall.OPT_IN, false)", updater)
        self.assertIn("onBetaChange = updater::setBetaEnabled", self.ui)
        self.assertIn("Switch(checked = state.betaEnabled", notes)
        changed = updater.split("fun setBetaEnabled", 1)[1].split("fun check", 1)[0]
        self.assertIn("operation?.cancel()", changed)
        self.assertIn("clearCandidate()", changed)
        self.assertIn("NoraBetaInstall.revoke(context)", changed)
        install = updater.split("fun install()", 1)[1].split("private suspend fun stageInstall", 1)[0]
        self.assertIn("!allowed(release, data.value.betaEnabled)", install)
        self.assertIn("require(hash == release.sha)", install)
        self.assertIn("verifyPackage(file, release)", install)
        self.assertIn("PendingIntent.getBroadcast", updater)
        self.assertNotIn("PendingIntent.getActivity", updater)
        self.assertIn("!active.accepts(id, result.data?.schemeSpecificPart", callback)
        self.assertIn("PackageManager.MATCH_SYSTEM_ONLY", callback)
        self.assertIn("flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)", callback)
        receiver = callback.split("class NoraInstallResultReceiver", 1)[1]
        self.assertNotIn("startActivity", receiver)
        self.assertIn("activity.hasWindowFocus()", callback)
        self.assertLess(callback.index("active.present()"), callback.index("activity.startActivity(trusted)"))
        self.assertIn('state.confirmationReady -> "ادامهٔ نصب در اندروید"', notes)
        self.assertIn("PackageInstaller.SessionParams.USER_ACTION_REQUIRED", updater)
        manifest = (ROOT / "scripts" / "prepare_native_vpn.py").read_text(encoding="utf-8")
        self.assertIn('android:name=".ui.main.NoraInstallResultReceiver"', manifest)
        self.assertIn('android:exported="false"', manifest.split("callback_receiver =", 1)[1])
        for gate in ("apk.packageName == own.packageName", "newCode > oldCode",
                     "apk.versionName == release.version", "certs(own) == certs(apk)"):
            self.assertIn(gate, updater)


    def test_download_preserves_exact_apk_variant_and_exposes_a_versioned_notice(self):
        updater = MAIN.with_name("NoraUpdater.kt").read_text(encoding="utf-8")
        notes = MAIN.with_name("NoraReleaseNotes.kt").read_text(encoding="utf-8")
        self.assertIn("nativeAbis(context.applicationInfo.sourceDir)", updater)
        self.assertIn("NoraReleasePolicy.updatePackageName(version, installedAbis)", updater)
        self.assertIn("nativeAbis(file.absolutePath) == release.abis", updater)
        self.assertNotIn("Build.SUPPORTED_ABIS", updater)
        self.assertIn("updateAnnouncement = updateState.announcement()", self.ui)
        self.assertIn("نسخهٔ جدید نورا منتشر شد", notes)
        self.assertIn("نسخهٔ آزمایشی نورا منتشر شد", notes)
        self.assertIn("persianNumber(version)", notes)

    def test_native_vpn_service_stays_authoritative(self):
        for expected in (
            "connected = appState.isRunning",
            "if (appState.isRunning) activeRoute else preferredRoute",
            "onToggle = startOrStop",
            "onAction(MainAction.ToggleService)",
            "onAction(MainAction.SelectServer(guid))",
            "val homeCountry = NoraRouteSelector.homeCountry(displayedRoute, appState.isRunning,",
            "locationFlag = homeCountry.flag",
            "else homeCountry.name",
            "NoraRouteSelector.ingressLabel(route)",
            "سنجش تأخیر",
            "کشور خروجی پس از اتصال، یک‌بار",
            "NoraVisits.request(mainViewModel, NoraRequest.Update",
            "NoraImportRouter.classify",
        ):
            self.assertIn(expected, self.ui)

    def test_light_and_dark_palette_preserve_nora_identity(self):
        for expected in (
            "noraTone(0xFF08111F, 0xFFF2F6FB)",
            "noraTone(0xFF111E2F, 0xFFFFFFFF)",
            "noraTone(0xFF82C6FF, 0xFF005BBD)",
            "noraTone(0xFF56E4BF, 0xFF006C56)",
            '"NoraProxy"',
            "painterResource(R.drawable.nora_brand)",
        ):
            self.assertIn(expected, self.ui)

    def test_compact_home_and_real_user_information(self):
        for expected in (
            "BoxWithConstraints(",
            "val compact = maxHeight < 650.dp",
            "val tiny = maxHeight < 535.dp",
            "NoraSwipeConnect(",
            "onToggle = onToggle",
            "NoraPromotionsStrip()",
            '.verticalScroll(rememberScrollState())',
            'Text("NoraProxy", fontSize = 21.sp,',
            "SystemClock.elapsedRealtime()",
            "usage.remainingTrafficLabel()",
            "usage.remainingTimeLabel(usageNow)",
            "locationPing",
            "onClick = onChooseLocation",
        ):
            self.assertIn(expected, self.home)
        for forbidden in (
            "185.251.", "VPN IP:", "Secure Network",
            "NoraRouteShortcut(", "NoraDashboardMetric(", "loctionFake",
            "modifier = Modifier.fillMaxWidth().weight(1f)"
        ):
            self.assertNotIn(forbidden, self.home)

    def test_promoted_beta_home_layout_is_identical_in_stable(self):
        # Approved beta UX is a product feature, not a release-channel flag.
        self.assertNotIn("NoraProbeCard(", self.home)
        self.assertEqual(self.home.count("NoraPromotionsStrip()"), 1)
        self.assertLess(self.home.index('"مسیر فعال"'), self.home.index("NoraPromotionsStrip()"))
        self.assertLess(self.home.index("NoraPromotionsStrip()"), self.home.index("usage.remainingTrafficLabel()"))
        self.assertNotIn("betaBuild", self.home)
        self.assertNotIn("BuildConfig.VERSION_NAME", self.home)
        self.assertIn("IconButton(onClick = onOpenDiagnostics", self.home)
        dialog = self.ui.split("private fun NoraDiagnosticsDialog(", 1)[1]
        self.assertIn("NoraProbeCard(probe, probeEnabled, onProbe)", dialog)

    def test_swipe_is_directional_and_accessible(self):
        self.assertIn("detectHorizontalDragGestures(", self.ui)
        self.assertIn("dragPx - amount", self.ui)
        self.assertIn(".absoluteOffset { IntOffset(-dragPx.roundToInt(), 0) }", self.ui)
        self.assertIn("dragPx >= travelPx * .70f", self.ui)
        swipe = self.ui.split("private fun NoraSwipeConnect(", 1)[1].split(
            "internal fun NoraDirectionMark(", 1
        )[0]
        self.assertIn("Modifier.fillMaxSize().pointerInput(canToggle, connected, travelPx)", swipe)
        self.assertIn("(maxWidth - knobSize).coerceAtLeast(1.dp)", swipe)
        self.assertNotIn("maxWidth - knobSize - 12.dp", swipe)
        self.assertIn("onClickLabel = actionLabel, role = Role.Button", swipe)
        self.assertIn("rememberUpdatedState(onToggle)", swipe)
        self.assertIn("onDragCancel = { dragPx = 0f }", swipe)
        self.assertIn("NoraFlagBadge(", self.ui)
        self.assertIn("nora_tab_subscription", self.ui)

    def test_ad_banner_fills_available_card_width(self):
        self.assertIn("Modifier.fillMaxWidth().aspectRatio(3.75f)", self.ads)
        self.assertIn("contentScale = ContentScale.Crop", self.ads)
        self.assertIn("Modifier.align(Alignment.BottomEnd)", self.ads)
        self.assertNotIn("Modifier.fillMaxWidth().height(81.dp)", self.ads)
        self.assertNotIn("contentScale = ContentScale.Fit", self.ads)

    def test_home_actions_open_real_destinations(self):
        for expected in (
            "onOpenSettings = { openSettings() }", "tab = NoraTab.Settings",
            "onOpenSubscription = {", "tab = NoraTab.Subscription", "showSubscriptionConfigs = false",
            "onOpenUpdate = { openSettings(); settingsPage = NoraSettingsPage.Update }", "settingsList.requestScrollToItem(0)",
            "chooseRoute(\n                                            if (smartMode) NoraRouteSelector.bestInOrder(ranked, null)",
        ):
            self.assertIn(expected, self.ui)

    def test_faster_lists_and_quality_filters(self):
        for expected in (
            "withContext(Dispatchers.IO) {\n            val base = NoraRouteSelector.load(groupId)",
            "val base = NoraRouteSelector.load(groupId)",
            'contentType = { "location" }',
            'contentType = { "subscription" }',
            "NoraSegments(NoraLocationTab.entries, locationTab",
            "NoraQualityFilter.entries.toList()",
            '"کیفیت سرورهای گروه"',
            "NoraRouteSelector.searchLocations",
            "preserveOrder = true, quality = qualityFilter",
            "listOrder.arrange(matches)",
            'key = { "location-" + it.guid }',
        ):
            self.assertIn(expected, self.ui)
        for expected in (
            "quality.matches(node)",
            "route.latencyMs in 1L..150L",
            "route.latencyMs in 151L..350L",
        ):
            self.assertIn(expected, self.selector)

    def test_location_screen_never_collapses_configs_by_ingress_country(self):
        listing = self.ui.split("val visibleLocations = remember(", 1)[1].split("val identity =", 1)[0]
        cards = self.ui.split("items(visibleLocations,", 1)[1].split("NoraTab.Subscription ->", 1)[0]
        self.assertNotIn("groupBy", listing)
        self.assertIn("listOrder.arrange(matches)", listing)
        self.assertIn('key = { "location-" + it.guid }', cards)
        self.assertIn("NoraRouteSelector.ingressLabel(route)", cards)
        self.assertIn("chooseRoute(route, route.countryCode, manualServer = true)", cards)
        self.assertIn("route.guid in favoriteGuids", cards)
        self.assertIn("recentRouteGuids", listing)
        self.assertNotIn("alternatives", cards)
        self.assertNotIn("countryServerPicker", self.ui)

    def test_ping_uses_fresh_native_results_without_blanketing_saved_latencies(self):
        for needle in (
            "mainViewModel.noraCompletedProbe.collectAsStateWithLifecycle()",
            "NoraVisits.request(mainViewModel, NoraRequest.Ping)",
            "probe.third[node.guid]",
            "در حال سنجش؛ نمایش آخرین نتیجه",
        ):
            self.assertIn(needle, self.ui)
        self.assertNotIn("filtered.sortedBy { recentCountries", self.ui)
        self.assertNotIn("connected && !livePingEnabled", self.ui)

    def test_ping_runs_after_foreground_refresh_or_manual_action_only(self):
        for removed in ("delay(30_000)", "delay(360_000)", "live_ping",
                        "onAction(MainAction.TestCurrentServer)", "onAction(MainAction.TestRealAllServers)"):
            self.assertNotIn(removed, self.ui)
        self.assertIn('Text(if (globalPingProgress != null) "توقف" else "پینگ", fontSize', self.ui)
        self.assertIn("mainViewModel.cancelAllPing()", self.ui)
        self.assertIn("noraGlobalPingTimedOut.collectAsStateWithLifecycle()", self.ui)
        visits = MAIN.with_name("NoraVisits.kt").read_text()
        self.assertIn("if (enter) request(vm, NoraRequest.Entry)", visits)
        self.assertEqual(visits.count("vm.startNoraGlobalPing()"), 1)
        self.assertIn("NoraForegroundSubscriptions.hasPingProfiles()", visits)
        self.assertLess(visits.index("NoraForegroundSubscriptions.refresh("), visits.index("vm.startNoraGlobalPing()"))
        self.assertIn("NoraVisits.request(mainViewModel, NoraRequest.Ping)", self.ui)
        for automatic in ("NoraRequest.Entry", "startNoraGlobalPing(", "testCurrentServerRealPing(", "monitorRate.interval"):
            self.assertNotIn(automatic, self.ui)
        self.assertIn("probe.second.isNotEmpty()", self.ui)

    def test_subscription_refresh_preserves_visible_route_snapshot_and_can_cancel(self):
        self.assertIn("var routeSnapshot by remember(appState.selectedGroupId) {", self.ui)
        self.assertIn("if (syncingGroups && routeSnapshot != null) return@LaunchedEffect", self.ui)
        self.assertIn("NoraVisits.cancelRefresh()", self.ui)
        self.assertIn("لغو به‌روزرسانی", self.ui)
        overlay = (MAIN.parents[1] / "scripts/nora_visit_overlay.py").read_text()
        self.assertIn("call.timeout().deadlineNanoTime(subscriptionDeadline)", overlay)

    def test_route_picker_waits_for_selection_and_refresh(self):
        self.assertIn("chooseRoute(route, route.countryCode, manualServer = true)", self.ui)
        selection = self.ui.split("fun chooseRoute(", 1)[1].split("val brand =", 1)[0]
        self.assertIn("canChooseRoute && !NoraForegroundSubscriptions.running.value", selection)
        self.assertIn("routeSnapshot?.singleOrNull { it.launchable && it.guid == requested.guid }", selection)
        self.assertIn("refreshedRoutes == NoraForegroundSubscriptions.routeReplacements.value", selection)
        self.assertIn("mainViewModel.uiState.value.selectedGroupId == appState.selectedGroupId", selection)
        self.assertLess(selection.index("selectActualServer(currentRoute.guid)"), selection.index("NoraRoutePreferences.save("))
        start = self.ui.index("val ready = withTimeoutOrNull")
        read = self.ui.index("NoraRouteSelector.load(groupId, launchableOnly = true)", start)
        self.assertIn("return@launch", self.ui[self.ui.index("if (ready == null)", start):read])
        self.assertIn("NoraForegroundSubscriptions.mutateProfiles", self.ui[start:read])

    def test_location_tap_pins_the_visible_guid_until_native_start(self):
        for needle in ("chooseRoute(route, route.countryCode, manualServer = true)", "pinnedRouteGuid = currentRoute.guid",
                       "NoraRouteSelector.forConnection(routes, country, pinnedGuid)",
                       "mainViewModel.updateSelectedGuid(route.guid)", "manualServer = true",
                       "currentRoute.guid.takeIf { manualServer }"):
            self.assertIn(needle, self.ui)

    def test_diagnostics_and_real_status_are_in_user_reachable_surfaces(self):
        for needle in ("NoraConnectionDiagnostics.report(",
                        "NoraNetworkDiagnostics.capture(context)",
                       'ClipData.newPlainText("NoraProxy", report)', "کپی گزارش",
                       "NoraForegroundSubscriptions.groupStatuses.collectAsStateWithLifecycle()",
                       "refreshStatus.lastSuccessAtMillis", "noraGlobalPingProgress",
                       "noraGlobalPingCompletedAtMs"):
            self.assertIn(needle, self.ui)

    def test_native_theme_and_distinct_ping_filters(self):
        for needle in ("LocalDarkTheme.current", "ThemeManager.dynamicColorEnabled",
                       "darkColorScheme() else lightColorScheme()",
                       "NoraQualityOverview(routeCounts)"):
            self.assertIn(needle, self.ui)
        for needle in ("NoraQualityFilter.Slow -> route.latencyMs > 350L",
                       "NoraQualityFilter.NoResponse -> route.latencyMs < 0L",
                       "NoraQualityFilter.Unmeasured -> route.latencyMs == 0L"):
            self.assertIn(needle, self.selector)

    def test_import_never_truncates_and_secrets_are_not_saved(self):
        self.assertIn("if (value.length > 65_536)", self.ui)
        self.assertNotIn("subscription = it.take", self.ui)
        self.assertIn('var subscription by remember { mutableStateOf("") }', self.ui)
        self.assertIn("isError = error != null", self.ui)
        self.assertIn("onDismiss = { closeImport() }", self.ui)

    def test_home_and_groups_share_one_usage_scale(self):
        self.assertIn("LaunchedEffect(appVisible, usageByGroup)", self.ui)
        self.assertIn("NoraSubscriptionAlerts.highest(usageByGroup[group.guid], usageNow)", self.ui)
        self.assertIn("NoraSubscriptionAlerts.highest(usage, usageNow)", self.ui)
        self.assertIn("usage?.remainingTimeLabel(usageNow)", self.ui)
        self.assertIn("var groupQuery by rememberSaveable", self.ui)
        self.assertIn("NoraUsageMeter(it)", self.home)
        self.assertIn("NoraUsageMeter(percent,", self.ui)
        self.assertNotIn("1f - used", self.home)
        self.assertIn("progress = { used }", self.ui)
        self.assertIn("loadingRoutes && !phase.isBusy", self.home)
        self.assertIn("needsRepair", self.home)
        self.assertIn("group.guid != appState.selectedGroupId", self.ui)

    def test_secondary_surfaces_keep_controls_compact(self):
        for needle in (
            "var showQualityFilters by remember",
            "if (showQualityFilters)",
            "NoraSettingsToggleRow(",
            "Modifier.size(40.dp).clip(RoundedCornerShape(14.dp))",
            "NoraLatency(delay)",
        ):
            self.assertIn(needle, self.ui)

    def test_initial_import_and_live_controls_have_distinct_actions(self):
        for token in ("!connected && !canConnect && !waiting && !phase.isBusy",
                      "val needsImport = needsRoute && !hasProfiles",
                      "onClick = if (needsImport) onAdd else onChooseLocation",
                      "NoraOrbit(accent", "liveRegion = LiveRegionMode.Polite",
                      "connected && !phase.isBusy", "onOpenDiagnostics"):
            self.assertIn(token, self.home)
        self.assertIn("onAdd = { if (canImport) subscriptionImportVisible = true }", self.ui)
        self.assertIn("if (selected == null) return", self.ads)
        self.assertLess(self.ads.index("NoraPromotionRepository.loadOne(context, item)"),
                        self.ads.index("if (selected == null) return"))

    def test_settings_and_filters_do_not_reimplement_native_preferences(self):
        self.assertIn("ThemeManager.themeMode.collectAsStateWithLifecycle()", self.visuals)
        self.assertIn("ThemeManager::setThemeMode", self.visuals)
        self.assertIn("BackHandler(enabled = tab != NoraTab.Home, onBack = navigateBack)", self.ui)
        for page in ("Smart", "Privacy", "History", "Advanced"):
            self.assertIn("settingsPage = NoraSettingsPage." + page, self.ui)
            self.assertIn("NoraSettingsPage." + page + " ->", self.ui)
        for state in ("locationList", "subscriptionList", "settingsList"):
            self.assertIn("val " + state + " = rememberLazyListState()", self.ui)
        self.assertIn("حذف فیلترها", self.ui)
        self.assertIn('locationQuery = ""', self.ui)
        self.assertIn("qualityFilter = NoraQualityFilter.All", self.ui)
        self.assertIn("locationTab = NoraLocationTab.All", self.ui)
        self.assertIn("NoraSearch(locationQuery", self.ui)
        self.assertIn("NoraSearch(configSearch", self.ui)
        self.assertIn("role = Role.Switch", self.ui)

    def test_persian_fonts_are_bundled_with_license_and_local_fallback(self):
        overlay = PREPARE.read_text(encoding="utf-8")
        self.assertIn("typography = noraTypography", self.ui)
        for weight in ("regular", "medium", "bold"):
            name = "vazirmatn_" + weight
            self.assertIn("Font(R.font." + name, self.visuals)
            self.assertIn("res/font/" + name + ".ttf", overlay)
            self.assertEqual((MAIN.parent / "assets/font" / (name + ".ttf")).read_bytes()[:4],
                             bytes.fromhex("00010000"))
        self.assertIn("assets/licenses/Vazirmatn-OFL.txt", overlay)
        self.assertIn("SIL OPEN FONT LICENSE", (MAIN.parent / "assets/font/Vazirmatn-OFL.txt").read_text())

    def test_promotion_security_limits_and_pipeline(self):
        for expected in (
            "HttpsURLConnection",
            "MAX_MANIFEST_BYTES",
            "MAX_IMAGE_BYTES",
            "IMAGE_CACHE_BYTES",
            "fun loadOne(",
            "validFile(",
            "ROOT + item.file",
            "Dispatchers.IO",
            "CACHE_TTL_MS",
            "Bitmap.Config.RGB_565",
            "instanceFollowRedirects = false",
            'uri.scheme.equals("https"',
            "Intent.ACTION_VIEW",
        ):
            self.assertIn(expected, self.ads)
        self.assertNotIn("http://", self.ads)
        self.assertIn('"native-vpn/NoraRemoteAds.kt"', PREPARE.read_text(encoding="utf-8"))
        manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
        self.assertEqual(manifest["version"], 1)
        self.assertIsInstance(manifest["banners"], list)

    def test_subscription_rows_do_not_decode_profiles_during_draw(self):
        self.assertIn("var groupNodeCounts by remember", self.ui)
        self.assertIn("group.guid to runCatching {", self.ui)
        self.assertIn("NoraRouteSelector.groupGuids(group.guid).size", self.ui)
        self.assertIn("aggregate = group.guid.isEmpty()", self.ui)
        self.assertIn("if (!aggregate) Box", self.ui)
        self.assertIn("MmkvManager.decodeAllServerList()", self.selector)
        self.assertIn("groupGuids(groupId).mapNotNull", self.selector)
        self.assertIn("numberOfNodes = groupNodeCounts[group.guid] ?: 0", self.ui)
        self.assertNotIn(
            "numberOfNodes = MmkvManager.decodeServerList(group.guid).size",
            self.ui
        )
        self.assertIn("var groupSwitchBusy by remember", self.ui)
        self.assertIn("catch (cancelled: kotlinx.coroutines.CancellationException)", self.ui)
        self.assertRegex(self.ui, r"withContext\(Dispatchers.IO\) \{\s+val base = NoraRouteSelector\.load\(")

    def test_compact_subscription_workflow_preserves_import_and_management(self):
        for token in (
            "NoraSubscriptionToolbar(", "NoraSubscriptionImportDialog(",
            "subscriptionImportVisible by remember { mutableStateOf(false) }",
            "android.content.ClipboardManager", "MainAction.ImportQRcode",
            'galleryPicker.launch("image/*")', 'configFilePicker.launch("*/*")', "65_537 - text.length",
            "NoraVisits.request(mainViewModel, NoraRequest.Update, group.guid)",
            "DropdownMenu(expanded = menuOpen", "NoraDeleteGroupDialog(",
            'contentType = { "config" }', "NoraSubscriptionConfigDialog(",
            "MainAction.EditServer(node.guid, profile)"
        ):
            self.assertIn(token, self.ui)
        self.assertNotIn("importExpanded", self.ui)

    def test_banner_network_failures_are_guarded_and_images_refresh(self):
        self.assertIn("val connection = try {", self.ads)
        self.assertIn("} catch (_: Exception) {\n            return null", self.ads)
        self.assertIn("val revisionChanged = item.revision != null", self.ads)
        self.assertIn("val url = ROOT + item.file + (item.revision?", self.ads)
        self.assertIn('safeRevision = Regex("^[a-fA-F0-9]{40}$")', self.ads)
        self.assertIn("manifest.json?refresh=", self.ads)
        self.assertIn("delay(15_000L)", self.ads)
        self.assertIn("DisposableEffect(lifecycleOwner)", self.ads)
        self.assertIn("val loadedRevision: String?", self.ads)
        self.assertIn("it.second.loadedRevision == item.revision", self.ads)
        self.assertIn("val loadedRevision = runCatching { revisionFile.readText() }", self.ads)
        self.assertIn("Lifecycle.State.STARTED", self.ads)
        self.assertIn("val rotationSeconds = catalog.rotationSeconds", self.ads)
        self.assertIn('optInt("rotationSeconds", 8).coerceIn(3, 30)', self.ads)
        self.assertIn("delay(rotationSeconds * 1000L)", self.ads)
        self.assertIn("instanceFollowRedirects = false", self.ads)
        self.assertIn("local.length() in 1L..MAX_IMAGE_BYTES.toLong()", self.ads)

    def test_rotation_has_no_count_limit_and_only_loads_visible_image(self):
        self.assertNotIn("MAX_BANNERS", self.ads)
        self.assertNotIn("definitions.mapNotNull", self.ads)
        self.assertIn("NoraPromotionRepository.loadOne(context, item)", self.ads)
        self.assertIn("enforceDiskBudget(cache, local)", self.ads)
        self.assertIn("if (banners.size in 2..8)", self.ads)

    def test_accessibility_and_navigation(self):
        power = self.ui.split("private fun NoraSwipeConnect(", 1)[1].split(
            "internal fun NoraDirectionMark(", 1
        )[0]
        bottom = self.ui.split("private fun NoraBottomBar(", 1)[1]
        for term in (
            '"اتصال NoraProxy"', '"قطع اتصال NoraProxy"',
            '"اتصال در دسترس نیست"', ".semantics {",
        ):
            self.assertIn(term, power)
        self.assertIn("role = Role.Tab", bottom)
        self.assertIn(".heightIn(min = 59.dp)", bottom)
        self.assertIn("contentDescription = null", bottom)
        self.assertIn('"افزودن به علاقه‌مندی‌ها"', self.ui)


if __name__ == "__main__":
    unittest.main()
