package com.example.noteapp.ui.together

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.DeviceMessage
import com.example.noteapp.core.live.KnownDevice
import com.example.noteapp.core.live.NoteAccess
import com.example.noteapp.core.live.NoteRule
import com.example.noteapp.core.workspace.TabId
import com.example.noteapp.di.inject
import com.example.noteapp.export.NoteExportRunner
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.language.DateStyle
import com.example.noteapp.language.dateText
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.together.BorrowedNote
import com.example.noteapp.together.BorrowingService
import com.example.noteapp.together.LendingService
import com.example.noteapp.together.TogetherService
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.components.SwitchRow
import com.example.noteapp.ui.history.PagesOf
import com.example.noteapp.ui.history.VersionView
import com.example.noteapp.ui.library.ConfirmDialog
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.theme.appColors
import com.example.noteapp.ui.workspace.noteEditors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** Null where [LocalTogether] is. */
val LocalLending = staticCompositionLocalOf<LendingService?> { null }
val LocalBorrowing = staticCompositionLocalOf<BorrowingService?> { null }

const val VISITORS_BUTTON_TAG: String = "visitors-button"
/** Before the name of a device. */
const val VISITOR_STOP_TAG: String = "visitor-stop-"
const val BROWSE_TAG: String = "browse-"
const val ACCESS_TAG: String = "device-access-"
const val BROWSE_STATE_TAG: String = "browse-state"
/** Before the title of a note, and before the name of a folder. */
const val BROWSE_NOTE_TAG: String = "browse-note-"
const val BROWSE_FOLDER_TAG: String = "browse-folder-"
const val BROWSE_DISCARD_TAG: String = "browse-discard-"
const val RULE_TAG: String = "rule-"

// ---------------------------------------------------------------- the owner's side

