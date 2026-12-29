package com.example.noteapp.ui.together

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.LiveStatus
import com.example.noteapp.language.appText
import com.example.noteapp.platform.copyText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.together.Joining
import com.example.noteapp.together.MeetingPlace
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
import org.jetbrains.compose.resources.stringResource

/** Null where notes cannot be written together, as in most tests. */
val LocalTogether = staticCompositionLocalOf<TogetherService?> { null }

/** Null on phones and tablets. */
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

private val TogetherState.isTrouble: Boolean get() = this != TogetherState.WITH_OTHERS && this != TogetherState.ALONE && this != TogetherState.CONNECTING

/** The others are met for as long as the note is on the screen. */
@Composable
fun SharedWhileShown(together: TogetherService, noteId: NoteId?) {
    DisposableEffect(together, noteId) {
        noteId?.let(together::opened)
        onDispose { noteId?.let(together::closed) }
    }
}

@Composable
private fun TogetherService.statusOf(noteId: NoteId?): LiveStatus? {
    val live by live.collectAsState()
    return live[noteId]?.status?.collectAsState()?.value
}

/** In the note's bar, only while it is written together. */
@Composable
fun TogetherButton(together: TogetherService, noteId: NoteId?, onOpen: () -> Unit) {
    val status = together.statusOf(noteId) ?: return
    val isTrouble = status.summary().isTrouble
    IconAction(
        Res.drawable.ic_group, "${stringResource(Res.string.together_title)}. ${status.words()}", onOpen, Modifier.testTag(TOGETHER_BUTTON_TAG),
        active = status.peers.isNotEmpty(), tint = if (isTrouble) MaterialTheme.colorScheme.error else null,
    )
}

@Composable
private fun Said(text: String, isTrouble: Boolean = false, modifier: Modifier = Modifier) =
    Text(text, modifier, color = if (isTrouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Field(value: String, label: String, tag: String, onChange: (String) -> Unit, hint: String? = null, type: KeyboardType = KeyboardType.Text, singleLine: Boolean = true) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth().testTag(tag), label = { Text(label) }, placeholder = hint?.let { { Text(it) } }, singleLine = singleLine,
    maxLines = if (singleLine) 1 else 4, keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
)

/** Beginning to write [noteId] together, and once it has begun, who is there and how others get there. */
@Composable
fun TogetherSheet(together: TogetherService, noteId: NoteId, onDismiss: () -> Unit) = AppSheet(onDismiss) {
    val book by together.book.content.collectAsState()
    val invite = remember(book) { together.book.inviteFor(noteId) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetTitle(stringResource(Res.string.together_title))
        if (invite == null) {
            var server by remember { mutableStateOf(book.server) }
            var password by remember { mutableStateOf(together.book.passwordOf(book.server)) }
            var name by remember { mutableStateOf(book.name) }
            var isWrong by remember { mutableStateOf(false) }
            Said(stringResource(Res.string.together_about))
            Field(server, stringResource(Res.string.together_server), TOGETHER_SERVER_TAG, { server = it; isWrong = false }, stringResource(Res.string.together_server_hint), KeyboardType.Uri)
            if (isWrong) Said(stringResource(Res.string.together_bad_server), isTrouble = true)
            Field(password, stringResource(Res.string.together_password), TOGETHER_PASSWORD_TAG, { password = it }, type = KeyboardType.Password)
            Field(name, stringResource(Res.string.together_name), TOGETHER_NAME_TAG, { name = it })
            Button({ isWrong = together.begin(noteId, server, name, password) == null }, Modifier.testTag(TOGETHER_BEGIN_TAG), enabled = server.isNotBlank() && name.isNotBlank()) {
                Text(stringResource(Res.string.together_begin))
            }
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
            }
            Text(stringResource(Res.string.together_invitation), style = MaterialTheme.typography.titleSmall)
            Said(stringResource(Res.string.together_invitation_about))
            SelectionContainer { Said(invite.text(), modifier = Modifier.testTag(TOGETHER_INVITE_TAG)) }
            MenuRow(stringResource(Res.string.together_copy), { copyText(appText(Res.string.together_invitation), invite.text(), secret = true) }, icon = Res.drawable.ic_content_copy)
            MenuRow(stringResource(Res.string.together_end), { together.end(noteId); onDismiss() }, Modifier.testTag(TOGETHER_END_TAG), icon = Res.drawable.ic_close, danger = true)
            Said(stringResource(Res.string.together_end_about))
        }
    }
}

/** For the invitation that somebody was sent. Stays until the note is here. */
@Composable
fun JoinDialog(together: TogetherService, onDone: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(together.book.content.value.name) }
    var joining by remember { mutableStateOf<Joining?>(null) }
    val waiting = (joining as? Joining.Waiting)?.id
    LaunchedEffect(waiting) { if (waiting != null) together.arrivals.collect { if (it == waiting) onDone() } }
    val cancel = { waiting?.let(together::end); onDone() }
    AppDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(Res.string.together_join)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (waiting == null) {
                    Field(text, stringResource(Res.string.together_join_field), TOGETHER_JOIN_FIELD_TAG, { text = it; joining = null }, singleLine = false, type = KeyboardType.Uri)
                    Field(name, stringResource(Res.string.together_name), TOGETHER_NAME_TAG, { name = it })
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
            if (waiting == null) {
                TextButton({ joining = together.join(text, name); if (joining is Joining.Here) onDone() }, Modifier.testTag(TOGETHER_JOIN_TAG), enabled = text.isNotBlank() && name.isNotBlank()) {
                    Text(stringResource(Res.string.together_join_button))
                }
            }
        },
        dismissButton = { TextButton(cancel) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
fun TogetherSettings() {
    SettingRow(stringResource(Res.string.together_title), detail = "${stringResource(Res.string.together_about)} ${stringResource(Res.string.together_where)}")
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
