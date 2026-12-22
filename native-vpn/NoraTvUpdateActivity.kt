package com.v2ray.ang.ui.tv.updates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.main.NoraUpdateCard
import com.v2ray.ang.ui.main.NoraUpdater
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import androidx.compose.ui.res.stringResource

/** TV and phone use one package identity, one beta preference and one verified installer. */
class TvCheckUpdateActivity : BaseComponentActivity() {
    private var activeUpdater: NoraUpdater? = null

    override fun onResume() {
        super.onResume()
        activeUpdater?.resumeInstallationState()
    }

    @Composable
    override fun ScreenContent() {
        val updater = remember { NoraUpdater(applicationContext) }
        val state by updater.state.collectAsStateWithLifecycle()
        val back = remember { FocusRequester() }
        DisposableEffect(updater) {
            activeUpdater = updater
            onDispose {
                activeUpdater = null
                updater.dispose()
            }
        }
        LaunchedEffect(updater) {
            requestFocusWhenReady(back)
            updater.check()
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = ::finish, modifier = Modifier.focusRequester(back)) {
                Text(stringResource(R.string.action_back))
            }
            Text("NoraProxy", style = MaterialTheme.typography.headlineMedium)
            NoraUpdateCard(state, onBetaChange = updater::setBetaEnabled, onAction = {
                when {
                    state.confirmationReady -> updater.continueInstallation(this@TvCheckUpdateActivity)
                    state.installPending -> updater.cancelPendingInstallation()
                    state.downloaded -> updater.install()
                    state.available -> updater.download()
                    else -> updater.check()
                }
            }, onCancelInstall = updater::cancelPendingInstallation)
            if (state.available && state.notes.isNotBlank()) {
                Text(state.notes, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
