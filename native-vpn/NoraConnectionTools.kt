package com.v2ray.ang.ui.main

import android.content.Context
import com.v2ray.ang.dto.entities.SubscriptionCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

internal enum class NoraListOrder(val label: String) {
    Smart("پیش‌فرض"), Ping("کمترین پینگ"), Name("نام کشور"), Count("تعداد سرور");

    fun arrange(groups: Map<String, List<NoraNode>>): Map<String, List<NoraNode>> {
        if (this == Smart) return groups
        val entries = groups.entries.filter { it.value.isNotEmpty() }
        return when (this) {
            Smart -> groups
            Ping -> NoraRouteSelector.rank(entries.flatMap { it.value }).groupBy { it.locationGroup }
            Name -> entries.sortedBy { it.value.first().countryName }.associate { it.toPair() }
            Count -> entries.sortedByDescending { it.value.size }.associate { it.toPair() }
        }
    }
}

internal enum class NoraGroupFilter(val label: String) {
    All("همه"), Attention("نیازمند بررسی"), Remote("اشتراک آنلاین"), Local("محلی"), Disabled("غیرفعال");

    fun accepts(aggregate: Boolean, remote: Boolean, enabled: Boolean, warning: Boolean): Boolean =
        this == All || (!aggregate && when (this) {
            Attention -> enabled && remote && warning
            Remote -> remote
            Local -> !remote
            Disabled -> !enabled
            All -> true
        })
}

internal enum class NoraGroupOrder(val label: String) {
    Selected("انتخاب‌شده در ابتدا"), Name("نام گروه"), Count("بیشترین کانفیگ"),
    Expiry("نزدیک‌ترین انقضا"), Updated("آخرین دریافت");

    fun comparator(
        selected: String,
        counts: Map<String, Int>,
        usage: Map<String, NoraSubscriptionUsage>,
        status: Map<String, NoraGroupRefreshStatus>,
        title: (SubscriptionCache) -> String
    ): Comparator<SubscriptionCache> {
        val concrete = compareBy<SubscriptionCache> { it.guid.isEmpty() }
        return when (this) {
            Selected -> compareByDescending { it.guid == selected }
            Name -> concrete.thenBy(title)
            Count -> concrete.thenByDescending { counts[it.guid] ?: 0 }
            Expiry -> concrete.thenBy { usage[it.guid]?.expiresAtSeconds?.takeIf { end -> end > 0 } ?: Long.MAX_VALUE }
            Updated -> concrete.thenByDescending { status[it.guid]?.lastSuccessAtMillis ?: it.subscription.lastUpdated }
        }
    }
}

internal enum class NoraEvidenceFilter(val label: String) {
    All("همه"), Estimated("دارای برآورد IP"), Unknown("نامشخص");
    fun matches(node: NoraNode) = when (this) {
        All -> true
        Estimated -> node.endpoint?.country != null
        Unknown -> node.endpoint?.country == null
    }
}

internal val NoraNode.locationGroup: String
    get() = if (countryCode.startsWith("UNKNOWN:")) "UNKNOWN" else countryCode

internal fun NoraNode.geoLabel() = when {
    endpoint?.country != null -> if (endpoint.dnsMs == null) "برآورد GeoIP" else "برآورد DNS و GeoIP"
    endpoint?.ambiguous == true -> "پاسخ‌های متفاوت DNS"
    endpoint?.dnsMs == -1L -> "بدون پاسخ DNS"
    else -> "موقعیت تأیید نشده"
}

