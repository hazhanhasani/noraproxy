package com.v2ray.ang.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.Utils

/** Keep subscription management inside NoraProxy; never open the upstream light-themed UI. */
internal object NoraGroupRepository {
    fun validateName(name: String): String? =
        if (name.isBlank() || name.length > 64)
            "نام گروه باید بین ۱ تا ۶۴ نویسه باشد"
        else null

    /** Renames without changing the URL, auto-update policy, or existing nodes. */
    suspend fun save(existing: SubscriptionCache?, label: String): String =
        NoraForegroundSubscriptions.mutateProfiles {
            val name = label.trim()
            require(validateName(name) == null) { "Invalid subscription group name" }
            val guid = existing?.guid ?: Utils.getUuid()
            // An editor can outlive its group. Never turn a deleted group into a new one.
            val item = if (existing == null) SubscriptionItem()
                else checkNotNull(MmkvManager.decodeSubscription(guid)).copy()
            item.remarks = name
            MmkvManager.encodeSubscription(guid, item)
            SettingsChangeManager.makeSetupGroupTab()
            guid
        }

    suspend fun remove(groupId: String) = NoraForegroundSubscriptions.mutateProfiles {
        require(groupId.isNotBlank()) { "Group ID is missing" }
        SettingsManager.removeSubscriptionWithDefault(groupId)
        SettingsChangeManager.makeSetupGroupTab()
    }
}

@Composable
internal fun NoraGroupEditorDialog(
    existing: SubscriptionCache?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    key(existing?.guid) {
        var name by rememberSaveable { mutableStateOf(existing?.subscription?.remarks.orEmpty()) }
        val error = NoraGroupRepository.validateName(name.trim())

        AlertDialog(
            onDismissRequest = { if (!busy) onDismiss() },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(if (existing == null) "گروه اشتراک جدید" else "ویرایش گروه اشتراک",
                    fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Text("تغییر نام، لینک اشتراک و سرورهای گروه را تغییر نمی‌دهد.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(256) },
                        enabled = !busy,
                        isError = error != null,
                        label = { Text("نام گروه") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (error != null) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onSave(name.trim()) },
                    enabled = !busy && error == null
                ) { Text(if (busy) "در حال ذخیره..." else "ذخیره", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = !busy) {
                    Text("انصراف", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
internal fun NoraDeleteGroupDialog(
    name: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("حذف گروه", color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Text(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                text = "گروه «$name» و تمام سرورهای آن حذف می‌شوند. این عملیات برگشت‌پذیر نیست.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(onClick = onDelete, enabled = !busy) {
                Text("حذف گروه", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("انصراف", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
