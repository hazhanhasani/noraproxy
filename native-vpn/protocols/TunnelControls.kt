package com.v2ray.ang.ui.main

import android.app.Activity
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class TunnelControls {
    var selection by mutableStateOf<String?>(null)
    var confirming by mutableStateOf<TunnelRow?>(null)
    var editing by mutableStateOf<TunnelRow?>(null)
    var deleting by mutableStateOf<TunnelRow?>(null)
    var exporting by mutableStateOf<TunnelRow?>(null)
}

@Composable
internal fun NativeProfileCard(row: TunnelRow, controls: TunnelControls, status: TunnelState,
                               canStart: Boolean, onSelect: () -> Unit) {
    if (!row.kind.available) return
    val mine = status.id == row.id
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(row.name, style = MaterialTheme.typography.titleMedium)
            Text(row.kind.label + if (mine && status.online) " · متصل" else
                if (mine && status.active) " · در حال بررسی" else
                if (row.id == controls.selection) " · انتخاب شده" else "")
            if (mine) status.issue?.let { Text(it.messageFa, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (mine && status.active) {
                    val context = LocalContext.current
                    TextButton(onClick = { NativeSession.stop(context) }, enabled = status.stage != Stage.STOPPING) {
                        Text("قطع")
                    }
                } else {
                    TextButton(onClick = { controls.selection = row.id; onSelect() }, enabled = canStart) { Text("انتخاب") }
                }
                TextButton(onClick = { controls.editing = row }, enabled = !mine || !status.active) { Text("ویرایش") }
                TextButton(onClick = { controls.exporting = row }) { Text("خروجی") }
                TextButton(onClick = { controls.deleting = row }, enabled = !mine || !status.active) { Text("حذف") }
            }
        }
    }
}

