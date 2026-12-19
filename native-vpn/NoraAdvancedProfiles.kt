package com.v2ray.ang.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            NoraAdvancedProfilesHeader(onBack)
            Box(Modifier.weight(1f).fillMaxWidth()) {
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
    }
}

@Composable
private fun NoraAdvancedProfilesHeader(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        border = BorderStroke(1.dp, colors.primary.copy(alpha = .24f)),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            TextButton(onClick = onBack) { Text("بازگشت به تنظیمات") }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "پروفایل‌های اتصال",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "برای جست‌وجو، افزودن یا ویرایش پروفایل‌ها از ابزارهای پایین استفاده کن.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