@Composable
internal fun <T> NoraChoiceStrip(
    choices: List<T>, selected: T, label: (T) -> String, onChange: (T) -> Unit
) {
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(choices) { option ->
            FilterChip(selected = selected == option, onClick = { onChange(option) },
                label = { Text(label(option)) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

internal enum class NoraServiceTarget(val title: String, val url: String) {
    Google("Google", "https://www.google.com/generate_204"),
    YouTube("YouTube", "https://www.youtube.com/generate_204"),
    GitHub("GitHub", "https://github.com/robots.txt"),
    Telegram("Telegram", "https://telegram.org/robots.txt")
}

// Use Xray's outbound measurement API for the chosen profile. Never fall back to a
// direct Android HTTP request, persist a result or feed a site failure into failover.
private object NoraServiceProbe {
    private val lock = Mutex()

    suspend fun measure(context: Context, guid: String, target: NoraServiceTarget): Long? =
        withContext(Dispatchers.IO) {
            if (!lock.tryLock()) return@withContext null
            try {
                val profile = MmkvManager.decodeServerConfig(guid) ?: return@withContext null
                if (profile.configType.isComplexType()) return@withContext null
                CoreNativeManager.initCoreEnv(context)
                val config = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
                if (!config.status) return@withContext null
                currentCoroutineContext().ensureActive()
                CoreNativeManager.measureOutboundDelay(config.content, target.url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                lock.unlock()
            }
        }
}

/** The caller keys this panel by profile and physical network and removes it on stop. */
@Composable
internal fun NoraServiceChecks(guid: String, enabled: Boolean) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf<NoraServiceTarget?>(null) }
    var results by remember { mutableStateOf<Map<NoraServiceTarget, Long?>>(emptyMap()) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("دسترسی به سرویس‌ها", style = MaterialTheme.typography.titleSmall)
        Text("با لمس هر سرویس، Xray از پروفایل انتخابی به همان سایت درخواست می‌فرستد. سایت، IP خروجی را می‌بیند. پاسخ وب، پخش ویدئو یا عملکرد کامل برنامه را تضمین نمی‌کند.",
            style = MaterialTheme.typography.bodySmall)
        NoraServiceTarget.entries.forEach { target ->
            val value = results[target]
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(target.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = enabled && checking == null, onClick = {
                    NoraVisits.manual(scope) {
                        checking = target
                        try {
                            results = results + (target to NoraServiceProbe.measure(context, guid, target))
                        } finally {
                            checking = null
                        }
                    }
                }) {
                    Text(when {
                        checking == target -> "در حال سنجش…"
                        target !in results -> "بررسی"
                        value == null -> "انجام نشد · تکرار"
                        value < 0 -> "بی‌پاسخ · تکرار"
                        else -> persianNumber(value.toString()) + " ms · تکرار"
                    })
                }
            }
        }
    }
}

@Composable
internal fun NoraPrivateQr(guid: String, onClose: () -> Unit) {
    var bitmap by remember(guid) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var finished by remember(guid) { mutableStateOf(false) }
    LaunchedEffect(guid) {
        bitmap = withContext(Dispatchers.IO) { AngConfigManager.share2QRCode(guid) }
        finished = true
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onClose,
        title = { Text("انتقال به دستگاه دیگر") },
        text = {
            val image = bitmap
            if (image != null) {
                Image(image.asImageBitmap(), "کد خصوصی اتصال",
                    Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White).padding(12.dp))
            } else Text(if (finished) "ساخت کد ممکن نشد. کانفیگ را بررسی کنید." else "در حال ساخت کد…")
        },
        confirmButton = { TextButton(onClick = onClose) { Text("پنهان کردن") } }
    )
}

private data class NoraNetworkOptions(val mode: String, val dns: String, val perApp: String, val sharing: Boolean) {
    companion object {
        fun read(): NoraNetworkOptions {
            val vpn = SettingsManager.isVpnMode()
            val mode = when {
                SettingsManager.isRootMode() -> "Root"
                vpn -> "VPN"
                else -> "Proxy"
            }
            val count = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)?.size ?: 0
            val perApp = when {
                !MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY) -> "انتخاب برنامه‌ها خاموش است"
                count == 0 -> "برنامه‌ای انتخاب نشده"
                MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS) -> persianNumber("$count") + " برنامه خارج از تونل"
                else -> persianNumber("$count") + " برنامه در فهرست تونل"
            }
            val dns = if (MmkvManager.decodeSettingsBool(AppConfig.PREF_LOCAL_DNS_ENABLED))
                "DNS محلی روشن" else "DNS محلی خاموش"
            return NoraNetworkOptions(mode, dns, perApp, MmkvManager.decodeSettingsBool(AppConfig.PREF_PROXY_SHARING))
        }
    }
}

@Composable
internal fun NoraNetworkShortcuts(onNavigate: (MainDestination) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var options by remember { mutableStateOf<NoraNetworkOptions?>(null) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            options = withContext(Dispatchers.IO) { runCatching { NoraNetworkOptions.read() }.getOrNull() }
        }
    }
    val colors = MaterialTheme.colorScheme
    NoraSettingsPanel("تنظیمات شبکه") {
        NoraActionRow(R.drawable.nora_tab_settings, "اتصال و DNS",
            options?.let { "${it.mode} · ${it.dns}" } ?: "تونل، DNS و تنظیمات موتور",
            { onNavigate(MainDestination.Settings) }, colors.primary)
        if (options?.sharing == true) {
            Text("اشتراک پراکسی روی شبکهٔ محلی روشن است.",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                color = colors.error, style = MaterialTheme.typography.bodySmall)
        }
        NoraSettingsSeparator()
        NoraActionRow(R.drawable.nora_tab_subscription, "مسیریابی برنامه‌ها",
            options?.perApp ?: "تعیین برنامه‌هایی که از تونل عبور می‌کنند",
            { onNavigate(MainDestination.PerAppProxy) }, colors.tertiary)
        NoraSettingsSeparator()
        NoraActionRow(R.drawable.nora_tab_locations, "قوانین مسیریابی",
            "مسیر مستقیم، پراکسی یا مسدود",
            { onNavigate(MainDestination.Routing) }, colors.secondary)
    }
}
