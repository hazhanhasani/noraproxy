package com.v2ray.ang.ui.main

import android.content.ClipData
import android.content.Intent
import android.content.ClipboardManager
import android.graphics.BitmapFactory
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

private val ink: Color @Composable get() = noraTone(0xFF08090E, 0xFFF4F6FC)
private val surface: Color @Composable get() = noraTone(0xFF121319, 0xFFFFFFFF)
private val surface2: Color @Composable get() = noraTone(0xFF181A22, 0xFFE9EDF7)
private val cyan: Color @Composable get() = noraTone(0xFF82A7FF, 0xFF254AA9)
private val blue: Color @Composable get() = noraTone(0xFFA492FF, 0xFF5845A2)
private val light: Color @Composable get() = noraTone(0xFFF6F7FB, 0xFF171F34)
private val muted: Color @Composable get() = noraTone(0xFFB9BCC7, 0xFF4F596D)
private val green: Color @Composable get() = noraTone(0xFF2ED3A1, 0xFF00745A)
private val amber: Color @Composable get() = noraTone(0xFFFFB454, 0xFF854B00)
private val edge: Color @Composable get() = noraTone(0xFF2A2D38, 0xFFCCD4E5)
private val corner = RoundedCornerShape(24.dp)

private enum class NoraLocationTab(val label: String) {
    All("همه"), Favorites("علاقه‌مندی"), Recent("اخیر")
}

private enum class NoraQualityFilter(val label: String) {
    All("همه"), Fast("تا ۱۵۰ms"), Usable("۱۵۱ تا ۳۵۰ms"), Slow("بیش از ۳۵۰ms"),
    NoResponse("بی‌پاسخ"), Unmeasured("سنجش نشده")
}

private enum class NoraTab(val title: String, val iconRes: Int) {
    Home("خانه", R.drawable.nora_tab_home),
    Locations("لوکیشن‌ها", R.drawable.nora_tab_locations),
    Subscription("اشتراک", R.drawable.nora_tab_subscription),
    Settings("تنظیمات", R.drawable.nora_tab_settings)
}

