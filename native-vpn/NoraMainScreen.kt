package com.v2ray.ang.ui.main

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.key
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import android.content.Intent
import android.content.ClipboardManager
import android.os.SystemClock
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.receiver.NoraWidgetSnapshot
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.util.QRCodeDecoder
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Keep Nora's contrast and hierarchy under the same light/dark setting as native screens.
@Composable
private fun noraTone(dark: Long, daylight: Long): Color =
    Color(if (LocalDarkTheme.current) dark else daylight)

private val ink: Color @Composable get() = noraTone(0xFF08111F, 0xFFF2F6FB)
private val surface: Color @Composable get() = noraTone(0xFF111E2F, 0xFFFFFFFF)
private val surface2: Color @Composable get() = noraTone(0xFF1A2B41, 0xFFE4ECF6)
private val cyan: Color @Composable get() = noraTone(0xFF82C6FF, 0xFF005BBD)
private val blue: Color @Composable get() = noraTone(0xFFB3A3FF, 0xFF6352BC)
private val light: Color @Composable get() = noraTone(0xFFF3F8FF, 0xFF0C203D)
private val muted: Color @Composable get() = noraTone(0xFFADC1D8, 0xFF50627B)
private val green: Color @Composable get() = noraTone(0xFF56E4BF, 0xFF006C56)
private val amber: Color @Composable get() = noraTone(0xFFFFC374, 0xFF8B4F00)
private val edge: Color @Composable get() = noraTone(0xFF283B53, 0xFFCFDBEB)
private val corner = RoundedCornerShape(21.dp)

private enum class NoraSettingsPage(val title: String) {
    Index("تنظیمات"), Smart("اتصال هوشمند"), Privacy("حریم خصوصی"),
    Reports("مرکز گزارش‌ها"), History("سابقه و عیب‌یابی"), Advanced("مدیریت پیشرفته"), Update("به‌روزرسانی")
}

private enum class NoraLocationTab(val label: String) {
    All("همه"), Favorites("علاقه‌مندی"), Recent("اخیر")
}

private enum class NoraTab(val title: String, val iconRes: Int) {
    Home("خانه", R.drawable.nora_tab_home),
    Locations("لوکیشن‌ها", R.drawable.nora_tab_locations),
    Subscription("اشتراک", R.drawable.nora_tab_subscription),
    Settings("تنظیمات", R.drawable.nora_tab_settings)
}

/**
 * Xray keeps its native state and storage. Independent tunnels have their own service evidence.
 */
