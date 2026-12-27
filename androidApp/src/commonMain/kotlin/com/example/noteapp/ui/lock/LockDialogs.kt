package com.example.noteapp.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.noteapp.language.appText
import com.example.noteapp.language.reason
import com.example.noteapp.lock.rememberFingerprintReader
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.copyText
import com.example.noteapp.platform.create
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.rememberFileAccess
import com.example.noteapp.platform.rememberFileSaver
import com.example.noteapp.platform.rememberNotice
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.system.SecureScreen
import com.example.noteapp.ui.theme.appColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.buffer
import okio.use
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.stringResource

/** Locking and opening notes, for the screens that offer it. Null where nothing can be locked, as in a test of a row. */
val LocalNoteLock = staticCompositionLocalOf<LockViewModel?> { null }

const val LOCK_PASSWORD_TAG: String = "lock-password"
const val LOCK_PASSWORD_AGAIN_TAG: String = "lock-password-again"
const val LOCK_CONFIRM_TAG: String = "lock-confirm"
const val LOCK_FORGOTTEN_TAG: String = "lock-forgotten"
const val LOCK_FINGERPRINT_TAG: String = "lock-fingerprint"
const val LOCK_CODE_TAG: String = "lock-code"
fun lockWordTag(place: Int): String = "lock-word-$place"
fun lockCheckTag(index: Int): String = "lock-check-$index"

/** Whatever is being asked about locked notes right now, over whichever screen is there. */
@Composable
fun LockDialogs(viewModel: LockViewModel) {
    val step by viewModel.step.collectAsState()
    val message by viewModel.message.collectAsState()
    val notice = rememberNotice()
    LaunchedEffect(message) {
        // Not a snackbar: this can be over any screen, and each has its own.
        message?.let { notice(it); viewModel.dismissMessage() }
    }
    val reading by viewModel.reading.collectAsState()
    val reader = rememberFingerprintReader()
    reading?.let { ask ->
        val title = stringResource(if (ask.toTurnOn) Res.string.lock_fingerprint_turn_on else Res.string.lock_fingerprint_open)
        LaunchedEffect(ask, reader) {
            if (reader != null) viewModel.fingerprintRead(ask, reader.read(ask.cipher, title))
        }
    }
    val now = step ?: return
    // The passwords too: they can be made visible.
    SecureScreen(now !is LockStep.Working)
    when (now) {
        is LockStep.Password -> PasswordDialog(now, viewModel::password, viewModel::forgotten, viewModel::readFingerprint, viewModel::dismiss)
        is LockStep.Code -> CodeDialog(now, viewModel::code, viewModel::dismiss)
        is LockStep.NewPassword -> NewPasswordDialog(now, viewModel::newPassword, viewModel::dismiss)
        is LockStep.ShowCode -> ShowCodeDialog(now.words, viewModel::codeKept, viewModel::dismiss)
        is LockStep.CheckCode -> CheckCodeDialog(now, viewModel::words, viewModel::showCodeAgain)
        is LockStep.Working -> WorkingDialog(now)
    }
}