/**
 * The customer only sees locations. The original v2rayNG runtime owns VPN
 * permission, service lifecycle, profile storage and Xray connectivity.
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
    val loading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val updater = remember(context.applicationContext) { NoraUpdater(context.applicationContext) }
    val updateState by updater.state.collectAsStateWithLifecycle()
    DisposableEffect(updater) { onDispose { updater.dispose() } }
    LaunchedEffect(updater) { updater.check() }
    var tab by rememberSaveable { mutableStateOf(NoraTab.Home) }
    var advancedProfilesVisible by rememberSaveable { mutableStateOf(false) }
    val nativeToolsOpen by rememberUpdatedState(advancedProfilesVisible)
    var subscription by remember { mutableStateOf("") }
    var subscriptionImportVisible by remember { mutableStateOf(false) }
    var showSubscriptionConfigs by remember { mutableStateOf(false) }
    var configSearch by remember(appState.selectedGroupId) { mutableStateOf("") }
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
    var activeMonitoring by remember {
        mutableStateOf(smartPreferences.getBoolean("active_monitoring", true))
    }
    var failoverThreshold by remember {
        mutableIntStateOf(smartPreferences.getInt("failure_threshold", 2).coerceIn(2, 4))
    }
    var failoverCooldownMinutes by remember {
        mutableIntStateOf(smartPreferences.getInt("cooldown_minutes", 5).coerceIn(1, 10))
    }
    var networkTransport by remember { mutableStateOf("unknown") }
    var pingTransportAtStart by remember { mutableStateOf("unknown") }
    var networkRevision by remember { mutableIntStateOf(0) }
    var appVisible by remember { mutableStateOf(false) }
    var foregroundWork by remember { mutableStateOf(false) }
    var foregroundScanPending by remember { mutableStateOf(false) }
    var pingPreparing by remember { mutableStateOf(false) }
    val syncingGroups by NoraForegroundSubscriptions.running.collectAsStateWithLifecycle()
    val groupRefreshStatuses by NoraForegroundSubscriptions.groupStatuses.collectAsStateWithLifecycle()
    LaunchedEffect(context) { NoraForegroundSubscriptions.restoreRefreshHistory(context) }
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            importScope.launch {
                val payload = withContext(Dispatchers.IO) {
                    runCatching {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, bounds)
                        }
                        val sample = ((maxOf(bounds.outWidth, bounds.outHeight) + 1599) / 1600).coerceAtLeast(1)
                        val options = BitmapFactory.Options().apply { inSampleSize = sample }
                        val bitmap = context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, options)
                        }
                        bitmap?.let { QRCodeDecoder.syncDecodeQRCode(it).also { _ -> it.recycle() } }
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
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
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
        context.getSharedPreferences("nora_route", android.content.Context.MODE_PRIVATE)
    }
    var selectedCountry by remember {
        mutableStateOf(routePreferences.getString("preferred_country:" + appState.selectedGroupId, null))
    }
    var pinnedRouteGuid by remember(appState.selectedGroupId) { mutableStateOf<String?>(null) }
    var manualRoutePinned by remember(appState.selectedGroupId) { mutableStateOf(false) }
    var countryServerPicker by remember(appState.selectedGroupId) { mutableStateOf<String?>(null) }
    val refreshedRoutes by NoraForegroundSubscriptions.routeReplacements.collectAsStateWithLifecycle()
    LaunchedEffect(refreshedRoutes, appState.selectedGroupId, pinnedRouteGuid) {
        val replacements = refreshedRoutes[appState.selectedGroupId]
        val replacement = pinnedRouteGuid?.let { replacements?.get(it) }
        if (replacement != null) pinnedRouteGuid = replacement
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
                onAction(MainAction.SelectServer(guid))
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
    var routeSnapshot by remember(appState.selectedGroupId) {
        mutableStateOf(Pair(emptyList<NoraNode>(), emptyList<NoraNode>()))
    }
    LaunchedEffect(
        refreshTick, appState.selectedGroupId, networkTransport,
        networkAwareOptimization, smartMode, routeHealthRevision, selectionGoal
    ) {
        val groupId = appState.selectedGroupId
        val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
        routeSnapshot = withContext(Dispatchers.IO) {
            val base = NoraRouteSelector.load(groupId)
            val sorted = if (smartMode) routeHealthHistory.rank(
                groupId, effectiveTransport, base, System.currentTimeMillis(), selectionGoal
            ) else NoraRouteSelector.rank(base)
            sorted to NoraRouteSelector.locationsInOrder(sorted)
        }
    }
    val nodes = routeSnapshot.first
    val subscriptionConfigs = remember(nodes, configSearch, tab, showSubscriptionConfigs) {
        val term = configSearch.trim()
        when {
            tab != NoraTab.Subscription || !showSubscriptionConfigs -> emptyList()
            term.isEmpty() -> nodes
            else -> nodes.filter { node ->
                node.displayName.contains(term, ignoreCase = true) ||
                    node.protocol.contains(term, ignoreCase = true) ||
                    node.countryName.contains(term, ignoreCase = true)
            }
        }
    }
    val ranked = routeSnapshot.first
    val locations = routeSnapshot.second
    fun recordConnectionEvent(type: String) {
        val selectedGuid = mainViewModel.uiState.value.selectedGuid
        val country = ranked.firstOrNull { it.guid == selectedGuid }?.countryCode ?: selectedCountry
        connectionHistory.record(type, country, networkTransport, System.currentTimeMillis())
        connectionHistoryPreferences.edit().putString("history", connectionHistory.serialize()).apply()
        connectionHistoryRevision++
    }
    val routesByCountry = remember(ranked) { ranked.filter { it.launchable }.groupBy { it.countryCode } }
    val favoritePrefs = remember(context) {
        context.getSharedPreferences("nora_location_favorites", android.content.Context.MODE_PRIVATE)
    }
    var favoriteCountries by remember {
        mutableStateOf(favoritePrefs.getStringSet("country_codes", emptySet())?.toSet() ?: emptySet())
    }
    var locationQuery by remember { mutableStateOf("") }
    var locationTab by remember { mutableStateOf(NoraLocationTab.All) }
    var qualityFilter by remember { mutableStateOf(NoraQualityFilter.All) }
    val toggleFavorite: (String) -> Unit = { code ->
        if (!code.startsWith("UNKNOWN:")) {
            val next = if (code in favoriteCountries) favoriteCountries - code
                else favoriteCountries + code
            favoriteCountries = next
            favoritePrefs.edit().putStringSet("country_codes", next.toSet()).apply()
        }
    }
    val visibleLocations = remember(
        locations, locationQuery, favoriteCountries, locationTab, qualityFilter, recentCountries
    ) {
        NoraRouteSelector.searchLocations(
            locations, locationQuery, favoriteCountries,
            locationTab == NoraLocationTab.Favorites, preserveOrder = true
        ).filter { route ->
            val matchesTab = locationTab != NoraLocationTab.Recent ||
                route.countryCode in recentCountries
            val matchesQuality = when (qualityFilter) {
                NoraQualityFilter.All -> true
                NoraQualityFilter.Fast -> route.latencyMs in 1L..150L
                NoraQualityFilter.Usable -> route.latencyMs in 151L..350L
                NoraQualityFilter.Slow -> route.latencyMs > 350L
                NoraQualityFilter.NoResponse -> route.latencyMs < 0L
                NoraQualityFilter.Unmeasured -> route.latencyMs == 0L
            }
            matchesTab && matchesQuality
        }
    }
    val prioritizedLocations = remember(locations, favoriteCountries) {
        NoraRouteSelector.searchLocations(locations, "", favoriteCountries, preserveOrder = true)
    }
    val identity = remember(nodes) { nodes.joinToString("|") { it.guid } }
    val subscriptions = remember(appState.groups) { mainViewModel.getSubscriptions() }
    // Scrolling subscription cards must never decode MMKV lists on the main thread.
    var groupNodeCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(subscriptions, refreshTick) {
        groupNodeCounts = withContext(Dispatchers.IO) {
            subscriptions.associate { group ->
                group.guid to runCatching {
                    MmkvManager.decodeServerList(group.guid).size
                }.getOrDefault(0)
            }
        }
    }
    var usageByGroup by remember { mutableStateOf<Map<String, NoraSubscriptionUsage>>(emptyMap()) }
    var usageRefresh by remember { mutableIntStateOf(0) }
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
    val lifecycleOwner = LocalLifecycleOwner.current
    suspend fun pingAllGroups(showEmpty: Boolean = false) {
        if ((showEmpty && (foregroundWork || foregroundScanPending)) ||
            pingPreparing || mainViewModel.uiState.value.isTesting ||
            NoraForegroundSubscriptions.running.value) return
        pingPreparing = true
        try {
            val hasProfiles = withContext(Dispatchers.IO) { NoraForegroundSubscriptions.hasPingProfiles() }
            // Android only allows the test foreground service to start while visible.
            if (!appVisible || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
            if (!hasProfiles) {
                if (showEmpty) Toast.makeText(context, "کانفیگی برای سنجش وجود ندارد", Toast.LENGTH_SHORT).show()
            } else {
                pingTransportAtStart = networkTransport
                mainViewModel.startNoraGlobalPing()
            }
        } finally {
            pingPreparing = false
        }
    }

    LaunchedEffect(appVisible, foregroundScanPending, advancedProfilesVisible) {
        if (appVisible && foregroundScanPending && !advancedProfilesVisible) {
            pingAllGroups()
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                foregroundScanPending = false
            }
        }
    }

    // Only foreground entry and the explicit Ping action initiate a scan.
    // The throttle is a lifecycle debounce, not a periodic job.
    DisposableEffect(lifecycleOwner, mainViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                appVisible = true
                if (reportDestination != null) importScope.launch {
                    runCatching { NoraBugReports.onForeground(context) }
                }
                if (!foregroundWork && !foregroundScanPending && !nativeToolsOpen &&
                    !mainViewModel.noraPower.state.value.pending && !mainViewModel.noraPermissionPending.value) {
                    foregroundWork = true
                    importScope.launch {
                        try {
                            // Do not replace profile IDs while a previous scan is still writing its results.
                            if (pingPreparing || mainViewModel.uiState.value.isTesting) return@launch
                            val refreshed = NoraForegroundSubscriptions.refresh(context) {
                                mainViewModel.setupGroupTab(forceRefresh = true).join()
                                usageRefresh++
                                refreshTick++
                            }
                            if (refreshed) foregroundScanPending = true
                        } finally {
                            foregroundWork = false
                        }
                    }
                }
            } else if (event == Lifecycle.Event.ON_STOP) {
                appVisible = false
                networkTransport = "unknown"
                pingTransportAtStart = "unknown"
                // A background handover is not observable. Start fresh on return.
                if (context.noraActivity()?.isChangingConfigurations != true) mainViewModel.noraProbe.reset()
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
                pingTransportAtStart = "unknown"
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
        val transport = pingTransportAtStart
        val validProbeContext = !advancedProfilesVisible &&
            transport != "unknown" && transport == networkTransport
        if (!validProbeContext) {
            pingTransportAtStart = "unknown"
            refreshTick++
            return@LaunchedEffect
        }
        val groupNodes = withContext(Dispatchers.IO) {
            val groupIds = if (probe.second.isNotEmpty()) listOf(probe.second)
                else NoraForegroundSubscriptions.pingGroupIds(MmkvManager.decodeSubscriptions())
            groupIds.distinct().mapNotNull { groupId ->
                val loaded = NoraRouteSelector.load(groupId)
                val measured = loaded.mapNotNull { node ->
                    probe.third[node.guid]?.let { node.copy(latencyMs = it) }
                }
                if (measured.isEmpty()) null else groupId to measured
            }
        }
        if (transport != networkTransport || pingTransportAtStart != transport) return@LaunchedEffect
        groupNodes.forEach { (groupId, measured) ->
            routeHealthHistory.recordBatch(
                groupId, transport, measured.associate { it.guid to it.latencyMs },
                System.currentTimeMillis()
            )
        }
        routeHealthPreferences.edit().putString("history", routeHealthHistory.serialize()).apply()
        routeHealthRevision++
        if (probe.second.isNotEmpty() && probe.second != selectedGroup) {
            pingTransportAtStart = "unknown"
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
            if (replacement != null && mainViewModel.beginNoraAutomaticHandoff()) {
                smartEngine.recordAutomaticSwitch(SystemClock.elapsedRealtime())
                recordConnectionEvent("failover")
                if (pinnedRouteGuid != null) pinnedRouteGuid = replacement.guid
                onAction(MainAction.SelectServer(replacement.guid))
                Toast.makeText(context, "مسیر ناموفق بود؛ پایدارترین سرور جایگزین انتخاب شد",
                    Toast.LENGTH_SHORT).show()
            }
        }
        pingTransportAtStart = "unknown"
    }

    // Manual checks never start a full scan, refresh a subscription or force a handoff.
    fun canProbeActive(): Boolean {
        val live = mainViewModel.uiState.value
        return appVisible && live.isRunning && !live.isTesting && !live.selectedGuid.isNullOrBlank() &&
            !powerPending && !mainViewModel.noraPower.state.value.pending &&
            !advancedProfilesVisible && !foregroundWork && !foregroundScanPending &&
            !pingPreparing && !NoraForegroundSubscriptions.running.value &&
            !adShowing && !mainViewModel.noraSessionClock.value.isSwitching &&
            networkTransport != "unknown"
    }
    val probeEnabled = canProbeActive() && !appState.isTesting && !sessionClock.isSwitching
    val probeNow: () -> Unit = {
        if (canProbeActive()) mainViewModel.startNoraActiveProbe(manual = true)
    }

    // The active route is checked every three minutes only while Nora is visible.
    // Android background execution is not bypassed and no hidden polling service is started.
    LaunchedEffect(
        appVisible, appState.isRunning, smartMode, activeMonitoring,
        advancedProfilesVisible, networkTransport
    ) {
        if (!appVisible || !appState.isRunning || !smartMode || !activeMonitoring ||
            advancedProfilesVisible) return@LaunchedEffect
        while (true) {
            delay(180_000L)
            if (canProbeActive()) mainViewModel.testCurrentServerRealPing()
        }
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
        if (!probe.manual || probe.latencyMs > 0L) smartEngine.recordActiveProbe(measured)
        routeHealthHistory.recordBatch(
            groupId, transport, mapOf(activeGuid to probe.latencyMs), System.currentTimeMillis()
        )
        routeHealthPreferences.edit().putString("history", routeHealthHistory.serialize()).apply()
        routeHealthRevision++
        refreshTick++
        if (probe.manual) return@LaunchedEffect
        if (probe.latencyMs < 0L &&
            smartEngine.shouldReportRepeatedFailure(activeGuid, failoverThreshold)) {
            recordBug(NoraConnectionIssue.ACTIVE_ROUTE_PROBE_FAILED)
        }
        if (probe.latencyMs < 0L && smartMode && automaticRecovery && appVisible &&
            !manualRoutePinned && !powerPending && !advancedProfilesVisible && !adShowing &&
            !NoraForegroundSubscriptions.running.value) {
            val candidates = ranked.map { node ->
                if (node.guid == activeGuid) measured else node
            }
            val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
            val quality = routeHealthHistory.qualityMap(
                groupId, effectiveTransport, candidates, System.currentTimeMillis()
            )
            val replacement = smartEngine.failoverCandidate(
                candidates, activeGuid,
                routePreferences.getString("preferred_country:" + groupId, null),
                SystemClock.elapsedRealtime(),
                failureThreshold = failoverThreshold,
                cooldownMs = failoverCooldownMinutes * 60_000L,
                qualityByGuid = quality,
                selectionGoal = selectionGoal
            )
            if (replacement != null && mainViewModel.beginNoraAutomaticHandoff()) {
                smartEngine.recordAutomaticSwitch(SystemClock.elapsedRealtime())
                recordConnectionEvent("failover")
                if (pinnedRouteGuid != null) pinnedRouteGuid = replacement.guid
                onAction(MainAction.SelectServer(replacement.guid))
                Toast.makeText(context, "در حال بررسی اتصال به سرور جایگزین",
                    Toast.LENGTH_SHORT).show()
            }
        }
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
    val connectionPhase = if (sessionClock.isSwitching) {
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
    val diagnosticPing = if (appState.isRunning) connectedPing?.latencyMs else completedProbe
        ?.takeIf { it.second.isEmpty() || it.second == appState.selectedGroupId }
        ?.third?.get(displayedRoute?.guid)
    val widgetPing = connectedPing?.latencyMs
    LaunchedEffect(appState.isRunning, displayedRoute?.guid, widgetPing) {
        NoraWidgetSnapshot.publish(
            context, appState.isRunning, displayedRoute?.displayName.orEmpty(), widgetPing
        )
    }
    val countryTitle = displayedRoute?.let { it.flag + "  " + it.countryName }
        ?: if (appState.isRunning) "مسیر متصل نامشخص" else "هنوز اشتراکی ندارید"
    fun chooseRoute(route: NoraNode?, country: String?, manualServer: Boolean = false) {
        if (route != null && !powerPending && !NoraForegroundSubscriptions.running.value &&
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
            routePreferences.edit().apply {
                val preferenceKey = "preferred_country:" + appState.selectedGroupId
                if (country == null) remove(preferenceKey)
                else putString(preferenceKey, country)
            }.apply()
            // This goes through MainActivity.setSelectServer -> ViewModel/MMKV.
            // The activity restarts the native service if already running.
            selectActualServer(route.guid)
            tab = NoraTab.Home
        }
    }
    val brand = remember(context) {
        context.getSharedPreferences("nora_brand", android.content.Context.MODE_PRIVATE)
            .getString("seller", "").orEmpty()
    }
    // Use the user's actual cyan circuit-N brand art, not the old orange placeholder vector.
    val originalLogo = painterResource(R.drawable.nora_brand)

    val startOrStop: () -> Unit = {
        if (!powerPending && !adShowing && !groupSwitchBusy &&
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
                        withTimeoutOrNull(1_500L) { NoraForegroundSubscriptions.running.first { !it } }
                        val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
                        val routes = withContext(Dispatchers.IO) {
                            val base = NoraRouteSelector.load(groupId, launchableOnly = true)
                            if (smartMode) routeHealthHistory.rank(
                                groupId, effectiveTransport, base, System.currentTimeMillis(), selectionGoal
                            ) else NoraRouteSelector.rank(base)
                        }
                        val latest = mainViewModel.uiState.value
                        if (latest.isRunning || latest.selectedGroupId != groupId) return@launch
                        val route = (if (smartMode)
                            NoraRouteSelector.forConnectionInOrder(routes, country, pinnedGuid)
                        else NoraRouteSelector.forConnection(routes, country, pinnedGuid))
                            ?: pinnedGuid?.let { old ->
                                NoraForegroundSubscriptions.routeReplacements.value[groupId]
                                    ?.get(old)?.let { replacement ->
                                        if (smartMode) NoraRouteSelector.forConnectionInOrder(routes, country, replacement)
                                        else NoraRouteSelector.forConnection(routes, country, replacement)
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
            !NoraForegroundSubscriptions.running.value && !foregroundWork && !foregroundScanPending && !pingPreparing &&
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
    val noraColors = (if (isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = if (dynamicTheme && android.os.Build.VERSION.SDK_INT >= 31) systemColors.primary else cyan,
        onPrimary = if (dynamicTheme && android.os.Build.VERSION.SDK_INT >= 31) systemColors.onPrimary else
            noraTone(0xFF0B2049, 0xFFFFFFFF),
        secondary = blue, background = ink, surface = surface, surfaceVariant = surface2,
        onSurface = light, onSurfaceVariant = muted, onBackground = light, outlineVariant = edge,
        surfaceContainer = surface2
    )
    MaterialTheme(colorScheme = noraColors) {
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
                            tab = NoraTab.Settings
                        } else {
                            onNavigate(destination)
                        }
                    },
                    onBack = { advancedProfilesVisible = false; refreshTick++ },
                    onNativeAction = { action ->
                        if (action is MainAction.SelectServer &&
                            action.guid != mainViewModel.uiState.value.selectedGuid) {
                            pinnedRouteGuid = action.guid
                            manualRoutePinned = true
                            selectedCountry = null
                            routePreferences.edit().remove(
                                "preferred_country:" + mainViewModel.uiState.value.selectedGroupId
                            ).apply()
                            smartEngine.recordManualChoice(SystemClock.elapsedRealtime())
                        }
                    }
                )
                return@CompositionLocalProvider
            }
            if (showReportConsent && reportDestination != null && !adShowing && !showDiagnostics &&
                !powerPending && !permissionPending) {
                AlertDialog(
                    onDismissRequest = { if (!saveReportConsentBusy) setReportConsent(false) },
                    containerColor = surface,
                    title = { Text("ارسال گزارش", color = light) },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("با فعال‌سازی، نوع و تعداد خطاها، نسخهٔ نوراپروکسی و نسخهٔ اندروید به " +
                                reportDestination.host + " ارسال می‌شود. گزارش خطا با هر شبکهٔ متصل، از جمله Wi-Fi و دیتای موبایل، ارسال می‌شود.",
                                color = light)
                            Text("همچنین در اولین بازشدن برنامه در هر روز UTC، یک رسید تصادفی همان روز برای شمارش فعال‌ها ارسال می‌شود؛ این رسید نیز با هر شبکهٔ متصل، از جمله Wi-Fi و دیتای موبایل، ارسال می‌شود و کد آن هر روز عوض می‌شود.",
                                color = light)
                            Text("لینک اشتراک، کانفیگ، ترافیک و شناسهٔ پایدار دستگاه ارسال نمی‌شود. رد کردن روی استفاده از برنامه اثری ندارد. هر وقت بخواهی خاموشش کن؛ صف گزارش خطا پاک می‌شود و شمارش‌های بعدی متوقف می‌شوند.",
                                color = muted)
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
                        diagnosticCause, connectionPhase, diagnosticPing,
                        snapshot, power.unconfirmedTarget
                    ),
                    guidance = diagnosticCause?.guidance ?: if (appState.isRunning && diagnosticPing == null)
                        "سرویس روشن است. برای بررسی پاسخ مسیر، گزینهٔ سنجش را بزنید." else null,
                    active = appState.isRunning,
                    probe = activeProbe,
                    probeEnabled = probeEnabled,
                    onProbe = probeNow,
                    onDismiss = { showDiagnostics = false }
                )
            }
            countryServerPicker?.let { countryCode ->
                NoraCountryServersDialog(
                    options = routesByCountry[countryCode].orEmpty(),
                    selectedGuid = pinnedRouteGuid ?: appState.selectedGuid,
                    canChoose = !syncingGroups && !powerPending && !sessionClock.isSwitching,
                    onDismiss = { countryServerPicker = null },
                    onChoose = { route ->
                        chooseRoute(route, countryCode, manualServer = true)
                        countryServerPicker = null
                    }
                )
            }
            Scaffold(
                containerColor = ink,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NoraBottomBar(
                        active = tab,
                        onSelect = { tab = it },
                        modifier = Modifier.background(surface).navigationBarsPadding()
                    )
                }
            ) { inner ->
                if (tab == NoraTab.Home) {
                    NoraHomeContent(
                        modifier = Modifier.fillMaxSize().padding(inner),
                        logo = originalLogo,
                        seller = brand,
                        connected = appState.isRunning,
                        sessionStartedAtMs = sessionClock.startedAtMs,
                        phase = connectionPhase,
                        diagnosticIssue = diagnosticCause,
                        onOpenDiagnostics = { showDiagnostics = true },
                        waiting = powerPending || adShowing,
                        canConnect = preferredRoute != null,
                        selectedCountryName = displayedRoute?.countryName ?:
                            (when {
                                appState.isRunning -> "مسیر فعلی نامشخص"
                                pinnedRouteGuid != null -> "سرور را دوباره انتخاب کنید"
                                else -> "بدون لوکیشن"
                            }),
                        locationFlag = displayedRoute?.flag ?: "🌐",
                        locationServerName = displayedRoute?.displayName.orEmpty(),
                        locationPing = if (appState.isRunning) widgetPing else displayedRoute?.latencyMs,
                        probe = activeProbe,
                        probeEnabled = probeEnabled,
                        onProbe = probeNow,
                        permissionPending = permissionPending,
                        rechecking = power.checks > 0,
                        unconfirmedStop = power.unconfirmedTarget == false,
                        usage = usageByGroup[appState.selectedGroupId],
                        usageAlert = NoraSubscriptionAlerts.highest(usageByGroup[appState.selectedGroupId]),
                        testing = appState.isTesting,
                        hasUpdate = updateState.available,
                        onToggle = startOrStop,
                        onChooseLocation = { tab = NoraTab.Locations },
                        onOpenUpdate = { tab = NoraTab.Settings },
                        onOpenSettings = { tab = NoraTab.Settings },
                        onOpenSubscription = { tab = NoraTab.Subscription }
                    )
                } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize()
                        .background(Brush.verticalGradient(listOf(ink, noraTone(0xFF12192B, 0xFFE8EFFC), ink)))
                        .padding(inner)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item { NoraHeader(originalLogo, brand, appState.isRunning, connectionPhase) }
                    when (tab) {
                        NoraTab.Home -> Unit
                        NoraTab.Locations -> {
                            item {
                                NoraSection("لوکیشن‌ها", "خودکار یا انتخاب دستی کشور")
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = locationQuery,
                                    onValueChange = { locationQuery = it.take(80) },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("جست‌وجوی کشور یا شهر", fontSize = 13.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(surface2)
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    NoraLocationTab.entries.forEach { filter ->
                                        Box(
                                            modifier = Modifier.weight(1f)
                                                .clip(RoundedCornerShape(13.dp))
                                                .background(if (locationTab == filter) cyan
                                                    else Color.Transparent)
                                                .selectable(
                                                    selected = locationTab == filter,
                                                    role = Role.Tab,
                                                    onClick = { locationTab = filter }
                                                )
                                                .heightIn(min = 48.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(filter.label,
                                                color = if (locationTab == filter) Color.White else muted,
                                                fontWeight = if (locationTab == filter)
                                                    FontWeight.Bold else FontWeight.Medium,
                                                fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                var showQualityFilters by remember { mutableStateOf(false) }
                                val measured = remember(nodes) { nodes.count { it.latencyMs > 0L } }
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                        .background(surface).padding(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            Modifier.weight(1f).heightIn(min = 48.dp)
                                                .clickable(role = Role.Button) {
                                                    showQualityFilters = !showQualityFilters
                                                }.padding(vertical = 7.dp),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text("کیفیت زنده سرورها", color = light,
                                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                when {
                                                    syncingGroups -> "در حال به‌روزرسانی اشتراک‌ها"
                                                    appState.isTesting -> "در حال سنجش؛ نمایش آخرین نتیجه"
                                                    qualityFilter != NoraQualityFilter.All -> "فیلتر: " + qualityFilter.label
                                                    else -> persianNumber(measured.toString()) + " مسیر با پینگ موفق در این گروه"
                                                },
                                                color = muted, fontSize = 11.sp
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { importScope.launch { pingAllGroups(showEmpty = true) } },
                                            enabled = !appState.isTesting && !foregroundWork && !foregroundScanPending &&
                                                !pingPreparing && !syncingGroups,
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp)
                                        ) {
                                            Text("پینگ", fontSize = 12.sp)
                                        }
                                    }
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
                                    if (showQualityFilters) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            items(NoraQualityFilter.entries.toList()) { option ->
                                                Box(
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                                                        .selectable(
                                                            selected = qualityFilter == option,
                                                            role = Role.RadioButton,
                                                            onClick = { qualityFilter = option }
                                                        ).padding(horizontal = 9.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(option.label, color = if (qualityFilter == option)
                                                        light else muted, fontSize = 11.sp,
                                                        fontWeight = if (qualityFilter == option)
                                                            FontWeight.Bold else FontWeight.Medium)
                                                }
                                            }
                                        }
                                    }
                                }
                                Text(persianNumber(visibleLocations.size.toString()) +
                                    " لوکیشن", color = muted, fontSize = 11.sp)
                                Spacer(Modifier.height(8.dp))
                                if (locationTab == NoraLocationTab.All &&
                                    qualityFilter == NoraQualityFilter.All &&
                                    locationQuery.isBlank()) {
                                    NoraLocationCard("🌐", "انتخاب خودکار", "اولویت با سرورهایی است که پینگ موفق دارند",
                                        null, selectedCountry == null && pinnedRouteGuid == null && ranked.isNotEmpty(), compact = true) {
                                        chooseRoute(
                                            if (smartMode) NoraRouteSelector.bestInOrder(ranked, null)
                                            else NoraRouteSelector.bestForCountry(ranked, null), null
                                        )
                                    }
                                }
                            }
                            if (visibleLocations.isEmpty()) {
                                item {
                                    Text(if (locationTab == NoraLocationTab.Favorites && favoriteCountries.isEmpty())
                                            "برای افزودن کشور به علاقه‌مندی‌ها، روی ستاره کنار آن بزنید."
                                        else if (locationTab == NoraLocationTab.Recent && recentCountries.isEmpty())
                                            "هنوز لوکیشن قبلی ثبت نشده است."
                                        else "لوکیشنی مطابق فیلتر پیدا نشد.",
                                        color = muted, fontSize = 12.sp)
                                }
                            }
                            items(visibleLocations,
                                key = { it.countryCode },
                                contentType = { "location" }) { country ->
                                val alternatives = routesByCountry[country.countryCode].orEmpty()
                                val label = country.displayName.ifBlank { "سرور بدون نام" }
                                val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
                                val quality = routeHealthHistory.quality(
                                    appState.selectedGroupId, effectiveTransport, country.guid,
                                    System.currentTimeMillis()
                                )
                                val measuredLabel = if (quality?.isReliable == true) {
                                    "کیفیت ${persianNumber(quality.score.toString())}/۱۰۰ · میانه " +
                                        (quality.medianLatencyMs?.let { persianNumber(it.toString()) + "ms" } ?: "—") +
                                        " · افت ${persianNumber(quality.packetLossPercent.toString())}٪ · نوسان " +
                                        (quality.jitterMs?.let { persianNumber(it.toString()) + "ms" } ?: "نامشخص")
                                } else when {
                                    country.latencyMs > 0L -> "کمترین پینگ"
                                    country.latencyMs < 0L -> "بی‌پاسخ"
                                    appState.isTesting -> "در انتظار سنجش"
                                    else -> "سنجش نشده"
                                }
                                Column {
                                    NoraLocationCard(country.flag, country.countryName,
                                        "$label · $measuredLabel", country.latencyMs,
                                        selectedCountry == country.countryCode, compact = true,
                                        onFavorite = if (country.countryCode.startsWith("UNKNOWN:")) null
                                            else { { toggleFavorite(country.countryCode) } },
                                        favorite = country.countryCode in favoriteCountries) {
                                        chooseRoute(country, country.countryCode)
                                    }
                                    if (alternatives.size > 1) {
                                        TextButton(onClick = { countryServerPicker = country.countryCode },
                                            enabled = !syncingGroups && !powerPending && !sessionClock.isSwitching) {
                                            Text("همهٔ سرورها (" + persianNumber(alternatives.size.toString()) + ")",
                                                color = light, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                        NoraTab.Subscription -> {
                            val activeGroup = subscriptions.firstOrNull { it.guid == appState.selectedGroupId }
                            val canImport = !loading && !groupBusy && !syncingGroups && !sessionClock.isSwitching
                            item {
                                NoraSubscriptionToolbar(
                                    showingConfigs = showSubscriptionConfigs,
                                    canImport = canImport,
                                    onShowConfigs = { showSubscriptionConfigs = it },
                                    onAdd = { subscriptionImportVisible = true }
                                )
                            }
                            item {
                                TextButton(onClick = openAdvancedProfiles) {
                                    Text("مدیریت پیشرفتهٔ پروفایل‌ها", color = light)
                                }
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
                                if (subscriptions.isEmpty()) {
                                    item { NoraSubscriptionEmpty("هنوز اشتراکی اضافه نشده", "با «افزودن»، لینک یا کانفیگ را وارد کنید.") }
                                }
                                items(subscriptions,
                                    key = { "group-" + it.guid },
                                    contentType = { "subscription" }) { group ->
                                    NoraSubscriptionGroupCard(
                                        name = when (group.subscription.remarks.trim().lowercase()) {
                                            "default" -> "کانفیگ‌های شخصی"
                                            "import sub" -> "اشتراک واردشده"
                                            else -> group.subscription.remarks.ifBlank { "اشتراک بدون نام" }
                                        },
                                        numberOfNodes = groupNodeCounts[group.guid] ?: 0,
                                        active = group.guid == appState.selectedGroupId,
                                        usage = usageByGroup[group.guid],
                                        remote = group.subscription.url.isNotBlank(),
                                        subscriptionEnabled = group.subscription.enabled,
                                        refreshStatus = groupRefreshStatuses[group.guid] ?: NoraGroupRefreshStatus(),
                                        canSelect = !groupSwitchBusy && !powerPending && !sessionClock.isSwitching,
                                        canRefresh = !loading && !syncingGroups && !pingPreparing &&
                                            !appState.isTesting && !foregroundWork && !foregroundScanPending &&
                                            !sessionClock.isSwitching && group.subscription.enabled &&
                                            group.subscription.url.isNotBlank(),
                                        onRefresh = {
                                            importScope.launch {
                                                if (!pingPreparing && !foregroundWork && !foregroundScanPending &&
                                                    !mainViewModel.uiState.value.isTesting) {
                                                    NoraForegroundSubscriptions.refreshGroup(context, group.guid) {
                                                        mainViewModel.setupGroupTab(forceRefresh = true).join()
                                                        usageRefresh++
                                                        refreshTick++
                                                    }
                                                }
                                            }
                                        },
                                        onEdit = {
                                            if (!mainViewModel.noraSessionClock.value.isSwitching) {
                                                editingGroup = group
                                                editorVisible = true
                                            }
                                        },
                                        onDelete = {
                                            if (mainViewModel.uiState.value.isRunning || mainViewModel.noraSessionClock.value.isSwitching) {
                                                Toast.makeText(context, "ابتدا VPN را قطع کنید", Toast.LENGTH_LONG).show()
                                            } else deletingGroup = group
                                        },
                                        onSelect = {
                                            if (!groupSwitchBusy && !powerPending && !mainViewModel.noraSessionClock.value.isSwitching) {
                                                groupSwitchBusy = true
                                                importScope.launch {
                                                    try {
                                                        val savedCountry = routePreferences.getString(
                                                            "preferred_country:" + group.guid, null
                                                        )
                                                        val effectiveTransport = if (networkAwareOptimization) networkTransport else "all"
                                                        val routes = withContext(Dispatchers.IO) {
                                                            val base = NoraRouteSelector.load(group.guid)
                                                            if (smartMode) routeHealthHistory.rank(
                                                                group.guid, effectiveTransport, base,
                                                                System.currentTimeMillis(), selectionGoal
                                                            ) else NoraRouteSelector.rank(base)
                                                        }
                                                        if (routes.isEmpty() && mainViewModel.uiState.value.isRunning) {
                                                            Toast.makeText(context,
                                                                "برای انتخاب گروه بدون سرور ابتدا اتصال را قطع کنید",
                                                                Toast.LENGTH_LONG).show()
                                                        } else {
                                                            smartEngine.recordManualChoice(SystemClock.elapsedRealtime())
                                                            selectedCountry = savedCountry
                                                            onAction(MainAction.SelectGroup(group.guid))
                                                            val selected = (if (smartMode)
                                                                NoraRouteSelector.bestInOrder(routes, savedCountry)
                                                                else NoraRouteSelector.locations(routes).firstOrNull {
                                                                    it.countryCode == savedCountry
                                                                }) ?: routes.firstOrNull { it.latencyMs > 0 } ?: routes.firstOrNull()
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
                                            activeGroup?.subscription?.remarks
                                                ?.take(64)?.ifBlank { "گروه انتخاب‌شده" } ?: "کانفیگ‌های گروه فعال",
                                            color = light, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                                        )
                                        Text(persianNumber(nodes.size.toString()) + " کانفیگ", color = muted, fontSize = 12.sp)
                                    }
                                }
                                if (nodes.size >= 6 || configSearch.isNotEmpty()) item {
                                    OutlinedTextField(
                                        value = configSearch,
                                        onValueChange = { configSearch = it.take(80) },
                                        placeholder = { Text("جست‌وجوی نام، کشور یا پروتکل", fontSize = 13.sp) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(13.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (subscriptionConfigs.isEmpty() && !loading && !groupSwitchBusy) item {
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
                            item { NoraSection("تنظیمات", "") }
                            if (reportDestination != null) {
                                item {
                                    val enabled = reportConsent?.enabled == true
                                    Card(colors = CardDefaults.cardColors(containerColor = surface)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                            Text("ارسال گزارش", color = light, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                if (enabled) "فعال · گزارش خطا و شمارش روزانه"
                                                else "خاموش · بدون ارسال",
                                                color = muted, fontSize = 12.sp
                                            )
                                            Text(
                                                "گزارش خطا و رسید شمارش روزانه با هر شبکهٔ متصل، از جمله Wi-Fi و دیتای موبایل ارسال می‌شوند.",
                                                color = muted, fontSize = 12.sp
                                            )
                                            TextButton(
                                                onClick = {
                                                    if (enabled) setReportConsent(false)
                                                    else showReportConsent = true
                                                },
                                                enabled = !saveReportConsentBusy
                                            ) {
                                                Text(if (enabled) "خاموش کن" else "شرایط ارسال را ببین", color = cyan)
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                NoraAdvancedHub(
                                    onNavigate = onNavigate,
                                    onOpenProfiles = openAdvancedProfiles
                                )
                            }
                            item {
                                OutlinedButton(onClick = { showDiagnostics = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text("عیب‌یابی اتصال", color = light)
                                }
                            }
                            item {
                                Card(shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = surface)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("محافظت در برابر نشت ترافیک", color = light,
                                            fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "برای فعال‌کردن Kill Switch، در تنظیمات Android، NoraProxy را روی Always-on VPN بگذارید و گزینهٔ Block connections without VPN را روشن کنید. این قفل را خود Android اعمال می‌کند؛ با قطع تونل، اینترنت مسدود می‌شود.",
                                            color = muted, fontSize = 12.sp
                                        )
                                        TextButton(onClick = {
                                            runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                                                .onFailure {
                                                    Toast.makeText(context, "تنظیمات VPN در این دستگاه در دسترس نیست", Toast.LENGTH_LONG).show()
                                                }
                                        }) { Text("باز کردن تنظیمات VPN اندروید", color = cyan) }
                                    }
                                }
                            }
                            item {
                                Card(shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = surface)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("آزمون نشت DNS، IPv6 و WebRTC", color = light,
                                            fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "این آزمون در مرورگر و روی سرویس خارجی ipleak.net اجرا می‌شود؛ آن سرویس IP خروجی و DNS resolver قابل مشاهده را دریافت می‌کند. ابتدا VPN را وصل کنید و مطمئن شوید مرورگر از VPN عبور می‌کند.",
                                            color = muted, fontSize = 12.sp
                                        )
                                        TextButton(onClick = {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ipleak.net")))
                                            }.onFailure {
                                                Toast.makeText(context, "مرورگری برای اجرای آزمون پیدا نشد", Toast.LENGTH_LONG).show()
                                            }
                                        }) { Text("اجرای آزمون در مرورگر", color = cyan) }
                                    }
                                }
                            }
                            item {
                                Card(shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = surface)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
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
                                        Text(
                                            "IMEI، Android ID یا شناسهٔ سخت‌افزاری ارسال نمی‌شود. ارائه‌دهنده می‌تواند این شناسه را برای محدودیت تعداد دستگاه استفاده کند.",
                                            color = muted, fontSize = 11.sp
                                        )
                                        TextButton(
                                            onClick = {
                                                val saved = NoraSubscriptionIdentity.reset()
                                                Toast.makeText(
                                                    context,
                                                    if (saved) "شناسه‌های اشتراک بازنشانی شدند؛ از به‌روزرسانی بعدی اعمال می‌شوند"
                                                    else "بازنشانی شناسه‌ها انجام نشد",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            },
                                            enabled = sendSubscriptionHwid
                                        ) { Text("بازنشانی شناسه‌ها", color = cyan) }
                                        Text(
                                            "User-Agent و سرآیندهای سفارشی هر اشتراک از مدیریت پیشرفتهٔ پروفایل‌ها قابل تنظیم‌اند.",
                                            color = muted, fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                            item {
                                Card(shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = surface)) {
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                        NoraSettingsToggleRow(
                                            "اتصال هوشمند", "انتخاب مسیر با توجه به پینگ و شبکه", smartMode,
                                            onChange = {
                                                smartMode = it
                                                smartPreferences.edit().putBoolean("smart_mode", it).apply()
                                            }
                                        )
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(edge))
                                        NoraSettingsToggleRow(
                                            "بازیابی خودکار", "جابه‌جایی پس از ${persianNumber(failoverThreshold.toString())} سنجش ناموفق",
                                            automaticRecovery, enabled = smartMode,
                                            onChange = {
                                                automaticRecovery = it
                                                smartPreferences.edit().putBoolean("auto_recovery", it).apply()
                                            }
                                        )
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(edge))
                                        NoraSettingsToggleRow(
                                            "پروفایل مستقل برای شبکه",
                                            "سابقهٔ جداگانه برای Wi-Fi، دیتای موبایل و Ethernet",
                                            networkAwareOptimization, enabled = smartMode,
                                            onChange = {
                                                networkAwareOptimization = it
                                                smartPreferences.edit().putBoolean("network_aware", it).apply()
                                                refreshTick++
                                            }
                                        )
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(edge))
                                        NoraSettingsToggleRow(
                                            "پایش فعال مسیر",
                                            "هر ۳ دقیقه فقط هنگام باز بودن نورا و اتصال، یک سنجش واقعی انجام می‌شود",
                                            activeMonitoring, enabled = smartMode,
                                            onChange = {
                                                activeMonitoring = it
                                                smartPreferences.edit().putBoolean("active_monitoring", it).apply()
                                            }
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Text("هدف انتخاب خودکار", color = muted, fontSize = 11.sp)
                                            NoraSelectionGoal.entries.chunked(3).forEach { goals ->
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    goals.forEach { goal ->
                                                        Box(
                                                            Modifier.weight(1f)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .background(if (selectionGoal == goal) cyan.copy(alpha = .18f) else surface2)
                                                                .selectable(
                                                                    selected = selectionGoal == goal,
                                                                    enabled = smartMode,
                                                                    role = Role.RadioButton,
                                                                    onClick = {
                                                                        selectionGoal = goal
                                                                        smartPreferences.edit().putString("selection_goal", goal.name).apply()
                                                                        refreshTick++
                                                                    }
                                                                )
                                                                .heightIn(min = 38.dp)
                                                                .padding(horizontal = 5.dp, vertical = 8.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Text(goal.title,
                                                                color = if (selectionGoal == goal) cyan else muted,
                                                                fontSize = 11.sp, maxLines = 1,
                                                                textAlign = TextAlign.Center)
                                                        }
                                                    }
                                                    repeat(3 - goals.size) { Spacer(Modifier.weight(1f)) }
                                                }
                                            }
                                            Text(selectionGoal.description, color = muted, fontSize = 10.sp)
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                "تعداد شکست لازم: ${persianNumber(failoverThreshold.toString())}",
                                                color = muted, fontSize = 11.sp
                                            )
                                            Slider(
                                                value = failoverThreshold.toFloat(),
                                                onValueChange = {
                                                    failoverThreshold = it.roundToInt().coerceIn(2, 4)
                                                    smartPreferences.edit().putInt("failure_threshold", failoverThreshold).apply()
                                                },
                                                valueRange = 2f..4f, steps = 1,
                                                enabled = smartMode && automaticRecovery
                                            )
                                            Text(
                                                "فاصلهٔ محافظت پس از تغییر مسیر: ${persianNumber(failoverCooldownMinutes.toString())} دقیقه",
                                                color = muted, fontSize = 11.sp
                                            )
                                            Slider(
                                                value = failoverCooldownMinutes.toFloat(),
                                                onValueChange = {
                                                    failoverCooldownMinutes = it.roundToInt().coerceIn(1, 10)
                                                    smartPreferences.edit().putInt("cooldown_minutes", failoverCooldownMinutes).apply()
                                                },
                                                valueRange = 1f..10f, steps = 8,
                                                enabled = smartMode && automaticRecovery
                                            )
                                        }
                                        Text(
                                            "شبکهٔ فعال: " + when (networkTransport) {
                                                "wifi" -> "Wi-Fi"
                                                "cellular" -> "دیتای موبایل"
                                                "ethernet" -> "Ethernet"
                                                else -> "در حال شناسایی"
                                            } + " · ${persianNumber(routeHealthHistory.sampledRouteCount().toString())} مسیر در تاریخچه",
                                            color = muted, fontSize = 10.sp
                                        )
                                        TextButton(
                                            onClick = {
                                                routeHealthHistory.clear()
                                                routeHealthPreferences.edit().remove("history").apply()
                                                routeHealthRevision++
                                                refreshTick++
                                                Toast.makeText(context, "تاریخچهٔ کیفیت پاک شد", Toast.LENGTH_SHORT).show()
                                            },
                                            enabled = routeHealthHistory.sampledRouteCount() > 0
                                        ) {
                                            Text("پاک‌کردن تاریخچهٔ کیفیت", color = muted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            item {
                                val recentConnectionEvents = remember(connectionHistoryRevision) {
                                    connectionHistory.latest(6)
                                }
                                Card(shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = surface)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("تاریخچهٔ اتصال و کیفیت شبکه", color = light,
                                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        if (recentConnectionEvents.isEmpty()) {
                                            Text("هنوز رویدادی ثبت نشده است.", color = muted, fontSize = 11.sp)
                                        } else {
                                            recentConnectionEvents.forEach { event ->
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(NoraConnectionHistory.displayLabel(event),
                                                        color = light, fontSize = 11.sp)
                                                    Text(noraLocalDateTime(event.atMillis),
                                                        color = muted, fontSize = 10.sp)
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
                            item {
                                Card(shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = surface)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text("به‌روزرسانی برنامه", color = light, fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold)
                                                Text("نسخه " + com.v2ray.ang.BuildConfig.VERSION_NAME,
                                                    color = muted, fontSize = 11.sp)
                                            }
                                            OutlinedButton(onClick = {
                                                if (updateState.downloaded) updater.install()
                                                else if (updateState.available) updater.download()
                                                else updater.check()
                                            }, enabled = !updateState.busy,
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp)) {
                                                Text(if (updateState.downloaded) "نصب"
                                                    else if (updateState.available) "دانلود"
                                                    else "بررسی", fontSize = 12.sp)
                                            }
                                        }
                                        if (updateState.message.isNotBlank()) {
                                            Text(updateState.message, color = muted, fontSize = 11.sp)
                                        }
                                        if (updateState.busy) {
                                            Text("دریافت: " + updateState.progress + "٪", color = light, fontSize = 11.sp)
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
                    val input = raw.trim()
                    when (val parsed = NoraImportRouter.classify(input)) {
                        is NoraImportPayload.Invalid ->
                            Toast.makeText(context, parsed.reason, Toast.LENGTH_LONG).show()
                        else -> {
                            onAction(MainAction.ImportBatchConfig(input))
                            subscription = ""
                            subscriptionImportVisible = false
                        }
                    }
                }
                NoraSubscriptionImportDialog(
                    text = subscription,
                    onTextChange = { subscription = it.take(65536) },
                    onImport = { importText(subscription) },
                    onPaste = {
                        val clip = context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
                        val value = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
                        if (value.isNullOrBlank()) {
                            Toast.makeText(context, "متنی برای واردکردن در کلیپ‌بورد نیست", Toast.LENGTH_SHORT).show()
                        } else importText(value)
                    },
                    onScan = {
                        subscriptionImportVisible = false
                        onAction(MainAction.ImportQRcode)
                    },
                    onImage = {
                        subscriptionImportVisible = false
                        galleryPicker.launch("image/*")
                    },
                    onFile = {
                        subscriptionImportVisible = false
                        configFilePicker.launch("*/*")
                    },
                    onDismiss = { subscriptionImportVisible = false },
                    busy = loading || groupBusy || syncingGroups
                )
            }
            configDetails?.let { node ->
                NoraSubscriptionConfigDialog(
                    node = node,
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
                                val groupId = withContext(Dispatchers.IO) {
                                    NoraGroupRepository.save(editingGroup, name)
                                }
                                editorVisible = false
                                mainViewModel.setupGroupTab(forceRefresh = true).join()
                                if (!appState.isRunning) {
                                    onAction(MainAction.SelectGroup(groupId))
                                }
                                refreshTick++
                                Toast.makeText(context,
                                    if (appState.isRunning) "گروه ذخیره شد؛ برای انتخاب آن ابتدا VPN را قطع کنید"
                                    else "گروه ذخیره و انتخاب شد",
                                    Toast.LENGTH_SHORT).show()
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
                    name = target.subscription.remarks,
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


/**
 * Home is deliberately a fixed-height, non-scrollable screen.
 * The connection control scales to the available device viewport, while all
 * secondary metrics and network diagnostics live under Locations.
 */
@Composable
private fun NoraHomeContent(
    modifier: Modifier = Modifier,
    logo: Painter,
    seller: String,
    connected: Boolean,
    sessionStartedAtMs: Long?,
    phase: NoraConnectionPhase,
    diagnosticIssue: NoraConnectionIssue?,
    onOpenDiagnostics: () -> Unit,
    waiting: Boolean,
    canConnect: Boolean,
    selectedCountryName: String,
    locationFlag: String,
    locationServerName: String,
    locationPing: Long?,
    probe: NoraProbeState,
    probeEnabled: Boolean,
    onProbe: () -> Unit,
    permissionPending: Boolean,
    rechecking: Boolean,
    unconfirmedStop: Boolean,
    usage: NoraSubscriptionUsage?,
    usageAlert: NoraSubscriptionAlert?,
    testing: Boolean,
    hasUpdate: Boolean,
    onToggle: () -> Unit,
    onChooseLocation: () -> Unit,
    onOpenUpdate: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSubscription: () -> Unit
) {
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
    BoxWithConstraints(
        modifier = modifier
            .background(Brush.verticalGradient(listOf(ink, noraTone(0xFF0E1020, 0xFFEEF2FC), ink)))
            .padding(horizontal = 17.dp)
    ) {
        val compact = maxHeight < 650.dp
        val tiny = maxHeight < 535.dp
        val gap = if (tiny) 7.dp else if (compact) 10.dp else 13.dp
        // The old weight(1f) hero expanded to consume the whole free height,
        // creating a giant gap between the header and the power control.
        // A content-height layout keeps the brand and controls together.
        // Vertical scrolling is only needed on small screens / large font sizes.
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = if (tiny) 3.dp else 8.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(painter = logo, contentDescription = "NoraProxy",
                    modifier = Modifier.size(39.dp).clip(RoundedCornerShape(13.dp)))
                Column(Modifier.weight(1f)) {
                    Text("NoraProxy", fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold, color = light, maxLines = 1)
                    Text(if (seller.isBlank()) "اتصال هوشمند" else seller,
                        color = muted, fontSize = 10.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (hasUpdate) {
                    Text("آپدیت", color = cyan, fontSize = 11.sp,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenUpdate)
                            .padding(horizontal = 9.dp, vertical = 8.dp))
                }
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(15.dp))
                        .background(surface).border(1.dp, edge, RoundedCornerShape(15.dp))
                        .clickable(onClick = onOpenSubscription),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painter = painterResource(R.drawable.nora_tab_subscription),
                        contentDescription = "اشتراک‌ها",
                        tint = light, modifier = Modifier.size(21.dp))
                }
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(15.dp))
                        .background(surface).border(1.dp, edge, RoundedCornerShape(15.dp))
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painter = painterResource(R.drawable.nora_tab_settings),
                        contentDescription = "تنظیمات",
                        tint = light, modifier = Modifier.size(21.dp))
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (tiny) 5.dp else 8.dp)
            ) {
                Text(
                    when {
                        unconfirmedStop -> "قطع اتصال تأیید نشد"
                        permissionPending -> "در انتظار مجوز اندروید"
                        phase.isBusy -> phase.statusLabel
                        connected -> "سرویس VPN روشن است"
                        else -> phase.statusLabel
                    },
                    color = when {
                        unconfirmedStop || phase == NoraConnectionPhase.FAILED -> amber
                        phase.isBusy -> cyan
                        connected -> green
                        else -> light
                    },
                    fontSize = if (tiny) 17.sp else 20.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    when {
                        permissionPending -> "درخواست مجوز VPN را در اندروید بررسی کنید"
                        rechecking -> "در حال دریافت دوبارهٔ وضعیت از سرویس"
                        diagnosticIssue != null -> diagnosticIssue.title
                        phase == NoraConnectionPhase.DISCONNECTING -> phase.headline
                        sessionStartedAtMs != null && (connected || phase == NoraConnectionPhase.SWITCHING) ->
                            "زمان اتصال: " + observedTime
                        else -> phase.actionHint
                    },
                    color = muted, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (diagnosticIssue != null && !connected) {
                    TextButton(onClick = onOpenDiagnostics) {
                        Text("عیب‌یابی اتصال", color = light, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(if (tiny) 3.dp else 7.dp))
                NoraSwipeConnect(
                    connected = connected,
                    phase = phase,
                    enabled = !waiting && (connected || canConnect),
                    compact = tiny,
                    onToggle = onToggle
                )
            }

            if (connected && !phase.isBusy) {
                NoraProbeCard(probe, probeEnabled, onProbe, onOpenDiagnostics)
            }
            // Image fills its rounded card; small label overlays, never reserves width.
            NoraPromotionsStrip()

            Row(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(19.dp))
                    .background(surface)
                    .border(1.dp, edge.copy(alpha = .65f), RoundedCornerShape(19.dp))
                    .clickable(onClick = onChooseLocation)
                    .padding(horizontal = 14.dp, vertical = if (tiny) 9.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NoraFlagBadge(locationFlag, if (tiny) 39.dp else 46.dp)
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("مکان انتخاب‌شده", color = muted, fontSize = 10.sp)
                    Text(selectedCountryName, color = light, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (locationServerName.isNotBlank()) {
                        Text(locationServerName, color = muted, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(
                    if ((if (connected) probe.measuring else testing) && (locationPing == null || locationPing == 0L)) "در حال سنجش"
                    else noraConfigDelay(locationPing ?: 0L),
                    color = when {
                        locationPing != null && locationPing > 0L -> green
                        locationPing != null && locationPing < 0L -> amber
                        else -> muted
                    },
                    fontSize = 11.sp, maxLines = 1
                )
                NoraDirectionMark(color = cyan, modifier = Modifier.size(20.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NoraInfoTile("حجم باقی‌مانده",
                    usage?.remainingTrafficLabel() ?: "نامشخص",
                    Modifier.weight(1f))
                NoraInfoTile("زمان باقی‌مانده",
                    usage?.remainingTimeLabel() ?: "نامشخص",
                    Modifier.weight(1f))
            }
            usageAlert?.let { alert ->
                val alertColor = if (alert.level == NoraSubscriptionAlertLevel.Critical)
                    noraTone(0xFFFF8585, 0xFFB42318) else amber
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = alertColor.copy(alpha = .12f))
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(alert.title, color = alertColor, fontSize = 12.sp,
                            fontWeight = FontWeight.Bold)
                        Text(alert.message, color = light, fontSize = 11.sp)
                    }
                }
            }
            if (!compact) {
                Text("حجم و اعتبار از اطلاعات واقعی اشتراک دریافت می‌شود",
                    color = muted, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun NoraRouteShortcut(
    modifier: Modifier,
    icon: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(17.dp))
            .background(if (selected) noraTone(0xFF1A2847, 0xFFE4ECFF) else surface)
            .border(1.dp, if (selected) cyan.copy(alpha = .35f)
                else edge.copy(alpha = .15f), RoundedCornerShape(17.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = light, fontSize = 11.sp,
                modifier = Modifier.weight(1f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(icon, color = green, fontSize = 16.sp)
        }
        Text(subtitle, color = if (selected) green else muted, fontSize = 11.sp,
            fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NoraInfoTile(
    title: String,
    value: String,
    modifier: Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(17.dp))
            .background(surface)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(title, color = muted, fontSize = 11.sp, maxLines = 1)
        Text(value, color = light, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NoraDashboardMetric(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = muted, fontSize = 11.sp, maxLines = 1)
        Text(value, color = light, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NoraQuickCountryCard(
    flag: String,
    label: String,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(17.dp)
    Column(
        modifier = Modifier
            .width(if (compact) 100.dp else 112.dp)
            .heightIn(min = if (compact) 56.dp else 72.dp)
            .clip(shape)
            .background(if (selected)
                Brush.verticalGradient(listOf(noraTone(0xFF233D78, 0xFFDBE7FF), noraTone(0xFF18264E, 0xFFEDF3FF)))
                else Brush.verticalGradient(listOf(noraTone(0xFF141824, 0xFFE9EDF7), surface)))
            .border(1.dp, if (selected) cyan.copy(alpha = .78f)
                else edge.copy(alpha = .34f), shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = if (compact) 7.dp else 10.dp, horizontal = 7.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NoraFlagBadge(flag, if (compact) 34.dp else 40.dp)
        Text(label, color = if (selected) cyan else light,
            fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NoraSettingsToggleRow(
    title: String, subtitle: String, checked: Boolean,
    enabled: Boolean = true, onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = light, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = muted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = title })
    }
}

@Composable
private fun NoraHeader(
    painter: Painter, seller: String, connected: Boolean, phase: NoraConnectionPhase
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(painter = painter, contentDescription = "NoraProxy logo",
            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)))
        Column(modifier = Modifier.weight(1f)) {
            Text("NoraProxy", color = light, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = .3.sp)
            if (seller.isNotBlank()) Text(seller,
                color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(modifier = Modifier
            .clip(RoundedCornerShape(30.dp))
            .background(if (connected) noraTone(0xFF17362F, 0xFFD9F5EC) else surface2)
            .border(1.dp, if (connected) green.copy(alpha = .4f) else edge.copy(alpha = .55f),
                RoundedCornerShape(30.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp)) {
            // The full native phase remains visible in the dashboard below.
            // Keep the toolbar badge short on 360dp devices and at larger font scales.
            val compactStatus = when (phase) {
                NoraConnectionPhase.NO_ROUTE -> "بدون اشتراک"
                NoraConnectionPhase.READY -> "آماده"
                NoraConnectionPhase.CONNECTING -> "اتصال..."
                NoraConnectionPhase.SWITCHING -> "تعویض مسیر"
                NoraConnectionPhase.CONNECTED -> "متصل"
                NoraConnectionPhase.DISCONNECTING -> "قطع..."
                NoraConnectionPhase.FAILED -> "تأیید نشد"
            }
            Text(compactStatus,
                color = if (connected) green else if (phase.isBusy || phase == NoraConnectionPhase.FAILED) amber else muted,
                fontSize = 11.sp, maxLines = 1)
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
    val knobSize = if (compact) 54.dp else 62.dp
    val shape = RoundedCornerShape(48.dp)
    val canToggle = enabled && !phase.isBusy
    val accent = if (connected) green else cyan
    val disabledGlyphColor = muted
    val actionLabel = if (connected) "قطع اتصال" else "اتصال"
    val toggle by rememberUpdatedState(onToggle)
    var dragPx by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth()
            .height(if (compact) 68.dp else 76.dp)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(surface2, noraTone(0xFF17233D, 0xFFDCE6FA))))
            .border(1.dp, accent.copy(alpha = if (canToggle) .58f else .24f), shape)
            .clickable(enabled = canToggle, onClickLabel = actionLabel, role = Role.Button) {
                toggle()
            }
            .semantics { stateDescription = phase.statusLabel }
            .padding(6.dp)
    ) {
        // maxWidth here is already the padded track's content width.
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
            if (progress > 0f) {
                Box(Modifier.align(Alignment.CenterStart)
                    .fillMaxWidth(progress).height(knobSize).clip(shape)
                    .background(accent.copy(alpha = .14f)))
            }
            Column(
                modifier = Modifier.align(Alignment.Center)
                    .padding(horizontal = knobSize + 2.dp)
                    .alpha(1f - progress * .65f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    when {
                        phase.isBusy -> phase.statusLabel
                        canToggle -> actionLabel
                        phase == NoraConnectionPhase.NO_ROUTE -> "ابتدا اشتراک اضافه کنید"
                        else -> phase.statusLabel
                    },
                    color = light, fontSize = if (compact) 13.sp else 15.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (canToggle) {
                    Text("لمس کنید یا به چپ بکشید", color = muted, fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (canToggle) {
                NoraDirectionMark(
                    color = accent.copy(alpha = .75f),
                    modifier = Modifier.align(Alignment.CenterEnd).padding(horizontal = 11.dp)
                        .size(18.dp).alpha(1f - progress)
                )
            }
            Box(
                modifier = Modifier.align(Alignment.CenterStart)
                    .absoluteOffset { IntOffset(-dragPx.roundToInt(), 0) }
                    .size(knobSize).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(accent.copy(alpha = .37f), noraTone(0xFF192746, 0xFFD3E0FF))))
                    .border(2.dp, accent.copy(alpha = if (canToggle) .9f else .5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (phase.isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp),
                        color = accent, strokeWidth = 2.dp)
                } else {
                    Canvas(Modifier.size(knobSize * .42f)) {
                        val glyph = if (canToggle) accent else disabledGlyphColor
                        val stroke = 2.8.dp.toPx()
                        val inset = stroke / 2f
                        drawArc(glyph, -45f, 270f, false,
                            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                            style = Stroke(stroke, cap = StrokeCap.Round))
                        drawLine(glyph,
                            start = androidx.compose.ui.geometry.Offset(center.x, inset),
                            end = androidx.compose.ui.geometry.Offset(center.x, size.height * .48f),
                            strokeWidth = stroke, cap = StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@Composable
private fun NoraDirectionMark(color: Color, modifier: Modifier) {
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
private fun NoraPowerButton(
    connected: Boolean,
    phase: NoraConnectionPhase,
    enabled: Boolean,
    diameter: Dp = 132.dp,
    onClick: () -> Unit
) {
    val accent by animateColorAsState(if (connected) green else cyan, label = "powerAccent")
    val disabledGlyphColor = muted
    Box(
        modifier = Modifier.size(diameter)
            .clip(CircleShape) // Prevent square ripple artifacts on tap.
            .background(noraTone(0xFF151C34, 0xFFE4ECFF))
            .border(1.dp, accent.copy(alpha = .13f), CircleShape)
            .semantics {
                contentDescription = if (!enabled && phase.isBusy) phase.statusLabel
                    else if (!enabled) "اتصال در دسترس نیست"
                    else if (connected) "قطع اتصال NoraProxy"
                    else "اتصال NoraProxy"
            }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(diameter * .43f)) {
            val width = (diameter.value * .065f).dp.toPx()
            drawArc(
                color = if (enabled) accent else disabledGlyphColor,
                startAngle = -45f,
                sweepAngle = 270f,
                useCenter = false,
                style = Stroke(width = width, cap = StrokeCap.Round)
            )
            drawLine(
                color = if (enabled) accent else disabledGlyphColor,
                start = androidx.compose.ui.geometry.Offset(center.x, size.height * .02f),
                end = androidx.compose.ui.geometry.Offset(center.x, size.height * .48f),
                strokeWidth = width,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun NoraSubscriptionToolbar(
    showingConfigs: Boolean,
    canImport: Boolean,
    onShowConfigs: (Boolean) -> Unit,
    onAdd: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("اشتراک و کانفیگ", color = light, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Button(
                onClick = onAdd, enabled = canImport,
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)
            ) { Text("افزودن +", fontSize = 13.sp, maxLines = 1) }
        }
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(surface2).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf(false to "اشتراک‌ها", true to "کانفیگ‌ها").forEach { (configs, title) ->
                val selected = showingConfigs == configs
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(11.dp))
                        .background(if (selected) cyan.copy(alpha = .16f) else Color.Transparent)
                        .selectable(selected, role = Role.Tab, onClick = { onShowConfigs(configs) })
                        .padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(title, color = if (selected) light else muted, fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun NoraSubscriptionImportDialog(
    text: String,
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
        title = { Text("افزودن اشتراک یا کانفیگ", color = light, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onPaste, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("کلیپ‌بورد", fontSize = 12.sp, maxLines = 1)
                    }
                    TextButton(onClick = onScan, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("اسکن QR", fontSize = 12.sp, maxLines = 1)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onImage, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("عکس QR", fontSize = 12.sp, maxLines = 1)
                    }
                    TextButton(onClick = onFile, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("فایل", fontSize = 12.sp, maxLines = 1)
                    }
                }
                Text("یا لینک و کانفیگ را دستی وارد کنید.", color = muted, fontSize = 12.sp)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = text, onValueChange = onTextChange,
                        placeholder = { Text("https://…", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2, maxLines = 4, enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onImport, enabled = !busy && text.isNotBlank()) { Text("وارد کردن") } },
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
        Text(title, color = light, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(message, color = muted, fontSize = 12.sp)
    }
}

@Composable
private fun NoraSubscriptionGroupCard(
    name: String,
    numberOfNodes: Int,
    active: Boolean,
    usage: NoraSubscriptionUsage?,
    remote: Boolean,
    subscriptionEnabled: Boolean,
    refreshStatus: NoraGroupRefreshStatus,
    canSelect: Boolean,
    canRefresh: Boolean,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit
) {
    val shape = RoundedCornerShape(15.dp)
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .background(if (active) noraTone(0xFF18243C, 0xFFE1EAFC) else surface)
            .border(1.dp, if (active) cyan.copy(alpha = .45f) else edge.copy(alpha = .65f), shape)
            .selectable(selected = active, enabled = canSelect, role = Role.RadioButton, onClick = onSelect)
            .padding(start = 11.dp, end = 5.dp, top = 4.dp, bottom = if (remote) 10.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (active) cyan.copy(alpha = .18f) else surface2),
                contentAlignment = Alignment.Center
            ) {
                Icon(painter = painterResource(R.drawable.nora_tab_subscription),
                    contentDescription = null, tint = if (active) cyan else muted, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, color = light, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val count = persianNumber(numberOfNodes.toString()) + " کانفیگ"
                Text(if (active) "انتخاب‌شده · " + count else count, color = if (active) cyan else muted,
                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "مدیریت اشتراک" }
                ) { Text("⋮", color = muted, fontSize = 22.sp) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (remote) DropdownMenuItem(
                        text = { Text("به‌روزرسانی") }, enabled = canRefresh,
                        onClick = { menuOpen = false; onRefresh() }
                    )
                    DropdownMenuItem(text = { Text("ویرایش") }, onClick = { menuOpen = false; onEdit() })
                    DropdownMenuItem(text = { Text("حذف", color = noraTone(0xFFFF9A9F, 0xFFA12D41)) },
                        onClick = { menuOpen = false; onDelete() })
                }
            }
        }
        if (remote) {
            NoraSubscriptionAlerts.highest(usage)?.let { alert ->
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
                refreshStatus.phase == NoraGroupRefreshPhase.Failed -> "آخرین تلاش ناموفق بود"
                refreshStatus.phase == NoraGroupRefreshPhase.Succeeded -> "به‌روزرسانی موفق"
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
                Text(usage?.remainingTimeLabel() ?: "اعتبار نامشخص",
                    modifier = Modifier.weight(1f), color = muted, fontSize = 11.sp,
                    textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            usage?.usagePercent()?.let { percent ->
                Box(Modifier.fillMaxWidth().padding(start = 2.dp, end = 8.dp)
                    .height(3.dp).clip(CircleShape).background(edge)) {
                    Box(Modifier.fillMaxWidth(percent).height(3.dp).background(cyan))
                }
            }
        }
    }
}

@Composable
private fun NoraSubscriptionConfigRow(node: NoraNode, active: Boolean, onDetails: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
            .clip(RoundedCornerShape(13.dp)).background(if (active) noraTone(0xFF18243C, 0xFFE1EAFC) else surface)
            .clickable(onClick = onDetails).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NoraFlagBadge(node.flag, 30.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(node.displayName.ifBlank { node.countryName }, color = light, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(node.protocol, node.countryName, if (active) "مسیر فعال" else "")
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
private fun NoraSubscriptionConfigDialog(node: NoraNode, onDismiss: () -> Unit, onEdit: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        title = { Text(node.displayName.ifBlank { node.countryName }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("لوکیشن: " + node.countryName, color = muted)
                if (node.protocol.isNotBlank()) Text("پروتکل: " + node.protocol, color = muted)
                Text("پینگ: " + noraConfigDelay(node.latencyMs), color = muted)
            }
        },
        confirmButton = { TextButton(onClick = onEdit) { Text("ویرایش کانفیگ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
}

@Composable
private fun NoraSection(title: String, caption: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.width(3.dp).height(if (caption.isBlank()) 27.dp else 39.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(cyan, blue)))
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = light, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            if (caption.isNotBlank()) Text(caption, color = muted, fontSize = 12.sp)
        }
        Text("NORA", color = cyan.copy(alpha = .64f),
            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
    }
}

@Composable
private fun NoraMetric(label: String, number: String, modifier: Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = surface)) {
        Column(modifier = Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(number, fontSize = 24.sp, color = cyan, fontWeight = FontWeight.Bold)
            Text(label, fontSize = 11.sp, color = muted)
        }
    }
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
            .background(Brush.horizontalGradient(listOf(cyan.copy(alpha = .07f), surface)))
            .border(1.dp, edge, shape).padding(horizontal = 13.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("کیفیت مسیر فعال", color = light, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(persianNumber(statusText), color = color, fontSize = 12.sp)
            }
            if (probe.measuring) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), color = cyan, strokeWidth = 2.dp)
            } else {
                OutlinedButton(onClick = onProbe, enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Text("سنجش", color = if (enabled) cyan else muted, fontSize = 13.sp)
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
            Text("جزئیات و عیب‌یابی", fontSize = 12.sp, color = cyan, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onDetails).padding(vertical = 7.dp))
        }
    }
}

@Composable
private fun NoraDiagnosticsDialog(
    report: String, guidance: String?, active: Boolean, probe: NoraProbeState,
    probeEnabled: Boolean, onProbe: () -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        title = { Text("عیب‌یابی اتصال", color = light) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (active) {
                    NoraProbeCard(probe, probeEnabled, onProbe)
                    Text("نمودار ۱۲ سنجش اخیر را از چپ به راست نشان می‌دهد. هر نقطه یک سنجش بی‌پاسخ است. با تغییر مسیر یا خروج از برنامه نمودار پاک می‌شود.",
                        color = muted, fontSize = 12.sp)
                }
                Text(report, color = light, fontSize = 13.sp)
                guidance?.let { Text(it, color = muted, fontSize = 12.sp) }
                Text("گزارش شامل لینک اشتراک، کانفیگ یا اطلاعات ورود نیست.",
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
    canChoose: Boolean,
    onDismiss: () -> Unit,
    onChoose: (NoraNode) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        title = { Text(options.firstOrNull()?.countryName ?: "سرورهای این لوکیشن", color = light) },
        text = {
            val recommended = options.firstOrNull()
            if (recommended == null) {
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
                                .selectable(selected = selected, enabled = canChoose,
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
                                    Text("کمترین پینگ", color = green, fontSize = 10.sp)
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
    delay: Long?, selected: Boolean, compact: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    favorite: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val favoriteColor = amber
    val favoriteOutline = muted
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(shape)
            .background(if (selected) noraTone(0xFF1A2444, 0xFFE0EAFF) else surface)
            .border(1.dp, if (selected) cyan.copy(alpha = .60f)
                else edge.copy(alpha = .36f), shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = if (compact) 10.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NoraFlagBadge(emoji, if (compact) 42.dp else 50.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, fontSize = 15.sp, color = light, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 11.sp,
                color = if (selected) green else muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onFavorite != null) {
            Box(
                modifier = Modifier.size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onFavorite)
                    .semantics {
                        contentDescription = if (favorite)
                            "حذف از علاقه‌مندی‌ها" else "افزودن به علاقه‌مندی‌ها"
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(21.dp)) {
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
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(if (delay != null && delay > 0L) noraTone(0xFF193A30, 0xFFDCF6ED) else surface2)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (delay == null) "خودکار" else noraConfigDelay(delay), fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (delay != null && delay > 0L) green else muted)
        }
    }
}

@Composable
private fun NoraBottomBar(
    active: NoraTab,
    onSelect: (NoraTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth()
            .background(surface)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NoraTab.entries.forEach { tab ->
            val isActive = active == tab
            Column(
                modifier = Modifier.weight(1f)
                    .heightIn(min = 59.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (isActive) noraTone(0xFF202C47, 0xFFDEE7FB) else Color.Transparent)
                    .border(1.dp, if (isActive) cyan.copy(alpha = .42f)
                        else Color.Transparent, RoundedCornerShape(15.dp))
                    .selectable(selected = isActive, role = Role.Tab,
                        onClick = { onSelect(tab) })
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    painter = painterResource(tab.iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(23.dp),
                    tint = if (isActive) cyan else muted
                )
                Text(
                    tab.title,
                    color = if (isActive) cyan else muted,
                    fontSize = 11.sp, maxLines = 1,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}
