package com.v2ray.ang.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

internal enum class NoraEngineSection(
    val title: String, val detail: String, val icon: Int, val keywords: String = ""
) {
    Mode("شیوهٔ اتصال", "حالت VPN، پراکسی و گزینه‌های دسترسی ویژه",
        R.drawable.nora_tab_locations, "root روت mode"),
    Vpn("تونل و DNS", "DNS محلی، IPv6 و تنظیمات رابط تونل",
        R.drawable.ic_privacy_24dp, "MTU FakeDNS DNS تونل"),
    Core("موتور Xray و پراکسی", "پراکسی محلی، DNS موتور و گزارش‌های Xray",
        R.drawable.ic_flash_on_24dp, "socks http dns پراکسی"),
    Ui("ظاهر و زبان", "زبان، نمایش مصرف و ترجیحات فهرست",
        R.drawable.nora_tab_settings, "تم پوسته theme language"),
    Advanced("راه‌اندازی و سنجش", "آزمون تأخیر، مرتب‌سازی و تنظیمات VPN اندروید",
        R.drawable.ic_stopwatch_24dp, "ping android delay پینگ"),
    Mux("اشتراک اتصال", "چند جریان روی یک اتصال با Mux و XUDP",
        R.drawable.nora_tab_subscription, "mux multiplex xudp"),
    Fragment("قطعه‌بندی ترافیک", "تنظیم اندازه و فاصلهٔ قطعه‌های اتصال",
        R.drawable.ic_outline_filter_alt_24, "fragment"),
    Observatory("پایش مسیرها", "فاصلهٔ سنجش و روش انتخاب مسیر در Xray",
        R.drawable.ic_stopwatch_24dp, "observatory بالانسر");
}

private val routineSections = NoraEngineSection.entries.take(5)
private val specializedSections = NoraEngineSection.entries.drop(5)

/** Only navigation/presentation lives here; each control still uses its original preference owner. */
@Composable
internal fun NoraEngineSettings(
    isLoading: Boolean,
    onBack: () -> Unit,
    editor: @Composable (NoraEngineSection) -> Unit
) {
    var selected by rememberSaveable { mutableStateOf<NoraEngineSection?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val page = selected
    val returnToParent: () -> Unit = { if (selected == null) onBack() else selected = null }
    BackHandler(enabled = page != null, onBack = returnToParent)
    val stateHolder = rememberSaveableStateHolder()
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(typography = noraTypography) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = scheme.background,
                topBar = {
                    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.widthIn(max = 680.dp)) {
                            NoraSettingsHeader(page?.title ?: "تنظیمات موتور اتصال", returnToParent, isLoading)
                        }
                    }
                }
            ) { inset ->
                Box(Modifier.fillMaxSize().padding(inset), contentAlignment = Alignment.TopCenter) {
                    stateHolder.SaveableStateProvider(page?.name ?: "index") {
                        Column(
                            Modifier.widthIn(max = 680.dp).fillMaxWidth()
                                .verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (page == null) {
                                NoraSettingsBanner("مرکز اتصال نورا",
                                    "تنظیمات شبکه و Xray را بر اساس کاری که می‌خواهی انجام بدهی پیدا کن.")
                                NoraSearch(query, "جست‌وجوی DNS، زبان یا پینگ") { query = it }
                                val groups = listOf("اتصال و برنامه" to routineSections, "ابزارهای تخصصی" to specializedSections)
                                var visible = false
                                groups.forEach { (title, items) ->
                                    val results = items.filter {
                                        NoraSettingsSearch.matches(query, it.title, it.detail, it.keywords)
                                    }
                                    if (results.isNotEmpty()) {
                                        visible = true
                                        NoraSettingsPanel(title) {
                                            results.forEachIndexed { index, item ->
                                                if (index > 0) NoraSettingsSeparator()
                                                NoraActionRow(item.icon, item.title, item.detail,
                                                    { focusManager.clearFocus(); selected = item }, scheme.primary)
                                            }
                                        }
                                    }
                                }
                                if (!visible) NoraSettingsBanner("گزینه‌ای پیدا نشد",
                                    "واژهٔ دیگری امتحان کن یا جست‌وجو را پاک کن.")
                            } else {
                                NoraSettingsBanner("تنظیمات موتور نورا", page.detail)
                                CompositionLocalProvider(LocalNoraEngineRows provides true) {
                                    NoraSettingsPanel {
                                        editor(page)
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

@Composable
internal fun NoraSettingsBanner(title: String, detail: String) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(25.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(
            Brush.horizontalGradient(listOf(colors.surface, colors.primaryContainer))
        ).border(1.dp, colors.primary.copy(alpha = .23f), shape).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NoraIconTile(R.drawable.nora_tab_settings, colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, Modifier.semantics { heading() }, color = colors.onSurface,
                style = MaterialTheme.typography.titleLarge)
            Text(detail, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun NoraSettingsPanel(title: String? = null, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        title?.let {
            Text(it, Modifier.padding(horizontal = 5.dp).semantics { heading() },
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.fillMaxWidth().clip(shape).background(colors.surface)
            .border(1.dp, colors.outlineVariant.copy(alpha = .55f), shape)) {
            content()
        }
    }
}

@Composable
internal fun NoraSettingsSeparator() {
    HorizontalDivider(Modifier.padding(horizontal = 14.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .52f))
}

@Composable
internal fun NoraSettingsHeader(title: String, onBack: () -> Unit, loading: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(shape).background(colors.surface)
        .border(1.dp, colors.outlineVariant.copy(alpha = .55f), shape).padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "بازگشت" }) {
            NoraDirectionMark(colors.onSurface, Modifier.size(22.dp)
                .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 180f else 0f))
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, color = colors.onSurface,
            style = MaterialTheme.typography.titleLarge)
        if (loading) CircularProgressIndicator(Modifier.padding(8.dp).size(20.dp), strokeWidth = 2.dp)
    }
}

@Composable
internal fun NoraSettingExplanation(
    title: String, detail: String, action: String, enabled: Boolean = true, onAction: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleMedium)
        Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onAction, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(action)
        }
    }
}


internal val LocalNoraEngineRows = staticCompositionLocalOf { false }

@Composable
internal fun NoraEngineRowMarker(enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.width(4.dp).height(23.dp)
        .background(if (enabled) colors.primary.copy(alpha = .65f) else colors.outlineVariant, CircleShape))
}

@Composable
internal fun NoraEngineRowArrow() {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    NoraDirectionMark(MaterialTheme.colorScheme.onSurfaceVariant,
        Modifier.padding(start = 8.dp).size(18.dp).rotate(if (rtl) 0f else 180f))
}
