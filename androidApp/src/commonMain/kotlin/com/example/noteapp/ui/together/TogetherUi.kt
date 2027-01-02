package com.example.noteapp.ui.together

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LiveStatus
import com.example.noteapp.core.live.PairLink
import com.example.noteapp.core.live.ShortCode
import com.example.noteapp.language.appText
import com.example.noteapp.platform.Features
import com.example.noteapp.platform.QrRead
import com.example.noteapp.platform.QrSquares
import com.example.noteapp.platform.copyText
import com.example.noteapp.platform.qrCodeOf
import com.example.noteapp.platform.rememberQrReader
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.Hosting
import com.example.noteapp.together.Joining
import com.example.noteapp.together.MeetingPlace
import com.example.noteapp.together.Pairing
import com.example.noteapp.together.TogetherService
import com.example.noteapp.together.TogetherState
import com.example.noteapp.together.summary
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.components.SwitchRow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Null where notes cannot be written together, as in most tests. */
val LocalTogether = staticCompositionLocalOf<TogetherService?> { null }

/** Null where [LocalTogether] is. */
val LocalDevices = staticCompositionLocalOf<DeviceService?> { null }

/** A computer that is the server whenever the app runs. Null on phones and tablets. */
val LocalMeetingPlace = staticCompositionLocalOf<MeetingPlace?> { null }

const val JOIN_NOTE_TAG: String = "library-join"
const val TOGETHER_BUTTON_TAG: String = "together-button"
const val TOGETHER_SERVER_TAG: String = "together-server"
const val TOGETHER_PASSWORD_TAG: String = "together-password"
const val TOGETHER_NAME_TAG: String = "together-name"
const val TOGETHER_BEGIN_TAG: String = "together-begin"
const val TOGETHER_STATUS_TAG: String = "together-status"
const val TOGETHER_INVITE_TAG: String = "together-invite"
const val TOGETHER_END_TAG: String = "together-end"
const val TOGETHER_AGAIN_TAG: String = "together-again"
const val TOGETHER_JOIN_FIELD_TAG: String = "together-join-field"
const val TOGETHER_JOIN_TAG: String = "together-join"
const val TOGETHER_CODE_TAG: String = "together-code"
const val TOGETHER_SCAN_TAG: String = "together-scan"
const val TOGETHER_HOST_TAG: String = "together-host"
const val TOGETHER_HOST_STOP_TAG: String = "together-host-stop"
const val TOGETHER_USE_SERVER_TAG: String = "together-use-server"
/** Before the address. */
const val TOGETHER_ADDRESS_TAG: String = "together-address-"
const val TOGETHER_INTERNET_TAG: String = "together-internet"
const val TOGETHER_OWN_SERVER_TAG: String = "together-own-server"

@Composable
fun LiveStatus.words(): String = when (summary()) {
    TogetherState.WITH_OTHERS ->
        if (catchingUp) stringResource(Res.string.together_catching_up) else stringResource(Res.string.together_with, peers.joinToString(", ") { it.name })
    TogetherState.ALONE -> stringResource(Res.string.together_alone)
    TogetherState.CONNECTING -> stringResource(Res.string.together_connecting)
    TogetherState.NOT_REACHED -> stringResource(Res.string.together_not_reached)
    TogetherState.NOT_A_SERVER -> stringResource(Res.string.together_not_a_server)
    TogetherState.PASSWORD -> stringResource(Res.string.together_wrong_password)
    TogetherState.NOBODY_THERE -> stringResource(Res.string.together_nobody)
    TogetherState.FULL -> stringResource(Res.string.together_full)
}

@Composable
private fun Hosting.words(): String = when (this) {
    Hosting.STARTING -> stringResource(Res.string.together_host_starting)
    Hosting.ON -> stringResource(if (Features.mouse) Res.string.together_hosting_computer else Res.string.together_hosting)
    Hosting.NO_NETWORK -> stringResource(Res.string.together_host_no_network)
    Hosting.FAILED -> stringResource(Res.string.together_host_failed)
}