@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit
) {
    val context = LocalContext.current
    val tapsell = remember(context) { NoraTapsellAds(context.noraActivity()) }
    val adShowing by tapsell.blocking.collectAsStateWithLifecycle()
    DisposableEffect(tapsell) {
        tapsell.start()
        onDispose { tapsell.dispose() }
    }
    val appState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val tunnelRows by TunnelVault.rows.collectAsStateWithLifecycle()
    val tunnel by NativeSession.state.collectAsStateWithLifecycle()
    val tunnelControls = rememberSaveable(saver = androidx.compose.runtime.saveable.Saver<TunnelControls, String>(
        save = { it.selection.orEmpty() },
        restore = { id -> TunnelControls().apply { selection = id.takeIf(String::isNotBlank) } }
    )) { TunnelControls() }
    TunnelDialogs(tunnelControls, tunnel, tunnelRows)
    val nativeRow = if (appState.isRunning) null else tunnelRows.firstOrNull {
        it.id == (if (tunnel.active) tunnel.id else tunnelControls.selection)
    }
    val loading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val updater = remember(context.applicationContext) { NoraUpdater(context.applicationContext) }
    val updateState by updater.state.collectAsStateWithLifecycle()
    DisposableEffect(updater) { onDispose { updater.dispose() } }
    LaunchedEffect(updater) { updater.check() }
    var browseChanges by rememberSaveable { mutableStateOf(false) }
    var communityInviteVisible by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(NoraTab.Home) }
    var settingsPage by rememberSaveable { mutableStateOf(NoraSettingsPage.Index) }
    val locationList = rememberLazyListState()
    val subscriptionList = rememberLazyListState()
    val settingsList = rememberLazyListState()
    val detailList = key(settingsPage) { rememberLazyListState() }
    var showSubscriptionConfigs by rememberSaveable { mutableStateOf(false) }
    val navigateBack: () -> Unit = {
        if (tab == NoraTab.Settings && settingsPage != NoraSettingsPage.Index) {
            settingsPage = NoraSettingsPage.Index
        } else if (tab == NoraTab.Subscription && showSubscriptionConfigs) {
            showSubscriptionConfigs = false
            subscriptionList.requestScrollToItem(0)
        } else tab = NoraTab.Home
    }
    fun openSettings() {
        settingsPage = NoraSettingsPage.Index
        settingsList.requestScrollToItem(0)
        tab = NoraTab.Settings
    }
    var advancedProfilesVisible by rememberSaveable { mutableStateOf(false) }
    var subscription by remember { mutableStateOf("") }
    // Never put raw subscription data in saved instance state.
    var importError by remember { mutableStateOf<String?>(null) }
    var subscriptionImportVisible by remember { mutableStateOf(false) }
    fun closeImport() {
        subscriptionImportVisible = false
        subscription = ""
        importError = null
    }
    val shared by SharedTunnel.pending.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        shared?.let {
            subscription = it.text
            importError = null
            subscriptionImportVisible = true
            SharedTunnel.pending.compareAndSet(it, null)
        }
    }
    var configSearch by rememberSaveable(appState.selectedGroupId) { mutableStateOf("") }
    var configDetails by remember(appState.selectedGroupId) { mutableStateOf<NoraNode?>(null) }
    var editorVisible by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<SubscriptionCache?>(null) }
    var deletingGroup by remember { mutableStateOf<SubscriptionCache?>(null) }
    var groupBusy by remember { mutableStateOf(false) }
    // Guard against overlapping group switches while route metadata loads on IO.
    var groupSwitchBusy by remember { mutableStateOf(false) }
    val importScope = rememberCoroutineScope()
    val reportDestination = NoraBugReports.destination
    var reportConsent by remember { mutableStateOf<NoraBugReports.Consent?>(null) }
    var showReportConsent by remember { mutableStateOf(false) }
    var saveReportConsentBusy by remember { mutableStateOf(false) }
    LaunchedEffect(reportDestination) {
        if (reportDestination != null) {
            reportConsent = runCatching { NoraBugReports.consent(context) }.getOrNull()
            showReportConsent = reportConsent?.answered == false
        }
    }
    fun setReportConsent(enabled: Boolean) {
        if (saveReportConsentBusy) return
        saveReportConsentBusy = true
        importScope.launch {
            try {
                reportConsent = NoraBugReports.setConsent(context, enabled)
                showReportConsent = false
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                reportConsent = runCatching { NoraBugReports.consent(context) }.getOrNull()
                Toast.makeText(context, "ذخیرهٔ انتخاب گزارش انجام نشد", Toast.LENGTH_SHORT).show()
            } finally {
                saveReportConsentBusy = false
            }
        }
    }
    fun recordBug(issue: NoraConnectionIssue?) {
        if (reportDestination != null) importScope.launch {
            runCatching { NoraBugReports.recordIssue(context, issue) }
        }
    }

    val smartPreferences = remember(context) {
        context.getSharedPreferences("nora_smart_engine", android.content.Context.MODE_PRIVATE)
    }
    var smartMode by remember { mutableStateOf(smartPreferences.getBoolean("smart_mode", true)) }
    var sendSubscriptionHwid by remember { mutableStateOf(NoraSubscriptionIdentity.isEnabled()) }
    var selectionGoal by remember {
        mutableStateOf(NoraSelectionGoal.fromStorage(smartPreferences.getString("selection_goal", null)))
    }
    var automaticRecovery by remember {
        mutableStateOf(smartPreferences.getBoolean("auto_recovery", true))
    }
    val smartEngine = remember { NoraSmartEngine() }
    val routeHealthPreferences = remember(context) {
        context.getSharedPreferences("nora_route_health", android.content.Context.MODE_PRIVATE)
    }
    val routeHealthHistory = remember(routeHealthPreferences) {
        NoraRouteHealthHistory.restore(routeHealthPreferences.getString("history", null))
    }
    val connectionHistoryPreferences = remember(context) {
        context.getSharedPreferences("nora_connection_history", android.content.Context.MODE_PRIVATE)
    }
    val connectionHistory = remember(connectionHistoryPreferences) {
        NoraConnectionHistory.restore(connectionHistoryPreferences.getString("history", null))
    }
    var connectionHistoryRevision by remember { mutableIntStateOf(0) }
    var routeHealthRevision by remember { mutableIntStateOf(0) }
    var networkAwareOptimization by remember {
        mutableStateOf(smartPreferences.getBoolean("network_aware", true))
    }
    var hideWidgetName by remember { mutableStateOf(NoraWidgetSnapshot.isPrivate()) }
    var failoverThreshold by remember {
        mutableIntStateOf(smartPreferences.getInt("failure_threshold", 2).coerceIn(2, 4))
    }
    var failoverCooldownMinutes by remember {
        mutableIntStateOf(smartPreferences.getInt("cooldown_minutes", 5).coerceIn(1, 10))
    }
    var networkTransport by remember { mutableStateOf("unknown") }
    var networkRevision by remember { mutableIntStateOf(0) }
    var appVisible by remember { mutableStateOf(false) }
    val networkBusy by NoraVisits.busy.collectAsStateWithLifecycle()
    val syncingGroups by NoraForegroundSubscriptions.running.collectAsStateWithLifecycle()
    val groupRefreshStatuses by NoraForegroundSubscriptions.groupStatuses.collectAsStateWithLifecycle()
    LaunchedEffect(context) { NoraForegroundSubscriptions.restoreRefreshHistory(context) }
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            importScope.launch {
                val payload = withContext(Dispatchers.IO) {
                    runCatching {
                        QRCodeDecoder.syncDecodeQRCode(context.contentResolver, uri)
                    }.getOrNull()
                }
                if (!payload.isNullOrBlank() && payload.length <= 65536) {
                    onAction(MainAction.ImportBatchConfig(payload))
                } else {
                    Toast.makeText(context, "کد QR معتبر در تصویر پیدا نشد", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    val configFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            importScope.launch {
                val input = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.let {
                            java.io.InputStreamReader(it, Charsets.UTF_8.newDecoder())
                        }?.use { reader ->
                            val buffer = CharArray(4096)
                            val text = StringBuilder()
                            while (text.length <= 65_536) {
                                val count = reader.read(buffer, 0, minOf(buffer.size, 65_537 - text.length))
                                if (count < 0) break
                                text.append(buffer, 0, count)
                            }
                            text.toString().takeIf { it.isNotBlank() && it.length <= 65_536 }
                        }
                    }.getOrNull()
                }
                if (input != null) onAction(MainAction.ImportBatchConfig(input))
                else Toast.makeText(context, "فایل متنی خالی، ناخوانا یا بیش از حد بزرگ است", Toast.LENGTH_LONG).show()
            }
        }
    }
    // Keep the user's preferred country across app restarts, while the real
    // selected server GUID remains managed by the VPN backend.
    val routePreferences = remember(context) {
        context.getSharedPreferences(NoraRoutePreferences.FILE, android.content.Context.MODE_PRIVATE)
    }
    var selectedCountry by remember(appState.selectedGroupId) {
        mutableStateOf(routePreferences.getString("preferred_country:" + appState.selectedGroupId, null))
    }
    var pinnedRouteGuid by key(appState.selectedGroupId) {
        rememberSaveable { mutableStateOf(NoraRoutePreferences.pin(routePreferences, appState.selectedGroupId)) }
    }
    var manualRoutePinned by key(appState.selectedGroupId) {
        rememberSaveable { mutableStateOf(pinnedRouteGuid != null) }
    }
    var countryServerPicker by key(appState.selectedGroupId) { rememberSaveable { mutableStateOf<String?>(null) } }
    val refreshedRoutes by NoraForegroundSubscriptions.routeReplacements.collectAsStateWithLifecycle()
    LaunchedEffect(refreshedRoutes, syncingGroups) {
        if (!syncingGroups && refreshedRoutes.isNotEmpty()) {
            val changed = withContext(Dispatchers.IO) {
                if (!routeHealthHistory.rekey(refreshedRoutes)) return@withContext false
                routeHealthPreferences.edit().putString("history", routeHealthHistory.serialize()).apply()
                true
            }
            if (changed) routeHealthRevision++
        }
    }
    LaunchedEffect(refreshedRoutes, appState.selectedGroupId, pinnedRouteGuid) {
        val group = appState.selectedGroupId
        val old = pinnedRouteGuid ?: selectedCountry?.takeIf { it.startsWith("UNKNOWN:") }
            ?.substringAfter(':') ?: return@LaunchedEffect
        val next = if (manualRoutePinned) NoraRoutePreferences.pin(routePreferences, group)
            else NoraSelectionPolicy.replacement(refreshedRoutes, group, old)
        if (next != null && next != old) {
            selectedCountry = NoraSelectionPolicy.rekeyCountry(selectedCountry, old, next)
            if (pinnedRouteGuid != null) pinnedRouteGuid = next
        }
    }
    var recentCountry by remember {
        mutableStateOf(routePreferences.getString("recent_country:" + appState.selectedGroupId, null))
    }
    var recentCountries by remember {
        mutableStateOf(
            routePreferences.getString("recent_countries:" + appState.selectedGroupId, "")
                .orEmpty().split(",").filter { it.isNotBlank() }.distinct().take(12)
        )
    }
    // Upstream SelectServer always calls restartService, even if disconnected.
    // Keep the selected GUID persisted without starting the VPN prematurely.
    val selectActualServer: (String) -> Unit = { guid ->
        val state = mainViewModel.uiState.value
        if (NoraSelectionPolicy.shouldChange(state.selectedGuid, guid)) {
            if (NoraSelectionPolicy.mustRestart(state.isRunning)) {
                if (mainViewModel.beginNoraHandoff(manual = true)) {
                    onAction(MainAction.SelectServer(guid))
                }
            } else {
                mainViewModel.updateSelectedGuid(guid)
            }
        }
    }
    LaunchedEffect(appState.selectedGroupId) {
        selectedCountry = routePreferences.getString(
            "preferred_country:" + appState.selectedGroupId, null
        )
        recentCountry = routePreferences.getString(
            "recent_country:" + appState.selectedGroupId, null
        )
        recentCountries = routePreferences.getString(
            "recent_countries:" + appState.selectedGroupId, ""
        ).orEmpty().split(",").filter { it.isNotBlank() }.distinct().take(12)
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    // Preparation belongs to this screen. A dispatched command survives activity recreation.
    var preparingPower by remember { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    val permissionPending by mainViewModel.noraPermissionPending.collectAsStateWithLifecycle()
    val power by mainViewModel.noraPower.state.collectAsStateWithLifecycle()
    val powerPending by remember(mainViewModel) {
        derivedStateOf { preparingPower || permissionPending || power.pending }
    }
    val diagnosticCause = power.issue
    val sessionClock by mainViewModel.noraSessionClock.collectAsStateWithLifecycle()
    val completedProbe by mainViewModel.noraCompletedProbe.collectAsStateWithLifecycle()
    val currentProbe by mainViewModel.noraProbe.state.collectAsStateWithLifecycle()
    val activeProbe = if (currentProbe.latest?.route?.let {
            appState.selectedGuid != it.guid || appState.selectedGroupId != it.groupId
        } == true || !appState.isRunning || sessionClock.isSwitching) NoraProbeState() else currentProbe
    val connectedPing = activeProbe.latest
    val globalPingProgress by mainViewModel.noraGlobalPingProgress.collectAsStateWithLifecycle()
    val scanTimedOut by mainViewModel.noraGlobalPingTimedOut.collectAsStateWithLifecycle()
    val globalPingCompletedAt by mainViewModel.noraGlobalPingCompletedAtMs.collectAsStateWithLifecycle()
    var handledProbe by remember(mainViewModel) {
        mutableStateOf(mainViewModel.noraCompletedProbe.value?.first)
    }
    var handledConnectedPing by remember(mainViewModel) {
        mutableStateOf(mainViewModel.noraProbe.state.value.latest?.requestId)
    }
    LaunchedEffect(appVisible, appState.isRunning, power.adPending) {
        if (appVisible && appState.isRunning && mainViewModel.noraPower.takeConnectedAd()) {
            tapsell.onVpnConnected()
        }
    }
    LaunchedEffect(appState.selectedGroupId, appState.selectedGuid) {
        val route = mainViewModel.noraProbe.state.value.latest?.route
        if (route != null && (route.guid != appState.selectedGuid || route.groupId != appState.selectedGroupId)) {
            mainViewModel.noraProbe.reset()
        }
    }

    LaunchedEffect(appState.groups, appState.isTesting, loading) { refreshTick++ }
    // MMKV profile parsing and quality sorting can touch hundreds of nodes:
    // keep both strictly off the Compose UI thread during scrolling.
    // Keep the last readable list through a refresh/re-key; load the saved index
    // even on cold entry while the network request is in progress.
    var routeSnapshot by remember(appState.selectedGroupId) {
        mutableStateOf<List<NoraNode>?>(null)
    }
    LaunchedEffect(
        refreshTick, appState.selectedGroupId, networkTransport, syncingGroups, refreshedRoutes,
        networkAwareOptimization, smartMode, routeHealthRevision, selectionGoal
    ) {
        val groupId = appState.selectedGroupId
        val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
        if (syncingGroups && routeSnapshot != null) return@LaunchedEffect
        routeSnapshot = withContext(Dispatchers.IO) {
            val base = NoraRouteSelector.load(groupId)
            val sorted = if (smartMode) routeHealthHistory.rank(
                groupId, effectiveTransport, base, System.currentTimeMillis(), selectionGoal
            ) else NoraRouteSelector.rank(base)
            sorted
        }
    }
    val nodes = routeSnapshot.orEmpty()
    val routesLoading = routeSnapshot == null || (loading && nodes.isEmpty())
    val subscriptionConfigs = remember(nodes, configSearch, tab, showSubscriptionConfigs) {
        when {
            tab != NoraTab.Subscription || !showSubscriptionConfigs -> emptyList()
            configSearch.isBlank() -> nodes
            else -> NoraRouteSelector.searchLocations(nodes, configSearch, emptySet(),
                preserveOrder = true, includeProtocol = true)
        }
    }
    val ranked = nodes
    // A precise user pin survives a GeoIP change or an unknown country on cold start.
    LaunchedEffect(nodes, pinnedRouteGuid, manualRoutePinned) {
        val pin = pinnedRouteGuid ?: return@LaunchedEffect
        val pinned = nodes.firstOrNull { it.guid == pin } ?: return@LaunchedEffect
        if (selectedCountry != pinned.countryCode) {
            selectedCountry = pinned.countryCode
            if (manualRoutePinned && pinned.endpoint?.country != null) {
                NoraRoutePreferences.save(routePreferences, appState.selectedGroupId, pinned.countryCode, pin)
            }
        }
    }
    fun recordConnectionEvent(type: String) {
        val selectedGuid = mainViewModel.uiState.value.selectedGuid
        val country = ranked.firstOrNull { it.guid == selectedGuid }?.countryCode ?: selectedCountry
        connectionHistory.record(type, country, networkTransport, System.currentTimeMillis())
        connectionHistoryPreferences.edit().putString("history", connectionHistory.serialize()).apply()
        connectionHistoryRevision++
    }
    val launchableRoutes = remember(ranked) { ranked.filter { it.launchable } }
    val routeCounts = remember(launchableRoutes) { NoraRouteCounts.from(launchableRoutes) }
    val favoritePrefs = remember(context) {
        context.getSharedPreferences("nora_location_favorites", android.content.Context.MODE_PRIVATE)
    }
    var favoriteCountries by remember {
        mutableStateOf(favoritePrefs.getStringSet("country_codes", emptySet())?.toSet() ?: emptySet())
    }
    var locationQuery by rememberSaveable { mutableStateOf("") }
    var locationTab by rememberSaveable { mutableStateOf(NoraLocationTab.All) }
    var qualityFilter by rememberSaveable { mutableStateOf(NoraQualityFilter.All) }
    var evidenceFilter by rememberSaveable { mutableStateOf(NoraEvidenceFilter.All) }
    var protocolFilter by rememberSaveable(appState.selectedGroupId) { mutableStateOf("") }
    var listOrder by rememberSaveable { mutableStateOf(NoraListOrder.Smart) }
    val protocolOptions = remember(launchableRoutes) {
        listOf("") + launchableRoutes.map { it.protocol }.filter { it.isNotBlank() }.distinct().sorted()
    }
    LaunchedEffect(protocolOptions, routesLoading) {
        if (!routesLoading && protocolFilter !in protocolOptions) protocolFilter = ""
    }
    val toggleFavorite: (String) -> Unit = { code ->
        if (!code.startsWith("UNKNOWN:")) {
            val next = if (code in favoriteCountries) favoriteCountries - code
                else favoriteCountries + code
            favoriteCountries = next
            favoritePrefs.edit().putStringSet("country_codes", next.toSet()).apply()
        }
    }
    // Apply filters to every route before grouping. The dialog uses the same matches
    // and order as the cards, even when Smart Core prefers a slower, stable server.
    val routesByCountry = remember(
        launchableRoutes, locationQuery, favoriteCountries, locationTab, qualityFilter, recentCountries,
        listOrder, protocolFilter, evidenceFilter
    ) {
        val groups = NoraRouteSelector.searchLocations(
            launchableRoutes, locationQuery, favoriteCountries,
            locationTab == NoraLocationTab.Favorites, preserveOrder = true, quality = qualityFilter, includeProtocol = true
        ).asSequence().filter {
            evidenceFilter.matches(it) && (protocolFilter.isBlank() || it.protocol == protocolFilter) &&
                (locationTab != NoraLocationTab.Recent || it.countryCode in recentCountries)
        }.groupBy { it.locationGroup }
        listOrder.arrange(groups)
    }
    val visibleLocations = remember(routesByCountry, pinnedRouteGuid) {
        routesByCountry.values.map { matches ->
            matches.firstOrNull { it.guid == pinnedRouteGuid } ?: matches.first()
        }
    }
    val identity = remember(nodes) { nodes.joinToString("|") { it.guid } }
    var subscriptions by remember { mutableStateOf<List<SubscriptionCache>>(emptyList()) }
    var groupsLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(appState.groups, refreshTick) {
        subscriptions = withContext(Dispatchers.IO) { mainViewModel.getSubscriptions() }
        groupsLoaded = true
    }
    // Scrolling subscription cards must never decode MMKV lists on the main thread.
    var groupNodeCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(subscriptions, refreshTick) {
        groupNodeCounts = withContext(Dispatchers.IO) {
            subscriptions.associate { group ->
                group.guid to runCatching {
                    NoraRouteSelector.groupGuids(group.guid).size
                }.getOrDefault(0)
            }
        }
    }
    var usageByGroup by remember { mutableStateOf<Map<String, NoraSubscriptionUsage>>(emptyMap()) }
    var usageRefresh by remember { mutableIntStateOf(0) }
    val importRevision by NoraForegroundSubscriptions.importRevision.collectAsStateWithLifecycle()
    LaunchedEffect(importRevision) {
        if (importRevision > 0L) {
            refreshTick++
            usageRefresh++
        }
    }
    // Quota/expiry comes from the same provider response used for subscription refresh.
    // Never issue a separate direct request from the app process.
    LaunchedEffect(subscriptions, usageRefresh) {
        usageByGroup = withContext(Dispatchers.IO) {
            MmkvManager.decodeSubscriptions()
                .filter { it.subscription.enabled && it.subscription.url.isNotBlank() }
                .mapNotNull { group ->
                    NoraSubscriptionUsageReader.fromStored(group.subscription.usageInfo)
                        ?.let { group.guid to it }
                }
                .toMap()
        }
    }
    // One foreground clock for Home, subscription cards and the warning filter.
    // Metadata changes and app resume restart it without a subscription request.
    var usageNow by remember { mutableStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(appVisible, usageByGroup) {
        while (appVisible) {
            val now = System.currentTimeMillis()
            usageNow = now / 1000L
            val next = usageByGroup.values.mapNotNull { it.nextChangeInSeconds(usageNow) }
                .minOrNull() ?: break
            delay(next.coerceAtMost(60L) * 1000L - now % 1000L)
        }
    }
    var groupQuery by rememberSaveable { mutableStateOf("") }
    var groupFilter by rememberSaveable { mutableStateOf(NoraGroupFilter.All) }
    var groupOrder by rememberSaveable { mutableStateOf(NoraGroupOrder.Selected) }
    val matchingGroups = remember(subscriptions, groupQuery, groupFilter, groupOrder, groupNodeCounts,
        appState.selectedGroupId, usageByGroup, groupRefreshStatuses, usageNow) {
        subscriptions.filter { group ->
            val warning = groupRefreshStatuses[group.guid]?.phase == NoraGroupRefreshPhase.Failed ||
                NoraSubscriptionAlerts.highest(usageByGroup[group.guid], usageNow) != null
            groupFilter.accepts(group.guid.isEmpty(), group.subscription.url.isNotBlank(),
                group.subscription.enabled, warning) && NoraSettingsSearch.matches(groupQuery, group.noraTitle())
        }.sortedWith(groupOrder.comparator(appState.selectedGroupId, groupNodeCounts, usageByGroup,
            groupRefreshStatuses) { it.noraTitle() })
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    // Rendering, navigation and configuration changes never dispatch network work.
    DisposableEffect(lifecycleOwner, mainViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                appVisible = true
                updater.resumeInstallationState()
                if (reportDestination != null) importScope.launch {
                    runCatching { NoraBugReports.onForeground(context) }
                }
            } else if (event == Lifecycle.Event.ON_STOP) {
                appVisible = false
                networkTransport = "unknown"
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            appVisible = false
        }
    }
    // Observe the underlying physical network while the app is visible, even when
    // smart failover is disabled. Only a loss of every physical route during VPN
    // operation is counted as a diagnostic event.
    val networkObserver = remember(context.applicationContext, smartEngine) {
        NoraNetworkObserver(context.applicationContext) { previous, next ->
            networkTransport = next ?: "unknown"
            networkRevision++
            // A Wi-Fi to Wi-Fi handover also invalidates in-flight results.
            if (previous != null) {
                mainViewModel.noraProbe.reset()
                if (mainViewModel.uiState.value.isTesting) mainViewModel.cancelAllPing()
                NoraMeasurements.clear()
                refreshTick++
                NoraVisits.pingTransport = "unknown"
            }
            smartEngine.networkChanged()
            if (previous != null && next == null && mainViewModel.uiState.value.isRunning) {
                recordBug(NoraConnectionIssue.UNDERLYING_NETWORK_LOST)
            }
        }
    }
    DisposableEffect(networkObserver, appVisible) {
        if (appVisible) networkObserver.start()
        onDispose { networkObserver.stop() }
    }

    var connectionHistoryInitialized by remember { mutableStateOf(false) }
    var previousHistoryRunning by remember { mutableStateOf(appState.isRunning) }
    var previousHistoryGuid by remember { mutableStateOf(appState.selectedGuid) }
    var previousHistoryTransport by remember { mutableStateOf(networkTransport) }
    LaunchedEffect(appState.isRunning, appState.selectedGuid, networkTransport) {
        if (connectionHistoryInitialized) {
            val event = when {
                !previousHistoryRunning && appState.isRunning -> "connected"
                previousHistoryRunning && !appState.isRunning -> "disconnected"
                appState.isRunning && previousHistoryGuid != appState.selectedGuid -> "route_changed"
                appState.isRunning && previousHistoryTransport != networkTransport &&
                    networkTransport != "unknown" -> "network_changed"
                else -> null
            }
            if (event != null) recordConnectionEvent(event)
        }
        connectionHistoryInitialized = true
        previousHistoryRunning = appState.isRunning
        previousHistoryGuid = appState.selectedGuid
        previousHistoryTransport = networkTransport
    }
    // Completed real Xray batches become local, transport-specific quality samples.
    LaunchedEffect(completedProbe, appState.selectedGroupId, networkTransport, networkRevision) {
        val probe = completedProbe ?: return@LaunchedEffect
        if (probe.first == handledProbe) return@LaunchedEffect
        handledProbe = probe.first
        val selectedGroup = appState.selectedGroupId
        val transport = NoraVisits.pingTransport
        val validProbeContext = !advancedProfilesVisible &&
            transport != "unknown" && transport == networkTransport
        if (!validProbeContext) {
            NoraVisits.pingTransport = "unknown"
            refreshTick++
            return@LaunchedEffect
        }
        val groupNodes = withContext(Dispatchers.IO) {
            val groupIds = if (probe.second.isNotEmpty()) listOf(probe.second)
                else NoraForegroundSubscriptions.pingGroupIds(MmkvManager.decodeSubscriptions())
            val measuredGroups = groupIds.distinct().mapNotNull { groupId ->
                val loaded = NoraRouteSelector.load(groupId)
                val measured = loaded.mapNotNull { node ->
                    probe.third[node.guid]?.let { node.copy(latencyMs = it) }
                }
                if (measured.isEmpty()) null else groupId to measured
            }
            // Reuse only fresh replies from enabled groups in the aggregate view.
            if (probe.second.isEmpty() && measuredGroups.isNotEmpty()) {
                measuredGroups + ("" to measuredGroups.flatMap { it.second }.distinctBy { it.guid })
            } else measuredGroups
        }
        if (transport != networkTransport || NoraVisits.pingTransport != transport) return@LaunchedEffect
        groupNodes.forEach { (groupId, measured) ->
            routeHealthHistory.recordBatch(
                groupId, transport, measured.associate { it.guid to it.latencyMs },
                System.currentTimeMillis()
            )
        }
        routeHealthPreferences.edit().putString("history", routeHealthHistory.serialize()).apply()
        routeHealthRevision++
        if (probe.second.isNotEmpty() && probe.second != selectedGroup) {
            NoraVisits.pingTransport = "unknown"
            refreshTick++
            return@LaunchedEffect
        }
        val testedNodes = groupNodes.firstOrNull { it.first == selectedGroup }?.second.orEmpty()
        if (testedNodes.isNotEmpty()) smartEngine.recordCompletedProbe(testedNodes)
        val liveState = mainViewModel.uiState.value
        val activeGuid = liveState.selectedGuid
        if (liveState.isRunning && activeGuid != null &&
            testedNodes.any { it.guid == activeGuid && it.latencyMs < 0L } &&
            smartEngine.shouldReportRepeatedFailure(activeGuid, failoverThreshold)) {
            recordBug(NoraConnectionIssue.ACTIVE_ROUTE_PROBE_FAILED)
        }
        refreshTick++
        if (smartMode && automaticRecovery && appVisible && !manualRoutePinned && !advancedProfilesVisible &&
            liveState.isRunning && !powerPending && !adShowing &&
            !NoraForegroundSubscriptions.running.value) {
            val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
            val quality = routeHealthHistory.qualityMap(
                selectedGroup, effectiveTransport, testedNodes, System.currentTimeMillis()
            )
            val replacement = smartEngine.failoverCandidate(
                testedNodes,
                liveState.selectedGuid,
                routePreferences.getString("preferred_country:" + selectedGroup, null),
                SystemClock.elapsedRealtime(),
                failureThreshold = failoverThreshold,
                cooldownMs = failoverCooldownMinutes * 60_000L,
                qualityByGuid = quality,
                selectionGoal = selectionGoal
            )
            if (replacement != null && mainViewModel.beginNoraHandoff(manual = false)) {
                smartEngine.recordAutomaticSwitch(SystemClock.elapsedRealtime())
                recordConnectionEvent("failover")
                if (pinnedRouteGuid != null) pinnedRouteGuid = replacement.guid
                onAction(MainAction.SelectServer(replacement.guid))
                Toast.makeText(context, "مسیر ناموفق بود؛ پایدارترین سرور جایگزین انتخاب شد",
                    Toast.LENGTH_SHORT).show()
            }
        }
        NoraVisits.pingTransport = "unknown"
    }

    // Manual checks never start a full scan, refresh a subscription or force a handoff.
    fun canProbeActive(): Boolean {
        val live = mainViewModel.uiState.value
        return appVisible && live.isRunning && !live.isTesting && !live.selectedGuid.isNullOrBlank() &&
            !powerPending && !mainViewModel.noraPower.state.value.pending &&
            !advancedProfilesVisible && !networkBusy && !NoraForegroundSubscriptions.running.value &&
            !adShowing && !mainViewModel.noraSessionClock.value.isSwitching &&
            networkTransport != "unknown"
    }
    val probeEnabled = canProbeActive() && !appState.isTesting && !sessionClock.isSwitching
    val probeNow: () -> Unit = {
        if (canProbeActive()) mainViewModel.startNoraActiveProbe(manual = true)
    }

    // Unique request IDs ensure two identical failed measurements count as two probes.
    LaunchedEffect(connectedPing, appState.selectedGroupId, networkTransport, networkRevision) {
        val probe = connectedPing ?: return@LaunchedEffect
        if (probe.requestId == handledConnectedPing) return@LaunchedEffect
        handledConnectedPing = probe.requestId
        val live = mainViewModel.uiState.value
        val activeGuid = probe.route.guid
        val transport = networkTransport
        if (!live.isRunning || live.selectedGuid != activeGuid || transport == "unknown" ||
            live.selectedGroupId != probe.route.groupId || advancedProfilesVisible) return@LaunchedEffect
        val groupId = live.selectedGroupId
        val activeNode = withContext(Dispatchers.IO) {
            NoraRouteSelector.load(groupId).firstOrNull { it.guid == activeGuid }
        } ?: return@LaunchedEffect
        val current = mainViewModel.uiState.value
        if (!current.isRunning || current.selectedGuid != activeGuid || current.selectedGroupId != groupId ||
            mainViewModel.noraProbe.state.value.latest?.requestId != probe.requestId ||
            networkTransport != transport || powerPending) return@LaunchedEffect
        val measured = activeNode.copy(latencyMs = probe.latencyMs)
        if (probe.latencyMs > 0L) smartEngine.recordActiveProbe(measured)
        routeHealthHistory.recordBatch(
            groupId, transport, mapOf(activeGuid to probe.latencyMs), System.currentTimeMillis()
        )
        routeHealthPreferences.edit().putString("history", routeHealthHistory.serialize()).apply()
        routeHealthRevision++
        refreshTick++
    }
    // The active Xray GUID must belong to the visible group, not the previous one.
    LaunchedEffect(appState.selectedGroupId, identity) {
        if (!appState.isRunning && !syncingGroups && !powerPending && !sessionClock.isSwitching &&
            !advancedProfilesVisible && pinnedRouteGuid == null && ranked.isNotEmpty() && ranked.none { it.guid == appState.selectedGuid }) {
            val country = routePreferences.getString(
                "preferred_country:" + appState.selectedGroupId, null
            )
            (if (smartMode) NoraRouteSelector.bestInOrder(ranked, country)
                else smartEngine.bestRoute(ranked, country))?.let { selectActualServer(it.guid) }
        }
    }
    val preferredRoute = if (smartMode) {
        NoraRouteSelector.forConnectionInOrder(ranked, selectedCountry, pinnedRouteGuid)
    } else NoraRouteSelector.forConnection(ranked, selectedCountry, pinnedRouteGuid)
    val connectionPhase = if (nativeRow != null) {
        when (tunnel.stage.takeIf { tunnel.id == nativeRow.id }) {
            Stage.AUTHORIZING, Stage.STARTING, Stage.VERIFYING -> NoraConnectionPhase.CONNECTING
            Stage.RECOVERING -> NoraConnectionPhase.SWITCHING
            Stage.STOPPING -> NoraConnectionPhase.DISCONNECTING
            Stage.ONLINE -> NoraConnectionPhase.CONNECTED
            Stage.FAILED -> NoraConnectionPhase.FAILED
            else -> NoraConnectionPhase.READY
        }
    } else if (sessionClock.isSwitching) {
        NoraConnectionPhase.SWITCHING
    } else if (powerPending && power.target == null && !appState.isRunning) {
        NoraConnectionPhase.CONNECTING
    } else NoraConnectionPhase.resolve(
        isRunning = appState.isRunning,
        expectedRunning = power.target,
        hasRoute = preferredRoute != null,
        timedOut = diagnosticCause != null
    )
    // When connected, show the backend's actually selected route (not a visual-only choice).
    val activeRoute = ranked.firstOrNull { it.guid == appState.selectedGuid }
    // A preferred route is not proof of the currently active native server.
    val displayedRoute = if (appState.isRunning) activeRoute else preferredRoute
    val homeCountry = NoraRouteSelector.homeCountry(displayedRoute, appState.isRunning,
        appState.selectedGuid?.let { NoraProbeRoute(it, appState.selectedGroupId) }, activeProbe)
    val homeUsage = if (nativeRow != null) null else
        NoraRouteSelector.usageGroup(appState.selectedGroupId, displayedRoute)?.let { usageByGroup[it] }
    val reportIssue = if (nativeRow == null) diagnosticCause
        else NoraConnectionDiagnostics.tunnelIssue(nativeRow, tunnel)
    val diagnosticPing = if (nativeRow != null) null else if (appState.isRunning) connectedPing?.latencyMs else completedProbe
        ?.takeIf { it.second.isEmpty() || it.second == appState.selectedGroupId }
        ?.third?.get(displayedRoute?.guid)
    val widgetPing = connectedPing?.latencyMs
    LaunchedEffect(appState.isRunning, displayedRoute, widgetPing, hideWidgetName) {
        NoraWidgetSnapshot.publish(
            context, appState.isRunning, displayedRoute?.displayName.orEmpty(), widgetPing,
            displayedRoute?.protocol.orEmpty(), hideWidgetName
        )
    }
    val routeBlock = when {
        tunnel.active -> "برای تغییر مسیر، ابتدا تونل فعلی را قطع کنید."
        syncingGroups -> "اشتراک‌ها در حال به‌روزرسانی‌اند. پس از پایان، سرور را انتخاب کنید."
        sessionClock.isSwitching -> "در حال تعویض مسیر. پس از پایان، دوباره انتخاب کنید."
        powerPending || adShowing -> "منتظر پایان عملیات اتصال بمانید."
        groupSwitchBusy || groupBusy || loading || routesLoading -> "در حال آماده‌سازی فهرست سرورها…"
        else -> null
    }
    val canChooseRoute = routeBlock == null
    fun chooseRoute(route: NoraNode?, country: String?, manualServer: Boolean = false): Boolean {
        if (route != null && canChooseRoute && !NoraForegroundSubscriptions.running.value &&
            !NativeSession.state.value.active && !mainViewModel.noraPower.state.value.pending &&
            !mainViewModel.noraPermissionPending.value && !mainViewModel.isLoading.value &&
            refreshedRoutes == NoraForegroundSubscriptions.routeReplacements.value &&
            routeSnapshot?.any { it.launchable && it.guid == route.guid && it.countryCode == route.countryCode } == true &&
            mainViewModel.uiState.value.selectedGroupId == appState.selectedGroupId &&
            !mainViewModel.noraSessionClock.value.isSwitching) {
            smartEngine.recordManualChoice(SystemClock.elapsedRealtime())
            if (selectedCountry != null && selectedCountry != country) {
                recentCountry = selectedCountry
                routePreferences.edit().putString(
                    "recent_country:" + appState.selectedGroupId, selectedCountry
                ).apply()
            }
            selectedCountry = country
            pinnedRouteGuid = route.guid.takeIf { country != null || manualServer }
            manualRoutePinned = manualServer
            if (country != null && !country.startsWith("UNKNOWN:")) {
                recentCountries = (listOf(country) +
                    recentCountries.filterNot { it == country }).take(12)
                routePreferences.edit().putString(
                    "recent_countries:" + appState.selectedGroupId,
                    recentCountries.joinToString(",")
                ).apply()
            }
            NoraRoutePreferences.save(routePreferences, appState.selectedGroupId, country,
                route.guid.takeIf { manualServer })
            // This goes through MainActivity.setSelectServer -> ViewModel/MMKV.
            // The activity restarts the native service if already running.
            tunnelControls.selection = null
            selectActualServer(route.guid)
            tab = NoraTab.Home
            return true
        }
        refreshTick++
        Toast.makeText(context, routeBlock ?: "انتخاب ثبت نشد. پس از آماده شدن فهرست دوباره تلاش کنید",
            Toast.LENGTH_SHORT).show()
        return false
    }
    val brand = remember(context) {
        context.getSharedPreferences("nora_brand", android.content.Context.MODE_PRIVATE)
            .getString("seller", "").orEmpty()
    }
    // Use the user's actual cyan circuit-N brand art, not the old orange placeholder vector.
    val originalLogo = painterResource(R.drawable.nora_brand)

    val startOrStop: () -> Unit = {
        if (tunnel.active) {
            NativeSession.stop(context)
        } else if (nativeRow != null && !powerPending && !appState.isRunning) {
            tunnelControls.confirming = nativeRow
        } else if (!powerPending && !adShowing && !groupSwitchBusy && !groupBusy &&
            !mainViewModel.noraPermissionPending.value && !mainViewModel.noraPower.state.value.pending &&
            !mainViewModel.noraSessionClock.value.isSwitching) {
            mainViewModel.noraPower.clearIssue()
            val current = mainViewModel.uiState.value
            if (current.isRunning) {
                onAction(MainAction.ToggleService)
            } else if (preferredRoute != null && current.selectedGroupId == appState.selectedGroupId) {
                preparingPower = true
                val groupId = current.selectedGroupId
                val country = selectedCountry
                val pinnedGuid = pinnedRouteGuid
                importScope.launch {
                    try {
                        // A foreground refresh may replace server GUIDs. Wait briefly, then
                        // re-read the real profile index rather than starting a cached row.
                        val ready = withTimeoutOrNull(1_500L) {
                            NoraForegroundSubscriptions.running.first { !it }
                        }
                        if (ready == null) {
                            Toast.makeText(context, "اشتراک در حال به‌روزرسانی است. پس از پایان دوباره وصل شوید",
                                Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
                        val routes = withContext(Dispatchers.IO) {
                            val base = NoraForegroundSubscriptions.mutateProfiles {
                                NoraRouteSelector.load(groupId, launchableOnly = true)
                            }
                            if (smartMode) routeHealthHistory.rank(
                                groupId, effectiveTransport, base, System.currentTimeMillis(), selectionGoal
                            ) else NoraRouteSelector.rank(base)
                        }
                        val latest = mainViewModel.uiState.value
                        if (latest.isRunning || latest.selectedGroupId != groupId) return@launch
                        if (NoraForegroundSubscriptions.running.value) {
                            Toast.makeText(context, "پس از پایان به‌روزرسانی اشتراک دوباره وصل شوید",
                                Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        val route = (if (smartMode)
                            NoraRouteSelector.forConnectionInOrder(routes, country, pinnedGuid)
                        else NoraRouteSelector.forConnection(routes, country, pinnedGuid))
                            ?: pinnedGuid?.let { old ->
                                NoraSelectionPolicy.replacement(
                                    NoraForegroundSubscriptions.routeReplacements.value, groupId, old
                                )?.let { replacement ->
                                    val updated = NoraSelectionPolicy.rekeyCountry(country, old, replacement)
                                    NoraRouteSelector.forConnectionInOrder(routes, updated, replacement)
                                }
                            }
                        if (route == null) {
                            refreshTick++
                            mainViewModel.recordNoraStartFailure(NoraConnectionIssue.NO_USABLE_ROUTE)
                            Toast.makeText(context,
                                NoraConnectionIssue.NO_USABLE_ROUTE.guidance,
                                Toast.LENGTH_LONG).show()
                            return@launch
                        }
                        // Recommit the chosen GUID even when the ViewModel still shows
                        // it; a background MMKV refresh may have updated the stored choice.
                        mainViewModel.updateSelectedGuid(route.guid)
                        // The upstream MainActivity handles VPN permission and starts Xray.
                        onAction(MainAction.ToggleService)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mainViewModel.recordNoraStartFailure(NoraConnectionIssue.PREPARATION_FAILED)
                        Toast.makeText(context, NoraConnectionIssue.PREPARATION_FAILED.title,
                            Toast.LENGTH_SHORT).show()
                    } finally {
                        preparingPower = false
                    }
                }
            }
        }
        Unit
    }

    val openAdvancedProfiles = {
        val state = mainViewModel.uiState.value
        if (!powerPending && !adShowing && !groupBusy && !groupSwitchBusy &&
            !NoraForegroundSubscriptions.running.value && !networkBusy &&
            !state.isTesting && !mainViewModel.isLoading.value && !sessionClock.isSwitching) {
            advancedProfilesVisible = true
        } else {
            Toast.makeText(context, "پس از پایان عملیات دوباره تلاش کنید", Toast.LENGTH_SHORT).show()
        }
        Unit
    }

    val isDark = LocalDarkTheme.current
    val dynamicTheme by ThemeManager.dynamicColorEnabled.collectAsStateWithLifecycle()
    val systemColors = MaterialTheme.colorScheme
    val ambient = rememberNoraHomeAmbient(appVisible)
    val decor = noraAmbientPalette(ambient.scene, isDark, ambient.presentation.layer)
    val wash = decor.halo
    fun tint(c: Color, amount: Float) = androidx.compose.ui.graphics.lerp(c, wash, amount)
    val themedCanvas = tint(ink, .048f)
    val themedSurface = tint(surface, .035f)
    val noraColors = (if (isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = if (dynamicTheme && android.os.Build.VERSION.SDK_INT >= 31) systemColors.primary else cyan,
        onPrimary = if (dynamicTheme && android.os.Build.VERSION.SDK_INT >= 31) systemColors.onPrimary else
            noraTone(0xFF0B2049, 0xFFFFFFFF),
        secondary = blue, background = themedCanvas, surface = themedSurface, surfaceVariant = tint(surface2, .04f),
        onSurface = light, onSurfaceVariant = muted, onBackground = light, outlineVariant = edge,
        surfaceContainer = tint(surface2, .04f), surfaceContainerLow = themedSurface, surfaceContainerHigh = tint(surface2, .04f),
        surfaceContainerHighest = surface2, outline = muted,
        primaryContainer = cyan.copy(alpha = .14f), onPrimaryContainer = light,
        secondaryContainer = blue.copy(alpha = .16f), onSecondaryContainer = light
    )
    MaterialTheme(colorScheme = noraColors, typography = noraTypography,
        shapes = androidx.compose.material3.Shapes(small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp), large = corner, extraLarge = RoundedCornerShape(26.dp))) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            if (advancedProfilesVisible) {
                NoraAdvancedProfiles(
                    mainViewModel = mainViewModel,
                    onAction = { action ->
                        if (action is MainAction.SelectServer) selectActualServer(action.guid)
                        else onAction(action)
                    },
                    onNavigate = { destination ->
                        if (destination == MainDestination.CheckUpdate) {
                            advancedProfilesVisible = false
                            openSettings()
                            settingsPage = NoraSettingsPage.Update
                        } else {
                            onNavigate(destination)
                        }
                    },
                    onBack = { advancedProfilesVisible = false; refreshTick++ },
                    onNativeAction = { action ->
                        if (action is MainAction.SelectServer && action.guid.isNotBlank()) {
                            pinnedRouteGuid = action.guid
                            manualRoutePinned = true
                            selectedCountry = null
                            NoraRoutePreferences.save(routePreferences, mainViewModel.uiState.value.selectedGroupId,
                                null, action.guid)
                            tunnelControls.selection = null
                            smartEngine.recordManualChoice(SystemClock.elapsedRealtime())
                        }
                    }
                )
                return@CompositionLocalProvider
            }
            NoraChanges(
                canDisplay = appVisible && !communityInviteVisible && !showReportConsent && !adShowing && !showDiagnostics &&
                    !powerPending && !permissionPending && !subscriptionImportVisible && !editorVisible &&
                    configDetails == null && deletingGroup == null && countryServerPicker == null,
                manual = browseChanges, onClose = { browseChanges = false }
            )
            if (communityInviteVisible) {
                NoraCommunityInvite(onDismiss = { communityInviteVisible = false })
            }
            if (showReportConsent && reportDestination != null && !adShowing && !showDiagnostics &&
                !powerPending && !permissionPending) {
                AlertDialog(
                    onDismissRequest = { if (!saveReportConsentBusy) setReportConsent(false) },
                    containerColor = surface,
                    title = { NoraSectionTitle(R.drawable.nora_report, "ارسال گزارش") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("گزارش اختیاری به پیدا کردن مشکل‌های اتصال کمک می‌کند. با هر شبکهٔ متصل، از جمله اینترنت موبایل، این دو مورد ارسال می‌شوند.", color = light)
                            Text("۱. نوع و تعداد خطا، نسخهٔ نورا و نسخهٔ اندروید", color = light)
                            Text("۲. یک رسید تصادفی برای شمارش فعالیت روزانه که هر روز به وقت UTC عوض می‌شود.", color = light)
                            Text("مقصد گزارش", color = muted, fontSize = 12.sp)
                            Text(reportDestination.host, color = cyan, fontSize = 12.sp)
                            Text("لینک، کانفیگ، ترافیک و شناسهٔ پایدار دستگاه در گزارش نیستند. انتخاب شما روی اتصال اثری ندارد. با خاموش کردن گزارش‌دهی، صف پاک می‌شود.", color = muted)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { setReportConsent(true) }, enabled = !saveReportConsentBusy) {
                            Text("فعال‌کردن ارسال گزارش", color = cyan)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { setReportConsent(false) }, enabled = !saveReportConsentBusy) {
                            Text("بدون ارسال ادامه بده", color = light)
                        }
                    }
                )
            }
            if (showDiagnostics) {
                var snapshot by remember(networkRevision) { mutableStateOf<NoraNetworkSnapshot?>(null) }
                LaunchedEffect(networkRevision, appState.isRunning, connectedPing?.requestId) {
                    snapshot = withContext(Dispatchers.IO) { NoraNetworkDiagnostics.capture(context) }
                }
                NoraDiagnosticsDialog(
                    report = NoraConnectionDiagnostics.report(
                        reportIssue, connectionPhase, diagnosticPing,
                        snapshot, power.unconfirmedTarget.takeIf { nativeRow == null }, nativeRow?.kind
                    ),
                    guidance = reportIssue?.guidance ?: if (appState.isRunning && diagnosticPing == null)
                        "سرویس روشن است. برای بررسی پاسخ مسیر، گزینهٔ سنجش را بزنید." else null,
                    active = appState.isRunning,
                    probe = activeProbe,
                    probeEnabled = probeEnabled,
                    onProbe = probeNow,
                    serviceRoute = activeRoute?.takeIf { appVisible && !sessionClock.isSwitching &&
                        !powerPending && it.protocol !in setOf("CUSTOM", "POLICYGROUP", "PROXYCHAIN", "CUSTOM_OUTBOUND") },
                    networkRevision = networkRevision,
                    onReports = if (reportDestination == null) null else ({
                        showDiagnostics = false
                        openSettings()
                        settingsPage = NoraSettingsPage.Reports
                    }),
                    onDismiss = { showDiagnostics = false }
                )
            }
            countryServerPicker?.let { countryCode ->
                NoraCountryServersDialog(
                    options = routesByCountry[countryCode].orEmpty(),
                    selectedGuid = pinnedRouteGuid ?: appState.selectedGuid,
                    blockedReason = routeBlock,
                    onDismiss = { countryServerPicker = null },
                    onChoose = { route ->
                        if (chooseRoute(route, route.countryCode, manualServer = true)) {
                            countryServerPicker = null
                        }
                    }
                )
            }
            BackHandler(enabled = tab != NoraTab.Home, onBack = navigateBack)
            val canRefresh = canChooseRoute && !networkBusy && !appState.isTesting && appVisible
            val canImport = canRefresh && !routesLoading
            Scaffold(
                containerColor = themedCanvas,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NoraBottomBar(
                        active = tab,
                        onSelect = { target ->
                            if (target == tab) {
                                when (target) {
                                    NoraTab.Settings -> openSettings()
                                    NoraTab.Locations -> locationList.requestScrollToItem(0)
                                    NoraTab.Subscription -> subscriptionList.requestScrollToItem(0)
                                    NoraTab.Home -> Unit
                                }
                            } else {
                                settingsPage = NoraSettingsPage.Index
                                tab = target
                            }
                        },
                        modifier = Modifier.background(themedSurface).navigationBarsPadding()
                    )
                }
            ) { inner ->
                if (tab == NoraTab.Home) {
                    NoraHomeContent(
                        modifier = Modifier.fillMaxSize().padding(inner).noraEntrance(tab),
                        visible = appVisible,
                        ambient = ambient,
                        logo = originalLogo,
                        seller = brand,
                        connected = appState.isRunning || tunnel.online,
                        nativeRow = nativeRow,
                        nativeStatus = tunnel,
                        sessionStartedAtMs = if (nativeRow == null) sessionClock.startedAtMs else tunnel.since,
                        phase = connectionPhase,
                        diagnosticIssue = reportIssue,
                        onOpenDiagnostics = { showDiagnostics = true },
                        waiting = powerPending || adShowing || groupSwitchBusy || groupBusy,
                        loadingRoutes = nativeRow == null && routesLoading && !appState.isRunning,
                        hasUsableRoutes = tunnelRows.isNotEmpty() || launchableRoutes.isNotEmpty(),
                        routeMode = nativeRow?.kind?.label ?: when {
                            manualRoutePinned -> "انتخاب دستی"
                            selectedCountry != null -> "انتخاب ورودی"
                            smartMode -> selectionGoal.title
                            else -> "انتخاب خودکار"
                        },
                        canConnect = nativeRow != null || preferredRoute != null,
                        hasProfiles = nodes.isNotEmpty() || tunnelRows.isNotEmpty(),
                        profileCount = nodes.size + tunnelRows.size,
                        networkTitle = when (networkTransport) {
                            "wifi" -> "Wi-Fi"
                            "cellular" -> "دیتای موبایل"
                            "ethernet" -> "Ethernet"
                            else -> "شبکهٔ دستگاه"
                        },
                        canImport = canImport,
                        onAdd = { if (canImport) subscriptionImportVisible = true },
                        selectedCountryName = if (!appState.isRunning && displayedRoute == null && pinnedRouteGuid != null)
                            "سرور را دوباره انتخاب کنید" else homeCountry.name,
                        locationFlag = homeCountry.flag.takeIf { nativeRow == null } ?: "🌐",
                        locationServerName = listOfNotNull(displayedRoute?.protocol, displayedRoute?.displayName)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        locationPing = if (nativeRow != null) null else if (appState.isRunning) widgetPing else displayedRoute?.latencyMs,
                        probe = activeProbe,
                        permissionPending = permissionPending,
                        rechecking = nativeRow == null && power.checks > 0,
                        unconfirmedStop = nativeRow == null && power.unconfirmedTarget == false,
                        usage = homeUsage,
                        usageNow = usageNow,
                        usageAlert = NoraSubscriptionAlerts.highest(homeUsage, usageNow),
                        testing = appState.isTesting,
                        updateAnnouncement = updateState.announcement(),
                        onToggle = startOrStop,
                        onChooseLocation = { tab = NoraTab.Locations },
                        onOpenUpdate = { openSettings(); settingsPage = NoraSettingsPage.Update },
                        onOpenSettings = { openSettings() },
                        onOpenSubscription = {
                            showSubscriptionConfigs = false
                            subscriptionList.requestScrollToItem(0)
                            tab = NoraTab.Subscription
                        }
                    )
                } else {
                Box(Modifier.fillMaxSize().padding(inner)
                    .noraEntrance(Triple(tab, settingsPage, showSubscriptionConfigs)),
                    contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = when (tab) {
                        NoraTab.Locations -> locationList
                        NoraTab.Subscription -> subscriptionList
                        else -> if (settingsPage == NoraSettingsPage.Index) settingsList else detailList
                    },
                    modifier = Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 9.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "header-" + tab.name + settingsPage.name) {
                        if (tab == NoraTab.Settings) {
                            NoraSettingsHeader(settingsPage.title, navigateBack)
                        } else {
                            NoraHeader(tab.title, connectionPhase, navigateBack)
                        }
                    }
                    if ((tab == NoraTab.Locations || (tab == NoraTab.Subscription && !showSubscriptionConfigs)) &&
                        tunnelRows.isNotEmpty()) {
                        items(tunnelRows.size, key = { "tunnel-" + tunnelRows[it].id }) { index ->
                            NativeProfileCard(tunnelRows[index], tunnelControls, tunnel,
                                canChooseRoute && !appState.isRunning) { tab = NoraTab.Home }
                        }
                    }
                    when (tab) {
                        NoraTab.Home -> Unit
                        NoraTab.Locations -> {
                            item {
                                routeBlock?.let { Text(it, color = amber, fontSize = 13.sp,
                                    modifier = Modifier.padding(vertical = 8.dp)) }
                                if (syncingGroups) TextButton(onClick = { NoraVisits.cancelRefresh() }) {
                                    Text("لغو به‌روزرسانی", color = amber, fontSize = 12.sp)
                                }
                                NoraSearch(locationQuery, "کشور، کد کشور، پروتکل یا نام سرور") { locationQuery = it }
                                Spacer(Modifier.height(10.dp))
                                NoraSegments(NoraLocationTab.entries, locationTab, { it.label }) {
                                    locationTab = it
                                }
                                Spacer(Modifier.height(10.dp))
                                var showQualityFilters by rememberSaveable { mutableStateOf(false) }
                                val filtering = qualityFilter != NoraQualityFilter.All || protocolFilter.isNotBlank() ||
                                    listOrder != NoraListOrder.Smart || evidenceFilter != NoraEvidenceFilter.All
                                val measured = routeCounts.responding
                                Column(
                                    Modifier.fillMaxWidth().clip(corner)
                                        .background(Brush.linearGradient(listOf(cyan.copy(alpha = .12f), surface)))
                                        .border(1.dp, cyan.copy(alpha = .22f), corner)
                                        .animateContentSize(tween(225)).padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { showQualityFilters = !showQualityFilters },
                                            modifier = Modifier.background(if (filtering)
                                                cyan.copy(alpha = .14f) else surface2, CircleShape)) {
                                            Icon(painterResource(R.drawable.ic_outline_filter_alt_24),
                                                if (showQualityFilters) "بستن فیلترها" else "فیلتر پینگ و مرتب‌سازی",
                                                tint = cyan, modifier = Modifier.size(21.dp))
                                        }
                                        Column(
                                            Modifier.weight(1f).heightIn(min = 48.dp)
                                                .clickable(role = Role.Button) {
                                                    showQualityFilters = !showQualityFilters
                                                }.padding(vertical = 7.dp),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text("کیفیت سرورهای گروه", color = light,
                                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                when {
                                                    syncingGroups -> "در حال به‌روزرسانی اشتراک‌ها"
                                                    appState.isTesting -> "در حال سنجش؛ نمایش آخرین نتیجه"
                                                    scanTimedOut -> "سنجش متوقف شد. برای تلاش دوباره پینگ را بزنید."
                                                    filtering -> listOfNotNull(
                                                        listOrder.label.takeIf { listOrder != NoraListOrder.Smart },
                                                        qualityFilter.label.takeIf { qualityFilter != NoraQualityFilter.All },
                                                        evidenceFilter.label.takeIf { evidenceFilter != NoraEvidenceFilter.All },
                                                        protocolFilter.takeIf { it.isNotBlank() }
                                                    ).joinToString(" · ")
                                                    else -> if (measured > 0) "آخرین نتایج · فیلتر پینگ" else "فیلتر پینگ"
                                                },
                                                color = muted, fontSize = 11.sp
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                if (globalPingProgress != null) {
                                                    NoraVisits.pingTransport = "unknown"
                                                    mainViewModel.cancelAllPing()
                                                } else NoraVisits.request(mainViewModel, NoraRequest.Ping)
                                            },
                                            enabled = globalPingProgress != null || (!appState.isTesting &&
                                                !networkBusy && !syncingGroups && routeCounts.total > 0),
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp)
                                        ) {
                                            Text(if (globalPingProgress != null) "توقف" else "پینگ", fontSize = 12.sp)
                                        }
                                    }
                                    if (routeCounts.total > 0) NoraQualityOverview(routeCounts)
                                    globalPingProgress?.let { percent ->
                                        LinearProgressIndicator(
                                            progress = { percent / 100f },
                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                        )
                                        Text("پیشرفت سنجش: " + persianNumber(percent.toString()) + "٪",
                                            color = muted, fontSize = 11.sp)
                                    }
                                    globalPingCompletedAt?.let { completedAt ->
                                        Text("آخرین سنجش: " + noraLocalDateTime(completedAt),
                                            color = muted, fontSize = 11.sp)
                                    }
                                    Text("کشورهای فهرست، موقعیت ورودی سرورها هستند؛ در تونل ممکن است خروجی کشور دیگری باشد.",
                                        color = muted, fontSize = 12.sp)
                                    if (appState.isRunning && nativeRow == null) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text("${homeCountry.flag}  ${homeCountry.name}", modifier = Modifier.weight(1f),
                                                color = if (homeCountry.code == "UNKNOWN") muted else green, fontSize = 12.sp)
                                            TextButton(onClick = probeNow, enabled = probeEnabled && !activeProbe.measuring) {
                                                Text(if (activeProbe.measuring) "در حال سنجش" else "سنجش خروجی", fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    if (showQualityFilters) {
                                        Text("ترتیب نمایش", color = muted, fontSize = 11.sp)
                                        NoraChoiceStrip(NoraListOrder.entries, listOrder, { it.label }) { listOrder = it }
                                        if (protocolOptions.size > 2 || protocolFilter.isNotBlank()) {
                                            Text("پروتکل", color = muted, fontSize = 11.sp)
                                            NoraChoiceStrip(protocolOptions, protocolFilter, { it.ifBlank { "همه" } }) {
                                                protocolFilter = it
                                            }
                                        }
                                        Text("زمان پاسخ", color = muted, fontSize = 11.sp)
                                        NoraChoiceStrip(NoraQualityFilter.entries.toList(), qualityFilter, { it.label }) {
                                            qualityFilter = it
                                        }
                                        Text("موقعیت ورودی", color = muted, fontSize = 11.sp)
                                        NoraChoiceStrip(NoraEvidenceFilter.entries, evidenceFilter, { it.label }) {
                                            evidenceFilter = it
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(persianNumber(visibleLocations.size.toString()) + " لوکیشن",
                                        color = muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    if (locationTab != NoraLocationTab.All || locationQuery.isNotBlank() ||
                                        filtering) {
                                        TextButton(onClick = {
                                            locationTab = NoraLocationTab.All
                                            evidenceFilter = NoraEvidenceFilter.All
                                            qualityFilter = NoraQualityFilter.All
                                            protocolFilter = ""
                                            listOrder = NoraListOrder.Smart
                                            locationQuery = ""
                                            showQualityFilters = false
                                        }) { Text("حذف فیلترها", color = cyan, fontSize = 12.sp) }
                                    }
                                }
                                if (launchableRoutes.isNotEmpty() && locationTab == NoraLocationTab.All &&
                                    evidenceFilter == NoraEvidenceFilter.All && qualityFilter == NoraQualityFilter.All && locationQuery.isBlank() && protocolFilter.isEmpty()) {
                                    NoraLocationCard("🌐", "انتخاب خودکار",
                                        if (smartMode) "اولویت با " + selectionGoal.title else "بر اساس پینگ",
                                        null, nativeRow == null && selectedCountry == null && pinnedRouteGuid == null, enabled = canChooseRoute, compact = true) {
                                        chooseRoute(
                                            if (smartMode) NoraRouteSelector.bestInOrder(ranked, null)
                                            else NoraRouteSelector.bestForCountry(ranked, null), null
                                        )
                                    }
                                }
                            }
                            if (visibleLocations.isEmpty() && (nodes.isNotEmpty() || tunnelRows.isEmpty())) {
                                item {
                                    if (routesLoading) {
                                        LinearProgressIndicator(Modifier.fillMaxWidth())
                                    } else if (nodes.isEmpty()) {
                                        NoraActionRow(R.drawable.ic_add_24dp, "افزودن اشتراک",
                                            if (canImport) "گروه فعلی سرور ندارد" else "در حال آماده‌سازی",
                                            { if (canImport) subscriptionImportVisible = true },
                                            cyan, Modifier.clip(corner).background(surface))
                                    } else if (launchableRoutes.isEmpty()) {
                                        NoraActionRow(R.drawable.nora_tab_subscription, "بررسی اشتراک‌ها",
                                            "در این گروه سرور قابل استفاده‌ای وجود ندارد", {
                                                showSubscriptionConfigs = false
                                                subscriptionList.requestScrollToItem(0)
                                                tab = NoraTab.Subscription
                                            }, amber, Modifier.clip(corner).background(surface))
                                    } else {
                                        NoraSubscriptionEmpty("لوکیشنی پیدا نشد",
                                            if (locationTab == NoraLocationTab.Favorites && favoriteCountries.isEmpty())
                                                "برای ذخیرهٔ یک کشور، ستارهٔ کنار آن را بزن."
                                            else if (locationTab == NoraLocationTab.Recent && recentCountries.isEmpty())
                                                "هنوز لوکیشنی انتخاب نکرده‌ای."
                                            else "جست‌وجو یا فیلترها را تغییر بده.")
                                    }
                                }
                            }
                            items(visibleLocations,
                                key = { it.countryCode },
                                contentType = { "location" }) { country ->
                                val alternatives = routesByCountry[country.locationGroup].orEmpty()
                                val label = country.displayName.ifBlank { "سرور بدون نام" }
                                val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
                                val quality = routeHealthHistory.quality(
                                    appState.selectedGroupId, effectiveTransport, country.guid,
                                    System.currentTimeMillis()
                                )
                                val measuredLabel = if (quality?.isReliable == true) {
                                    "کیفیت ${persianNumber(quality.score.toString())}/۱۰۰ · میانه " +
                                        (quality.medianLatencyMs?.let { persianNumber(it.toString()) + "ms" } ?: "—") +
                                        " · بی‌پاسخ ${persianNumber(quality.packetLossPercent.toString())}٪ · نوسان " +
                                        (quality.jitterMs?.let { persianNumber(it.toString()) + "ms" } ?: "نامشخص")
                                } else when {
                                    country.guid == pinnedRouteGuid && manualRoutePinned -> "انتخاب دستی"
                                    country.guid == pinnedRouteGuid -> "انتخاب شما"
                                    country.latencyMs > 0L -> "پاسخ مسیر دریافت شد"
                                    country.latencyMs < 0L -> "بی‌پاسخ"
                                    appState.isTesting -> "در انتظار سنجش"
                                    else -> "سنجش نشده"
                                }
                                Column(Modifier.animateItem()) {
                                    NoraLocationCard(country.flag, NoraRouteSelector.ingressLabel(country),
                                        listOf(country.protocol, label).filter { it.isNotBlank() }.joinToString(" · "), country.latencyMs,
                                        selectedCountry == country.countryCode &&
                                            (pinnedRouteGuid == null || alternatives.any { it.guid == pinnedRouteGuid }),
                                        enabled = canChooseRoute, compact = true,
                                        evidence = country.geoLabel(), detail = measuredLabel,
                                        onFavorite = if (country.countryCode.startsWith("UNKNOWN:")) null
                                            else { { toggleFavorite(country.countryCode) } },
                                        favorite = country.countryCode in favoriteCountries) {
                                        if (manualRoutePinned && country.guid == pinnedRouteGuid) {
                                            chooseRoute(country, country.countryCode, manualServer = true)
                                        } else chooseRoute(country, country.countryCode)
                                    }
                                    if (alternatives.size > 1) {
                                        TextButton(onClick = { countryServerPicker = country.locationGroup },
                                            enabled = canChooseRoute) {
                                            Text((if (evidenceFilter == NoraEvidenceFilter.All && qualityFilter == NoraQualityFilter.All && locationQuery.isBlank() && protocolFilter.isEmpty())
                                                "همهٔ سرورها" else "سرورهای منطبق") +
                                                " (" + persianNumber(alternatives.size.toString()) + ")",
                                                color = light, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                        NoraTab.Subscription -> {
                            val activeGroup = subscriptions.firstOrNull { it.guid == appState.selectedGroupId }
                            item {
                                NoraSubscriptionToolbar(
                                    showingConfigs = showSubscriptionConfigs,
                                    total = subscriptions.count { it.guid.isNotEmpty() },
                                    online = subscriptions.count { it.subscription.enabled && it.subscription.url.isNotBlank() },
                                    syncing = syncingGroups,
                                    canRefresh = canRefresh,
                                    onRefresh = { NoraVisits.request(mainViewModel, NoraRequest.Update) },
                                    onCancelRefresh = { NoraVisits.cancelRefresh() },
                                    canImport = canImport,
                                    onShowConfigs = {
                                        showSubscriptionConfigs = it
                                        subscriptionList.requestScrollToItem(0)
                                    },
                                    onAdd = { subscriptionImportVisible = true }
                                )
                            }
                            item {
                                NoraActionRow(R.drawable.ic_routing_24dp, "مدیریت پیشرفتهٔ پروفایل‌ها",
                                    "ویرایش سرورها و تنظیمات پروتکل", openAdvancedProfiles,
                                    blue, Modifier.clip(corner).background(surface))
                            }
                            if (syncingGroups || groupSwitchBusy || loading) {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        val status = when {
                                            groupSwitchBusy -> "در حال انتخاب گروه"
                                            syncingGroups -> "در حال تازه‌سازی اشتراک‌ها"
                                            else -> "در حال پردازش اشتراک"
                                        }
                                        Text(status, color = muted, fontSize = 12.sp)
                                    }
                                }
                            }
                            if (!showSubscriptionConfigs) {
                                if (groupsLoaded && subscriptions.isEmpty() && !loading && !groupSwitchBusy) {
                                    item { NoraSubscriptionEmpty("هنوز اشتراکی اضافه نشده", "با «افزودن»، لینک یا کانفیگ را وارد کنید.") }
                                }
                                if (subscriptions.isNotEmpty() || groupQuery.isNotBlank() || groupFilter != NoraGroupFilter.All) {
                                    item {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            NoraSearch(groupQuery, "جست‌وجوی نام گروه") { groupQuery = it }
                                            NoraChoiceStrip(NoraGroupFilter.entries, groupFilter, { it.label }) { groupFilter = it }
                                            NoraGroupSortRow(matchingGroups.size, groupOrder) { groupOrder = it }
                                            if (matchingGroups.isEmpty()) {
                                                Text("گروهی با این شرایط پیدا نشد.", color = muted, fontSize = 12.sp)
                                            }
                                            if (groupQuery.isNotBlank() || groupFilter != NoraGroupFilter.All || groupOrder != NoraGroupOrder.Selected) {
                                                TextButton(onClick = { groupQuery = ""; groupFilter = NoraGroupFilter.All; groupOrder = NoraGroupOrder.Selected }) {
                                                    Text("نمایش همهٔ گروه‌ها", color = cyan)
                                                }
                                            }
                                        }
                                    }
                                }
                                items(matchingGroups,
                                    key = { "group-" + it.guid },
                                    contentType = { "subscription" }) { group ->
                                    NoraSubscriptionGroupCard(
                                        name = group.noraTitle(),
                                        aggregate = group.guid.isEmpty(),
                                        numberOfNodes = groupNodeCounts[group.guid] ?: 0,
                                        active = group.guid == appState.selectedGroupId,
                                        usage = usageByGroup[group.guid],
                                        usageNow = usageNow,
                                        remote = group.subscription.url.isNotBlank(),
                                        subscriptionEnabled = group.subscription.enabled,
                                        refreshStatus = groupRefreshStatuses[group.guid] ?: NoraGroupRefreshStatus(
                                            lastSuccessAtMillis = group.subscription.lastUpdated.takeIf { it > 0L }),
                                        canSelect = canChooseRoute && group.guid != appState.selectedGroupId,
                                        canManage = canChooseRoute && !appState.isTesting && !networkBusy,
                                        canRefresh = canRefresh && group.subscription.enabled && group.subscription.url.isNotBlank(),
                                        onRefresh = { NoraVisits.request(mainViewModel, NoraRequest.Update, group.guid) },
                                        onEdit = {
                                            if (group.guid.isNotEmpty() && !mainViewModel.noraSessionClock.value.isSwitching) {
                                                editingGroup = group
                                                editorVisible = true
                                            }
                                        },
                                        onDelete = {
                                            if (mainViewModel.uiState.value.isRunning || mainViewModel.noraSessionClock.value.isSwitching) {
                                                Toast.makeText(context, "ابتدا VPN را قطع کنید", Toast.LENGTH_LONG).show()
                                            } else if (group.guid.isNotEmpty()) deletingGroup = group
                                        },
                                        onSelect = {
                                            if (canChooseRoute && !groupSwitchBusy && !NoraForegroundSubscriptions.running.value &&
                                                group.guid != mainViewModel.uiState.value.selectedGroupId &&
                                                !mainViewModel.noraSessionClock.value.isSwitching) {
                                                groupSwitchBusy = true
                                                importScope.launch {
                                                    try {
                                                        val savedCountry = routePreferences.getString(
                                                            "preferred_country:" + group.guid, null
                                                        )
                                                        val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
                                                        val routes = withContext(Dispatchers.IO) {
                                                            val base = NoraRouteSelector.load(group.guid, launchableOnly = true)
                                                            if (smartMode) routeHealthHistory.rank(
                                                                group.guid, effectiveTransport, base,
                                                                System.currentTimeMillis(), selectionGoal
                                                            ) else NoraRouteSelector.rank(base)
                                                        }
                                                        val savedPin = NoraRoutePreferences.pin(routePreferences, group.guid)
                                                        val selected = NoraRouteSelector.forConnectionInOrder(
                                                            routes, routes.firstOrNull { it.guid == savedPin }?.countryCode
                                                                ?: savedCountry, savedPin
                                                        )
                                                        if (NoraForegroundSubscriptions.running.value ||
                                                            mainViewModel.noraSessionClock.value.isSwitching ||
                                                            mainViewModel.noraPower.state.value.pending) {
                                                            Toast.makeText(context, "پس از پایان عملیات دوباره تلاش کنید",
                                                                Toast.LENGTH_SHORT).show()
                                                        } else if (selected == null && mainViewModel.uiState.value.isRunning) {
                                                            Toast.makeText(context,
                                                                if (routes.isEmpty()) "برای انتخاب گروه بدون سرور ابتدا اتصال را قطع کنید"
                                                                else "مسیر ذخیره‌شده موجود نیست. ابتدا اتصال را قطع و مسیر دیگری انتخاب کن.",
                                                                Toast.LENGTH_LONG).show()
                                                        } else {
                                                            smartEngine.recordManualChoice(SystemClock.elapsedRealtime())
                                                            onAction(MainAction.SelectGroup(group.guid))
                                                            if (selected != null &&
                                                                selected.guid != mainViewModel.uiState.value.selectedGuid) {
                                                                selectActualServer(selected.guid)
                                                            }
                                                        }
                                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                                        throw cancelled
                                                    } catch (_: Exception) {
                                                        Toast.makeText(context,
                                                            "خطا در بارگذاری گروه؛ دوباره تلاش کنید",
                                                            Toast.LENGTH_LONG).show()
                                                    } finally {
                                                        groupSwitchBusy = false
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                            } else {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            activeGroup?.noraTitle() ?: "کانفیگ‌های گروه فعال",
                                            color = light, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                                        )
                                        Text(persianNumber(nodes.size.toString()) + " کانفیگ", color = muted, fontSize = 12.sp)
                                    }
                                }
                                if (nodes.isNotEmpty() || configSearch.isNotEmpty()) item {
                                    NoraSearch(configSearch, "جست‌وجوی نام، کشور یا پروتکل") { configSearch = it }
                                }
                                if (subscriptionConfigs.isEmpty() && !routesLoading && !loading && !groupSwitchBusy) item {
                                    NoraSubscriptionEmpty(
                                        if (configSearch.isBlank()) "گروه فعلی کانفیگی ندارد" else "کانفیگی پیدا نشد",
                                        if (configSearch.isBlank()) "از بخش اشتراک‌ها، یک گروه دیگر انتخاب کنید."
                                        else "نام، کشور یا پروتکل دیگری را جست‌وجو کنید."
                                    )
                                }
                                items(subscriptionConfigs, key = { "config-" + it.guid }, contentType = { "config" }) { node ->
                                    NoraSubscriptionConfigRow(
                                        node = node,
                                        active = appState.isRunning && appState.selectedGuid == node.guid,
                                        onDetails = { configDetails = node }
                                    )
                                }
                            }
                        }
                        NoraTab.Settings -> {
                            when (settingsPage) {
                            NoraSettingsPage.Index -> {
                                item(key = "settings-intro") {
                                    NoraSettingsBanner("نورا را تنظیم کن",
                                        "اتصال، ظاهر و حریم خصوصی را از همین‌جا مدیریت کن.")
                                }
                                item(key = "settings-appearance") {
                                    NoraSettingsPanel {
                                        Box(Modifier.padding(12.dp)) { NoraAppearance() }
                                    }
                                }
                                item(key = "settings-community") {
                                    NoraSettingsPanel {
                                        NoraActionRow(R.drawable.ic_telegram_24dp, "کانال رسمی نورا",
                                            "اخبار، آموزش‌ها و نسخه‌های جدید",
                                            { communityInviteVisible = true }, cyan)
                                    }
                                }
                                item(key = "settings-network") { NoraNetworkShortcuts(onNavigate) }
                                item(key = "settings-protection") {
                                    NoraSettingsPanel("اتصال و حریم خصوصی") {
                                        NoraActionRow(R.drawable.ic_flash_on_24dp, "اتصال هوشمند",
                                            if (smartMode) "روشن · " + selectionGoal.title else "خاموش",
                                            { settingsPage = NoraSettingsPage.Smart }, cyan)
                                        NoraSettingsSeparator()
                                        NoraActionRow(R.drawable.ic_privacy_24dp, "حریم خصوصی",
                                            "محافظت اتصال، ویجت و شناسهٔ اشتراک",
                                            { settingsPage = NoraSettingsPage.Privacy }, green)
                                    }
                                }
                                item(key = "settings-support") {
                                    NoraSettingsPanel("عیب‌یابی و نگهداری") {
                                        if (reportDestination != null) {
                                            NoraActionRow(R.drawable.nora_report, "مرکز گزارش‌ها",
                                                if (reportConsent?.enabled == true) "مشاهدهٔ صف و تأیید دریافت" else "مدیریت ارسال اختیاری",
                                                { settingsPage = NoraSettingsPage.Reports }, cyan)
                                            NoraSettingsSeparator()
                                        }
                                        NoraActionRow(R.drawable.ic_stopwatch_24dp, "سابقه و عیب‌یابی",
                                            "بررسی مسیر و تاریخچهٔ اتصال",
                                            { settingsPage = NoraSettingsPage.History }, amber)
                                        NoraSettingsSeparator()
                                        NoraActionRow(R.drawable.nora_tab_settings, "مدیریت پیشرفته",
                                            "پروفایل‌ها، فایل‌ها و پشتیبان‌گیری",
                                            { settingsPage = NoraSettingsPage.Advanced }, blue)
                                        NoraSettingsSeparator()
                                        NoraActionRow(R.drawable.ic_check_update_24dp, "به‌روزرسانی برنامه",
                                            when {
                                                updateState.downloaded -> "آمادهٔ نصب"
                                                updateState.available -> updateState.announcement().orEmpty()
                                                else -> "نسخهٔ " + com.v2ray.ang.BuildConfig.VERSION_NAME
                                            }, { settingsPage = NoraSettingsPage.Update }, cyan)
                                    }
                                }
                            }
                            NoraSettingsPage.Update -> {
                                item { NoraSettingsBanner("نسخه و به‌روزرسانی",
                                    "نسخهٔ فعلی، دانلود و تغییرات نورا را یک‌جا ببین.") }
                                item {
                                    NoraUpdateCard(updateState, onBetaChange = updater::setBetaEnabled, onAction = {
                                        if (updateState.confirmationReady) updater.continueInstallation(context.noraActivity())
                                        else if (updateState.installPending) updater.cancelPendingInstallation()
                                        else if (updateState.downloaded) updater.install()
                                        else if (updateState.available) updater.download()
                                        else updater.check()
                                    }, onCancelInstall = updater::cancelPendingInstallation)
                                }
                                item {
                                    NoraSettingsPanel("تغییرات برنامه") {
                                        NoraActionRow(R.drawable.ic_stopwatch_24dp, "تاریخچهٔ تغییرات",
                                            "تازه‌های نسخهٔ فعلی و نسخه‌های پیشین", { browseChanges = true }, blue)
                                    }
                                }
                                if (updateState.available && updateState.notes.isNotBlank()) item {
                                    Column(Modifier.fillMaxWidth().clip(corner).background(surface).padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        NoraSectionTitle(R.drawable.ic_about_24dp, "تازه‌های نسخهٔ بعد")
                                        Text(updateState.notes, color = muted, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            NoraSettingsPage.Advanced -> {
                                item {
                                    NoraAdvancedHub(
                                        onNavigate = onNavigate,
                                        onOpenProfiles = openAdvancedProfiles
                                    )
                                }
                            }
                            NoraSettingsPage.Reports -> {
                                item { NoraSettingsBanner("گزارش‌ها و عیب‌یابی",
                                    "صف ارسال اختیاری و گزارش محلی اتصال از هم جدا هستند.") }
                                item {
                                    NoraReportCenter(reportConsent?.enabled == true, appVisible,
                                        saveReportConsentBusy, reportDestination?.host.orEmpty(),
                                        onEnable = { showReportConsent = true },
                                        onDisable = { setReportConsent(false) },
                                        onDiagnostics = { showDiagnostics = true })
                                }
                            }
                            NoraSettingsPage.Privacy -> {
                                item { NoraSettingsBanner("حریم خصوصی",
                                    "تو تصمیم می‌گیری چه چیزی روی گوشی دیده شود و چه چیزی به بیرون ارسال شود.") }
                                item {
                                    NoraSettingsPanel("ویجت") {
                                        Column(Modifier.padding(horizontal = 14.dp)) {
                                            NoraSettingsToggleRow("پنهان‌کردن نام سرور در ویجت",
                                                "فقط وضعیت، پروتکل و پینگ در صفحهٔ اصلی گوشی نمایش داده می‌شود.",
                                                hideWidgetName) {
                                                if (NoraWidgetSnapshot.setPrivate(it)) hideWidgetName = it
                                                else Toast.makeText(context, "ذخیرهٔ تنظیم ویجت انجام نشد", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                                item {
                                    NoraSettingsPanel("محافظت در برابر نشت ترافیک") {
                                        NoraSettingExplanation(
                                            "مسدودکردن اینترنت بدون تونل",
                                            "در تنظیمات VPN اندروید، اتصال همیشگی را فعال کن و «مسدودکردن اتصال بدون VPN» را روشن کن. این قفل را خود اندروید اعمال می‌کند.",
                                            "باز کردن تنظیمات VPN اندروید"
                                        ) {
                                            runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                                                .onFailure {
                                                    Toast.makeText(context, "تنظیمات VPN در این دستگاه در دسترس نیست", Toast.LENGTH_LONG).show()
                                                }
                                        }
                                    }
                                }
                                item {
                                    NoraSettingsPanel("آزمون بیرونی") {
                                        NoraSettingExplanation(
                                            "آزمون نشت DNS، IPv6 و WebRTC",
                                            "این آزمون در مرورگر روی ipleak.net اجرا می‌شود و آن سایت IP خروجی و DNS قابل مشاهده را دریافت می‌کند. ابتدا مطمئن شو مرورگر از تونل عبور می‌کند.",
                                            "باز کردن ipleak.net"
                                        ) {
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ipleak.net"))) }
                                                .onFailure {
                                                    Toast.makeText(context, "مرورگری برای اجرای آزمون پیدا نشد", Toast.LENGTH_LONG).show()
                                                }
                                        }
                                    }
                                }
                                item {
                                    NoraSettingsPanel("شناسهٔ اشتراک") {
                                        Column(Modifier.padding(horizontal = 14.dp, vertical = 7.dp)) {
                                            NoraSettingsToggleRow(
                                                "شناسهٔ اختصاصی اشتراک",
                                                "شناسهٔ تصادفی و جداگانه برای هر دامنه؛ فقط هنگام به‌روزرسانی اشتراک HTTPS",
                                                sendSubscriptionHwid,
                                                onChange = { enabled ->
                                                    sendSubscriptionHwid = enabled
                                                    if (!NoraSubscriptionIdentity.setEnabled(enabled)) {
                                                        sendSubscriptionHwid = !enabled
                                                        Toast.makeText(context, "ذخیرهٔ تنظیم شناسه انجام نشد", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            )
                                            Text("IMEI، Android ID یا شناسهٔ سخت‌افزاری ارسال نمی‌شود. ارائه‌دهنده ممکن است این شناسه را برای محدودیت تعداد دستگاه استفاده کند.",
                                                color = muted, style = MaterialTheme.typography.bodySmall)
                                            TextButton(onClick = {
                                                val saved = NoraSubscriptionIdentity.reset()
                                                Toast.makeText(context,
                                                    if (saved) "شناسه‌های اشتراک بازنشانی شدند؛ از به‌روزرسانی بعدی اعمال می‌شوند"
                                                    else "بازنشانی شناسه‌ها انجام نشد",
                                                    Toast.LENGTH_LONG).show()
                                            }, enabled = sendSubscriptionHwid) { Text("بازنشانی شناسه‌ها") }
                                            Text("User-Agent و سرآیندهای سفارشی در تنظیمات پیشرفتهٔ هر اشتراک در دسترس‌اند.",
                                                color = muted, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                if (reportDestination != null) {
                                    item {
                                        NoraSettingsPanel("داده‌های اختیاری") {
                                            NoraActionRow(R.drawable.nora_report, "مرکز گزارش‌ها",
                                                if (reportConsent?.enabled == true) "روشن · مشاهده و توقف ارسال" else "خاموش · جزئیات حریم خصوصی",
                                                { settingsPage = NoraSettingsPage.Reports }, cyan)
                                        }
                                    }
                                }
                            }
                            NoraSettingsPage.Smart -> {
                                item {
                                    val networkLabel = when (networkTransport) {
                                        "wifi" -> "Wi-Fi"
                                        "cellular" -> "دیتای موبایل"
                                        "ethernet" -> "Ethernet"
                                        else -> "در حال شناسایی"
                                    }
                                    NoraSettingsBanner(if (smartMode) "انتخاب خودکار روشن است" else "انتخاب خودکار خاموش است",
                                        "شبکه: $networkLabel · ${persianNumber(routeHealthHistory.sampledRouteCount().toString())} مسیر سنجیده‌شده")
                                }
                                item {
                                    NoraSettingsPanel("رفتار اتصال") {
                                        Column(Modifier.padding(horizontal = 14.dp)) {
                                            NoraSettingsToggleRow("اتصال هوشمند",
                                                "برای پیشنهاد مسیر از نتیجهٔ سنجش و شبکهٔ فعلی استفاده کن.", smartMode) {
                                                smartMode = it
                                                smartPreferences.edit().putBoolean("smart_mode", it).apply()
                                            }
                                            NoraSettingsSeparator()
                                            NoraSettingsToggleRow("پروفایل مستقل برای شبکه",
                                                "سابقهٔ جداگانه برای وای‌فای، دیتای موبایل و اترنت.",
                                                networkAwareOptimization, enabled = smartMode) {
                                                networkAwareOptimization = it
                                                smartPreferences.edit().putBoolean("network_aware", it).apply()
                                                refreshTick++
                                            }
                                        }
                                    }
                                }
                                item {
                                    NoraSettingsPanel("هدف انتخاب خودکار") {
                                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).selectableGroup()) {
                                            if (!smartMode) Text("برای تغییر هدف، اتصال هوشمند را روشن کن.",
                                                color = muted, style = MaterialTheme.typography.bodySmall)
                                            NoraSelectionGoal.entries.forEachIndexed { index, goal ->
                                                if (index > 0) NoraSettingsSeparator()
                                                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
                                                    .selectable(selected = selectionGoal == goal,
                                                        enabled = smartMode, role = Role.RadioButton, onClick = {
                                                            selectionGoal = goal
                                                            smartPreferences.edit().putString("selection_goal", goal.name).apply()
                                                            refreshTick++
                                                        }).padding(vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    RadioButton(selected = selectionGoal == goal, onClick = null, enabled = smartMode)
                                                    Column(Modifier.weight(1f)) {
                                                        Text(goal.title, color = light, style = MaterialTheme.typography.titleSmall)
                                                        Text(goal.description, color = muted, style = MaterialTheme.typography.bodySmall)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                item {
                                    NoraSettingsPanel("بازیابی مسیر") {
                                        Column(Modifier.padding(horizontal = 14.dp, vertical = 7.dp)) {
                                            NoraSettingsToggleRow("بازیابی خودکار",
                                                "بعد از چند سنجش ناموفق، یک مسیر دیگر را امتحان کن.",
                                                automaticRecovery, enabled = smartMode) {
                                                automaticRecovery = it
                                                smartPreferences.edit().putBoolean("auto_recovery", it).apply()
                                            }
                                            Text("تعداد شکست لازم: ${persianNumber(failoverThreshold.toString())}",
                                                color = muted, style = MaterialTheme.typography.labelLarge)
                                            Slider(value = failoverThreshold.toFloat(),
                                                onValueChange = {
                                                    failoverThreshold = it.roundToInt().coerceIn(2, 4)
                                                    smartPreferences.edit().putInt("failure_threshold", failoverThreshold).apply()
                                                }, valueRange = 2f..4f, steps = 1, enabled = smartMode && automaticRecovery)
                                            Text("فاصله پس از تغییر مسیر: ${persianNumber(failoverCooldownMinutes.toString())} دقیقه",
                                                color = muted, style = MaterialTheme.typography.labelLarge)
                                            Slider(value = failoverCooldownMinutes.toFloat(),
                                                onValueChange = {
                                                    failoverCooldownMinutes = it.roundToInt().coerceIn(1, 10)
                                                    smartPreferences.edit().putInt("cooldown_minutes", failoverCooldownMinutes).apply()
                                                }, valueRange = 1f..10f, steps = 8, enabled = smartMode && automaticRecovery)
                                        }
                                    }
                                }
                                item {
                                    NoraSettingsPanel("پایش شبکه") {
                                        Text("اشتراک‌ها و پینگ فقط یک بار هنگام ورود بررسی می‌شوند. برای سنجش دوباره، در لوکیشن‌ها «پینگ» را بزنید.",
                                            color = muted, modifier = Modifier.padding(16.dp),
                                            style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                item {
                                    NoraSettingsPanel("داده‌های کیفیت") {
                                        NoraSettingExplanation("سابقهٔ سنجش مسیرها",
                                            "این کار فقط سابقهٔ کیفیت را پاک می‌کند؛ اشتراک‌ها و پروفایل‌ها دست‌نخورده می‌مانند.",
                                            "پاک‌کردن تاریخچهٔ کیفیت",
                                            enabled = routeHealthHistory.sampledRouteCount() > 0) {
                                            routeHealthHistory.clear()
                                            routeHealthPreferences.edit().remove("history").apply()
                                            routeHealthRevision++
                                            refreshTick++
                                            Toast.makeText(context, "تاریخچهٔ کیفیت پاک شد", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                            NoraSettingsPage.History -> {
                                item { NoraSettingsBanner("تاریخچهٔ اتصال", "رویدادهای همین دستگاه و علت آخرین خطا را بررسی کن.") }
                                item {
                                    NoraSettingsPanel("ابزار تشخیص") {
                                        NoraActionRow(R.drawable.nora_report, "عیب‌یابی اتصال",
                                            "وضعیت فعلی اتصال و شبکه را ببین.", { showDiagnostics = true }, cyan)
                                    }
                                }
                                item {
                                    val recentConnectionEvents = remember(connectionHistoryRevision) {
                                        connectionHistory.latest(6)
                                    }
                                    NoraSettingsPanel("آخرین رویدادها") {
                                        Column(Modifier.fillMaxWidth().padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                            if (recentConnectionEvents.isEmpty()) {
                                                Text("هنوز رویدادی ثبت نشده است.", color = muted,
                                                    style = MaterialTheme.typography.titleSmall)
                                                Text("بعد از اولین اتصال یا خطا، زمان و نتیجهٔ آن اینجا می‌آید.",
                                                    color = muted, style = MaterialTheme.typography.bodySmall)
                                            } else {
                                                recentConnectionEvents.forEachIndexed { index, event ->
                                                    if (index > 0) NoraSettingsSeparator()
                                                    Row(Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                                                        NoraIconTile(R.drawable.ic_stopwatch_24dp, cyan)
                                                        Column(Modifier.weight(1f)) {
                                                            Text(NoraConnectionHistory.displayLabel(event),
                                                                color = light, style = MaterialTheme.typography.titleSmall)
                                                            Text(noraLocalDateTime(event.atMillis),
                                                                color = muted, style = MaterialTheme.typography.bodySmall)
                                                        }
                                                    }
                                                }
                                            }
                                            TextButton(
                                                onClick = {
                                                    connectionHistory.clear()
                                                    connectionHistoryPreferences.edit().remove("history").apply()
                                                    connectionHistoryRevision++
                                                    Toast.makeText(context, "تاریخچهٔ اتصال پاک شد", Toast.LENGTH_SHORT).show()
                                                },
                                                enabled = connectionHistory.size() > 0
                                            ) {
                                                Text("پاک‌کردن تاریخچهٔ اتصال", color = muted, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
                }
                }
            }

            if (subscriptionImportVisible) {
                val importText: (String) -> Unit = { raw ->
                    if (canImport) {
                        val input = raw.trim()
                        when (val parsed = NoraImportRouter.classify(input)) {
                            is NoraImportPayload.Invalid -> importError = parsed.reason
                            else -> {
                                closeImport()
                                onAction(MainAction.ImportBatchConfig(input))
                            }
                        }
                    }
                }
                NoraSubscriptionImportDialog(
                    text = subscription,
                    error = importError,
                    onTextChange = { value ->
                        if (value.length > 65_536) {
                            importError = "متن طولانی است. تغییر انجام نشد. آن را در چند بخش وارد کن."
                        } else {
                            subscription = value
                            importError = null
                        }
                    },
                    onImport = { if (importError == null) importText(subscription) },
                    onPaste = {
                        val clip = runCatching {
                            context.getSystemService(ClipboardManager::class.java)?.primaryClip
                        }.getOrNull()
                        val value = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
                        if (value.isNullOrBlank()) {
                            importError = "متنی برای واردکردن در کلیپ‌بورد نیست"
                        } else importText(value)
                    },
                    onScan = {
                        closeImport()
                        onAction(MainAction.ImportQRcode)
                    },
                    onImage = {
                        closeImport()
                        try {
                            galleryPicker.launch("image/*")
                        } catch (_: android.content.ActivityNotFoundException) {
                            subscriptionImportVisible = true
                            importError = "برنامه‌ای برای انتخاب عکس پیدا نشد"
                        }
                    },
                    onFile = {
                        closeImport()
                        try {
                            configFilePicker.launch("*/*")
                        } catch (_: android.content.ActivityNotFoundException) {
                            subscriptionImportVisible = true
                            importError = "برنامه‌ای برای انتخاب فایل پیدا نشد"
                        }
                    },
                    onDismiss = { closeImport() },
                    busy = !canImport
                )
            }
            configDetails?.let { node ->
                NoraSubscriptionConfigDialog(
                    node = node,
                    visible = appVisible,
                    quality = routeHealthHistory.quality(appState.selectedGroupId,
                        if (networkAwareOptimization) networkTransport else "all",
                        node.guid, System.currentTimeMillis()),
                    onDismiss = { configDetails = null },
                    onEdit = {
                        configDetails = null
                        importScope.launch {
                            val profile = withContext(Dispatchers.IO) {
                                runCatching { MmkvManager.decodeServerConfig(node.guid) }.getOrNull()
                            }
                            if (profile != null) onAction(MainAction.EditServer(node.guid, profile))
                            else Toast.makeText(context, "این کانفیگ دیگر در گروه نیست", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
            if (editorVisible) {
                NoraGroupEditorDialog(
                    existing = editingGroup,
                    busy = groupBusy,
                    onDismiss = { editorVisible = false },
                    onSave = { name ->
                        groupBusy = true
                        importScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    NoraGroupRepository.save(editingGroup, name)
                                }
                                editorVisible = false
                                mainViewModel.setupGroupTab(forceRefresh = true).join()
                                refreshTick++
                                Toast.makeText(context, "نام گروه ذخیره شد", Toast.LENGTH_SHORT).show()
                            } catch (_: Exception) {
                                Toast.makeText(context, "ذخیره گروه ناموفق بود", Toast.LENGTH_LONG).show()
                            } finally {
                                groupBusy = false
                            }
                        }
                    }
                )
            }
            deletingGroup?.let { target ->
                NoraDeleteGroupDialog(
                    name = target.noraTitle(),
                    busy = groupBusy,
                    onDismiss = { deletingGroup = null },
                    onDelete = {
                        if (appState.isRunning) {
                            Toast.makeText(context, "ابتدا اتصال را قطع کنید", Toast.LENGTH_LONG).show()
                        } else {
                            groupBusy = true
                            importScope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        NoraGroupRepository.remove(target.guid)
                                        NoraRoutePreferences.save(routePreferences, target.guid, null, null)
                                    }
                                    deletingGroup = null
                                    onAction(MainAction.RefreshGroups)
                                    refreshTick++
                                    Toast.makeText(context, "گروه حذف شد", Toast.LENGTH_SHORT).show()
                                } catch (_: Exception) {
                                    Toast.makeText(context, "حذف گروه ناموفق بود", Toast.LENGTH_LONG).show()
                                } finally {
                                    groupBusy = false
                                }
                            }
                        }
                    }
                )
            }
        }
    }
}


/** The dashboard stays scrollable on small screens and with large system fonts. */
@Composable
private fun NoraHomeContent(
    modifier: Modifier = Modifier,
    visible: Boolean,
    logo: Painter,
    seller: String,
    nativeRow: TunnelRow?,
    nativeStatus: TunnelState,
    connected: Boolean,
    sessionStartedAtMs: Long?,
    phase: NoraConnectionPhase,
    diagnosticIssue: NoraConnectionIssue?,
    onOpenDiagnostics: () -> Unit,
    waiting: Boolean,
    loadingRoutes: Boolean,
    hasUsableRoutes: Boolean,
    routeMode: String,
    canConnect: Boolean,
    hasProfiles: Boolean,
    profileCount: Int,
    networkTitle: String,
    canImport: Boolean,
    onAdd: () -> Unit,
    selectedCountryName: String,
    locationFlag: String,
    locationServerName: String,
    locationPing: Long?,
    probe: NoraProbeState,
    permissionPending: Boolean,
    rechecking: Boolean,
    unconfirmedStop: Boolean,
    usage: NoraSubscriptionUsage?,
    usageNow: Long,
    usageAlert: NoraSubscriptionAlert?,
    testing: Boolean,
    updateAnnouncement: String?,
    onToggle: () -> Unit,
    onChooseLocation: () -> Unit,
    onOpenUpdate: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSubscription: () -> Unit,
    ambient: NoraHomeAmbient
) {
    val contextForTheme = LocalContext.current
    var observedSeconds by remember(sessionStartedAtMs) {
        mutableIntStateOf(NoraSessionClock.elapsedSeconds(sessionStartedAtMs, SystemClock.elapsedRealtime()))
    }
    LaunchedEffect(sessionStartedAtMs) {
        if (sessionStartedAtMs != null) {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                observedSeconds = NoraSessionClock.elapsedSeconds(sessionStartedAtMs, now)
                delay(1000L - (now - sessionStartedAtMs).coerceAtLeast(0L) % 1000L)
            }
        }
    }
    val observedTime = String.format(
        java.util.Locale.US, "%02d:%02d:%02d",
        observedSeconds / 3600, observedSeconds / 60 % 60, observedSeconds % 60
    )
    val needsRoute = !connected && !canConnect && !waiting && !phase.isBusy && !loadingRoutes
    val needsImport = needsRoute && !hasProfiles
    val needsRepair = needsRoute && hasProfiles && !hasUsableRoutes
    val noReply = nativeRow == null && connected && !phase.isBusy && probe.status == NoraProbeStatus.Completed &&
        (probe.latest?.latencyMs ?: 0L) < 0L
    val warning = noReply || unconfirmedStop || phase == NoraConnectionPhase.FAILED
    val accent by animateColorAsState(when {
        warning -> Color(0xFFFFCF84)
        connected && !phase.isBusy -> Color(0xFF61F3CA)
        else -> Color(0xFF62E3FF)
    }, label = "connection")
    val status = when {
        unconfirmedStop -> "قطع تأیید نشد"
        permissionPending -> "در انتظار مجوز"
        phase.isBusy -> phase.statusLabel
        loadingRoutes -> "در حال آماده‌سازی"
        connected -> "سرویس روشن است"
        needsRepair -> "مسیر قابل استفاده نیست"
        needsImport -> "شروع با نورا"
        needsRoute -> "انتخاب سرور"
        else -> phase.statusLabel
    }
    val hint = when {
        nativeRow != null && nativeStatus.id == nativeRow.id && nativeStatus.issue != null -> nativeStatus.issue.messageFa
        nativeRow != null && nativeStatus.id == nativeRow.id && nativeStatus.stage == Stage.VERIFYING ->
            "تونل ساخته شد. برای تأیید دریافت داده، صفحه‌ای را از مسیر VPN باز کنید."
        nativeRow != null && nativeStatus.stage == Stage.RECOVERING -> "بازیابی ارتباط"
        permissionPending -> "مجوز VPN را در اندروید بررسی کن"
        rechecking -> "در حال بررسی وضعیت سرویس"
        diagnosticIssue != null -> diagnosticIssue.title
        phase == NoraConnectionPhase.DISCONNECTING -> phase.headline
        loadingRoutes -> "در حال خواندن فهرست سرورها"
        needsRepair -> "اشتراک را به‌روز یا کانفیگ‌ها را بررسی کن"
        phase.isBusy -> phase.actionHint
        connected && sessionStartedAtMs != null -> persianNumber(observedTime)
        needsImport -> "لینک، کد QR یا فایل را وارد کن"
        needsRoute -> "یک مسیر از فهرست انتخاب کن"
        connected -> "برای قطع اتصال لمس کن"
        else -> "لمس کن یا به چپ بکش"
    }
    val sky by animateColorAsState(when {
        warning -> Color(0xFF72412C)
        connected -> Color(0xFF06576A)
        else -> Color(0xFF154B97)
    }, tween(490), label = "connection sky")
    val dark = LocalDarkTheme.current
    val palette = remember(ambient.presentation, dark) { noraAmbientPalette(ambient.scene, dark, ambient.presentation.layer) }
    val sceneSky by animateColorAsState(palette.sky, tween(if (ambient.animate) 460 else 0),
        label = "decorative sky")
    BoxWithConstraints(modifier = modifier.noraAmbientWash(palette)) {
        val compact = maxHeight < 650.dp
        val tiny = maxHeight < 535.dp
        val narrow = maxWidth < 355.dp || LocalDensity.current.fontScale > 1.2f
        val gap = if (tiny) 10.dp else if (compact) 12.dp else 16.dp
        Column(
            modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 600.dp).fillMaxSize()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                .padding(top = if (tiny) 4.dp else 10.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Image(painter = logo, contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)))
                Column(Modifier.weight(1f)) {
                    Text("NoraProxy", fontSize = 21.sp, lineHeight = 27.sp,
                        fontWeight = FontWeight.Bold, color = light, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, letterSpacing = (-.5).sp)
                    if (seller.isNotBlank()) Text(seller, color = muted, fontSize = 11.sp,
                        lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onOpenDiagnostics,
                    modifier = Modifier.background(surface, CircleShape)) {
                    Icon(painterResource(R.drawable.ic_stopwatch_24dp), "عیب‌یابی اتصال",
                        tint = light, modifier = Modifier.size(22.dp))
                }
                IconButton(onClick = onOpenSettings,
                    modifier = Modifier.background(surface, CircleShape)) {
                    Icon(painterResource(R.drawable.nora_tab_settings), "تنظیمات",
                        tint = light, modifier = Modifier.size(22.dp))
                }
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(
                        sky, sceneSky, Color(0xFF07152E))))
                    .border(1.dp, Color.White.copy(alpha = .09f), RoundedCornerShape(28.dp))
                    .padding(bottom = 14.dp)
            ) {
                Box(Modifier.fillMaxWidth().heightIn(min = if (tiny) 128.dp else if (compact) 142.dp else 166.dp)) {
                    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    // Wide, signed remote images are full hero backgrounds; square art remains a legacy overlay.
                    val remoteBackdrop = ambient.image?.takeIf { it.width >= 1.65f * it.height }
                    val atmosphereArt = noraAtmosphereId(ambient.scene, ambient.presentation.layer, ambient.weather)
                        ?.let(::noraAtmosphereDrawable).takeIf { ambient.image == null }
                    val hasBackdrop = remoteBackdrop != null || atmosphereArt != null
                    remoteBackdrop?.let { art ->
                        Image(art, contentDescription = null,
                            modifier = Modifier.matchParentSize().graphicsLayer { scaleX = if (rtl) 1f else -1f },
                            contentScale = ContentScale.Crop, alpha = if (palette.isNight) .83f else .96f)
                    }
                    atmosphereArt?.let { art ->
                        Image(painterResource(art), contentDescription = null,
                            modifier = Modifier.matchParentSize().graphicsLayer { scaleX = if (rtl) 1f else -1f },
                            contentScale = ContentScale.Crop, alpha = if (palette.isNight) .83f else .96f)
                    }
                    noraRegionalDrawable(ambient.presentation.layer.landscape ?: ambient.presentation.location.sceneId)?.let { sceneArt ->
                        Image(painterResource(sceneArt), contentDescription = null,
                            modifier = Modifier.matchParentSize(),
                            contentScale = ContentScale.FillBounds, alpha = if (hasBackdrop) .13f else if (palette.isNight) .32f else .24f)
                    }
                    ambient.image?.takeIf { remoteBackdrop == null }?.let {
                        Image(it, contentDescription = null, modifier = Modifier.matchParentSize(),
                            contentScale = ContentScale.Fit, alpha = .32f)
                    }
                    NoraThemeParticles(ambient, palette, Modifier.matchParentSize())
                    if (hasBackdrop) {
                        // Keep the text area independently legible, regardless of the decorative scene.
                        val stops = if (rtl) arrayOf(0f to Color(0x1007152E), .33f to Color(0x4007152E),
                            .40f to Color(0xCF07152E), .68f to Color(0xE007152E), 1f to Color(0xED07152E))
                        else arrayOf(0f to Color(0xED07152E), .32f to Color(0xE007152E),
                            .60f to Color(0xCF07152E), .67f to Color(0x4007152E), 1f to Color(0x1007152E))
                        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(*stops)))
                    }
                    NoraOrbit(accent, Modifier.align(Alignment.CenterEnd)
                        .fillMaxWidth(if (narrow) .37f else .43f)
                        .height(if (tiny) 125.dp else if (compact) 140.dp else 163.dp),
                        phase, palette, ambient.animate, ambient.presentation.moon)
                    Column(
                        Modifier.align(Alignment.CenterStart)
                            .fillMaxWidth(if (narrow) .65f else .59f)
                            .padding(start = 18.dp, top = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = .11f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Box(Modifier.size(7.dp).background(accent, CircleShape))
                            Text(networkTitle, color = Color(0xFFDEF3FF), fontSize = 11.sp,
                                lineHeight = 17.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(status, color = Color.White, fontWeight = FontWeight.Bold,
                            fontSize = if (status.length > 16 || narrow) 19.sp else 22.sp,
                            lineHeight = 31.sp, modifier = Modifier.noraEntrance(status).semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            })
                        Text(hint, color = if (warning) accent else Color(0xFFC9DCF7),
                            fontSize = if (connected && !phase.isBusy && !warning) 17.sp else 12.sp,
                            lineHeight = 21.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (noReply) {
                    Text("آخرین سنجش مسیر بی‌پاسخ بود", color = accent, fontSize = 12.sp,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite })
                }
                Box(Modifier.padding(horizontal = 14.dp)) {
                    if (nativeRow != null && phase.isBusy && nativeStatus.stage != Stage.STOPPING) {
                        Button(onClick = onToggle, modifier = Modifier.fillMaxWidth()) { Text("لغو اتصال") }
                    } else if (loadingRoutes && !phase.isBusy) {
                        Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                            LinearProgressIndicator(Modifier.fillMaxWidth(.65f), color = accent,
                                trackColor = Color.White.copy(alpha = .16f))
                        }
                    } else if (needsRepair) {
                        Button(onClick = onOpenSubscription, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            shape = RoundedCornerShape(20.dp)) { Text("بررسی اشتراک‌ها") }
                    } else if (needsRoute) {
                        Button(
                            onClick = if (needsImport) onAdd else onChooseLocation,
                            enabled = !needsImport || canImport, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent,
                                contentColor = Color(0xFF072344), disabledContainerColor = Color(0xFF2D4567),
                                disabledContentColor = Color.White)
                        ) {
                            Icon(painterResource(if (needsImport) R.drawable.ic_add_24dp
                                else R.drawable.nora_tab_locations), null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (!needsImport) "انتخاب لوکیشن" else if (canImport) "افزودن اشتراک"
                                else "در حال آماده‌سازی", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    } else {
                        NoraSwipeConnect(connected = connected, phase = phase,
                            enabled = !waiting && (connected || canConnect),
                            compact = compact, onToggle = onToggle)
                    }
                }
                if (diagnosticIssue != null && !connected) {
                    TextButton(onClick = onOpenDiagnostics, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("عیب‌یابی اتصال", color = Color.White)
                    }
                }
            }
            NoraThemePermissionCard(visible, ambient.consent, ambient.decide)
            if (ambient.weather != null) {
                Text("MET Norway · CC BY 4.0 · بازنمایی نورا", color = muted, fontSize = 11.sp,
                    modifier = Modifier.clickable {
                        contextForTheme.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://creativecommons.org/licenses/by/4.0/")))
                    })
            }
            if (updateAnnouncement != null) {
                NoraActionRow(R.drawable.ic_check_update_24dp, updateAnnouncement,
                    "مشاهدهٔ به‌روزرسانی", onOpenUpdate, cyan, Modifier.clip(corner).background(surface))
            }
            if (hasProfiles || connected) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clip(corner).background(surface)
                        .clickable(onClick = onChooseLocation, role = Role.Button)
                        .padding(horizontal = 13.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NoraFlagBadge(locationFlag, 43.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (connected) "مسیر فعال" else routeMode, color = muted,
                            fontSize = 11.sp, lineHeight = 17.sp)
                        Text(nativeRow?.name ?: selectedCountryName, color = light, fontSize = 15.sp,
                            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (nativeRow != null) Text(nativeRow.kind.label, color = muted)
                        else if (locationServerName.isNotBlank()) Text(locationServerName,
                            color = muted, fontSize = 12.sp, lineHeight = 18.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (narrow) NoraLatency(locationPing, measuring = if (connected) probe.measuring else testing)
                    }
                    if (!narrow) NoraLatency(locationPing, measuring = if (connected) probe.measuring else testing)
                    NoraDirectionMark(muted, Modifier.size(16.dp))
                }
            }
            // The approved Home layout is shared by stable and beta builds.
            // Active-route measurement remains accessible in Diagnostics.
            NoraPromotionsStrip()
            if (usage != null && (usage.total != null || usage.expiresAtSeconds != null)) {
                Column(Modifier.fillMaxWidth().clip(corner).background(surface)
                    .clickable(role = Role.Button, onClick = onOpenSubscription)
                    .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NoraInfoTile("حجم اشتراک", usage.remainingTrafficLabel(), Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(32.dp).background(edge))
                        NoraInfoTile("اعتبار اشتراک", usage.remainingTimeLabel(usageNow),
                            Modifier.weight(1f).padding(start = 14.dp))
                    }
                    usage.wholeUsagePercent()?.let { NoraUsageMeter(it) }
                }
            } else {
                NoraActionRow(R.drawable.nora_tab_subscription,
                    if (hasProfiles) "مدیریت اشتراک" else "اشتراک‌ها و کانفیگ‌ها",
                    if (hasProfiles) persianNumber(profileCount.toString()) + " سرور در گروه فعلی"
                    else "مشاهده و انتخاب گروه", onOpenSubscription,
                    blue, Modifier.clip(corner).background(surface))
            }
            usageAlert?.let { alert ->
                val alertColor = if (alert.level == NoraSubscriptionAlertLevel.Critical)
                    noraTone(0xFFFF9D97, 0xFFA22220) else amber
                NoraActionRow(R.drawable.ic_about_24dp, alert.title, alert.message,
                    onOpenSubscription, alertColor, Modifier.clip(corner).background(alertColor.copy(alpha = .10f)))
            }
        }
    }
}

@Composable
private fun NoraInfoTile(title: String, value: String, modifier: Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = muted, fontSize = 12.sp, lineHeight = 18.sp)
        Text(value, color = light, fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 21.sp)
    }
}

@Composable
private fun NoraUsageMeter(percent: Int, modifier: Modifier = Modifier) {
    val used = percent / 100f
    val tint by animateColorAsState(if (used >= .8f) amber else cyan, label = "quota")
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(persianNumber(percent.toString()) + "٪ مصرف شده",
            color = tint, style = MaterialTheme.typography.labelMedium)
        LinearProgressIndicator(progress = { used },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = tint, trackColor = edge)
    }
}

@Composable
private fun NoraLatency(delay: Long?, measuring: Boolean = false) {
    val color = when {
        delay == null || delay == 0L -> muted
        delay in 1L..150L -> green
        delay in 151L..350L -> cyan
        else -> amber
    }
    val label = when {
        measuring && (delay == null || delay == 0L) -> "سنجش…"
        delay == null || delay == 0L -> "بدون سنجش"
        delay < 0L -> "بی‌پاسخ"
        else -> persianNumber(delay.toString()) + " ms"
    }
    Row(Modifier.clip(CircleShape).background(color.copy(alpha = .09f))
        .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (delay != null && delay > 0) {
            val bars = if (delay <= 150L) 3 else if (delay <= 350L) 2 else 1
            Canvas(Modifier.size(12.dp)) {
                repeat(3) { i ->
                    val x = (1 + i * 4.5f).dp.toPx()
                    drawLine(if (i < bars) color else color.copy(alpha = .25f),
                        Offset(x, 10.dp.toPx()), Offset(x, (8 - i * 3).dp.toPx()),
                        2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Text(label, color = color, fontSize = 11.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun NoraRowDivider() {
    HorizontalDivider(Modifier.padding(start = 63.dp, end = 14.dp), color = edge.copy(alpha = .55f))
}

@Composable
private fun NoraSettingsToggleRow(
    title: String, subtitle: String, checked: Boolean,
    enabled: Boolean = true, onChange: (Boolean) -> Unit
) {
    val marker by animateColorAsState(if (checked && enabled) green else edge, label = "setting")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(28.dp).background(marker, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, color = light, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = muted, fontSize = 12.sp, lineHeight = 19.sp)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun NoraHeader(
    title: String, phase: NoraConnectionPhase, onBack: () -> Unit
) {
    val tint = when {
        phase == NoraConnectionPhase.CONNECTED -> green
        phase == NoraConnectionPhase.FAILED -> amber
        else -> cyan
    }
    val status = when (phase) {
        NoraConnectionPhase.NO_ROUTE -> "بدون مسیر"
        NoraConnectionPhase.READY -> "آماده"
        NoraConnectionPhase.CONNECTING -> "در حال اتصال"
        NoraConnectionPhase.SWITCHING -> "تعویض مسیر"
        NoraConnectionPhase.CONNECTED -> "سرویس روشن"
        NoraConnectionPhase.DISCONNECTING -> "در حال قطع"
        NoraConnectionPhase.FAILED -> "تأیید نشد"
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
        .clip(corner).background(Brush.horizontalGradient(listOf(tint.copy(alpha = .11f), surface)))
        .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.background(tint.copy(alpha = .12f), CircleShape)
            .semantics { contentDescription = "بازگشت" }) {
            NoraDirectionMark(light, Modifier.size(21.dp).rotate(180f))
        }
        Text(title, modifier = Modifier.weight(1f).semantics { heading() }, color = light,
            fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 30.sp)
        Row(Modifier.clip(CircleShape).background(tint.copy(alpha = .1f))
            .padding(vertical = 6.dp, horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).background(tint, CircleShape))
            Text(status, color = tint, style = MaterialTheme.typography.labelSmall)
        }
    }
}


/** The stationary track handles the RTL swipe; a tap is also supported. */
@Composable
private fun NoraSwipeConnect(
    connected: Boolean,
    phase: NoraConnectionPhase,
    enabled: Boolean,
    compact: Boolean,
    onToggle: () -> Unit
) {
    val largeText = LocalDensity.current.fontScale > 1.2f
    val knobSize = if (compact || largeText) 46.dp else 52.dp
    val shape = RoundedCornerShape(22.dp)
    val canToggle = enabled && !phase.isBusy
    val accent by animateColorAsState(
        if (connected) Color(0xFF66F0C8) else Color(0xFF59DEFF), label = "power")
    val foreground = Color(0xFF052440)
    val actionLabel = if (connected) "قطع اتصال" else "اتصال"
    val toggle by rememberUpdatedState(onToggle)
    var dragPx by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(if (largeText) 82.dp else if (compact) 58.dp else 64.dp)
            .clip(shape).background(Brush.horizontalGradient(
                if (canToggle) listOf(accent, if (connected) Color(0xFF98F8D8) else Color(0xFF8DEBFF))
                else listOf(Color(0xFF19345A), Color(0xFF2C4E72))))
            .clickable(enabled = canToggle, onClickLabel = actionLabel, role = Role.Button) { toggle() }
            .semantics {
                stateDescription = phase.statusLabel
                contentDescription = when {
                    phase.isBusy -> phase.statusLabel
                    !enabled -> "اتصال در دسترس نیست"
                    connected -> "قطع اتصال NoraProxy"
                    else -> "اتصال NoraProxy"
                }
            }.padding(6.dp)
    ) {
        val travelPx = with(LocalDensity.current) {
            (maxWidth - knobSize).coerceAtLeast(1.dp).toPx()
        }
        val progress = (dragPx / travelPx).coerceIn(0f, 1f)
        Box(
            Modifier.fillMaxSize().pointerInput(canToggle, connected, travelPx) {
                if (!canToggle) return@pointerInput
                try {
                    detectHorizontalDragGestures(
                        onDragStart = { dragPx = 0f },
                        onDragCancel = { dragPx = 0f },
                        onDragEnd = {
                            val shouldToggle = dragPx >= travelPx * .70f
                            dragPx = 0f
                            if (shouldToggle) toggle()
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragPx = (dragPx - amount).coerceIn(0f, travelPx)
                        }
                    )
                } finally {
                    dragPx = 0f
                }
            }
        ) {
            Text(if (canToggle) actionLabel else "لطفاً صبر کن",
                modifier = Modifier.align(Alignment.Center).padding(horizontal = knobSize)
                    .alpha((1f - progress * 2).coerceIn(0f, 1f)),
                color = if (canToggle) foreground else Color.White, fontWeight = FontWeight.Bold,
                fontSize = if (largeText) 14.sp else 16.sp, lineHeight = 22.sp,
                maxLines = if (largeText) 2 else 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            if (canToggle) {
                Row(Modifier.align(Alignment.CenterEnd).padding(end = 11.dp).alpha(1f - progress),
                    horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
                    repeat(3) { i ->
                        NoraDirectionMark(foreground.copy(alpha = .26f + .27f * i), Modifier.size(18.dp))
                    }
                }
            }
            Box(
                modifier = Modifier.align(Alignment.CenterStart)
                    .absoluteOffset { IntOffset(-dragPx.roundToInt(), 0) }
                    .size(knobSize).clip(CircleShape) // Prevent square ripple artifacts on tap.
                    .background(if (canToggle) foreground else Color.White.copy(alpha = .09f)),
                contentAlignment = Alignment.Center
            ) {
                if (!canToggle) {
                    CircularProgressIndicator(modifier = Modifier.size(23.dp), color = accent, strokeWidth = 2.dp)
                } else {
                    Canvas(Modifier.size(knobSize * .45f).graphicsLayer {
                        rotationZ = -progress * 80f
                        scaleX = 1f + .14f * progress
                        scaleY = scaleX
                    }) {
                        val stroke = 2.4.dp.toPx()
                        val inset = stroke / 2f
                        drawArc(accent, -45f, 270f, false, topLeft = Offset(inset, inset),
                            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                            style = Stroke(stroke, cap = StrokeCap.Round))
                        drawLine(accent, Offset(center.x, inset), Offset(center.x, size.height * .48f),
                            strokeWidth = stroke, cap = StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@Composable

internal fun NoraDirectionMark(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * .65f, size.height * .23f)
            lineTo(size.width * .36f, center.y)
            lineTo(size.width * .65f, size.height * .77f)
        }
        drawPath(path, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun NoraGroupSortRow(count: Int, order: NoraGroupOrder, onChange: (NoraGroupOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(persianNumber("$count نتیجه"), color = muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) {
                Text("ترتیب  " + order.label, color = cyan)
                Icon(painterResource(R.drawable.ic_outline_filter_alt_24), null, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                NoraGroupOrder.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = { open = false; onChange(option) })
                }
            }
        }
    }
}

@Composable
private fun NoraSubscriptionToolbar(
    showingConfigs: Boolean,
    total: Int, online: Int, syncing: Boolean,
    canRefresh: Boolean, onRefresh: () -> Unit, onCancelRefresh: () -> Unit,
    canImport: Boolean,
    onShowConfigs: (Boolean) -> Unit,
    onAdd: () -> Unit
) {
    Column(Modifier.fillMaxWidth().clip(corner)
        .background(Brush.linearGradient(listOf(blue.copy(alpha = .14f), surface)))
        .border(1.dp, blue.copy(alpha = .24f), corner).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("اشتراک‌های من", color = light, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text(persianNumber("$total گروه · $online آنلاین فعال"), color = muted, fontSize = 12.sp)
            }
            if (syncing) TextButton(onClick = onCancelRefresh) {
                Text("لغو به‌روزرسانی", color = amber, fontSize = 12.sp)
            } else if (online > 0) TextButton(enabled = canRefresh, onClick = onRefresh) {
                Text("به‌روزرسانی همه", fontSize = 12.sp)
            }
        }
        Button(
            onClick = onAdd, enabled = canImport,
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = RoundedCornerShape(17.dp)
        ) {
            Icon(painterResource(R.drawable.ic_add_24dp), null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
            Text("افزودن اشتراک یا کانفیگ", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        NoraSegments(listOf(false, true), showingConfigs, { if (it) "کانفیگ‌ها" else "اشتراک‌ها" }, onShowConfigs)
    }
}

@Composable
private fun NoraImportAction(icon: Int, title: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(surface2)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 54.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = if (enabled) cyan else muted, modifier = Modifier.size(20.dp))
        Text(title, color = if (enabled) light else muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun NoraSubscriptionImportDialog(
    text: String,
    error: String?,
    onTextChange: (String) -> Unit,
    onImport: () -> Unit,
    onPaste: () -> Unit,
    onScan: () -> Unit,
    onImage: () -> Unit,
    onFile: () -> Unit,
    onDismiss: () -> Unit,
    busy: Boolean
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        properties = androidx.compose.ui.window.DialogProperties(
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
        title = { NoraSectionTitle(R.drawable.ic_add_24dp, "افزودن اشتراک یا کانفیگ") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NoraImportAction(R.drawable.ic_copy, "کلیپ‌بورد", !busy, Modifier.weight(1f), onPaste)
                    NoraImportAction(R.drawable.ic_scan_24dp, "اسکن QR", !busy, Modifier.weight(1f), onScan)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NoraImportAction(R.drawable.ic_image_24dp, "عکس QR", !busy, Modifier.weight(1f), onImage)
                    NoraImportAction(R.drawable.ic_file_24dp, "فایل", !busy, Modifier.weight(1f), onFile)
                }
                Text("لینک HTTPS یا SSH، فایل WireGuard، فهرست Base64، Hiddify، sing-box یا Clash را وارد کنید.", color = muted, fontSize = 12.sp)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = text, onValueChange = onTextChange, isError = error != null,
                        placeholder = { Text("https://…", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2, maxLines = 4, enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (text.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val lines = remember(text) { text.lineSequence().count { it.isNotBlank() } }
                        Text(persianNumber(lines.toString()) + " خط", modifier = Modifier.weight(1f),
                            color = muted, style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = { onTextChange("") }, enabled = !busy) { Text("پاک کردن") }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onImport, enabled = !busy && text.isNotBlank() && error == null) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (busy) "در حال آماده‌سازی…" else "وارد کردن")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
}

@Composable
private fun NoraSubscriptionEmpty(title: String, message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(surface)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        NoraSectionTitle(R.drawable.ic_search_24dp, title, muted)
        Text(message, color = muted, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun SubscriptionCache.noraTitle(): String = when {
    guid.isEmpty() -> "همهٔ گروه‌ها"
    subscription.remarks.trim().equals("default", ignoreCase = true) -> "کانفیگ‌های شخصی"
    subscription.remarks.trim().equals("import sub", ignoreCase = true) -> "اشتراک واردشده"
    else -> subscription.remarks.take(64).ifBlank { "اشتراک بدون نام" }
}

@Composable
private fun NoraSubscriptionGroupCard(
    name: String,
    aggregate: Boolean,
    numberOfNodes: Int,
    active: Boolean,
    usage: NoraSubscriptionUsage?,
    usageNow: Long,
    remote: Boolean,
    subscriptionEnabled: Boolean,
    refreshStatus: NoraGroupRefreshStatus,
    canSelect: Boolean,
    canManage: Boolean,
    canRefresh: Boolean,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit
) {
    val shape = corner
    var menuOpen by remember { mutableStateOf(false) }
    val groupTint by animateColorAsState(if (active) noraTone(0xFF102C49, 0xFFE5F1FF) else surface,
        label = "active group")
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .background(groupTint)
            .border(1.dp, if (active) cyan.copy(alpha = .45f) else edge.copy(alpha = .65f), shape)
            .selectable(selected = active, enabled = canSelect, role = Role.RadioButton, onClick = onSelect)
            .padding(start = 13.dp, end = 6.dp, top = 11.dp, bottom = if (remote) 14.dp else 11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (active) cyan.copy(alpha = .16f) else surface2),
                contentAlignment = Alignment.Center
            ) {
                Icon(painter = painterResource(if (active) R.drawable.ic_action_done else R.drawable.nora_tab_subscription),
                    contentDescription = null, tint = if (active) cyan else muted, modifier = Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, color = light, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val count = persianNumber(numberOfNodes.toString()) + " کانفیگ"
                val kind = when {
                    aggregate -> "همهٔ گروه‌ها"
                    !subscriptionEnabled -> "غیرفعال"
                    remote -> "آنلاین"
                    else -> "محلی"
                }
                Text(listOfNotNull(if (active) "انتخاب‌شده" else null, kind, count).joinToString(" · "), color = if (active) cyan else muted,
                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (remote && subscriptionEnabled && !aggregate) {
                IconButton(enabled = canRefresh, onClick = onRefresh) {
                    if (refreshStatus.phase == NoraGroupRefreshPhase.Refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else Icon(painterResource(R.drawable.ic_refresh_24dp), "به‌روزرسانی $name",
                        tint = if (canRefresh) cyan else muted)
                }
            }
            if (!aggregate) Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "مدیریت اشتراک" }
                ) { Icon(painterResource(R.drawable.ic_more_vert_24dp), null, tint = muted) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (remote) DropdownMenuItem(
                        text = { Text("به‌روزرسانی") }, enabled = canRefresh,
                        onClick = { menuOpen = false; onRefresh() }
                    )
                    DropdownMenuItem(text = { Text("تغییر نام") }, enabled = canManage, onClick = { menuOpen = false; onEdit() })
                    DropdownMenuItem(text = { Text("حذف", color = noraTone(0xFFFF9A9F, 0xFFA12D41)) },
                        enabled = canManage, onClick = { menuOpen = false; onDelete() })
                }
            }
        }
        if (remote) {
            Spacer(Modifier.fillMaxWidth().padding(end = 8.dp, top = 3.dp).height(1.dp).background(edge))
            NoraSubscriptionAlerts.highest(usage, usageNow)?.let { alert ->
                val alertColor = if (alert.level == NoraSubscriptionAlertLevel.Critical)
                    noraTone(0xFFFF8585, 0xFFB42318) else amber
                Text(alert.title + " · " + alert.message,
                    modifier = Modifier.padding(start = 2.dp, end = 8.dp),
                    color = alertColor, fontSize = 10.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            val statusLabel = when {
                !subscriptionEnabled -> "اشتراک غیرفعال"
                refreshStatus.phase == NoraGroupRefreshPhase.Refreshing -> "در حال به‌روزرسانی"
                refreshStatus.phase == NoraGroupRefreshPhase.Failed -> when (refreshStatus.failure) {
                    "unavailable" -> "دریافت اشتراک ناموفق یا پاسخ خالی بود"
                    "incomplete" -> "پاسخ ناقص یا ناسازگار بود؛ فهرست قبلی جایگزین نشد"
                    "unsupported" -> "کانفیگ قابل استفاده پیدا نشد"
                    else -> "آخرین تلاش ناموفق بود"
                }
                refreshStatus.phase == NoraGroupRefreshPhase.Succeeded -> "به‌روزرسانی موفق · ${persianNumber(refreshStatus.importedCount.toString())} کانفیگ"
                else -> null
            }
            statusLabel?.let {
                Text(it, modifier = Modifier.padding(start = 2.dp, end = 8.dp),
                    fontSize = 11.sp, color = when (refreshStatus.phase) {
                        NoraGroupRefreshPhase.Failed -> amber
                        NoraGroupRefreshPhase.Succeeded -> if (subscriptionEnabled) green else muted
                        else -> muted
                    })
            }
            Text(refreshStatus.lastSuccessAtMillis?.let {
                "آخرین به‌روزرسانی موفق: " + noraLocalDateTime(it)
            } ?: "زمان به‌روزرسانی موفق ثبت نشده",
                modifier = Modifier.padding(start = 2.dp, end = 8.dp),
                color = muted, fontSize = 11.sp)
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 2.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(usage?.remainingTrafficLabel() ?: "حجم نامشخص",
                    modifier = Modifier.weight(1f), color = light, fontSize = 11.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(usage?.remainingTimeLabel(usageNow) ?: "اعتبار نامشخص",
                    modifier = Modifier.weight(1f), color = muted, fontSize = 11.sp,
                    textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            usage?.wholeUsagePercent()?.let { percent ->
                NoraUsageMeter(percent, Modifier.padding(start = 2.dp, end = 8.dp))
            }
        }
    }
}

@Composable
private fun NoraSubscriptionConfigRow(node: NoraNode, active: Boolean, onDetails: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
            .clip(RoundedCornerShape(13.dp)).background(if (active) noraTone(0xFF102C49, 0xFFE5F1FF) else surface)
            .clickable(onClick = onDetails).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NoraFlagBadge(node.flag, 30.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(node.displayName.ifBlank { node.countryName }, color = light, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(node.protocol, NoraRouteSelector.ingressLabel(node), if (active) "مسیر فعال" else "")
                .filter { it.isNotBlank() }.joinToString(" · "), color = if (active) cyan else muted,
                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(noraConfigDelay(node.latencyMs), color = when {
            node.latencyMs > 0 -> green
            node.latencyMs < 0 -> amber
            else -> muted
        }, fontSize = 11.sp, maxLines = 1)
    }
}

private fun noraLocalDateTime(timestamp: Long): String =
    persianNumber(java.text.DateFormat.getDateTimeInstance(
        java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, java.util.Locale.forLanguageTag("fa-IR")
    ).format(java.util.Date(timestamp)))

private fun noraConfigDelay(delay: Long): String = when {
    delay > 0 -> persianNumber(delay.toString()) + " ms"
    delay < 0 -> "پاسخ نداد"
    else -> "سنجش نشده"
}

@Composable
private fun NoraSubscriptionConfigDialog(
    node: NoraNode, visible: Boolean, quality: NoraRouteQuality?, onDismiss: () -> Unit, onEdit: () -> Unit
) {
    var reveal by remember(node.guid, visible) { mutableStateOf(false) }
    if (reveal && visible) {
        NoraPrivateQr(node.guid) { reveal = false }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        title = { Text(node.displayName.ifBlank { node.countryName }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(NoraRouteSelector.ingressLabel(node) + " · " + node.geoLabel(), color = muted)
                node.endpoint?.dnsMs?.let { Text("پاسخ DNS  " + noraConfigDelay(it), color = muted) }
                node.endpoint?.tcpMs?.let { Text("اتصال TCP  " + noraConfigDelay(it), color = muted) }
                if (node.protocol.isNotBlank()) Text("پروتکل: " + node.protocol, color = muted)
                Text("پینگ مسیر  " + noraConfigDelay(node.latencyMs), color = muted)
                if (quality != null) {
                    Text("پاسخ موفق در ۲۴ ساعت اخیر " + persianNumber("${quality.successCount} از ${quality.sampleCount}"),
                        color = light, fontSize = 12.sp)
                    quality.medianLatencyMs?.let { Text("میانهٔ پینگ " + noraConfigDelay(it), color = muted, fontSize = 12.sp) }
                    quality.jitterMs?.let { Text("نوسان " + persianNumber(it.toString()) + " ms", color = muted, fontSize = 12.sp) }
                }
                if (node.protocol in setOf("VLESS", "VMESS", "SHADOWSOCKS", "SOCKS", "TROJAN", "WIREGUARD", "HYSTERIA2", "MASQUE")) {
                    Text("کد QR شامل اطلاعات ورود است. فقط روی دستگاه مورد اعتماد اسکن کنید.", color = muted, fontSize = 12.sp)
                    OutlinedButton(onClick = { reveal = true }, enabled = visible) { Text("نمایش کد QR خصوصی") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onEdit) { Text("ویرایش کانفیگ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
}

@Composable
private fun NoraFlagBadge(flag: String, diameter: Dp) {
    Box(
        modifier = Modifier.size(diameter)
            .clip(RoundedCornerShape(diameter * .34f))
            .background(Brush.linearGradient(listOf(
                noraTone(0xFF23365A, 0xFFDBE7FF), noraTone(0xFF151E33, 0xFFEBF1FF)
            )))
            .border(1.dp, cyan.copy(alpha = .3f),
                RoundedCornerShape(diameter * .34f)),
        contentAlignment = Alignment.Center
    ) {
        if (flag == "🌐" || flag.isBlank()) {
            Icon(painter = painterResource(R.drawable.nora_tab_locations),
                contentDescription = null, tint = cyan,
                modifier = Modifier.size(diameter * .50f))
        } else {
            Text(flag, fontSize = (diameter.value * .53f).sp, maxLines = 1)
        }
    }
}

/** Only completed measurements from the current route are graphed, oldest at left. */
@Composable
private fun NoraProbeCard(
    probe: NoraProbeState,
    enabled: Boolean,
    onProbe: () -> Unit,
    onDetails: (() -> Unit)? = null
) {
    val result = probe.latest?.latencyMs
    val summary = remember(probe.samples) { probe.quality }
    val shape = RoundedCornerShape(19.dp)
    val color = when {
        probe.measuring -> cyan
        probe.status == NoraProbeStatus.TimedOut || probe.status == NoraProbeStatus.Incomplete -> amber
        result == null -> muted
        result < 0L -> amber
        else -> green
    }
    val statusText = when (probe.status) {
        NoraProbeStatus.Measuring -> "در حال سنجش مسیر…"
        NoraProbeStatus.TimedOut -> "مهلت سنجش تمام شد"
        NoraProbeStatus.Incomplete -> "سنجش کامل نشد"
        NoraProbeStatus.Idle -> "هنوز سنجیده نشده"
        NoraProbeStatus.Completed -> if (result != null && result > 0L)
            "آخرین پاسخ $result میلی‌ثانیه" else "آخرین سنجش بی‌پاسخ بود"
    }
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .background(surface).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("کیفیت مسیر فعال", color = light, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(persianNumber(statusText), color = color, fontSize = 12.sp)
                if (result != null && result > 0 && !probe.measuring) {
                    val exit = NoraRouteSelector.country(probe.exitCountry)
                    Text(exit?.let { "خروجی  ${it.flag}  ${it.name}" } ?: "کشور خروجی تأیید نشده",
                        color = if (exit != null) green else muted, fontSize = 12.sp)
                }
            }
            if (probe.measuring) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), color = cyan, strokeWidth = 2.dp)
            } else {
                Button(onClick = onProbe, enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Text("سنجش", fontSize = 13.sp)
                }
            }
        }
        if (summary != null) {
            val success = green
            val failed = amber
            val axis = edge
            val peak = probe.samples.maxOf { it.latencyMs }.coerceAtLeast(1L)
            val description = probe.samples.joinToString("، ") {
                if (it.latencyMs > 0) "${it.latencyMs} میلی‌ثانیه" else "بی‌پاسخ"
            }
            Canvas(Modifier.fillMaxWidth().height(28.dp).semantics {
                contentDescription = "تأخیر از قدیمی به جدید، $description"
            }) {
                val slot = size.width / NoraRouteHealthHistory.MAX_SAMPLES
                val width = minOf(8.dp.toPx(), slot * .50f)
                val bottom = size.height - width / 2
                drawLine(axis, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
                probe.samples.forEachIndexed { index, sample ->
                    val x = (index + .5f) * slot
                    if (sample.latencyMs > 0L) {
                        val h = (size.height - width) * sample.latencyMs.toFloat() / peak
                        drawLine(success, Offset(x, bottom), Offset(x, bottom - maxOf(h, 2.dp.toPx())),
                            strokeWidth = width, cap = StrokeCap.Round)
                    } else {
                        drawCircle(failed, width / 2, Offset(x, bottom))
                    }
                }
            }
            Text(persianNumber(buildList {
                add("${summary.successCount} پاسخ از ${summary.sampleCount} سنجش")
                summary.medianLatencyMs?.let { add("میانه ${it}ms") }
                summary.jitterMs?.let { add("نوسان ${it}ms") }
            }.joinToString("  ·  ")), color = muted, fontSize = 11.sp)
        }
        if (onDetails != null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = onDetails),
                verticalAlignment = Alignment.CenterVertically) {
                Text("جزئیات و عیب‌یابی", modifier = Modifier.weight(1f), fontSize = 12.sp,
                    color = cyan, fontWeight = FontWeight.Medium)
                NoraDirectionMark(cyan, Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun NoraDiagnosticsDialog(
    report: String, guidance: String?, active: Boolean, probe: NoraProbeState,
    probeEnabled: Boolean, onProbe: () -> Unit, serviceRoute: NoraNode?,
    networkRevision: Int, onReports: (() -> Unit)?, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        title = { NoraSectionTitle(R.drawable.nora_report, "عیب‌یابی اتصال") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (active) {
                    NoraProbeCard(probe, probeEnabled, onProbe)
                    Text("نمودار ۱۲ سنجش اخیر را از چپ به راست نشان می‌دهد. هر نقطه یک سنجش بی‌پاسخ است. با تغییر مسیر یا خروج از برنامه نمودار پاک می‌شود.",
                        color = muted, fontSize = 12.sp)
                }
                if (active && serviceRoute != null) {
                    key(serviceRoute.guid, networkRevision) {
                        NoraServiceChecks(serviceRoute.guid, probeEnabled)
                    }
                }
                Text(report, color = light, fontSize = 13.sp)
                guidance?.let { Text(it, color = muted, fontSize = 12.sp) }
                onReports?.let { TextButton(onClick = it) { Text("مشاهدهٔ وضعیت ارسال گزارش‌ها") } }
                Text("کپی گزارش فقط متن را در کلیپ‌بورد می‌گذارد. اطلاعات ورود و کانفیگ در متن نیست.",
                    color = muted, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("NoraProxy", report))
                    Toast.makeText(context, "گزارش کپی شد", Toast.LENGTH_SHORT).show()
                }
            }) { Text("کپی گزارش", color = light) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("بستن", color = muted) } }
    )
}

@Composable
private fun NoraCountryServersDialog(
    options: List<NoraNode>,
    selectedGuid: String?,
    blockedReason: String?,
    onDismiss: () -> Unit,
    onChoose: (NoraNode) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        title = { NoraSectionTitle(R.drawable.nora_tab_locations, options.firstOrNull()?.let(NoraRouteSelector::ingressLabel) ?: "سرورهای این لوکیشن") },
        text = {
            val recommended = options.firstOrNull()
            if (blockedReason != null) {
                Text(blockedReason, color = amber)
            } else if (recommended == null) {
                Text("فهرست تغییر کرده است؛ دوباره لوکیشن را انتخاب کنید.")
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(options, key = { it.guid }) { route ->
                        val selected = selectedGuid == route.guid
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) noraTone(0xFF202C47, 0xFFDEE7FB) else surface2)
                                .selectable(selected = selected,
                                    role = Role.RadioButton, onClick = { onChoose(route) })
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(route.displayName.ifBlank { "سرور بدون نام" },
                                    fontSize = 13.sp, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                if (route.guid == recommended.guid && route.latencyMs > 0L) {
                                    Text("مسیر پیشنهادی", color = green, fontSize = 11.sp)
                                }
                            }
                            Text(noraConfigDelay(route.latencyMs),
                                color = if (route.latencyMs > 0L) green else muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("بستن", color = light) } }
    )
}

@Composable
private fun NoraLocationCard(
    emoji: String, title: String, subtitle: String,
    delay: Long?, selected: Boolean, enabled: Boolean, compact: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    favorite: Boolean = false,
    evidence: String? = null,
    detail: String? = null,
    onClick: () -> Unit
) {
    val shape = corner
    val stack = LocalDensity.current.fontScale > 1.15f ||
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 365
    val favoriteColor = amber
    val favoriteOutline = muted
    val scale by animateFloatAsState(if (favorite) 1.12f else 1f, label = "save location")
    val cardTint by animateColorAsState(if (selected) noraTone(0xFF102C49, 0xFFE5F1FF) else surface,
        label = "selected location")
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(shape)
            .background(cardTint)
            .border(1.dp, if (selected) cyan.copy(alpha = .60f)
                else edge.copy(alpha = .36f), shape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = if (compact) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box {
            NoraFlagBadge(emoji, if (compact) 38.dp else 46.dp)
            if (selected) {
                Icon(painterResource(R.drawable.ic_action_done), contentDescription = "انتخاب‌شده",
                    tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.align(Alignment.BottomEnd)
                        .size(17.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(2.dp))
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, color = light, fontWeight = FontWeight.Bold,
                lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 11.sp, lineHeight = 18.sp,
                color = if (selected) cyan else muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            evidence?.let {
                Text(it, color = if (onFavorite == null) amber else cyan, fontSize = 11.sp,
                    fontWeight = FontWeight.Medium, lineHeight = 17.sp)
            }
            detail?.let { Text(it, color = muted, fontSize = 11.sp, lineHeight = 17.sp) }
            if (stack && delay != null) NoraLatency(delay)
        }
        if (onFavorite != null) {
            Box(
                modifier = Modifier.size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onFavorite)
                    .semantics {
                        contentDescription = if (favorite)
                            "حذف از علاقه‌مندی‌ها" else "افزودن به علاقه‌مندی‌ها"
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(21.dp).graphicsLayer { scaleX = scale; scaleY = scale }) {
                    val star = Path()
                    repeat(10) { point ->
                        val angle = -Math.PI / 2 + point * Math.PI / 5
                        val radius = size.minDimension * (if (point % 2 == 0) .44f else .20f)
                        val x = center.x + radius * kotlin.math.cos(angle).toFloat()
                        val y = center.y + radius * kotlin.math.sin(angle).toFloat()
                        if (point == 0) star.moveTo(x, y) else star.lineTo(x, y)
                    }
                    star.close()
                    if (favorite) drawPath(star, favoriteColor)
                    else drawPath(star, favoriteOutline, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
        if (delay != null) {
            if (!stack) NoraLatency(delay)
        } else NoraDirectionMark(cyan, Modifier.size(18.dp))
    }
}

@Composable
private fun NoraBottomBar(
    active: NoraTab,
    onSelect: (NoraTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(edge.copy(alpha = .55f)))
        Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 600.dp).fillMaxWidth()
            .selectableGroup().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            NoraTab.entries.forEach { tab ->
                val isActive = active == tab
                val color by animateColorAsState(if (isActive) primary else muted, label = "navTint")
                val progress by animateFloatAsState(if (isActive) 1f else 0f, tween(240), label = "navPill")
                Column(
                    modifier = Modifier.weight(1f).heightIn(min = 59.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .selectable(selected = isActive, role = Role.Tab, onClick = { onSelect(tab) })
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                ) {
                    Box(Modifier.width((32 + 23 * progress).dp).height(32.dp)
                        .background(primary.copy(alpha = .13f * progress.coerceIn(0f, 1f)), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(painter = painterResource(tab.iconRes), contentDescription = null,
                            modifier = Modifier.size(22.dp).graphicsLayer {
                                scaleX = .94f + progress * .12f
                                scaleY = scaleX
                                translationY = (-1.5).dp.toPx() * progress
                            }, tint = color)
                    }
                    val shortLabel = tab == NoraTab.Locations && LocalDensity.current.fontScale > 1.2f
                    Text(if (shortLabel) "مسیرها" else tab.title, color = color, fontSize = 11.sp, lineHeight = 17.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

/** One shared scale for the current group's last known results, independent of filters. */
@Composable
private fun NoraQualityOverview(counts: NoraRouteCounts) {
    val parts = listOf(
        Triple("پاسخ‌گو", counts.responding, green),
        Triple("بی‌پاسخ", counts.unanswered, amber),
        Triple("نسنجیده", counts.unknown, muted)
    )
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            parts.forEach { (_, count, tint) ->
                if (count > 0) Spacer(Modifier.weight(count.toFloat()).height(6.dp).background(tint))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            parts.forEach { (label, count, tint) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(tint.copy(alpha = .08f)).padding(vertical = 6.dp).semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(persianNumber(count.toString()), color = tint,
                        style = MaterialTheme.typography.titleMedium)
                    Text(label, color = muted, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
