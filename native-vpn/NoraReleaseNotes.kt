package com.v2ray.ang.ui.main

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class Notes(val version: String, val lines: List<String>) {
    val searchKey = NoraReleasePolicy.searchKey("v$version " + lines.joinToString(" "))
}
private data class Library(val all: List<Notes>, val unread: List<Notes>)

private const val SEEN = "last_acknowledged_version"

private fun loadLibrary(context: Context): Library {
    val current = BuildConfig.VERSION_NAME
    val prefs = context.getSharedPreferences("nora_updates", Context.MODE_PRIVATE)
    val previous = prefs.getString(SEEN, null)
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val raw = context.assets.open("nora_changes.json").bufferedReader().use { JSONObject(it.readText()) }
    val versions = raw.keys().asSequence().toList()
    val all = NoraReleasePolicy.changes(versions, "0.0.0", current).map { version ->
        Notes(version, raw.getString(version).lineSequence()
            .map { it.trim().removePrefix("•").trim() }
            .filter { it.isNotBlank() }
            .filter(TunnelKind.Companion::showReleaseLine).toList())
    }
    val show = NoraReleasePolicy.shouldShow(previous, current, info.firstInstallTime, info.lastUpdateTime)
    if (!show && previous == null) prefs.edit().putString(SEEN, current).apply()
    val unread = if (show) NoraReleasePolicy.changes(versions, previous, current) else emptyList()
    return Library(all, all.filter { it.version in unread })
}

@Composable
internal fun NoraChanges(canDisplay: Boolean, manual: Boolean, onClose: () -> Unit) {
    val app = LocalContext.current.applicationContext
    var library by remember { mutableStateOf<Library?>(null) }
    var acknowledged by rememberSaveable(BuildConfig.VERSION_NAME) { mutableStateOf(false) }
    LaunchedEffect(app) {
        library = withContext(Dispatchers.IO) {
            try { loadLibrary(app) } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Library(emptyList(), emptyList()) }
        }
    }
    val loaded = library ?: return
    if (!canDisplay || (!manual && (acknowledged || loaded.unread.isEmpty()))) return
    var allVersions by rememberSaveable(manual) { mutableStateOf(manual) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(loaded, allVersions, query) {
        val key = NoraReleasePolicy.searchKey(query)
        when {
            !allVersions -> loaded.unread
            key.isEmpty() -> loaded.all
            else -> loaded.all.filter { NoraReleasePolicy.matches(it.version, it.searchKey, key) }
        }
    }
    val close: (Boolean) -> Unit = { confirmRead ->
        if (confirmRead && loaded.unread.isNotEmpty()) {
            app.getSharedPreferences("nora_updates", Context.MODE_PRIVATE).edit()
                .putString(SEEN, BuildConfig.VERSION_NAME).apply()
        }
        acknowledged = true
        onClose()
    }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { close(false) },
        containerColor = colors.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NoraIconTile(R.drawable.ic_check_update_24dp, colors.primary)
                Text(if (allVersions) "تاریخچهٔ تغییرات" else "چه چیزی تغییر کرده؟",
                    style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).noraEntrance(allVersions),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (allVersions) NoraSearch(query, "جست‌وجوی نسخه یا قابلیت") { query = it }
                key(allVersions, query) {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (shown.isEmpty()) item {
                            Text(if (loaded.all.isEmpty()) "فهرست تغییرات در دسترس نیست."
                                else "نسخه‌ای با این عبارت پیدا نشد.")
                        }
                        shown.forEach { release ->
                            item(key = release.version) {
                                Text("نسخهٔ " + persianNumber(release.version.replace(".", "٫")),
                                    Modifier.semantics { heading() }, color = colors.primary,
                                    style = MaterialTheme.typography.titleMedium)
                            }
                            items(release.lines) { line ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Spacer(Modifier.padding(top = 8.dp).size(6.dp).background(colors.primary, CircleShape))
                                    Text(line, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (!allVersions) TextButton(onClick = { allVersions = true }) { Text("همهٔ نسخه‌ها") }
        },
        confirmButton = { Button(onClick = { close(true) }) { Text(if (allVersions) "بستن" else "متوجه شدم") } }
    )
}

internal fun NoraUpdateState.announcement(): String? = if (!available) null else
    (if (betaCandidate) "نسخهٔ آزمایشی نورا منتشر شد: " else "نسخهٔ جدید نورا منتشر شد: ") +
        persianNumber(version)

@Composable
internal fun NoraUpdateCard(
    state: NoraUpdateState, onBetaChange: (Boolean) -> Unit, onAction: () -> Unit,
    onCancelInstall: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    NoraSettingsPanel("وضعیت نسخه") {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NoraSectionTitle(R.drawable.ic_check_update_24dp,
                "نسخهٔ فعلی " + persianNumber(BuildConfig.VERSION_NAME))
            val betaLabel = "دریافت نسخه‌های آزمایشی (بتا)"
            Row(Modifier.fillMaxWidth()
                .toggleable(value = state.betaEnabled, enabled = !state.installing && !state.installPresented,
                    role = Role.Switch, onValueChange = onBetaChange)
                .semantics { contentDescription = betaLabel },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(betaLabel, color = colors.onSurface,
                        style = MaterialTheme.typography.titleSmall)
                    Text(if (state.betaEnabled) "دریافت بتا روشن است؛ نصب با تأیید شما."
                        else "دریافت بتا خاموش است؛ فقط نسخهٔ پایدار.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.betaEnabled, onCheckedChange = null, enabled = !state.installing && !state.installPresented)
            }
            if (state.available) {
                Text(state.announcement().orEmpty(), color = colors.primary,
                    style = MaterialTheme.typography.titleMedium)
                Text("نسخهٔ " + persianNumber(state.version) + " · " +
                    (if (state.compact) "بستهٔ سازگار با دستگاه" else "بستهٔ جامع") + " · " +
                    formatBytes(state.sizeBytes), style = MaterialTheme.typography.bodyMedium)
            }
            Text(state.message, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (state.busy && (state.progress <= 0 || state.downloaded)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (state.busy) {
                LinearProgressIndicator(progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                Text(persianNumber(state.progress.toString()) + "٪", style = MaterialTheme.typography.labelLarge)
            }
            Button(onClick = onAction, enabled = !state.busy && !state.installPresented, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Text(when {
                    state.confirmationReady -> "ادامهٔ نصب در اندروید"
                    state.installPending -> "لغو درخواست نصب"
                    state.installPresented -> "در انتظار تأیید اندروید"
                    state.downloaded -> "نصب به‌روزرسانی"
                    state.available -> "دانلود نسخهٔ جدید"
                    else -> "بررسی نسخهٔ جدید"
                })
            }
            if (state.confirmationReady) {
                TextButton(onClick = onCancelInstall, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("لغو درخواست نصب")
                }
            }
        }
    }
}
