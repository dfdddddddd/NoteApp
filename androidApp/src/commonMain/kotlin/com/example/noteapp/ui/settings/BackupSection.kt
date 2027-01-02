package com.example.noteapp.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.noteapp.backup.BackupService
import com.example.noteapp.backup.BackupStatus
import com.example.noteapp.backup.lastGoodWords
import com.example.noteapp.backup.words
import com.example.noteapp.backup.wordsForBackup
import com.example.noteapp.core.backup.BackupCopy
import com.example.noteapp.core.backup.DamagedCopyException
import com.example.noteapp.core.backup.KeptNote
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.language.DateStyle
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.language.dateText
import com.example.noteapp.platform.Features
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.SignInAnswer
import com.example.noteapp.sync.SyncService
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.name
import com.example.noteapp.sync.rememberSignInWindow
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.library.ConfirmDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

const val BACKUP_STATUS_TAG: String = "backup-status"
const val BACKUP_LAST_TAG: String = "backup-last"
const val BACKUP_NOW_TAG: String = "backup-now"
const val BACKUP_NOTES_TAG: String = "backup-notes"
const val BACKUP_STOP_TAG: String = "backup-stop"
const val BACKUP_CANCEL_TAG: String = "backup-cancel"
const val BACKUP_BRING_ALL_TAG: String = "backup-bring-all"
const val BACKUP_BRING_TAG: String = "backup-bring"
const val BACKUP_FORGET_TAG: String = "backup-forget"
const val BACKUP_SAID_TAG: String = "backup-said"
fun backupSignInTag(service: CloudService): String = "backup-sign-in-$service"
fun backupNoteTag(note: KeptNote): String = "backup-note-${note.id.value}"
fun backupCopyTag(copy: BackupCopy): String = "backup-copy-${copy.modifiedAtMillis}-${copy.tag}"

/** A second place for the notes, apart from the one they are synced with. */
@Composable
fun BackupSection(backup: BackupService) {
    val status by backup.status.collectAsState()
    val scope = rememberCoroutineScope()
    // Kept over the other app's window, as in SyncSection.
    var asking by rememberSaveable { mutableStateOf(CloudService.NONE) }
    fun answered(answer: SignInAnswer?) {
        if (asking != CloudService.NONE) backup.finishSignIn(asking, answer)
        asking = CloudService.NONE
    }
    val window = rememberSignInWindow(::answered)
    fun available() = backup.providers.filter { it.isAvailable }.map { it.service }
    var offered by remember { mutableStateOf(available()) }
    LaunchedEffect(backup) {
        while (backup.providers.isNotEmpty() && offered.none { it != CloudService.NAS }) { delay(1_000); offered = available() }
    }
    var nasOpen by rememberSaveable { mutableStateOf(false) }
    var nasTried by remember { mutableStateOf(false) }
    LaunchedEffect(status.signingIn, status.signInTrouble, nasTried) {
        if (nasTried && !status.signingIn) {
            if (status.signInTrouble == null && status.service == CloudService.NAS) nasOpen = false
            nasTried = false
        }
    }
    val nas = backup.nas
    if (nasOpen && nas != null) NasDialog(
        last = nas.last, connecting = status.signingIn, trouble = status.signInTrouble,
        onChange = backup::forgetSignInTrouble,
        onConnect = { typed -> scope.launch { backup.connectNas(typed).join(); nasTried = true } },
        onDismiss = { nasOpen = false; if (status.signingIn) backup.cancelSignIn(); backup.forgetSignInTrouble() },
        usualFolder = "home/NoteApp-backup",
    )
    var notesOpen by rememberSaveable { mutableStateOf(false) }
    if (notesOpen && status.isOn) BackupNotesDialog(backup) { notesOpen = false }
    BackupSectionContent(
        status = if (nasOpen) status.copy(signingIn = false, signInTrouble = null) else status,
        offered = offered,
        onSignIn = { service ->
            if (service == CloudService.NAS) { backup.forgetSignInTrouble(); nasOpen = true } else backup.signIn(service) { ask ->
                asking = service
                window(ask.question)
            }
        },
        onNow = { backup.request(all = true, byPerson = true) },
        onNotes = { notesOpen = true },
        onStop = { scope.launch { backup.stop() } },
        onCancelSignIn = backup::cancelSignIn,
    )
}

