package com.v2ray.ang.ui.main

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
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
    0 -> "پاسخی دریافت نشد"
    429 -> "محدودیت موقت دریافت"
    in 500..599 -> "خطای موقت سرور"
    else -> "دریافت تأیید نشد · HTTP " + persianNumber(status.toString())
}

@Composable
private fun ReportCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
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
        ReportCard(if (enabled) "گزارش‌دهی روشن است" else "گزارش‌دهی خاموش است") {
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
        if (enabled) ReportCard("وضعیت ارسال") {
            val state = summary
            if (state == null) {
                Text(if (unavailable) "خواندن وضعیت ممکن نشد." else "در حال خواندن صف…", style = body)
            } else {
                Text(persianNumber(state.pending.values.sum().toString()) + " رخداد در صف",
                    color = colors.primary, style = MaterialTheme.typography.headlineSmall)
                state.pending.forEach { (event, count) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(event.label, Modifier.weight(1f), style = body)
                        Text(persianNumber(count.toString()), color = colors.primary)
                    }
                }
                if (state.pending.isNotEmpty()) Text(deliveryText(state.errorStatus), style = body)
                HorizontalDivider()
                Text("آخرین تأیید گزارش خطا", style = MaterialTheme.typography.labelLarge)
                Text(if (state.confirmedAt <= 0L) "هنوز تأییدی ثبت نشده" else persianNumber(
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT,
                        Locale.forLanguageTag("fa-IR")).format(Date(state.confirmedAt))),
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
                                NoraBugReports.onForeground(context)
                                note = "ارسال به زمان‌بندی اندروید سپرده شد. تأیید دریافت را اینجا بررسی کنید."
                                refresh++
                                delay(4000L)
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { note = "زمان‌بندی انجام نشد. دوباره تلاش کنید." }
                            finally { scheduling = false }
                        }
                    }, enabled = !busy && !scheduling, modifier = Modifier.fillMaxWidth()) {
                        Text(if (scheduling) "در حال پیگیری…" else "درخواست ارسال مجدد")
                    }
                    if (note.isNotBlank()) Text(note, style = body)
                }
            }
            TextButton(onClick = { refresh++ }) { Text("تازه‌سازی وضعیت") }
        }
        ReportCard("عیب‌یابی روی دستگاه") {
            Text("گزارش اتصال را قبل از کپی بخوانید. متن گزارش دستی، لینک اشتراک، نام سرور و ترافیک وارد صف خودکار نمی‌شوند.",
                color = colors.onSurfaceVariant, style = body)
            OutlinedButton(onClick = onDiagnostics, modifier = Modifier.fillMaxWidth()) { Text("مشاهدهٔ گزارش اتصال") }
        }
    }
}
