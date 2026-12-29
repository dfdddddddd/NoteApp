package com.example.noteapp.ui.note.tools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.noteapp.platform.Features
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuHeading
import com.example.noteapp.ui.components.MenuRow
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Everything the note's own menu does, in the order it is listed. */
enum class NoteAction(val label: StringResource, val icon: DrawableResource, val group: Group) {
    FIND(Res.string.find_in_note, Res.drawable.ic_search, Group.NOTE),
    RENAME(Res.string.action_rename, Res.drawable.ic_edit, Group.NOTE),
    RECORD(Res.string.note_record, Res.drawable.ic_mic, Group.NOTE),
    READ_HANDWRITING(Res.string.note_read_handwriting, Res.drawable.ic_draw, Group.NOTE),
    SYNC(Res.string.sync_this_note, Res.drawable.ic_sync, Group.NOTE),
    ASSISTANT(Res.string.assistant_menu, Res.drawable.ic_auto_awesome, Group.NOTE),
    TOGETHER(Res.string.together_write, Res.drawable.ic_group, Group.NOTE),
    OTHER_DEVICES(Res.string.rule_menu, Res.drawable.ic_visibility, Group.NOTE),
    WATCH(Res.string.watch_show, Res.drawable.ic_watch, Group.NOTE),
    HISTORY(Res.string.history_title, Res.drawable.ic_history, Group.NOTE),
    LOCK(Res.string.lock_note, Res.drawable.ic_lock, Group.NOTE),
    REMOVE_LOCK(Res.string.lock_remove, Res.drawable.ic_lock_open, Group.NOTE),
    EXPORT_AS(Res.string.note_export_as, Res.drawable.ic_picture_as_pdf, Group.EXPORT),
    SAVE_COPY(Res.string.action_export, Res.drawable.ic_download, Group.EXPORT),
    SHARE(Res.string.action_share, Res.drawable.ic_share, Group.EXPORT),
    ADD_PAGE(Res.string.action_add_page, Res.drawable.ic_add, Group.PAGE),
    DUPLICATE_PAGE(Res.string.page_duplicate, Res.drawable.ic_library_add, Group.PAGE),
    COVER_PAGE(Res.string.page_as_cover, Res.drawable.ic_image, Group.PAGE),
    PAGE_SETUP(Res.string.page_setup, Res.drawable.ic_dashboard, Group.PAGE),
    CANVAS(Res.string.note_canvas, Res.drawable.ic_open_in_full, Group.PAGE),
    CLEAR_PAGE(Res.string.page_clear, Res.drawable.ic_tool_eraser, Group.DELETING),
    DELETE_PAGE(Res.string.page_delete, Res.drawable.ic_delete, Group.DELETING),
    ;

    enum class Group { NOTE, EXPORT, PAGE, DELETING }
}

fun noteActionTag(action: NoteAction): String = "note-menu-${action.name}"
const val NOTE_MENU_EXPORT_TAG: String = "note-menu-export"

/**
 * What the menu offers for this note. An endless note or an infinite canvas has one page, so there
 * is nothing to add, repeat, delete or choose between; and a note's last page cannot go.
 */
fun noteMenuEntries(
    paged: Boolean, pageCount: Int, canSync: Boolean = false,
    /** Null where notes cannot be locked. */
    locked: Boolean? = null,
    canShare: Boolean = false,
    /** A language model has been set up. */
    canAsk: Boolean = false,
    /** There are remembered devices that could be let into it. */
    hasDevices: Boolean = false,
    /** Another device's note: what is done with it here is done in it, and nothing is taken out of it. */
    isLent: Boolean = false,
): List<NoteAction> = NoteAction.entries.filter {
    if (isLent && (it.group == NoteAction.Group.EXPORT || it.group == NoteAction.Group.NOTE && it != NoteAction.FIND && it != NoteAction.RENAME)) false else when (it) {
        NoteAction.OTHER_DEVICES -> hasDevices && locked != true
        NoteAction.ADD_PAGE, NoteAction.DUPLICATE_PAGE -> paged
        NoteAction.COVER_PAGE, NoteAction.DELETE_PAGE -> paged && pageCount > 1
        NoteAction.SYNC -> canSync
        // The others would have what is in it without the password.
        NoteAction.TOGETHER -> canShare && locked != true
        NoteAction.WATCH -> locked != true
        NoteAction.ASSISTANT -> canAsk && locked != true
        // "Save a copy" does the same.
        NoteAction.SHARE -> Features.sharing
        NoteAction.RECORD -> Features.recording
        NoteAction.READ_HANDWRITING -> Features.handwriting
        NoteAction.LOCK -> locked == false
        NoteAction.REMOVE_LOCK -> locked == true
        else -> true
    }
}

@Composable
fun NoteMenu(
    expanded: Boolean,
    paged: Boolean,
    pageNumber: Int,
    pageCount: Int,
    recording: Boolean,
    isCover: Boolean,
    canSync: Boolean,
    locked: Boolean?,
    canShare: Boolean = false,
    canAsk: Boolean = false,
    onDismiss: () -> Unit,
    /** Chosen for the watch already. */
    onWatch: Boolean = false,
    hasDevices: Boolean = false,
    isLent: Boolean = false,
    onAction: (NoteAction) -> Unit,
) {
    var exporting by remember(expanded) { mutableStateOf(false) }
    val entries = noteMenuEntries(paged, pageCount, canSync, locked, canShare, canAsk, hasDevices, isLent)
    @Composable
    fun rows(group: NoteAction.Group) {
        for (action in entries.filter { it.group == group }) {
            MenuRow(
                label = if (action == NoteAction.RECORD && recording) stringResource(Res.string.note_stop_recording) else stringResource(action.label),
                onClick = { onDismiss(); onAction(action) },
                modifier = Modifier.testTag(noteActionTag(action)),
                icon = if (action == NoteAction.RECORD && recording) Res.drawable.ic_stop_circle else action.icon,
                danger = group == NoteAction.Group.DELETING,
                trailing = if ((action == NoteAction.COVER_PAGE && isCover) || (action == NoteAction.WATCH && onWatch)) Res.drawable.ic_check else null,
            )
        }
    }
    AppMenu(expanded, onDismiss) {
        if (exporting) {
            // In the same place rather than a second menu beside it, which a phone has no room for.
            MenuRow(stringResource(Res.string.note_export_share), { exporting = false }, icon = Res.drawable.ic_arrow_back)
            MenuDivider()
            rows(NoteAction.Group.EXPORT)
        } else {
            MenuHeading(stringResource(Res.string.note))
            rows(NoteAction.Group.NOTE)
            if (!isLent) MenuRow(
                stringResource(Res.string.note_export_share), { exporting = true }, Modifier.testTag(NOTE_MENU_EXPORT_TAG),
                icon = Res.drawable.ic_upload, trailing = Res.drawable.ic_keyboard_arrow_right,
            )
            MenuHeading(if (paged) stringResource(Res.string.page_n, pageNumber) else stringResource(Res.string.page))
            rows(NoteAction.Group.PAGE)
            MenuDivider()
            rows(NoteAction.Group.DELETING)
        }
    }
}
