package com.example.noteapp.ui.together

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.KnownDevice
import com.example.noteapp.platform.qrCodeOf
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.together.DeviceInvitation
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.Invited
import com.example.noteapp.together.Joining
import com.example.noteapp.together.ShownCode
import com.example.noteapp.together.TogetherService
import com.example.noteapp.together.summary
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.components.SwitchRow
import com.example.noteapp.ui.library.ConfirmDialog
import org.jetbrains.compose.resources.stringResource

/** Before the name of a device. */
const val DEVICE_INVITE_TAG: String = "device-invite-"
const val DEVICE_FORGET_TAG: String = "device-forget-"
const val DEVICE_ADD_TAG: String = "device-add"
const val DEVICE_JOIN_TAG: String = "device-join"
const val DEVICE_LETTERS_TAG: String = "device-letters"
const val DEVICE_SHOW_LETTERS_TAG: String = "device-show-letters"
const val DEVICE_PAIRED_TAG: String = "device-paired"
const val DEVICE_COME_TAG: String = "device-come"
const val DEVICE_DECLINE_TAG: String = "device-decline"
const val DEVICES_REMEMBER_TAG: String = "devices-remember"

/** Whoever scans the code is paired with this device for as long as this is shown. */
@Composable
internal fun OpenDoor(devices: DeviceService) = DisposableEffect(devices) {
    devices.openDoor()
    onDispose { devices.closeDoor() }
}

/** The remembered devices, each to be asked into [noteId] with one press. */
@Composable
internal fun DevicesToInvite(devices: DeviceService, noteId: NoteId, /** Lets others come first. */ before: () -> Unit = {}) {
    val known = remembered(devices)
    if (known.isEmpty()) return
    val near by devices.near.collectAsState()
    val invited by devices.invited.collectAsState()
    Text(stringResource(Res.string.devices_title), style = MaterialTheme.typography.titleSmall)
    Column {
        for (device in known) {
            val state = invited[device.id to noteId]
            val words = when (state) {
                null -> if (device.id in near) stringResource(Res.string.devices_near) else null
                Invited.NOT_HERE -> stringResource(Res.string.devices_not_here)
                Invited.ASKED -> stringResource(Res.string.devices_asked)
                Invited.COMING -> stringResource(Res.string.devices_coming)
                Invited.DECLINED -> stringResource(Res.string.devices_declined)
            }
            SettingRow(device.name, detail = words) {
                if (state != Invited.NOT_HERE && state != Invited.ASKED) {
                    val label = stringResource(Res.string.devices_invite_one, device.name)
                    TextButton({ before(); devices.invite(device.id, noteId) }, Modifier.testTag(DEVICE_INVITE_TAG + device.name).semantics { contentDescription = label }) {
                        Text(stringResource(Res.string.devices_invite))
                    }
                }
            }
        }
    }
}

@Composable
private fun remembered(devices: DeviceService): List<KnownDevice> = devices.known.collectAsState(emptyList()).value

/** The short code, once somebody wants one: it is good for minutes only. */
@Composable
internal fun LettersToType(devices: DeviceService, noteId: NoteId?) {
    val code by devices.code.collectAsState()
    DisposableEffect(devices, noteId) { onDispose { devices.hideCode() } }
    val shown = code
    when (shown?.state) {
        ShownCode.State.MAKING -> Said(stringResource(Res.string.together_host_starting))
        ShownCode.State.ON -> {
            SelectionContainer {
                Text(shown.text, Modifier.testTag(DEVICE_LETTERS_TAG), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
            }
            Said(stringResource(Res.string.devices_letters_about))
        }
        ShownCode.State.USED -> Said(stringResource(Res.string.devices_letters_used))
        ShownCode.State.OVER -> Said(stringResource(Res.string.devices_letters_over))
        ShownCode.State.FAILED -> Said(stringResource(Res.string.devices_letters_failed), isTrouble = true)
        null -> Unit
    }
    if (shown?.state != ShownCode.State.ON && shown?.state != ShownCode.State.MAKING) {
        MenuRow(stringResource(Res.string.devices_show_letters), { devices.showCode(noteId) }, Modifier.testTag(DEVICE_SHOW_LETTERS_TAG), icon = Res.drawable.ic_edit)
    }
}

/** In the settings: who is remembered, one more, and one less. */
@Composable
internal fun DeviceSettings(together: TogetherService, devices: DeviceService) {
    val known = remembered(devices)
    val near by devices.near.collectAsState()
    val book by together.book.content.collectAsState()
    var isAdding by remember { mutableStateOf(false) }
    var isJoining by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf<KnownDevice?>(null) }
    SettingRow(stringResource(Res.string.devices_title), detail = stringResource(Res.string.devices_about))
    for (device in known) {
        SettingRow(
            device.name, detail = if (device.id in near) stringResource(Res.string.devices_near) else null,
            below = {
                // Only a device that others can come to has anything to allow.
                if (devices.canHost) AccessChoice(device) { devices.allow(device.id, it) }
                LookButton(device)
            },
        ) {
            val label = stringResource(Res.string.devices_forget_one, device.name)
            TextButton({ forgetting = device }, Modifier.testTag(DEVICE_FORGET_TAG + device.name).semantics { contentDescription = label }) { Text(stringResource(Res.string.devices_forget)) }
        }
    }
    if (devices.canHost) MenuRow(stringResource(Res.string.devices_add), { isAdding = true }, Modifier.testTag(DEVICE_ADD_TAG), icon = Res.drawable.ic_add)
    MenuRow(stringResource(Res.string.devices_enter), { isJoining = true }, Modifier.testTag(DEVICE_JOIN_TAG), icon = Res.drawable.ic_group)
    SwitchRow(
        stringResource(Res.string.devices_remember), book.remembersOthers, { on -> together.book.update { it.copy(remembersOthers = on) } },
        Modifier.testTag(DEVICES_REMEMBER_TAG), detail = stringResource(Res.string.devices_remember_about),
    )
    if (isAdding) AddDeviceDialog(together, devices) { isAdding = false }
    if (isJoining) JoinDialog(together) { isJoining = false }
    forgetting?.let { device ->
        ConfirmDialog(
            stringResource(Res.string.devices_forget_ask, device.name), stringResource(Res.string.devices_forget_about), stringResource(Res.string.devices_forget), { forgetting = null },
        ) { devices.forget(device.id); forgetting = null }
    }
}