@Composable
internal fun AccessChoice(device: KnownDevice, onChange: (NoteAccess) -> Unit) = Column {
    Text(stringResource(Res.string.access_title), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ChoicePills(
        listOf(
            NoteAccess.NOTHING to stringResource(Res.string.access_nothing),
            NoteAccess.READ to stringResource(Res.string.access_read),
            NoteAccess.EDIT to stringResource(Res.string.access_edit),
        ),
        device.access, onChange, tagOf = { "$ACCESS_TAG${device.name}-$it" },
    )
    if (device.access != NoteAccess.NOTHING) Text(stringResource(Res.string.access_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Only while somebody is looking at the notes here. */
@Composable
fun VisitorsButton() {
    val lending = LocalLending.current ?: return
    val visits by lending.visits.collectAsState()
    var isOpen by remember { mutableStateOf(false) }
    if (visits.isNotEmpty()) {
        IconAction(
            Res.drawable.ic_visibility, stringResource(Res.string.visitors_are, visits.joinToString(", ") { it.name }), { isOpen = true },
            Modifier.testTag(VISITORS_BUTTON_TAG), active = true,
        )
    }
    if (isOpen) VisitorsSheet(lending) { isOpen = false }
}

@Composable
internal fun VisitorsSheet(lending: LendingService, onDismiss: () -> Unit) = AppSheet(onDismiss) {
    val visits by lending.visits.collectAsState()
    val devices = LocalDevices.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
        SheetTitle(stringResource(Res.string.visitors_title))
        if (visits.isEmpty()) Said(stringResource(Res.string.visitors_nobody))
        for (visit in visits) {
            val untitled = stringResource(Res.string.untitled_note)
            val open = visit.notes.joinToString(", ") { it.title.ifBlank { untitled } }
            SettingRow(visit.name, detail = if (visit.notes.isEmpty()) stringResource(Res.string.visitors_list) else stringResource(Res.string.visitors_note, open)) {
                if (devices != null) TextButton({ devices.allow(visit.deviceId, NoteAccess.NOTHING) }, Modifier.testTag(VISITOR_STOP_TAG + visit.name)) { Text(stringResource(Res.string.visitors_stop)) }
            }
        }
        if (visits.isNotEmpty()) Said(stringResource(Res.string.visitors_about))
    }
}

/** Which other devices may edit one note. */
@Composable
internal fun RuleDialog(together: TogetherService, noteId: NoteId, onDone: () -> Unit) {
    val book by together.book.content.collectAsState()
    val rule = book.rules[noteId.value] ?: NoteRule()
    AppDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(Res.string.rule_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoicePills(
                    listOf(
                        NoteRule.Who.NOBODY to stringResource(Res.string.rule_nobody),
                        NoteRule.Who.CHOSEN to stringResource(Res.string.rule_chosen),
                        NoteRule.Who.ALL to stringResource(Res.string.rule_all),
                    ),
                    rule.who, { who -> together.book.setRule(noteId, rule.copy(who = who)) }, tagOf = { "$RULE_TAG$it" },
                )
                if (rule.who == NoteRule.Who.CHOSEN) for (device in book.devices) {
                    SwitchRow(
                        device.name, device.id in rule.devices,
                        { on -> together.book.setRule(noteId, rule.copy(devices = if (on) rule.devices + device.id else rule.devices - device.id)) },
                        Modifier.testTag(RULE_TAG + device.name),
                        detail = if (device.access == NoteAccess.EDIT) null else stringResource(Res.string.rule_not_by_device),
                    )
                }
                Said(stringResource(Res.string.rule_about))
            }
        },
        confirmButton = { TextButton(onDone) { Text(stringResource(Res.string.action_done)) } },
    )
}

// ---------------------------------------------------------------- the visitor's side

@Composable
internal fun LookButton(device: KnownDevice) {
    val borrowing = LocalBorrowing.current ?: return
    val access by borrowing.access.collectAsState()
    val left by borrowing.undelivered.collectAsState()
    if ((access[device.id] ?: NoteAccess.NOTHING) == NoteAccess.NOTHING && left.none { it.deviceId == device.id }) return
    TextButton({ borrowing.lookAt(device.id) }, Modifier.testTag(BROWSE_TAG + device.name)) { Text(stringResource(Res.string.browse_notes_of, device.name)) }
}

/** In the menu of the library: the devices whose notes can be looked at now. */
@Composable
fun BrowseRows(onChosen: () -> Unit) {
    val borrowing = LocalBorrowing.current ?: return
    val devices = LocalTogether.current?.book?.content?.collectAsState()?.value?.devices ?: return
    val access by borrowing.access.collectAsState()
    for (device in devices) if ((access[device.id] ?: NoteAccess.NOTHING) != NoteAccess.NOTHING) {
        MenuRow(stringResource(Res.string.browse_notes_of, device.name), { onChosen(); borrowing.lookAt(device.id) }, Modifier.testTag(BROWSE_TAG + device.name), icon = Res.drawable.ic_visibility)
    }
}

/** The notes of the device [deviceId], and the one that is open. */
@Composable
fun BrowseScreen(
    borrowing: BorrowingService, deviceId: String,
    /** What draws the pages of a note that is only to be read. */
    drawing: () -> Pair<NoteExportRunner, NoteExportService> = { inject<NoteExportRunner>() to inject<NoteExportService>() },
    editorFor: (BorrowedNote) -> NoteEditorViewModel,
) {
    val book = LocalTogether.current?.book?.content?.collectAsState()?.value
    val name = book?.devices?.firstOrNull { it.id == deviceId }?.name.orEmpty()
    val shelf by borrowing.shelf.collectAsState()
    val access by borrowing.access.collectAsState()
    var folder by remember(deviceId) { mutableStateOf<String?>(null) }
    var open by remember(deviceId) { mutableStateOf<BorrowedNote?>(null) }
    // Forgotten while its notes were being looked at.
    LaunchedEffect(book?.devices) { if (book != null && book.devices.none { it.id == deviceId }) borrowing.stopLooking() }
    val note = open
    DisposableEffect(note) { onDispose { if (note != null) borrowing.close(note) } }
    val up = {
        when {
            open != null -> open = null
            folder != null -> folder = shelf?.folders?.firstOrNull { it.id == folder }?.parent
            else -> borrowing.stopLooking()
        }
    }
    BackHandler(enabled = true) { up() }
    val top = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
    Surface(Modifier.fillMaxSize(), color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.windowInsetsPadding(top)) {
            val untitled = stringResource(Res.string.untitled_note)
            val state = note?.state?.collectAsState()?.value
            val title = when {
                note != null -> shelf?.notes?.firstOrNull { it.id == note.id.value }?.title?.ifBlank { untitled } ?: untitled
                folder != null -> shelf?.folders?.firstOrNull { it.id == folder }?.name.orEmpty()
                else -> stringResource(Res.string.browse_notes_of, name)
            }
            Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), up)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (note != null && state != null) {
                        val (words, isTrouble) = state.words(name, access[deviceId] ?: NoteAccess.NOTHING)
                        Text(
                            words, Modifier.testTag(BROWSE_STATE_TAG), style = MaterialTheme.typography.bodySmall,
                            color = if (isTrouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(top)) {
                if (note != null && state != null) OpenedNote(note, state, drawing, editorFor) { open = null }
                else Shelf(borrowing, deviceId, name, shelf, folder, access[deviceId] ?: NoteAccess.NOTHING, { folder = it }) { open = borrowing.open(deviceId, it) }
            }
        }
    }
}