internal val TogetherState.isTrouble: Boolean get() = this != TogetherState.WITH_OTHERS && this != TogetherState.ALONE && this != TogetherState.CONNECTING

/** The others are met for as long as the note is on the screen. */
@Composable
fun SharedWhileShown(together: TogetherService, noteId: NoteId?) {
    DisposableEffect(together, noteId) {
        noteId?.let(together::opened)
        onDispose { noteId?.let(together::closed) }
    }
}

@Composable
internal fun TogetherService.statusOf(noteId: NoteId?): LiveStatus? {
    val live by live.collectAsState()
    return live[noteId]?.status?.collectAsState()?.value
}

/** In the note's bar, only while it is written together. */
@Composable
fun TogetherButton(together: TogetherService, noteId: NoteId?, onOpen: () -> Unit) {
    val status = together.statusOf(noteId)
    val hosting by together.hosting.collectAsState()
    if (status == null) {
        // Asked to host, and nobody can come yet.
        val how = hosting[noteId]?.takeIf { it != Hosting.ON } ?: return
        IconAction(
            Res.drawable.ic_group, "${stringResource(Res.string.together_title)}. ${how.words()}", onOpen, Modifier.testTag(TOGETHER_BUTTON_TAG),
            tint = if (how == Hosting.STARTING) null else MaterialTheme.colorScheme.error,
        )
        return
    }
    val isTrouble = status.summary().isTrouble
    IconAction(
        Res.drawable.ic_group, "${stringResource(Res.string.together_title)}. ${status.words()}", onOpen, Modifier.testTag(TOGETHER_BUTTON_TAG),
        active = status.peers.isNotEmpty(), tint = if (isTrouble) MaterialTheme.colorScheme.error else null,
    )
}

@Composable
internal fun Said(text: String, isTrouble: Boolean = false, modifier: Modifier = Modifier) =
    Text(text, modifier, color = if (isTrouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)

@Composable
internal fun Field(value: String, label: String, tag: String, onChange: (String) -> Unit, hint: String? = null, type: KeyboardType = KeyboardType.Text, singleLine: Boolean = true) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth().testTag(tag), label = { Text(label) }, placeholder = hint?.let { { Text(it) } }, singleLine = singleLine,
    maxLines = if (singleLine) 1 else 4, keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
)