@Composable
fun BackupSectionContent(
    status: BackupStatus,
    offered: List<CloudService>,
    onSignIn: (CloudService) -> Unit,
    onNow: () -> Unit,
    onNotes: () -> Unit,
    onStop: () -> Unit,
    onCancelSignIn: () -> Unit = {},
) {
    var stopping by remember { mutableStateOf(false) }
    if (!status.isOn) {
        SettingRow(stringResource(Res.string.backup_title), detail = stringResource(Res.string.backup_off_detail))
        for (service in offered) {
            MenuRow(
                if (service == CloudService.NAS) stringResource(Res.string.sync_nas_use) else stringResource(Res.string.sync_sign_in_to, service.name()), { if (!status.signingIn) onSignIn(service) },
                Modifier.testTag(backupSignInTag(service)), icon = Res.drawable.ic_cloud_upload, trailing = Res.drawable.ic_keyboard_arrow_right,
            )
        }
    } else {
        SettingRow(stringResource(Res.string.backup_title), detail = listOfNotNull(status.service.name(), status.user?.label?.takeIf { it != status.service.name() }).joinToString(" · "))
        Text(
            status.words(), Modifier.testTag(BACKUP_STATUS_TAG), style = MaterialTheme.typography.bodyMedium,
            color = if (status.trouble != null && !status.running) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        status.lastGoodWords()?.let { Text(it, Modifier.testTag(BACKUP_LAST_TAG), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (Features.mobileData) Text(stringResource(Res.string.backup_network_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (status.trouble == SyncTrouble.SignIn || status.trouble is SyncTrouble.Server) MenuRow(
            stringResource(Res.string.sync_sign_in_again), { if (!status.signingIn) onSignIn(status.service) },
            Modifier.testTag(backupSignInTag(status.service)), icon = Res.drawable.ic_sync_problem,
        )
        if (status.trouble != SyncTrouble.SignIn) {
            MenuRow(stringResource(Res.string.backup_now), onNow, Modifier.testTag(BACKUP_NOW_TAG), icon = Res.drawable.ic_cloud_upload)
            MenuRow(stringResource(Res.string.backup_notes), onNotes, Modifier.testTag(BACKUP_NOTES_TAG), icon = Res.drawable.ic_history, trailing = Res.drawable.ic_keyboard_arrow_right)
        }
        MenuRow(stringResource(Res.string.backup_stop), { stopping = true }, Modifier.testTag(BACKUP_STOP_TAG), icon = Res.drawable.ic_cloud_off)
    }
    if (status.signingIn) {
        Text(stringResource(if (Features.browserBeside) Res.string.sync_signing_in_browser else Res.string.sync_signing_in), style = MaterialTheme.typography.bodyMedium)
        if (Features.browserBeside) MenuRow(stringResource(Res.string.action_cancel), onCancelSignIn, Modifier.testTag(BACKUP_CANCEL_TAG), icon = Res.drawable.ic_close)
    }
    status.signInTrouble?.let { Text(it.wordsForBackup(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    if (stopping) ConfirmDialog(
        title = stringResource(Res.string.backup_stop_title),
        body = stringResource(Res.string.backup_stop_body, status.user?.label?.takeIf { status.service == CloudService.NAS } ?: status.service.name()),
        confirmLabel = stringResource(Res.string.sync_stop_confirm),
        onDismiss = { stopping = false },
        onConfirm = { stopping = false; onStop() },
    )
}

private fun KeptNote.title(): String = entry?.title?.ifBlank { null } ?: appText(Res.string.untitled_note)
private fun whenEdited(at: Long) = "${dateText(at, DateStyle.SHORT_DAY_AND_YEAR)}, ${dateText(at, DateStyle.TIME)}"

private fun reasonOf(failure: Exception): String = when (failure) {
    is DamagedCopyException -> appText(Res.string.backup_damaged)
    else -> appText(Res.string.backup_not_reached, (SyncService.troubleOf(failure) ?: SyncTrouble.Offline).let { if (it is SyncTrouble.Said) it.message else it.wordsForBackup() })
}

/** What is in the backup, from every device, and the way back from it. */
@Composable
fun BackupNotesDialog(backup: BackupService, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf<List<KeptNote>?>(null) }
    var chosen by remember { mutableStateOf<KeptNote?>(null) }
    var copy by remember { mutableStateOf<BackupCopy?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    var confirmingAll by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }

    suspend fun look() {
        try { notes = backup.notes() } catch (left: CancellationException) { throw left } catch (failure: Exception) { said = reasonOf(failure) }
    }
    fun doing(what: String, block: suspend () -> String) {
        busy = what
        said = null
        scope.launch {
            try { said = block(); chosen = null; copy = null; look() }
            catch (left: CancellationException) { throw left }
            catch (failure: Exception) { said = reasonOf(failure) }
            finally { busy = null }
        }
    }
    fun missing(count: Int) = if (count == 0) "" else ". " + appCount(Res.plurals.backup_missing_files, count)
    suspend fun bring(note: KeptNote, which: BackupCopy) = backup.bringBack(note, which) { appText(Res.string.backup_copy_name, it.ifBlank { appText(Res.string.untitled_note) }) }

    LaunchedEffect(backup) { look() }
    val away = notes.orEmpty().filter { !it.isHere && !it.isInTrash }
    val note = chosen
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(note?.title() ?: stringResource(Res.string.backup_title)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (busy ?: said)?.let { Text(it, Modifier.testTag(BACKUP_SAID_TAG), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
                val all = notes
                when {
                    all == null -> if (said == null) Text(stringResource(Res.string.backup_loading))
                    all.isEmpty() -> Text(stringResource(Res.string.backup_empty))
                    note != null -> {
                        Text(stringResource(if (note.isHere || note.isInTrash) Res.string.backup_becomes_copy else Res.string.backup_which), style = MaterialTheme.typography.bodyMedium)
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(note.copies, { it.path }) { one ->
                                MenuRow(
                                    whenEdited(one.modifiedAtMillis), { copy = one }, Modifier.testTag(backupCopyTag(one)),
                                    icon = if (one.isLocked) Res.drawable.ic_lock else Res.drawable.ic_description, trailing = if (one == copy) Res.drawable.ic_check else null,
                                )
                            }
                            if (!note.isHere) item {
                                MenuRow(stringResource(Res.string.backup_forget), { if (busy == null) forgetting = true }, Modifier.testTag(BACKUP_FORGET_TAG), icon = Res.drawable.ic_delete_forever, danger = true)
                            }
                        }
                    }
                    else -> {
                        if (away.isNotEmpty()) MenuRow(
                            appCount(Res.plurals.backup_bring_all, away.size), { if (busy == null) confirmingAll = true }, Modifier.testTag(BACKUP_BRING_ALL_TAG), icon = Res.drawable.ic_restore_from_trash,
                        )
                        LazyColumn(Modifier.heightIn(max = 400.dp)) {
                            items(all, { it.id.value }) { one -> KeptRow(one) { if (busy == null) { said = null; chosen = one; copy = one.copies.first() } } }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (note != null) TextButton(
                {
                    val which = copy ?: return@TextButton
                    doing(appText(Res.string.backup_bringing)) { appText(Res.string.backup_brought, note.title()) + missing(bring(note, which).missingFiles) }
                },
                Modifier.testTag(BACKUP_BRING_TAG), enabled = busy == null && copy != null,
            ) { Text(stringResource(Res.string.backup_bring_confirm)) }
            else TextButton(onDismiss) { Text(stringResource(Res.string.action_close)) }
        },
        dismissButton = if (note == null) null else { { TextButton({ chosen = null; copy = null; said = null }, enabled = busy == null) { Text(stringResource(Res.string.action_back)) } } },
    )
    if (confirmingAll) ConfirmDialog(
        title = stringResource(Res.string.backup_bring_all_title), body = stringResource(Res.string.backup_bring_all_body),
        confirmLabel = stringResource(Res.string.backup_bring_confirm), onDismiss = { confirmingAll = false },
        onConfirm = {
            confirmingAll = false
            doing(appText(Res.string.backup_bringing)) {
                var back = 0
                var gaps = 0
                var failed = 0
                for ((index, one) in away.withIndex()) {
                    busy = "${appText(Res.string.backup_bringing)} ${index + 1}/${away.size}"
                    // A damaged one is no reason to leave the others where they are. Without a connection there is no going on.
                    try { gaps += bring(one, one.copies.first()).missingFiles; back += 1 } catch (_: DamagedCopyException) { failed += 1 }
                }
                appCount(Res.plurals.backup_brought_all, back) + missing(gaps) + if (failed == 0) "" else ". " + appCount(Res.plurals.backup_not_brought, failed)
            }
        },
    )
    if (forgetting && note != null) ConfirmDialog(
        title = stringResource(Res.string.confirm_delete_note_title), body = stringResource(Res.string.backup_forget_body, note.title()),
        confirmLabel = stringResource(Res.string.action_delete_forever), onDismiss = { forgetting = false },
        onConfirm = { forgetting = false; doing(appText(Res.string.backup_loading)) { backup.forget(note); "" } },
    )
}

@Composable
private fun KeptRow(note: KeptNote, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().testTag(backupNoteTag(note)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
) {
    Text(note.title(), style = MaterialTheme.typography.bodyLarge)
    val where = note.entry?.folders.orEmpty().joinToString(" / ") { it.name }.ifEmpty { null }
    val place = when {
        note.isInTrash -> stringResource(Res.string.backup_in_trash)
        !note.isHere -> stringResource(Res.string.backup_not_here)
        else -> null
    }
    Text(
        listOfNotNull(where, whenEdited(note.copies.first().modifiedAtMillis), appCount(Res.plurals.backup_copies, note.copies.size), place).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
