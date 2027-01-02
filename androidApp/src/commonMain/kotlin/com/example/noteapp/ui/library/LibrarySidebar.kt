package com.example.noteapp.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.AppInfo
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.core.library.FolderTree
import com.example.noteapp.core.library.LibraryLook
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.LARGE_TEXT
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.help.GUIDE_OPEN_TAG
import com.example.noteapp.ui.help.LocalOpenGuide
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.stringResource

fun folderTag(id: FolderId): String = "library-folder-${id.value}"
fun scopeTag(scope: LibraryScope): String = "library-scope-${scope.name.lowercase()}"
const val NEW_FOLDER_TAG: String = "library-new-folder"

/** What can be done to a folder, from wherever it is shown. */
class FolderActions(
    val open: (FolderEntry) -> Unit,
    val rename: (FolderEntry) -> Unit,
    val look: (FolderEntry) -> Unit,
    val move: (FolderEntry) -> Unit,
    val newInside: (FolderEntry) -> Unit,
    val trash: (FolderEntry) -> Unit,
)

/** The places notes can be found: the whole library, its views, and the folder tree. */
@Composable
fun LibrarySidebar(
    state: LibraryViewModel.UiState,
    look: LibraryLook,
    drag: LibraryDrag,
    onScope: (LibraryScope) -> Unit,
    onToggleExpanded: (FolderId) -> Unit,
    onNewFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    folderActions: FolderActions,
    modifier: Modifier = Modifier,
) {
    val lines = remember(state.allFolders, state.allNotes, state.expanded) {
        FolderTree.lines(state.allFolders, state.allNotes, state.expanded)
    }
    Column(modifier.width(sidebarWidth()).fillMaxHeight().padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 10.dp)) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item(key = "all") {
                DropTarget(NoteDrop.OutOfFolders, drag) { over ->
                    PlaceRow(stringResource(Res.string.library_all), Res.drawable.ic_description, state.scope == LibraryScope.ALL || over, state.allNotes.size, Modifier.testTag(scopeTag(LibraryScope.ALL))) {
                        onScope(LibraryScope.ALL)
                    }
                }
            }
            item(key = "favourites") {
                PlaceRow(stringResource(Res.string.library_favourites), Res.drawable.ic_star, state.scope == LibraryScope.FAVOURITES, state.allNotes.count { it.favourite }, Modifier.testTag(scopeTag(LibraryScope.FAVOURITES))) {
                    onScope(LibraryScope.FAVOURITES)
                }
            }
            item(key = "recent") {
                PlaceRow(stringResource(Res.string.recent), Res.drawable.ic_schedule, state.scope == LibraryScope.RECENT, null, Modifier.testTag(scopeTag(LibraryScope.RECENT))) {
                    onScope(LibraryScope.RECENT)
                }
            }
            item(key = "heading") {
                Row(Modifier.padding(start = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Res.string.library_folders),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    IconAction(Res.drawable.ic_add, stringResource(Res.string.action_new_folder), onNewFolder, Modifier.testTag(NEW_FOLDER_TAG))
                }
            }
            items(lines, key = { "folder-" + it.folder.id.value }) { line ->
                DropTarget(NoteDrop.Into(line.folder.id), drag) { over ->
                    FolderLine(
                        name = line.folder.name,
                        folder = line.folder,
                        iconName = look.iconOf(line.folder.id),
                        depth = line.depth,
                        count = line.noteCount,
                        chevron = if (line.hasChildren) line.folder.id in state.expanded else null,
                        chosen = over || state.scope == LibraryScope.FOLDER && state.currentFolder?.id == line.folder.id,
                        onToggle = { onToggleExpanded(line.folder.id) },
                        actions = folderActions,
                    )
                }
            }
        }
        DropTargetForget(drag, lines.map { it.folder.id })
        Spacer(Modifier.size(4.dp))
        PlaceRow(stringResource(Res.string.library_trash), Res.drawable.ic_delete, state.scope == LibraryScope.TRASH, state.trashCount.takeIf { it > 0 }, Modifier.testTag(scopeTag(LibraryScope.TRASH))) {
            onScope(LibraryScope.TRASH)
        }
        LocalOpenGuide.current?.let { open -> PlaceRow(stringResource(Res.string.guide_title), Res.drawable.ic_help, false, null, Modifier.testTag(GUIDE_OPEN_TAG), onClick = open) }
        PlaceRow(stringResource(Res.string.action_settings), Res.drawable.ic_settings, false, null, onClick = onOpenSettings)
        Text(
            // Which build this is, where it can be seen: a version nobody can see is one nobody updates.
            "NoteApp ${AppInfo.VERSION}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, top = 6.dp),
        )
    }
}