/** Beginning to write [noteId] together, and once it has begun, who is there and how others get there. */
@Composable
fun TogetherSheet(together: TogetherService, noteId: NoteId, onDismiss: () -> Unit) = AppSheet(onDismiss) {
    val book by together.book.content.collectAsState()
    val invite = remember(book) { together.book.inviteFor(noteId) }
    val hosting = together.hosting.collectAsState().value[noteId]
    val devices = LocalDevices.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetTitle(stringResource(Res.string.together_title))
        if (invite == null) {
            var server by remember { mutableStateOf(book.server) }
            var password by remember { mutableStateOf(together.book.passwordOf(book.server)) }
            var name by remember { mutableStateOf(book.name) }
            var isWrong by remember { mutableStateOf(false) }
            var usesServer by remember { mutableStateOf(!together.canHost) }
            Said(stringResource(Res.string.together_about))
            if (!usesServer) {
                Field(name, stringResource(Res.string.together_name), TOGETHER_NAME_TAG, { name = it })
                Button({ together.host(noteId, name) }, Modifier.testTag(TOGETHER_HOST_TAG), enabled = name.isNotBlank()) { Text(stringResource(Res.string.together_host)) }
                hosting?.let { Said(it.words(), isTrouble = it == Hosting.NO_NETWORK || it == Hosting.FAILED, Modifier.testTag(TOGETHER_STATUS_TAG)) }
                    ?: Said(stringResource(Res.string.together_host_about))
                if (devices != null && name.isNotBlank()) DevicesToInvite(devices, noteId) { together.host(noteId, name) }
                TextButton({ usesServer = true }, Modifier.testTag(TOGETHER_USE_SERVER_TAG)) { Text(stringResource(Res.string.together_use_server)) }
                InternetServerRow()
                return@Column
            }
            Field(server, stringResource(Res.string.together_server), TOGETHER_SERVER_TAG, { server = it; isWrong = false }, stringResource(Res.string.together_server_hint), KeyboardType.Uri)
            if (isWrong) Said(stringResource(Res.string.together_bad_server), isTrouble = true)
            Field(password, stringResource(Res.string.together_password), TOGETHER_PASSWORD_TAG, { password = it }, type = KeyboardType.Password)
            Field(name, stringResource(Res.string.together_name), TOGETHER_NAME_TAG, { name = it })
            Button({ isWrong = together.begin(noteId, server, name, password) == null }, Modifier.testTag(TOGETHER_BEGIN_TAG), enabled = server.isNotBlank() && name.isNotBlank()) {
                Text(stringResource(Res.string.together_begin))
            }
            InternetServerRow()
        } else if (noteId.value in book.hosted && hosting != Hosting.ON) {
            Said(hosting?.words() ?: stringResource(Res.string.together_host_stopped), isTrouble = hosting == Hosting.NO_NETWORK || hosting == Hosting.FAILED, Modifier.testTag(TOGETHER_STATUS_TAG))
            if (hosting == null || hosting == Hosting.FAILED) Button({ together.host(noteId, book.name) }, Modifier.testTag(TOGETHER_HOST_TAG)) { Text(stringResource(Res.string.together_host_again)) }
            if (hosting == Hosting.NO_NETWORK) HostStop(together, noteId)
            EndRow(together, noteId, onDismiss)
        } else {
            val status = together.statusOf(noteId) ?: LiveStatus(noteId)
            val summary = status.summary()
            Said(status.words(), summary.isTrouble, Modifier.testTag(TOGETHER_STATUS_TAG))
            if (summary == TogetherState.PASSWORD) {
                var password by remember { mutableStateOf(together.book.passwordOf(invite.server)) }
                Field(password, stringResource(Res.string.together_password), TOGETHER_PASSWORD_TAG, { password = it }, type = KeyboardType.Password)
                Button({ together.book.keepPassword(invite.server, password); together.again(noteId) }, Modifier.testTag(TOGETHER_AGAIN_TAG)) { Text(stringResource(Res.string.together_try_again)) }
            } else if (summary.isTrouble) {
                TextButton({ together.again(noteId) }, Modifier.testTag(TOGETHER_AGAIN_TAG)) { Text(stringResource(Res.string.together_try_again)) }
                // Whoever hosted has gone. Anyone who has the note can be next.
                if (together.canHost && hosting == null) TextButton({ together.host(noteId, book.name) }, Modifier.testTag(TOGETHER_HOST_TAG)) { Text(stringResource(Res.string.together_host)) }
            }
            if (hosting != null) Said(hosting.words())
            if (book.rules[noteId.value] != null) Said(stringResource(Res.string.rule_and_together))
            if (devices != null) DevicesToInvite(devices, noteId)
            Text(stringResource(Res.string.together_invitation), style = MaterialTheme.typography.titleSmall)
            Said(stringResource(Res.string.together_invitation_about))
            if (devices != null && hosting == Hosting.ON) OpenDoor(devices)
            val door = devices?.door?.collectAsState()?.value
            val code = remember(invite, door, book.remembersOthers) { qrCodeOf(devices?.codeText(noteId) ?: invite.text()) }
            if (code != null) {
                QrPicture(code, Modifier.align(Alignment.CenterHorizontally))
                Said(stringResource(Res.string.together_code_about))
            }
            SelectionContainer { Said(invite.text(), modifier = Modifier.testTag(TOGETHER_INVITE_TAG)) }
            MenuRow(stringResource(Res.string.together_copy), { copyText(appText(Res.string.together_invitation), invite.text(), secret = true) }, icon = Res.drawable.ic_content_copy)
            if (devices != null && devices.canShorten(noteId)) LettersToType(devices, noteId)
            if (hosting != null) {
                val addresses = together.hostAddresses
                if (addresses.size > 1) {
                    Said(stringResource(Res.string.together_host_address))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (address in addresses) FilterChip(address == invite.server, { together.hostAt(noteId, address) }, { Text(address) }, Modifier.testTag(TOGETHER_ADDRESS_TAG + address))
                    }
                }
                HostStop(together, noteId)
            }
            EndRow(together, noteId, onDismiss)
        }
    }
}