/** Shows the code that pairs whoever scans it with this device, and stays until it is closed. */
@Composable
internal fun AddDeviceDialog(together: TogetherService, devices: DeviceService, onDone: () -> Unit) {
    val book by together.book.content.collectAsState()
    val door by devices.door.collectAsState()
    var added by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(devices) { devices.arrivals.collect { added = it.name } }
    OpenDoor(devices)
    AppDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(Res.string.devices_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(book.name, stringResource(Res.string.together_name), TOGETHER_NAME_TAG, { name -> together.book.update { it.copy(name = name) } })
                added?.let { Said(stringResource(Res.string.devices_paired, it), modifier = Modifier.testTag(DEVICE_PAIRED_TAG)) }
                val code = remember(door) { door?.let { qrCodeOf(it.text()) } }
                if (code == null) Said(stringResource(Res.string.devices_add_waiting)) else {
                    Said(stringResource(Res.string.devices_add_about))
                    QrPicture(code, Modifier.align(Alignment.CenterHorizontally))
                }
                LettersToType(devices, null)
            }
        },
        confirmButton = { TextButton(onDone) { Text(stringResource(Res.string.action_done)) } },
    )
}

/** Has remembered devices find this one while the app is on the screen, and asks when one of them invites. */
@Composable
fun InvitedByDevice() {
    val devices = LocalDevices.current ?: return
    val together = LocalTogether.current ?: return
    LifecycleStartEffect(devices) {
        devices.shown(true)
        onStopOrDispose { devices.shown(false) }
    }
    val invitation by devices.invitation.collectAsState()
    // It stays after the answer, until the note is here.
    var shown by remember { mutableStateOf<DeviceInvitation?>(null) }
    var waiting by remember { mutableStateOf<NoteId?>(null) }
    LaunchedEffect(invitation) { if (waiting == null) shown = invitation }
    val awaited = waiting
    LaunchedEffect(awaited) { if (awaited != null) { together.awaitArrival(awaited); waiting = null; shown = devices.invitation.value } }
    val one = shown ?: return
    fun close() { waiting = null; shown = devices.invitation.value }
    fun no() { if (awaited != null) together.end(awaited) else devices.answer(false); close() }
    AppDialog(
        onDismissRequest = ::no,
        title = { Text(stringResource(Res.string.devices_invites, one.device.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (one.title.isNotBlank()) Said(one.title)
                if (awaited == null) Said(stringResource(Res.string.devices_invites_about)) else {
                    val status = together.statusOf(awaited)
                    Said(stringResource(Res.string.together_waiting))
                    if (status != null && status.peers.isEmpty()) Said(status.words(), status.summary().isTrouble)
                }
            }
        },
        confirmButton = {
            if (awaited == null) TextButton({
                when (val joining = devices.answer(true)) {
                    is Joining.Here -> { together.show(joining.id); close() }
                    is Joining.Waiting -> waiting = joining.id
                    else -> close()
                }
            }, Modifier.testTag(DEVICE_COME_TAG)) { Text(stringResource(Res.string.together_join_button)) }
        },
        dismissButton = { TextButton(::no, Modifier.testTag(DEVICE_DECLINE_TAG)) { Text(stringResource(if (awaited == null) Res.string.devices_not_now else Res.string.action_cancel)) } },
    )
}