@Composable
private fun Wrong(text: String) = Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Explained(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Confirm(label: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    if (busy) CircularProgressIndicator(Modifier.padding(horizontal = 16.dp).size(24.dp), strokeWidth = 2.dp)
    else TextButton(onClick, Modifier.testTag(LOCK_CONFIRM_TAG), enabled = enabled) { Text(label) }
}

@Composable
private fun Cancel(onClick: () -> Unit) = TextButton(onClick) { Text(stringResource(Res.string.action_cancel)) }

/** A box for a password, which can be looked at while it is typed. */
@Composable
private fun PasswordField(value: String, label: String, onChange: (String) -> Unit, modifier: Modifier, imeAction: ImeAction, onDone: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconAction(
                if (shown) Res.drawable.ic_visibility_off else Res.drawable.ic_visibility,
                stringResource(if (shown) Res.string.lock_hide_password else Res.string.lock_show_password), { shown = !shown },
            )
        },
        // The kind that tells a keyboard not to learn it.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

@Composable
private fun PasswordDialog(step: LockStep.Password, onPassword: (String) -> Unit, onForgotten: () -> Unit, onFingerprint: () -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // Not when a fingerprint is read first: the keyboard would come up behind that.
    LaunchedEffect(Unit) { if (!step.fingerprint) runCatching { focus.requestFocus() } }
    AppDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.card,
        title = { Text(stringResource(if (step.toOpen) Res.string.lock_open_title else Res.string.lock_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField(typed, stringResource(Res.string.lock_password), { typed = it }, Modifier.focusRequester(focus).testTag(LOCK_PASSWORD_TAG), ImeAction.Done) { onPassword(typed) }
                if (step.wrong) Wrong(stringResource(if (step.toOpen) Res.string.lock_wrong_for_note else Res.string.lock_wrong))
                if (step.fingerprint) PillButton(stringResource(Res.string.lock_fingerprint_use), onFingerprint, Modifier.testTag(LOCK_FINGERPRINT_TAG), icon = Res.drawable.ic_fingerprint, onCard = true)
                TextButton(onForgotten, Modifier.testTag(LOCK_FORGOTTEN_TAG)) { Text(stringResource(Res.string.lock_forgotten)) }
            }
        },
        confirmButton = { Confirm(stringResource(if (step.toOpen) Res.string.lock_unlock else Res.string.action_continue), typed.isNotEmpty(), step.busy) { onPassword(typed) } },
        dismissButton = { Cancel(onDismiss) },
    )
}

@Composable
private fun CodeDialog(step: LockStep.Code, onCode: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AppDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.card,
        title = { Text(stringResource(Res.string.lock_code)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Explained(stringResource(Res.string.lock_code_enter))
                OutlinedTextField(
                    typed, { typed = it }, Modifier.fillMaxWidth().testTag(LOCK_CODE_TAG),
                    label = { Text(stringResource(Res.string.lock_code_words)) }, minLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                )
                step.problem?.let { Wrong(it) }
            }
        },
        confirmButton = { Confirm(stringResource(Res.string.action_continue), typed.isNotBlank(), step.busy) { onCode(typed) } },
        dismissButton = { Cancel(onDismiss) },
    )
}

@Composable
private fun NewPasswordDialog(step: LockStep.NewPassword, onPassword: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val long = typed.length >= LockViewModel.LEAST_LENGTH
    val ready = long && typed == again
    AppDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.card,
        title = { Text(stringResource(if (step.first) Res.string.lock_first_title else Res.string.lock_new_password)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step.first) Explained(stringResource(Res.string.lock_first_about))
                PasswordField(typed, stringResource(Res.string.lock_password), { typed = it }, Modifier.testTag(LOCK_PASSWORD_TAG), ImeAction.Next) {}
                PasswordField(again, stringResource(Res.string.lock_password_again), { again = it }, Modifier.testTag(LOCK_PASSWORD_AGAIN_TAG), ImeAction.Done) { if (ready) onPassword(typed) }
                when {
                    typed.isEmpty() -> Unit
                    !long -> Explained(stringResource(Res.string.lock_password_short, LockViewModel.LEAST_LENGTH))
                    again.isNotEmpty() && !typed.startsWith(again) -> Wrong(stringResource(Res.string.lock_password_differs))
                    LockViewModel.isWeak(typed) -> Explained(stringResource(Res.string.lock_password_weak))
                }
                if (step.first) Explained(stringResource(Res.string.lock_first_warning))
            }
        },
        confirmButton = { Confirm(stringResource(Res.string.action_continue), ready, step.busy) { onPassword(typed) } },
        dismissButton = { Cancel(onDismiss) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShowCodeDialog(words: List<String>, onKept: () -> Unit, onDismiss: () -> Unit) {
    val notice = rememberNotice()
    val files = rememberFileAccess()
    val scope = rememberCoroutineScope()
    fun save(to: FileRef?, made: (List<String>) -> ByteArray) {
        if (to == null) return
        scope.launch {
            val failure = withContext(ioDispatcher) {
                runCatching { val bytes = made(words); checkNotNull(files.create(to)).buffer().use { it.write(bytes) } }.exceptionOrNull()
            }
            notice(if (failure == null) appText(Res.string.lock_code_saved) else appText(Res.string.export_failed, failure.reason()))
        }
    }
    val pdf = rememberFileSaver("application/pdf") { save(it) { words -> RecoverySheet.pdf(words) } }
    val picture = rememberFileSaver("image/png") { save(it, RecoverySheet::pictureFile) }
    val name = stringResource(Res.string.lock_sheet_file)
    AppDialog(
        // A touch beside it must not lose the only sight of the code.
        onDismissRequest = {},
        containerColor = appColors.card,
        title = { Text(stringResource(Res.string.lock_code)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Explained(stringResource(Res.string.lock_code_about))
                CodeWords(words)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(Res.string.action_copy), {
                        copyText(appText(Res.string.lock_sheet_title), words.joinToString(" "), secret = true)
                        notice(appText(Res.string.lock_code_copied))
                    }, icon = Res.drawable.ic_content_copy, onCard = true)
                    PillButton(stringResource(Res.string.lock_save_pdf), { pdf("$name.pdf") }, icon = Res.drawable.ic_picture_as_pdf, onCard = true)
                    PillButton(stringResource(Res.string.lock_save_picture), { picture("$name.png") }, icon = Res.drawable.ic_image, onCard = true)
                }
                Explained(stringResource(Res.string.lock_code_not_a_wallet))
            }
        },
        confirmButton = { Confirm(stringResource(Res.string.lock_code_have_it), enabled = true, busy = false, onClick = onKept) },
        dismissButton = { Cancel(onDismiss) },
    )
}