/** Not there yet, and says so: see docs/INTERNET-SERVER.md for how far it is. */
@Composable
private fun InternetServerRow() = SettingRow(stringResource(Res.string.internet_server), detail = stringResource(Res.string.internet_server_about)) {
    OutlinedButton({}, Modifier.testTag(TOGETHER_INTERNET_TAG), enabled = false) { Text(stringResource(Res.string.coming_soon)) }
}

@Composable
private fun HostStop(together: TogetherService, noteId: NoteId) =
    MenuRow(stringResource(Res.string.together_host_stop), { together.stopHosting(noteId) }, Modifier.testTag(TOGETHER_HOST_STOP_TAG), icon = Res.drawable.ic_close)

@Composable
private fun EndRow(together: TogetherService, noteId: NoteId, onDismiss: () -> Unit) {
    MenuRow(stringResource(Res.string.together_end), { together.end(noteId); onDismiss() }, Modifier.testTag(TOGETHER_END_TAG), icon = Res.drawable.ic_close, danger = true)
    Said(stringResource(Res.string.together_end_about))
}

/** Black on white in a dark theme too: not every camera reads it the other way round. */
@Composable
internal fun QrPicture(code: QrSquares, modifier: Modifier) {
    val words = stringResource(Res.string.together_code)
    Canvas(modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).testTag(TOGETHER_CODE_TAG).semantics { contentDescription = words; role = Role.Image }) { drawCode(code) }
}

internal fun DrawScope.drawCode(code: QrSquares) {
    drawRect(Color.White)
    // Four squares of white all round belong to it.
    val side = size.width / (code.size + 8)
    for (y in 0 until code.size) for (x in 0 until code.size) {
        // A hair larger, or thin white lines show between them.
        if (code.dark(x, y)) drawRect(Color.Black, Offset((x + 4) * side, (y + 4) * side), Size(side + 0.5f, side + 0.5f))
    }
}

/**
 * For the invitation that somebody was sent, which is [given] if it was opened outside the app. Stays until the note
 * is here. One that was scanned here is joined at once; one from outside only when the person says so.
 */
