package com.v2ray.ang.ui.main

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.main.component.MainDestination

private data class AdvancedDestination(
    val destination: MainDestination,
    val title: String,
    val subtitle: String,
    val keywords: String = ""
)

private val subscriptionDestinations = listOf(
    AdvancedDestination(MainDestination.Subscriptions, "تنظیمات پیشرفته اشتراک‌ها",
        "User-Agent، سرآیندهای HTTP، فیلتر، به‌روزرسانی خودکار و پروکسی ورودی/خروجی", "subscription headers x-hwid")
)

private val networkDestinations = listOf(
    AdvancedDestination(MainDestination.Settings, "تنظیمات موتور اتصال",
        "DNS، تونل VPN، پراکسی محلی و تنظیمات برنامه", "MTU TUN پروکسی"),
    AdvancedDestination(MainDestination.Routing, "قوانین مسیریابی",
        "انتخاب مسیر مستقیم، پراکسی یا مسدود برای ترافیک", "routing routes"),
    AdvancedDestination(MainDestination.PerAppProxy, "مسیریابی برنامه‌ها",
        "تعیین برنامه‌هایی که از اتصال عبور می‌کنند", "per app split tunneling برنامه ها"),
    AdvancedDestination(MainDestination.UserAssets, "فایل‌های مسیریابی",
        "مدیریت فایل‌های GeoIP و GeoSite")
)

private val maintenanceDestinations = listOf(
    AdvancedDestination(MainDestination.BackupRestore, "پشتیبان‌گیری و بازیابی",
        "ذخیره یا بازیابی تنظیمات و پروفایل‌ها؛ فایل پشتیبان را خصوصی نگه دارید", "backup restore بکاپ"),
    AdvancedDestination(MainDestination.Logcat, "گزارش فنی",
        "مشاهدهٔ رویدادهای اتصال؛ پیش از ارسال، اطلاعات حساس را بررسی کنید", "logcat logs لاگ"),
    AdvancedDestination(MainDestination.About, "درباره نورا و مجوزها",
        "نسخه برنامه، مجوزهای متن‌باز و قدردانی از پروژه‌های بالادستی", "about version")
)

/** Keeps settings with their native owners so changes use the same stores and result handling. */
@Composable
internal fun NoraAdvancedHub(
    onNavigate: (MainDestination) -> Unit,
    onOpenProfiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val bannerShape = RoundedCornerShape(20.dp)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .clip(bannerShape)
                .background(Brush.linearGradient(listOf(
                    colors.primary.copy(alpha = .14f), colors.surface
                )))
                .border(1.dp, colors.primary.copy(alpha = .26f), bannerShape)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HubIcon(R.drawable.nora_tab_settings)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("مدیریت پیشرفته", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, color = colors.onSurface,
                    modifier = Modifier.semantics { heading() })
                Text("پروفایل‌ها، تنظیمات شبکه و ابزارهای نگهداری",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }

        var query by rememberSaveable { mutableStateOf("") }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(80) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            singleLine = true,
            label = { Text("جست‌وجو در مدیریت پیشرفته") },
            placeholder = { Text("مثلاً DNS، مسیریابی یا بکاپ") },
            trailingIcon = if (query.isBlank()) null else {
                { TextButton(onClick = { query = "" }) { Text("پاک کن") } }
            }
        )
        val profileTitle = "مدیریت پروفایل‌های اتصال"
        val profileSubtitle = "مشاهده و ویرایش پروفایل‌ها با ابزارهای اصلی اتصال"
        val showProfiles = NoraSettingsSearch.matches(query, profileTitle, profileSubtitle, "کانفیگ profiles")
        val matchingSections = listOf(
            "اشتراک‌ها" to subscriptionDestinations,
            "شبکه و مسیریابی" to networkDestinations,
            "نگهداری و عیب‌یابی" to maintenanceDestinations
        ).mapNotNull { (heading, entries) ->
            val matches = entries.filter {
                NoraSettingsSearch.matches(query, it.title, it.subtitle, it.keywords)
            }
            if (matches.isEmpty()) null else heading to matches
        }
        if (showProfiles) {
            HubSection("پروفایل‌ها") {
                HubRow(icon = R.drawable.nora_tab_subscription,
                    title = profileTitle, subtitle = profileSubtitle, onClick = onOpenProfiles)
            }
        }
        matchingSections.forEach { (heading, entries) ->
            HubSection(heading) { HubNativeRows(entries, onNavigate) }
        }
        if (!showProfiles && matchingSections.isEmpty()) {
            Text("گزینه‌ای پیدا نشد. واژهٔ دیگری را امتحان کنید.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun HubSection(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        Column(
            Modifier.fillMaxWidth()
                .clip(shape)
                .background(colors.surface)
                .border(1.dp, colors.outlineVariant.copy(alpha = .40f), shape)
        ) {
            content()
        }
    }
}

@Composable
private fun HubNativeRows(
    destinations: List<AdvancedDestination>,
    onNavigate: (MainDestination) -> Unit
) {
    destinations.forEachIndexed { index, entry ->
        if (index > 0) {
            HorizontalDivider(
                Modifier.padding(start = 62.dp, end = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .42f)
            )
        }
        HubRow(entry.destination.iconRes, entry.title, entry.subtitle) {
            onNavigate(entry.destination)
        }
    }
}

@Composable
private fun HubRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 70.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HubIcon(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        HubChevron(colors.primary)
    }
}

@Composable
private fun HubIcon(@DrawableRes drawable: Int) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
            .background(primary.copy(alpha = .12f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(drawable), contentDescription = null,
            modifier = Modifier.size(21.dp), tint = primary)
    }
}

@Composable
private fun HubChevron(color: Color) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(Modifier.size(17.dp)) {
        val outer = size.width * if (rtl) .63f else .37f
        val tip = size.width * if (rtl) .37f else .63f
        val center = Offset(tip, size.height * .50f)
        val stroke = 1.65.dp.toPx()
        drawLine(color, Offset(outer, size.height * .25f), center, stroke, StrokeCap.Round)
        drawLine(color, center, Offset(outer, size.height * .75f), stroke, StrokeCap.Round)
    }
}