@Composable
private fun BorrowedNote.State.words(name: String, access: NoteAccess): Pair<String, Boolean> = when {
    isRefused -> stringResource(Res.string.browse_refused, name) to true
    isWithheld -> stringResource(Res.string.browse_withheld, name) to true
    !isConnected && mayEdit && isHere -> stringResource(Res.string.browse_lost_editing, name) to true
    !isConnected && isHere -> stringResource(Res.string.browse_lost, name) to true
    !isConnected -> stringResource(Res.string.together_connecting) to false
    mayEdit -> stringResource(Res.string.browse_editing, name) to false
    access == NoteAccess.EDIT -> stringResource(Res.string.browse_rule, name) to false
    else -> stringResource(Res.string.browse_read_only, name) to false
}

@Composable
private fun OpenedNote(note: BorrowedNote, state: BorrowedNote.State, drawing: () -> Pair<NoteExportRunner, NoteExportService>, editorFor: (BorrowedNote) -> NoteEditorViewModel, onBack: () -> Unit) {
    if (!state.isHere) {
        if (!state.isWithheld) Box(Modifier.fillMaxSize(), Alignment.Center) { Said(stringResource(Res.string.together_catching_up)) }
        return
    }
    if (!state.mayEdit) return ReadPages(note, drawing)
    val editors = remember(note) { noteEditors(1) { editorFor(note) } }
    DisposableEffect(editors) { onDispose { editors.disposeAll() } }
    val editor = remember(editors) { editors.editorFor(TabId(note.id.value)) }
    LaunchedEffect(editor) { editor.open(note.id) }
    NoteEditorScreen(editor, onBack = onBack)
}

