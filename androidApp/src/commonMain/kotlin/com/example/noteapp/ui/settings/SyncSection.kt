package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.platform.Features
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.SignInAnswer
import com.example.noteapp.sync.SyncService
import com.example.noteapp.sync.SyncStatus
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.name
import com.example.noteapp.sync.rememberSignInWindow
import com.example.noteapp.sync.words
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.RowLine
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.library.ConfirmDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

const val SYNC_STATUS_TAG: String = "sync-status"
const val SYNC_NOW_TAG: String = "sync-now"
const val SYNC_STOP_TAG: String = "sync-stop"
const val SYNC_CANCEL_TAG: String = "sync-cancel"
const val SYNC_SETUP_TAG: String = "sync-setup"
fun syncSignInTag(service: CloudService): String = "sync-sign-in-$service"

/** How the app is made known to a service, where the person can do that after it was built. */
@Composable
expect fun SyncSetup()

@Composable
fun SyncSection(sync: SyncService, network: SyncNetwork, onNetwork: (SyncNetwork) -> Unit) {
    val status by sync.status.collectAsState()
    val scope = rememberCoroutineScope()
    // Kept over the other app's window: ours may not be there any more when it closes.
    var asking by rememberSaveable { mutableStateOf(CloudService.NONE) }
    fun answered(answer: SignInAnswer?) {
        if (asking != CloudService.NONE) sync.finishSignIn(asking, answer)
        asking = CloudService.NONE
    }
    val window = rememberSignInWindow(::answered)
    var offered by remember { mutableStateOf(sync.providers.filter { it.isAvailable }.map { it.service }) }
    // The person is told what to put where. It is found without leaving this screen.
    LaunchedEffect(sync) {
        while (offered.none { it != CloudService.NAS }) {
            delay(1_000)
            offered = sync.providers.filter { it.isAvailable }.map { it.service }
        }
    }
    var nasOpen by rememberSaveable { mutableStateOf(false) }
    var nasTried by remember { mutableStateOf(false) }
    // Connected: there is nothing more to ask.
    LaunchedEffect(status.signingIn, status.signInTrouble, nasTried) {
        if (nasTried && !status.signingIn) {
            if (status.signInTrouble == null && status.service == CloudService.NAS) nasOpen = false
            nasTried = false
        }
    }
    val nas = sync.nas
    if (nasOpen && nas != null) NasDialog(
        last = nas.last, connecting = status.signingIn, trouble = status.signInTrouble,
        onChange = sync::forgetSignInTrouble,
        onConnect = { typed -> scope.launch { sync.connectNas(typed).join(); nasTried = true } },
        onDismiss = { nasOpen = false; if (status.signingIn) sync.cancelSignIn(); sync.forgetSignInTrouble() },
    )
    SyncSectionContent(
        // While it is asked about the NAS, that is where it says how it goes.
        status = if (nasOpen) status.copy(signingIn = false, signInTrouble = null) else status,
        offered = offered,
        network = network,
        onNetwork = { onNetwork(it); sync.request() },
        onSignIn = { service ->
            if (service == CloudService.NAS) { sync.forgetSignInTrouble(); nasOpen = true } else sync.signIn(service) { ask ->
                asking = service
                window(ask.question)
            }
        },
        onSyncNow = { sync.request(byPerson = true) },
        onStop = { scope.launch { sync.signOut() } },
        onCancelSignIn = sync::cancelSignIn,
    )
}

@Composable
fun SyncSectionContent(
    status: SyncStatus,
    offered: List<CloudService>,
    network: SyncNetwork,
    onNetwork: (SyncNetwork) -> Unit,
    onSignIn: (CloudService) -> Unit,
    onSyncNow: () -> Unit,
    onStop: () -> Unit,
    onCancelSignIn: () -> Unit = {},
) {
    var stopping by remember { mutableStateOf(false) }
    if (!status.isOn) {
        SettingRow(stringResource(Res.string.sync_service), detail = stringResource(Res.string.sync_off_detail))
        if (offered.none { it != CloudService.NAS }) Column(Modifier.testTag(SYNC_SETUP_TAG)) { SyncSetup() }
        for (service in offered) {
            MenuRow(
                if (service == CloudService.NAS) stringResource(Res.string.sync_nas_use) else stringResource(Res.string.sync_sign_in_to, service.name()), { if (!status.signingIn) onSignIn(service) },
                Modifier.testTag(syncSignInTag(service)), icon = Res.drawable.ic_cloud_upload, trailing = Res.drawable.ic_keyboard_arrow_right,
            )
        }
    } else {
        SettingRow(stringResource(Res.string.sync_service), detail = listOfNotNull(status.service.name(), status.user?.label?.takeIf { it != status.service.name() }).joinToString(" · "))
        Text(
            status.words(),
            Modifier.testTag(SYNC_STATUS_TAG),
            style = MaterialTheme.typography.bodyMedium,
            color = if (status.trouble != null && !status.running) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        if (status.trouble == SyncTrouble.SignIn || status.trouble is SyncTrouble.Server) {
            MenuRow(
                stringResource(Res.string.sync_sign_in_again), { if (!status.signingIn) onSignIn(status.service) },
                Modifier.testTag(syncSignInTag(status.service)), icon = Res.drawable.ic_sync_problem,
            )
        }
        // A disk that is back is reason enough to try again.
        if (status.trouble != SyncTrouble.SignIn) {
            MenuRow(stringResource(Res.string.sync_now), onSyncNow, Modifier.testTag(SYNC_NOW_TAG), icon = Res.drawable.ic_sync)
        }
        MenuRow(stringResource(Res.string.sync_stop), { stopping = true }, Modifier.testTag(SYNC_STOP_TAG), icon = Res.drawable.ic_cloud_off)
    }
    if (status.signingIn) {
        Text(stringResource(if (Features.browserBeside) Res.string.sync_signing_in_browser else Res.string.sync_signing_in), style = MaterialTheme.typography.bodyMedium)
        if (Features.browserBeside) MenuRow(stringResource(Res.string.action_cancel), onCancelSignIn, Modifier.testTag(SYNC_CANCEL_TAG), icon = Res.drawable.ic_close)
    }
    status.signInTrouble?.let { Text(it.words(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    if (Features.mobileData) {
        RowLine()
        ChoiceRow(
            stringResource(Res.string.sync_network),
            listOf(
                SyncNetwork.WIFI_ONLY to stringResource(Res.string.sync_network_wifi),
                SyncNetwork.WIFI_FOR_BIG_FILES to stringResource(Res.string.sync_network_big_wifi),
                SyncNetwork.EVERYTHING to stringResource(Res.string.sync_network_all),
            ),
            network, onNetwork, detail = stringResource(Res.string.sync_network_detail),
        )
    }
    if (stopping) {
        ConfirmDialog(
            title = stringResource(Res.string.sync_stop_title),
            body = stringResource(Res.string.sync_stop_body, status.user?.label?.takeIf { status.service == CloudService.NAS } ?: status.service.name()),
            confirmLabel = stringResource(Res.string.sync_stop_confirm),
            onDismiss = { stopping = false },
            onConfirm = { stopping = false; onStop() },
        )
    }
}