@Composable
internal fun TunnelDialogs(controls: TunnelControls, status: TunnelState, rows: List<TunnelRow>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    LaunchedEffect(Unit) {
        try { withContext(Dispatchers.IO) { TunnelVault.refresh(context) } }
        catch (_: Exception) { message(Failure.VAULT.messageFa) }
    }
    LaunchedEffect(status.stage, status.issue) {
        if (status.stage == Stage.FAILED) status.issue?.let { message(it.messageFa) }
    }
    var awaiting by rememberSaveable { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val attempt = awaiting
        awaiting = null
        if (attempt != null) NativeSession.permissionResult(attempt, it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(status, awaiting, rows) {
        if (status.stage != Stage.AUTHORIZING || awaiting != null) return@LaunchedEffect
        val row = rows.firstOrNull { it.id == status.id } ?: return@LaunchedEffect
        val attempt = status.authorization ?: return@LaunchedEffect
        try {
            val request = VpnService.prepare(context)
            if (NativeSession.state.value.authorization != attempt) return@LaunchedEffect
            if (request == null) NativeSession.launch(context, row.id, attempt)
            else if (status.permissionGrants >= 2) NativeSession.permissionResult(attempt, false)
            else {
                awaiting = attempt
                permission.launch(request)
            }
        } catch (e: TunnelFailure) {
            NativeSession.denied(e.issue, attempt)
        }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (awaiting == attempt) awaiting = null
            NativeSession.permissionResult(attempt, false)
        }
    }
    val secure = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)
    val attachment by SharedTunnel.attachment.collectAsStateWithLifecycle()
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val reference = SharedTunnel.attachment.value
        if (uri == null || !TunnelKind.OPENVPN.available) SharedTunnel.attachment.value = null
        else if (reference != null) scope.launch {
            try {
                val value = SharedTunnel.read(context, uri) ?: throw ProfileError("فایل پیوست معتبر نیست")
                val next = withContext(Dispatchers.IO) {
                    val text = reference.inline(value)
                    OpenAttachment.next(text).also { more ->
                        if (more == null) TunnelVault.save(context, text)
                    }
                }
                SharedTunnel.attachment.value = next
                if (next == null) message("پروفایل OpenVPN در لوکیشن‌ها ذخیره شد")
            } catch (e: ProfileError) {
                SharedTunnel.attachment.value = null
                message(e.hint)
            } catch (_: Exception) {
                SharedTunnel.attachment.value = null
                message(Failure.VAULT.messageFa)
            }
        }
    }
    attachment?.takeIf { TunnelKind.OPENVPN.available }?.let { ref ->
        AlertDialog(onDismissRequest = { SharedTunnel.attachment.value = null }, properties = secure,
            title = { Text("پیوست OpenVPN") },
            text = { Text("فقط برای پروفایل مورد اعتماد، فایل " + ref.fileName + " از نوع " + ref.kind +
                " را انتخاب کنید. محتوای فایل در پروفایل ذخیره می‌شود.") },
            confirmButton = { TextButton(onClick = { openDocument.launch(arrayOf("*/*")) }) { Text("انتخاب فایل") } },
            dismissButton = { TextButton(onClick = { SharedTunnel.attachment.value = null }) { Text("لغو") } })
    }
    controls.confirming?.takeIf { it.kind.available }?.let { row ->
        var open by remember(row.id) { mutableStateOf<OpenSpec?>(null) }
        var username by remember(row.id) { mutableStateOf("") }
        var password by remember(row.id) { mutableStateOf("") }
        var keyPassword by remember(row.id) { mutableStateOf("") }
        var info by remember(row.id) { mutableStateOf<String?>(null) }
        LaunchedEffect(row.id) {
            try {
                val spec = withContext(Dispatchers.IO) {
                    TunnelProfiles.parse(TunnelVault.get(context, row.id).body)
                }
                open = spec as? OpenSpec
                info = when (spec) {
                    is WireSpec -> "اتصال پس از تأیید تبادل کلید با همهٔ همتاها نمایش داده می‌شود. در صورت نیاز ترافیک ارسال کنید."
                    is OpenSpec -> "اتصال با موتور داخلی نورا انجام می‌شود. پس از برقراری تونل برای تأیید دریافت داده، یک صفحه را باز کنید." +
                        if (spec.advisory.isEmpty()) "" else "\nگزینه‌هایی که عیناً به موتور اعمال نمی‌شوند: " + spec.advisory.joinToString()
                    is SshSpec -> buildString {
                        append("تونل TCP و DNS از طریق SSH. سایر ترافیک UDP عبور نمی‌کند. اثر انگشت را با مدیر سرور بررسی کنید.\n")
                        append("SHA256:" + kotlin.io.encoding.Base64.Default.encode(spec.pin).trimEnd('='))
                        spec.local?.let { append("\nانتقال محلی " + it.listen + " ← " + it.host + " / " + it.target) }
                        spec.remote?.let { append("\nدسترسی سرور از پورت " + it.listen + " به پورت محلی " + it.target) }
                    }
                }
            } catch (_: Exception) { controls.confirming = null; message(Failure.VAULT.messageFa) }
        }
        val input = open?.let { OpenInput(it, username, password, keyPassword) }
        val ready = open?.let { input?.matches(it) == true } ?: true
        AlertDialog(onDismissRequest = { controls.confirming = null }, properties = secure,
            title = { Text("اتصال به " + row.name) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(info ?: "در حال بررسی")
                if (open?.promptLogin == true) {
                    OutlinedTextField(username, { username = it.take(1024) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        label = { Text("نام کاربری") })
                    OpenSecret(password, "رمز عبور") { password = it }
                }
                if (open?.promptKey == true) OpenSecret(keyPassword, "رمز کلید خصوصی") { keyPassword = it }
            } },
            confirmButton = { TextButton(enabled = info != null && ready && !status.active, onClick = {
                controls.confirming = null
                // Keep the in-flight result bound to its original attempt. Reserving creates a fresh grant budget.
                NativeSession.reserve(row, input)
            }) { Text("اتصال") } },
            dismissButton = { TextButton(onClick = { controls.confirming = null }) { Text("لغو") } })
    }
    controls.editing?.takeIf { it.kind.available }?.let { row ->
        var name by remember(row.id) { mutableStateOf(row.name) }
        var body by remember(row.id) { mutableStateOf<String?>(null) }
        var error by remember(row.id) { mutableStateOf<String?>(null) }
        var reveal by remember(row.id) { mutableStateOf(false) }
        LaunchedEffect(row.id) {
            try { body = withContext(Dispatchers.IO) { TunnelVault.get(context, row.id).body } }
            catch (_: Exception) { error = Failure.VAULT.messageFa }
        }
        AlertDialog(onDismissRequest = { controls.editing = null }, properties = secure,
            title = { Text("ویرایش پروفایل") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("نام") }, singleLine = true)
                TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "پنهان کردن" else "نمایش و تغییر اطلاعات محرمانه") }
                if (reveal && body != null) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(body.orEmpty(), { if (it.length <= TunnelProfiles.LIMIT) body = it },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        minLines = 4, maxLines = 10)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(enabled = body != null, onClick = {
                val value = body.orEmpty()
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { TunnelVault.save(context, value, row.id, name) }
                        controls.editing = null
                    } catch (e: ProfileError) { error = e.hint }
                    catch (_: Exception) { error = Failure.VAULT.messageFa }
                }
            }) { Text("ذخیره") } },
            dismissButton = { TextButton(onClick = { controls.editing = null }) { Text("لغو") } })
    }
    controls.deleting?.takeIf { it.kind.available }?.let { row ->
        AlertDialog(onDismissRequest = { controls.deleting = null }, title = { Text("حذف پروفایل") },
            text = { Text(row.name + " از این دستگاه حذف شود؟") },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { TunnelVault.delete(context, row.id) }
                        if (controls.selection == row.id) controls.selection = null
                        controls.deleting = null
                    } catch (_: Exception) { message(Failure.VAULT.messageFa) }
                }
            }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { controls.deleting = null }) { Text("لغو") } })
    }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    val writer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val id = exportId
        exportId = null
        if (uri != null && id != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val saved = TunnelVault.get(context, id)
                    checkProfile(saved.row.kind.available, NATIVE_PROFILE_UNAVAILABLE)
                    val data = saved.body.encodeToByteArray()
                    try { requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) } }
                    finally { data.fill(0) }
                }
                message("فایل ذخیره شد")
            } catch (_: Exception) { message("ذخیره فایل انجام نشد") }
        }
    }
    controls.exporting?.takeIf { it.kind.available }?.let { row ->
        AlertDialog(onDismissRequest = { controls.exporting = null }, title = { Text("خروجی محرمانه") },
            text = { Text("رمز عبور و کلیدها بدون رمزگذاری در فایل ذخیره خواهند شد. فقط در محل امن نگه دارید.") },
            confirmButton = { TextButton(onClick = {
                controls.exporting = null
                exportId = row.id
                writer.launch("Nora-" + row.id.take(6) + "." + row.kind.extension)
            }) { Text("انتخاب محل ذخیره") } },
            dismissButton = { TextButton(onClick = { controls.exporting = null }) { Text("لغو") } })
    }
}

@Composable
private fun OpenSecret(value: String, label: String, setValue: (String) -> Unit) {
    OutlinedTextField(value, { setValue(it.take(1024)) }, singleLine = true,
        label = { Text(label) },
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
}