/** The note as it is, and as it becomes while it is being looked at. */
@Composable
private fun ReadPages(note: BorrowedNote, drawing: () -> Pair<NoteExportRunner, NoteExportService>) {
    var view by remember(note) { mutableStateOf<VersionView?>(null) }
    var hasFailed by remember(note) { mutableStateOf(false) }
    LaunchedEffect(note) {
        val (runner, service) = drawing()
        val held = try { withContext(Dispatchers.Default) { note.sessions.acquire(note.id) } } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { hasFailed = true; return@LaunchedEffect }
        try {
            held.document.revision.collectLatest {
                // Whoever writes there does so line by line.
                if (view != null) delay(REDRAWN_AFTER)
                try {
                    runner.withNoteOf(note.sessions, note.id) { source ->
                        val next = withContext(Dispatchers.Default) { VersionView(note.id.value, source, service, darkPaper = false) }
                        try { view = next; hasFailed = false; awaitCancellation() } finally { withContext(NonCancellable) { next.close() } }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    hasFailed = true
                }
            }
        } finally {
            withContext(NonCancellable) { note.sessions.release(note.id) }
        }
    }
    val shown = view
    if (shown != null) PagesOf(shown, Modifier.fillMaxSize())
    else Box(Modifier.fillMaxSize(), Alignment.Center) { Said(stringResource(if (hasFailed) Res.string.history_view_failed else Res.string.together_catching_up), hasFailed) }
}

@Composable
private fun Shelf(
    borrowing: BorrowingService, deviceId: String, name: String, shelf: DeviceMessage.Shelf?, folder: String?, access: NoteAccess, onFolder: (String) -> Unit, onOpen: (String) -> Unit,
) {
    val left = borrowing.undelivered.collectAsState().value.filter { it.deviceId == deviceId }
    var discarding by remember { mutableStateOf<com.example.noteapp.together.Undelivered?>(null) }
    // A folder that is not on the list, or is gone by now, does not hide what is in it.
    val known = remember(shelf) { shelf?.folders.orEmpty().map { it.id }.toSet() }
    val folders = remember(shelf, folder) { shelf?.folders.orEmpty().filter { it.parent?.takeIf(known::contains) == folder }.sortedBy { it.name.lowercase() } }
    val notes = remember(shelf, folder) { shelf?.notes.orEmpty().filter { it.folder?.takeIf(known::contains) == folder }.sortedByDescending { it.modified } }
    val untitled = stringResource(Res.string.untitled_note)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        items(left, key = { "left-${it.note.value}" }) { one ->
            SettingRow(one.title.ifBlank { untitled }, detail = stringResource(Res.string.browse_undelivered, name)) {
                TextButton({ discarding = one }, Modifier.testTag(BROWSE_DISCARD_TAG + one.title)) { Text(stringResource(Res.string.browse_discard)) }
            }
        }
        if (shelf == null) item {
            Said(if (access == NoteAccess.NOTHING) stringResource(Res.string.browse_not_now, name) else stringResource(Res.string.together_connecting), modifier = Modifier.padding(12.dp))
        } else {
            items(folders, key = { "folder-${it.id}" }) { one -> Entry(Res.drawable.ic_folder, one.name, null, BROWSE_FOLDER_TAG + one.name) { onFolder(one.id) } }
            items(notes, key = { "note-${it.id}" }) { one ->
                val date = dateText(one.modified, DateStyle.DAY_AND_TIME)
                Entry(
                    if (one.mayEdit) Res.drawable.ic_edit else Res.drawable.ic_visibility, one.title.ifBlank { untitled },
                    "$date · ${stringResource(if (one.mayEdit) Res.string.access_edit else Res.string.access_read)}", BROWSE_NOTE_TAG + one.title,
                ) { onOpen(one.id) }
            }
            if (folders.isEmpty() && notes.isEmpty()) item { Said(stringResource(Res.string.browse_empty), modifier = Modifier.padding(12.dp)) }
        }
    }
    discarding?.let { one ->
        ConfirmDialog(stringResource(Res.string.browse_discard_ask), stringResource(Res.string.browse_discard_about, name), stringResource(Res.string.browse_discard), { discarding = null }) {
            borrowing.discard(one); discarding = null
        }
    }
}

@Composable
private fun Entry(icon: org.jetbrains.compose.resources.DrawableResource, title: String, detail: String?, tag: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).testTag(tag).heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    AppIcon(icon, null)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val REDRAWN_AFTER = 400L