/** Records where a folder is on screen while it is there, and says when notes are held over it. */
@Composable
fun DropTarget(target: NoteDrop, drag: LibraryDrag, place: String = "", content: @Composable BoxScope.(over: Boolean) -> Unit) {
    DisposableEffect(target, place) { onDispose { drag.forget(target, place) } }
    Box(Modifier.onGloballyPositioned { drag.record(target, it.boundsInWindow(), place) }) { content(drag.over == target) }
}

/** Lazy items dispose late; a folder no longer listed must not still be a place to drop on. */
@Composable
private fun DropTargetForget(drag: LibraryDrag, shown: List<FolderId>) {
    val before = remember { mutableStateOf(shown) }
    DisposableEffect(shown) {
        (before.value - shown.toSet()).forEach { drag.forget(NoteDrop.Into(it)) }
        before.value = shown
        onDispose { }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaceRow(
    label: String,
    icon: DrawableResource,
    chosen: Boolean,
    count: Int?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    SideRow(chosen, modifier.combinedClickable(role = Role.Tab, onClick = onClick), startPadding = 12) {
        AppIcon(icon, null, tint = if (chosen) appColors.onSelected else MaterialTheme.colorScheme.onSurfaceVariant)
        SideLabel(label, chosen, Modifier.weight(1f))
        if (count != null) SideCount(count, chosen)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderLine(
    name: String,
    folder: FolderEntry,
    iconName: String?,
    depth: Int,
    count: Int,
    /** Open or closed, or null when there is nothing inside to show. */
    chevron: Boolean?,
    chosen: Boolean,
    onToggle: () -> Unit,
    actions: FolderActions,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        SideRow(
            chosen,
            Modifier.testTag(folderTag(folder.id)).combinedClickable(role = Role.Tab, onClick = { actions.open(folder) }, onLongClick = { menu = true }, onLongClickLabel = stringResource(Res.string.action_folder_menu)),
            startPadding = 2 + 18 * depth.coerceAtMost(5),
        ) {
            if (chevron != null) {
                IconAction(
                    if (chevron) Res.drawable.ic_keyboard_arrow_down else Res.drawable.ic_keyboard_arrow_right,
                    if (chevron) stringResource(Res.string.folders_hide_in, name) else stringResource(Res.string.folders_show_in, name),
                    onToggle,
                    Modifier.size(28.dp),
                )
            } else {
                Spacer(Modifier.width(28.dp))
            }
            FolderIcon(folder, iconName)
            SideLabel(name, chosen, Modifier.weight(1f))
            SideCount(count, chosen)
        }
        FolderMenu(menu, { menu = false }, folder, actions)
    }
}

@Composable
fun FolderMenu(expanded: Boolean, onDismiss: () -> Unit, folder: FolderEntry, actions: FolderActions) {
    AppMenu(expanded, onDismiss) { FolderMenuRows(onDismiss, folder, actions) }
}

@Composable
fun FolderMenuRows(onDismiss: () -> Unit, folder: FolderEntry, actions: FolderActions) {
    fun act(action: (FolderEntry) -> Unit): () -> Unit = { onDismiss(); action(folder) }
    MenuRow(stringResource(Res.string.action_rename), act(actions.rename), icon = Res.drawable.ic_edit)
    MenuRow(stringResource(Res.string.folder_look), act(actions.look), icon = Res.drawable.ic_action_palette)
    MenuRow(stringResource(Res.string.action_move_to_folder), act(actions.move), icon = Res.drawable.ic_drive_file_move)
    MenuRow(stringResource(Res.string.folder_new_inside), act(actions.newInside), icon = Res.drawable.ic_create_new_folder)
    MenuDivider()
    MenuRow(stringResource(Res.string.action_move_to_trash), act(actions.trash), icon = Res.drawable.ic_delete, danger = true)
}

@Composable
private fun SideRow(chosen: Boolean, modifier: Modifier, startPadding: Int, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (chosen) appColors.selected else Color.Transparent)
            .then(modifier)
            .semantics { selected = chosen }
            .heightIn(min = 42.dp)
            .padding(start = startPadding.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun SideLabel(text: String, chosen: Boolean, modifier: Modifier) = Text(
    text,
    style = MaterialTheme.typography.bodyLarge,
    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
    color = if (chosen) appColors.onSelected else MaterialTheme.colorScheme.onSurface,
    maxLines = if (LocalDensity.current.fontScale > LARGE_TEXT) 2 else 1,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier,
)

@Composable
private fun SideCount(count: Int, chosen: Boolean) = Text(
    count.toString(),
    style = MaterialTheme.typography.labelMedium,
    color = if (chosen) appColors.onSelected else MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Wider where the text is, up to what leaves something of the list beside it on a phone. */
@Composable
private fun sidebarWidth() = SIDEBAR_WIDTH * LocalDensity.current.fontScale.coerceIn(1f, 1.3f)

private val SIDEBAR_WIDTH = 252.dp
