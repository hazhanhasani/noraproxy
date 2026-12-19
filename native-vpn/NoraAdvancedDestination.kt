package com.v2ray.ang.ui.main

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

internal enum class NoraAdvancedPage(
    @DrawableRes val icon: Int, val fa: String, val en: String, val hintFa: String, val hintEn: String,
) {
    Routing(R.drawable.nora_tab_settings, "ترتیب قوانین", "Rule order",
        "قوانین را مرتب کنید و مسیر ترافیک را از روی اولویت تنظیم کنید.", "Order rules to control how matching traffic is routed."),
    RoutingEditor(R.drawable.nora_tab_settings, "ساخت قانون", "Rule details",
        "شرط‌های تطبیق و مسیر خروجی این قانون را تعیین کنید.", "Set the match conditions and outbound action."),
    Applications(R.drawable.ic_per_apps_24dp, "مسیریابی برنامه‌ها", "App routing",
        "انتخاب کنید کدام برنامه‌ها با این اتصال مسیریابی شوند.", "Choose which installed apps use this connection."),
    Assets(R.drawable.nora_tab_settings, "منابع مسیریابی", "Routing sources",
        "فایل‌های GeoIP و GeoSite را از اینجا مدیریت کنید.", "Manage the GeoIP and GeoSite files used by rules."),
    AssetEditor(R.drawable.nora_tab_settings, "نشانی منبع", "Source address",
        "نام و نشانی فایل مسیریابی را وارد کنید.", "Enter a name and URL for the routing file."),
    Backup(R.drawable.ic_backup_24dp, "نسخهٔ پشتیبان", "Configuration backup",
        "فایل پشتیبان ممکن است اطلاعات خصوصی داشته باشد؛ آن را امن نگه دارید.", "Backups may contain private data. Store them securely."),
    Logs(R.drawable.nora_report, "گزارش فنی", "Technical logs",
        "پیش از کپی یا اشتراک‌گذاری، اطلاعات حساس را بررسی کنید.", "Review logs for private data before copying or sharing."),
    Subscriptions(R.drawable.nora_tab_subscription, "منابع اشتراک", "Subscription sources",
        "اشتراک‌ها را مرتب، ویرایش یا به‌روزرسانی کنید.", "Order, edit, or refresh your subscription sources."),
    SubscriptionEditor(R.drawable.nora_tab_subscription, "تنظیم اشتراک", "Subscription details",
        "نشانی، تنظیمات دریافت و مسیر ورودی و خروجی اشتراک را ویرایش کنید.", "Edit the address, fetch settings, and proxy choices."),
    About(R.drawable.ic_about_24dp, "نورا و متن‌باز", "Nora and open source",
        "اطلاعات نسخه، مجوزها و پیوندهای رسمی در این بخش‌اند.", "Find version information, licenses, and official links."),
}

internal enum class NoraAdvancedSection(val fa: String, val en: String) {
    RuleIdentity("شناسه و دسترسی", "Identity and access"),
    RuleMatch("شرط‌های تطبیق", "Match conditions"),
    RuleAction("مسیر خروجی", "Outbound action"),
    AssetSource("اطلاعات منبع", "Source details"),
    BackupFiles("فایل‌ها و بازیابی", "Files and restore"),
    BackupMaintenance("مدیریت فضای ذخیره‌سازی", "Storage maintenance"),
    BackupRemote("ذخیره‌سازی WebDAV", "WebDAV storage"),
    SubscriptionIdentity("نام و نشانی", "Name and address"),
    SubscriptionRequest("درخواست‌های HTTP", "HTTP requests"),
    SubscriptionUpdates("فعال‌سازی و نوسازی", "Activation and refresh"),
    SubscriptionTransport("اتصال و پراکسی", "Connection and proxies"),
    AboutProject("پروژه و مجوزها", "Project and licenses"),
    AboutSupport("پشتیبانی و حریم خصوصی", "Support and privacy"),
    AboutVersion("اطلاعات نسخه", "Version information"),
}

@Composable
private fun noraAdvancedPersian(): Boolean =
    LocalConfiguration.current.locales[0].language == "fa"

/** Keep upstream search, tools, inset ownership, ViewModels and native back behavior intact. */
@Composable
internal fun NoraAdvancedDestination(
    page: NoraAdvancedPage,
    showOverview: Boolean = true,
    contentWindowInsets: WindowInsets,
    topBar: @Composable () -> Unit,
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val persian = noraAdvancedPersian()
    val compact = LocalConfiguration.current.screenHeightDp < 540
    Scaffold(
        contentWindowInsets = contentWindowInsets,
        containerColor = colors.surfaceContainerLow,
        topBar = {
            Column {
                topBar()
                if (showOverview && !compact) {
                    val shape = RoundedCornerShape(18.dp)
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                            .clip(shape).background(Brush.horizontalGradient(listOf(
                                colors.primaryContainer.copy(alpha = .64f), colors.surface)))
                            .border(1.dp, colors.outlineVariant.copy(alpha = .55f), shape)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NoraIconTile(page.icon, colors.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (persian) page.fa else page.en,
                                Modifier.semantics { heading() },
                                color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold)
                            Text(if (persian) page.hintFa else page.hintEn,
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        floatingActionButton = floatingActionButton,
        content = content,
    )
}

@Composable
internal fun NoraAdvancedGroup(section: NoraAdvancedSection, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(if (noraAdvancedPersian()) section.fa else section.en,
            Modifier.padding(start = 4.dp).semantics { heading() },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(colors.surface)
                .border(1.dp, colors.outlineVariant.copy(alpha = .48f), shape)
                .padding(vertical = 5.dp),
        ) { content() }
    }
}
