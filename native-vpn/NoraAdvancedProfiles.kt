package com.v2ray.ang.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.ui.mobile.main.component.MainScreen as NativeProfilesScreen
import com.v2ray.ang.vm.MainViewModel

/**
 * Embed the pinned native manager with the host's ViewModel, action handler,
 * and activity-result launchers. No second Activity, database, or VPN session.
 */
@Composable
internal fun NoraAdvancedProfiles(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onBack: () -> Unit,
    onNativeAction: (MainAction) -> Unit = {},
) {
    // Search is stored in the shared ViewModel. Do not leave an invisible
    // filter active when returning to the simpler Nora view.
    DisposableEffect(mainViewModel) {
        onDispose {
            if (mainViewModel.uiState.value.searchQuery.isNotEmpty()) {
                mainViewModel.onAction(MainAction.Search(""))
            }
        }
    }

    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("بازگشت") }
                Text(
                    text = "مدیریت پیشرفتهٔ کانفیگ‌ها",
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        NativeProfilesScreen(
            mainViewModel = mainViewModel,
            onAction = { action ->
                onNativeAction(action)
                onAction(action)
            },
            onNavigate = { destination ->
                if (destination != MainDestination.Promotion) onNavigate(destination)
            },
        )
    }
}