@Composable
fun JoinDialog(together: TogetherService, given: String = "", onDone: () -> Unit) {
    var text by remember { mutableStateOf(given) }
    var isUnread by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(together.book.content.value.name) }
    var joining by remember { mutableStateOf<Joining?>(null) }
    val devices = LocalDevices.current
    val scope = rememberCoroutineScope()
    var isAsking by remember { mutableStateOf(false) }
    var isCodeWrong by remember { mutableStateOf(false) }
    var remembered by remember { mutableStateOf<String?>(null) }
    val waiting = (joining as? Joining.Waiting)?.id
    LaunchedEffect(waiting) { if (waiting != null) { together.awaitArrival(waiting); onDone() } }
    val cancel = { waiting?.let(together::end); onDone() }
    fun use(what: String) {
        val link = PairLink.parse(what)
        if (devices == null || link == null || LiveInvite.parse(what) != null) {
            joining = together.join(what, name)
            if (link != null && joining.let { it is Joining.Here || it is Joining.Waiting }) devices?.pairToo(link)
            if (joining is Joining.Here) onDone()
        } else scope.launch {
            isAsking = true
            together.book.update { it.copy(name = name.trim()) }
            when (val answer = devices.pair(link)) {
                is Pairing.With -> remembered = answer.device.name
                is Pairing.Failed -> isCodeWrong = true
            }
            isAsking = false
        }
    }
    val join = {
        isCodeWrong = false
        val short = ShortCode.read(text)
        if (devices == null || short == null) use(text) else scope.launch {
            isAsking = true
            val stands = devices.redeem(short)
            isAsking = false
            stands.fold({ use(it) }, { isCodeWrong = true })
        }
        Unit
    }
    val scan = rememberQrReader { read ->
        isUnread = read == QrRead.Unavailable
        if (read is QrRead.Text) {
            text = read.text
            joining = null
            if (name.isNotBlank()) join()
        }
    }
    AppDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(Res.string.together_join)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (remembered != null) {
                    Said(stringResource(Res.string.devices_paired, remembered.orEmpty()), modifier = Modifier.testTag(DEVICE_PAIRED_TAG))
                } else if (waiting == null) {
                    if (scan != null) {
                        Button(scan, Modifier.testTag(TOGETHER_SCAN_TAG)) { Text(stringResource(Res.string.together_scan)) }
                        if (isUnread) Said(stringResource(Res.string.together_scan_failed), isTrouble = true)
                    }
                    Field(text, stringResource(Res.string.together_join_field), TOGETHER_JOIN_FIELD_TAG, { text = it; joining = null; isCodeWrong = false }, singleLine = false, type = KeyboardType.Uri)
                    Field(name, stringResource(Res.string.together_name), TOGETHER_NAME_TAG, { name = it })
                    if (isAsking) Said(stringResource(Res.string.together_connecting))
                    if (isCodeWrong) Said(stringResource(Res.string.devices_code_wrong), isTrouble = true)
                    if (joining == Joining.NotAnInvitation) Said(stringResource(Res.string.together_not_invitation), isTrouble = true)
                    if (joining == Joining.Locked) Said(stringResource(Res.string.together_note_locked), isTrouble = true)
                } else {
                    val status = together.statusOf(waiting)
                    Said(stringResource(Res.string.together_waiting))
                    if (status != null && status.peers.isEmpty()) Said(status.words(), status.summary().isTrouble, Modifier.testTag(TOGETHER_STATUS_TAG))
                }
            }
        },
        confirmButton = {
            if (remembered != null) {
                TextButton(onDone) { Text(stringResource(Res.string.action_done)) }
            } else if (waiting == null) {
                TextButton({ join() }, Modifier.testTag(TOGETHER_JOIN_TAG), enabled = !isAsking && text.isNotBlank() && name.isNotBlank()) {
                    Text(stringResource(Res.string.together_join_button))
                }
            }
        },
        dismissButton = { if (remembered == null) TextButton(cancel) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
fun TogetherSettings() {
    SettingRow(stringResource(Res.string.together_title), detail = "${stringResource(Res.string.together_about)} ${stringResource(Res.string.together_where)}")
    val together = LocalTogether.current
    LocalDevices.current?.let { if (together != null) DeviceSettings(together, it) }
    InternetServerRow()
    val place = LocalMeetingPlace.current ?: return
    val state by place.state.collectAsState()
    SwitchRow(
        stringResource(Res.string.together_own_server), state.isOn, place::set, Modifier.testTag(TOGETHER_OWN_SERVER_TAG),
        detail = when {
            state.isPortTaken -> stringResource(Res.string.together_port_taken)
            state.isOn -> stringResource(Res.string.together_own_server_on, state.addresses.joinToString(" / "), place.password)
            else -> stringResource(Res.string.together_own_server_detail)
        },
    )
}
