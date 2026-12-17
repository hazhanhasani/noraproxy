package com.v2ray.ang.ui.main

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import com.v2ray.ang.R
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val NoraBugEvent.label: String get() = when (this) {
    NoraBugEvent.NativeStart -> "شروع سرویس اتصال"
    NoraBugEvent.Prepare -> "آماده‌سازی اتصال"
    NoraBugEvent.Timeout -> "تأخیر در تأیید وضعیت"
    NoraBugEvent.InvalidConfig -> "کانفیگ نامعتبر"
    NoraBugEvent.Crash -> "توقف ناگهانی برنامه"
    NoraBugEvent.NativeCrash -> "توقف موتور اتصال"
    NoraBugEvent.Anr -> "پاسخ ندادن برنامه"
    NoraBugEvent.ActiveRouteProbeFailed -> "بی‌پاسخ ماندن مسیر"
    NoraBugEvent.UnderlyingNetworkLost -> "قطع شبکهٔ اصلی"
    NoraBugEvent.AutoRecoveryFailed -> "بازیابی ناموفق"
}

private fun deliveryText(status: Int?) = when (status ?: -1) {
    -1 -> "در صف ارسال"
    0 -> "پاسخ مقصد نرسید؛ اتصال اینترنت را بررسی کنید."
    429 -> "مقصد موقتاً گزارش بیشتری نمی‌پذیرد؛ بعداً دوباره تلاش کنید."
    in 500..599 -> "مقصد موقتاً در دسترس نیست؛ گزارش در صف می‌ماند."
    else -> "مقصد تحویل گزارش را تأیید نکرد."
}

private fun reportTime(millis: Long) = persianNumber(DateFormat.getDateTimeInstance(
    DateFormat.MEDIUM, DateFormat.SHORT, Locale.forLanguageTag("fa-IR")).format(Date(millis)))

@Composable
private fun ReportCard(title: String, icon: Int, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().animateContentSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NoraSectionTitle(icon, title)
            content()
        }
    }
}

@Composable
internal fun NoraReportCenter(
    enabled: Boolean, visible: Boolean, busy: Boolean, destination: String,
    onEnable: () -> Unit, onDisable: () -> Unit, onDiagnostics: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var summary by remember(enabled) { mutableStateOf<NoraBugReports.Summary?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var unavailable by remember(enabled) { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf(false) }
    var note by remember(enabled) { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val body = MaterialTheme.typography.bodyMedium
    LaunchedEffect(enabled, visible, refresh) {
        if (!enabled || !visible) return@LaunchedEffect
        for (check in 0..10) {
            val result = try { NoraBugReports.summary(context) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            summary = result
            unavailable = result == null
            // Poll only local storage, only while visible, for a bounded period.
            if (check == 10 || result == null || (result.pending.isEmpty() && !result.receiptPending)) break
            delay(3000L)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ReportCard(if (enabled) "گزارش‌دهی روشن است" else "گزارش‌دهی خاموش است", R.drawable.ic_privacy_24dp) {
            Text("با رضایت شما، تعداد خطاها، نسخهٔ نورا، سطح API اندروید و یک رسید تصادفی روزانه با وای‌فای یا دیتای موبایل ارسال می‌شود.",
                style = body, color = colors.onSurfaceVariant)
            Text(destination, color = colors.primary, style = MaterialTheme.typography.labelMedium)
            if (!enabled) Button(onClick = onEnable, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("بررسی و فعال‌سازی")
            } else {
                Text("با خاموش کردن، صف محلی پاک و ارسال‌های بعدی متوقف می‌شوند. درخواست در حال ارسال ممکن است به مقصد برسد.",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onDisable, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("توقف ارسال و پاک‌کردن صف")
                }
            }
        }
        if (enabled) ReportCard("وضعیت ارسال", R.drawable.nora_report) {
            val state = summary
            if (state == null) {
                Text(if (unavailable) "خواندن وضعیت ممکن نشد." else "در حال خواندن صف…", style = body)
            } else {
                val total = state.pending.values.sum()
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(46.dp).background(colors.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Text(persianNumber(total.toString()), color = colors.primary,
                            style = MaterialTheme.typography.titleLarge)
                    }
                    Text(if (total == 0) "صف خطاها خالی است" else "رخداد در صف ارسال",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
                state.pending.entries.sortedByDescending { it.value }.forEach { (event, count) ->
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(event.label, Modifier.weight(1f), style = body)
                            Text(persianNumber(count.toString()), color = colors.primary)
                        }
                        LinearProgressIndicator(progress = { count.toFloat() / total.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth().height(5.dp))
                    }
                }
                state.expiresAt?.let {
                    Text("مهلت قدیمی‌ترین بسته تا " + reportTime(it),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (state.pending.isNotEmpty()) Text(deliveryText(state.errorStatus), style = body)
                HorizontalDivider()
                Text("آخرین تأیید گزارش خطا", style = MaterialTheme.typography.labelLarge)
                Text(if (state.confirmedAt <= 0L) "هنوز تأییدی ثبت نشده" else reportTime(state.confirmedAt),
                    color = colors.onSurfaceVariant, style = body)
                Text("رسید فعالیت امروز · UTC", style = MaterialTheme.typography.labelLarge)
                Text(when {
                    state.receiptConfirmed -> "دریافت تأیید شد"
                    state.receiptPending -> deliveryText(state.receiptStatus)
                    else -> "رسید امروز ساخته نشده"
                }, color = colors.onSurfaceVariant, style = body)
                if (state.pending.isNotEmpty() || state.receiptPending) {
                    Text("نورا فقط با تأیید سرور گزارش را تحویل‌شده می‌داند. رخدادها تا ۴۸ ساعت در صف می‌مانند.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        scheduling = true
                        scope.launch {
                            try {
                                note = if (NoraBugReports.retryPending(context))
                                    "در صف اندروید است. زمان ارسال به اتصال و فاصلهٔ تلاش‌ها بستگی دارد."
                                else "موردی برای ارسال باقی نمانده است."
                                refresh++
                                delay(4000L)
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { note = "زمان‌بندی تأیید نشد. وضعیت را تازه کنید." }
                            finally { scheduling = false }
                        }
                    }, enabled = !busy && !scheduling, modifier = Modifier.fillMaxWidth()) {
                        Text(if (scheduling) "در حال پیگیری…" else "درخواست ارسال مجدد")
                    }
                    if (note.isNotBlank()) Text(note, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = body)
                }
            }
            TextButton(onClick = { refresh++ }) { Text("تازه‌سازی وضعیت") }
        }
        ReportCard("عیب‌یابی روی دستگاه", R.drawable.ic_stopwatch_24dp) {
            Text("این گزارش فقط وضعیت اتصال، نوع شبکه و نتیجهٔ سنجش را نشان می‌دهد. کپی کردن چیزی ارسال نمی‌کند. لینک اشتراک، نام سرور، رمز و کانفیگ در گزارش نیستند.",
                color = colors.onSurfaceVariant, style = body)
            OutlinedButton(onClick = onDiagnostics, modifier = Modifier.fillMaxWidth()) { Text("مشاهدهٔ گزارش اتصال") }
        }
    }
}
