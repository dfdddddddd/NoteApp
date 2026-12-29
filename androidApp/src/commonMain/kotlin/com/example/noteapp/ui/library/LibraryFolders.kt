package com.example.noteapp.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.ColorMath
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.core.library.FolderTree
import com.example.noteapp.core.library.LibraryGrouping
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.settings.PreviewShape
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.previews.NotePreview
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

const val CREATE_TILE_TAG: String = "library-create"
const val FOLDER_BACK_TAG: String = "library-folder-back"
fun folderTileTag(id: FolderId): String = "library-folder-tile-${id.value}"

/** What the first tile makes, in the place on screen. */
class CreateActions(val note: () -> Unit, val folder: () -> Unit, val import: () -> Unit, val fromPdf: () -> Unit)

/**
 * The library a place at a time: its folders as folders, the notes beside them as sheets of paper,
 * and first of all a tile to make another from.
 *
 * In the other places - favourites, recent, the trash - there is nothing to make, and it is only the
 * way things are drawn.
 */
@Composable
fun FolderGrid(
    state: LibraryViewModel.UiState,
    look: NoteListLook,
    iconOf: (FolderId) -> String?,
    foldersFirst: Boolean,
    actions: NoteActions,
    folderActions: FolderActions,
    onRestore: (FolderEntry) -> Unit,
    onDeleteForever: (FolderEntry) -> Unit,
    create: CreateActions,
    drag: LibraryDrag,
    contentPadding: PaddingValues,
) {
    val folders = remember(state) { state.shownFolders + state.trashedFolders }
    val notes = remember(state) { state.shownNotes }
    val counts = remember(state.allFolders, state.allNotes) {
        FolderTree.lines(state.allFolders, state.allNotes, state.allFolders.map { it.id }.toSet()).associate { it.folder.id to it.noteCount }
    }
    val changed = remember(state.allFolders, state.allNotes) { FolderTree.changedAt(state.allFolders, state.allNotes) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(TILE_WIDTH),
        contentPadding = PaddingValues(top = 12.dp, bottom = contentPadding.calculateBottomPadding()),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Still there while notes are being chosen: without it everything would move up one place,
        // out from under the finger that has just picked a note up.
        if (state.showsPlace) item(key = "create") { CreateTile(create, enabled = !state.selecting) }
        fun folderTiles() = items(folders, key = { "folder-" + it.id.value }) { folder ->
            FolderTile(
                folder, iconOf(folder.id), counts[folder.id], changed[folder.id] ?: folder.modifiedAtMillis, look.startOfToday,
                folderActions, onRestore, onDeleteForever, drag,
            )
        }
        if (foldersFirst) folderTiles()
        items(notes, key = { "note-" + it.id.value }) { note ->
            NoteTile(note, look, if (state.selecting) note.id in state.selected else null, state.selected.size, actions, drag)
        }
        if (!foldersFirst) folderTiles()
    }
}