/** Down the left and then down the right, as on the printed sheet. */
@Composable
private fun CodeWords(words: List<String>) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(appColors.field).padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    for (column in words.withIndex().chunked((words.size + 1) / 2)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((place, word) in column) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${place + 1}.", Modifier.width(28.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(word, Modifier.testTag(lockWordTag(place)), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CheckCodeDialog(step: LockStep.CheckCode, onWords: (String, String) -> Unit, onBack: () -> Unit) {
    val typed = remember { listOf(mutableStateOf(""), mutableStateOf("")) }
    fun done() = onWords(typed[0].value, typed[1].value)
    AppDialog(
        onDismissRequest = {},
        containerColor = appColors.card,
        title = { Text(stringResource(Res.string.lock_check_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Explained(stringResource(Res.string.lock_check_about))
                step.places.forEachIndexed { index, place ->
                    OutlinedTextField(
                        typed[index].value, { typed[index].value = it }, Modifier.fillMaxWidth().testTag(lockCheckTag(index)),
                        label = { Text(stringResource(Res.string.lock_check_word, place + 1)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                            imeAction = if (index == 0) ImeAction.Next else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { done() }),
                    )
                }
                if (step.wrong) Wrong(stringResource(Res.string.lock_check_wrong))
            }
        },
        confirmButton = { Confirm(stringResource(Res.string.action_continue), typed.all { it.value.isNotBlank() }, busy = false, onClick = ::done) },
        dismissButton = { TextButton(onBack) { Text(stringResource(Res.string.lock_check_back)) } },
    )
}

@Composable
private fun WorkingDialog(step: LockStep.Working) = AppDialog(
    onDismissRequest = {},
    containerColor = appColors.card,
    title = { Text(stringResource(if (step.locking) Res.string.lock_locking else Res.string.lock_unlocking)) },
    text = {
        if (step.of == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator({ step.done / step.of.toFloat() }, Modifier.fillMaxWidth())
    },
    confirmButton = {},
)

/** What is where a locked note would be. */
@Composable
fun LockedPage(title: String, onUnlock: () -> Unit, modifier: Modifier = Modifier) = Blocked(
    Res.drawable.ic_lock, title.ifBlank { stringResource(Res.string.untitled_note) }, stringResource(Res.string.lock_is_locked), modifier,
) { PillButton(stringResource(Res.string.lock_unlock), onUnlock, Modifier.testTag(LOCK_UNLOCK_TAG), icon = Res.drawable.ic_lock_open, active = true) }

const val LOCK_UNLOCK_TAG: String = "lock-unlock"

/** The note is known, but what is in it is not on this device. */
@Composable
fun NotHerePage(title: String, fetching: Boolean, onTryAgain: () -> Unit, modifier: Modifier = Modifier) = Blocked(
    Res.drawable.ic_cloud_off, title, stringResource(if (fetching) Res.string.lock_fetching else Res.string.lock_not_here), modifier,
) {
    if (fetching) CircularProgressIndicator() else PillButton(stringResource(Res.string.lock_try_again), onTryAgain, icon = Res.drawable.ic_sync)
}

@Composable
private fun Blocked(icon: DrawableResource, title: String, text: String, modifier: Modifier, action: @Composable () -> Unit) = Column(
    modifier.padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    com.example.noteapp.ui.components.AppIcon(icon, null, Modifier.size(56.dp))
    Text(title, style = MaterialTheme.typography.titleLarge)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    action()
}