/** The folder that is open, and the way back out of it. */
@Composable
fun PlaceTitle(folder: FolderEntry, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), onBack, Modifier.testTag(FOLDER_BACK_TAG))
        Text(
            folder.name, Modifier.padding(start = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A picture with a name in the middle beneath it, and a line of detail beneath that. */
@Composable
private fun Tile(modifier: Modifier, title: @Composable () -> Unit, detail: String?, picture: @Composable BoxScope.() -> Unit) {
    Column(modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(PICTURE_SHAPE), Alignment.Center) { picture() }
        Box(Modifier.padding(top = 8.dp)) { title() }
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TileName(text: String) = Text(
    text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun CreateTile(create: CreateActions, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Box {
        Tile(
            Modifier.clip(shape).testTag(CREATE_TILE_TAG).alpha(if (enabled) 1f else 0.4f).clickable(enabled, role = Role.Button) { open = true },
            title = { TileName(stringResource(Res.string.library_create)) }, detail = null,
        ) {
            Box(
                Modifier.fillMaxSize().clip(shape).background(appColors.card).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
                Alignment.Center,
            ) { AppIcon(Res.drawable.ic_add, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) }
        }
        AppMenu(open, { open = false }) {
            fun act(action: () -> Unit): () -> Unit = { open = false; action() }
            MenuRow(stringResource(Res.string.action_new_note), act(create.note), icon = Res.drawable.ic_note_add)
            MenuRow(stringResource(Res.string.new_note_from_pdf), act(create.fromPdf), icon = Res.drawable.ic_picture_as_pdf)
            MenuRow(stringResource(Res.string.action_new_folder), act(create.folder), icon = Res.drawable.ic_create_new_folder)
            MenuDivider()
            MenuRow(stringResource(Res.string.library_import), act(create.import), icon = Res.drawable.ic_download)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(
    folder: FolderEntry,
    iconName: String?,
    /** Null in the trash, where the notes that went with it are listed beside it. */
    count: Int?,
    changedAt: Long,
    startOfToday: Long,
    actions: FolderActions,
    onRestore: (FolderEntry) -> Unit,
    onDeleteForever: (FolderEntry) -> Unit,
    drag: LibraryDrag,
) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    DropTarget(NoteDrop.Into(folder.id), drag, place = "tile") { over ->
        val here = over && !folder.isTrashed
        Tile(
            Modifier
                .clip(shape)
                .background(if (here) appColors.selected else Color.Transparent)
                .testTag(folderTileTag(folder.id))
                .combinedClickable(
                    role = Role.Button,
                    onClick = { if (folder.isTrashed) menu = true else actions.open(folder) },
                    onLongClick = { menu = true }, onLongClickLabel = stringResource(Res.string.action_folder_menu),
                ),
            title = { TileName(folder.name) }, detail = shortDate(changedAt, startOfToday),
        ) {
            FolderShape(folder, iconName)
            if (count != null) CountBadge(count, Modifier.align(Alignment.BottomEnd).padding(10.dp))
        }
        // On the front of the folder, clear of the edge it is darkest behind.
        Box(Modifier.align(Alignment.TopEnd).padding(top = 26.dp)) {
            IconAction(
                Res.drawable.ic_more_vert, stringResource(Res.string.action_folder_menu), { menu = true }, Modifier.size(44.dp),
                tint = inkOn(lerp(tileColour(folder), Color.White, LIT)),
            )
            if (folder.isTrashed) {
                AppMenu(menu, { menu = false }) {
                    MenuRow(stringResource(Res.string.action_restore), { menu = false; onRestore(folder) }, icon = Res.drawable.ic_restore_from_trash)
                    MenuDivider()
                    MenuRow(stringResource(Res.string.action_delete_forever), { menu = false; onDeleteForever(folder) }, icon = Res.drawable.ic_delete_forever, danger = true)
                }
            } else {
                FolderMenu(menu, { menu = false }, folder, actions)
            }
        }
    }
}

/** A folder in its own colour, light falling on it from above, with its icon on the front. */
@Composable
private fun FolderShape(folder: FolderEntry, iconName: String?) {
    val colour = tileColour(folder)
    val top = lerp(colour, Color.White, LIT)
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val round = size.minDimension * 0.1f
            val tab = size.height * 0.15f
            val shade = lerp(colour, Color.Black, 0.22f)
            drawRoundRect(shade, Offset(0f, tab * 0.7f), Size(size.width, size.height * 0.8f), CornerRadius(round))
            val flap = Path().apply {
                // The tab slopes down into the back rather than ending in a step.
                moveTo(0f, tab * 2)
                lineTo(0f, round)
                quadraticTo(0f, 0f, round, 0f)
                lineTo(size.width * 0.34f, 0f)
                quadraticTo(size.width * 0.39f, 0f, size.width * 0.42f, tab * 0.35f)
                quadraticTo(size.width * 0.45f, tab * 0.75f, size.width * 0.5f, tab * 0.75f)
                lineTo(size.width * 0.5f, tab * 2)
                lineTo(0f, tab * 2)
                close()
            }
            drawPath(flap, shade)
            val front = Offset(0f, tab * 1.45f)
            val body = Size(size.width, size.height - front.y)
            drawRoundRect(Brush.verticalGradient(listOf(top, colour), front.y, size.height), front, body, CornerRadius(round))
            // The edge that catches the light.
            drawLine(
                Color.White.copy(alpha = 0.45f), Offset(round, front.y + 1.dp.toPx()), Offset(size.width - round, front.y + 1.dp.toPx()), 1.5.dp.toPx(),
            )
        }
        val own = ownFolderIcon(iconName)
        val chosen = FolderLooks.iconOf(iconName)
        val place = Modifier.padding(top = 14.dp)
        if (own != null) {
            FolderIcon(folder, iconName, place, size = 52.dp)
        } else if (chosen != null) {
            Icon(painterResource(chosen), null, place.size(44.dp), tint = inkOn(lerp(top, colour, 0.5f)))
        }
    }
}

@Composable
private fun CountBadge(count: Int, modifier: Modifier) {
    val said = pluralStringResource(Res.plurals.notes_count, count, count)
    Box(
        modifier.heightIn(min = 24.dp).widthIn(min = 24.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 7.dp)
            .semantics { contentDescription = said },
        Alignment.Center,
    ) { Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = Color.White) }
}

@Composable
private fun NoteTile(note: NoteEntry, look: NoteListLook, selected: Boolean?, selectedCount: Int, actions: NoteActions, drag: LibraryDrag) {
    val shape = RoundedCornerShape(18.dp)
    val date = LibraryGrouping.dateOf(note, look.sort)?.takeIf { it > 0 } ?: note.modifiedAtMillis
    Box {
        Tile(
            Modifier.clip(shape).background(if (selected == true) appColors.selected else Color.Transparent)
                .noteGestures(note, selected, selectedCount, look.inTrash, actions, drag),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NoteTitle(note, maxLines = 1, Modifier.weight(1f, fill = false))
                    LockMark(note, look)
                    if (note.favourite) AppIcon(Res.drawable.ic_star_fill, stringResource(Res.string.action_favourite), Modifier.size(16.dp), tint = favouriteTint())
                }
            },
            detail = shortDate(date, look.startOfToday),
        ) {
            val sheet = Modifier.fillMaxHeight().aspectRatio(if (look.previews.shape == PreviewShape.SQUARE) 1f else 0.8f)
            if (look.previews.size == PreviewSize.OFF) {
                Box(sheet.clip(RoundedCornerShape(8.dp)).background(appColors.card), Alignment.Center) {
                    AppIcon(Res.drawable.ic_description, null, Modifier.size(36.dp))
                }
            } else {
                NotePreview(note, look.specFor(note), sheet)
            }
            if (selected != null) Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { CheckMark(selected) }
        }
        if (selected == null) NoteMenuButton(note, look.inTrash, actions, Modifier.align(Alignment.TopEnd))
    }
}

private fun tileColour(folder: FolderEntry): Color = folder.color?.let { Color(it.packed) } ?: PLAIN

/** Black or white, whichever can be read on [colour]. */
private fun inkOn(colour: Color): Color = Color(
    ColorMath.contrastingInk(ArgbColor.of(255, (colour.red * 255).toInt(), (colour.green * 255).toInt(), (colour.blue * 255).toInt())).packed,
)

private val TILE_WIDTH = 150.dp
private const val PICTURE_SHAPE = 1.2f

/** How much lighter a folder is where the light falls on it. */
private const val LIT = 0.28f

/** A folder nobody has given a colour. */
private val PLAIN = Color(0xFF7C8A99)
