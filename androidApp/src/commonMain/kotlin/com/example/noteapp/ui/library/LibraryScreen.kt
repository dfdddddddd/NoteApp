package com.example.noteapp.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.core.library.FolderTree
import com.example.noteapp.core.library.LibraryView
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.library.NoteGrouping
import com.example.noteapp.core.library.NoteSort
import com.example.noteapp.core.library.SortDirection
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.export.ExportOptions
import com.example.noteapp.export.NoteExporter
import com.example.noteapp.language.appText
import com.example.noteapp.language.shownTitle
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.platform.rememberFileAccess
import com.example.noteapp.platform.rememberFilePicker
import com.example.noteapp.platform.rememberFileSaver
import com.example.noteapp.platform.rememberFolderPicker
import com.example.noteapp.platform.rememberSharing
import com.example.noteapp.previews.LocalNotePreviews
import com.example.noteapp.previews.PreviewSpec
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.icon
import com.example.noteapp.sync.words
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.LARGE_TEXT
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuHeading
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.help.GUIDE_MENU_TAG
import com.example.noteapp.ui.help.LocalOpenGuide
import com.example.noteapp.ui.history.LocalOpenHistory
import com.example.noteapp.ui.lock.LocalNoteLock
import com.example.noteapp.ui.together.JOIN_NOTE_TAG
import com.example.noteapp.ui.together.LocalTogether
import com.example.noteapp.ui.note.tools.BatchProgressDialog
import com.example.noteapp.ui.note.tools.ExportSheet
import com.example.noteapp.ui.theme.LocalAppMetrics
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

const val SEARCH_OPEN_TAG: String = "library-search-open"
const val SEARCH_FIELD_TAG: String = "library-search-field"
const val SEARCH_EMPTY_TAG: String = "library-search-empty"
const val SEARCH_HANDWRITING_TAG: String = "search-handwriting"
const val SEARCH_DOWNLOAD_TAG: String = "search-download-model"
const val SYNC_BUTTON_TAG: String = "library-sync"
const val SYNC_MENU_TAG: String = "library-sync-menu"
fun searchResultTag(noteId: String): String = "library-search-result-$noteId"
const val LIBRARY_MENU_TAG: String = "library-menu"
const val LIBRARY_PLACES_TAG: String = "library-places"
const val IMPORT_NOTE_TAG: String = "library-import"
const val PDF_NOTE_TAG: String = "library-new-from-pdf"
const val SELECT_NOTES_TAG: String = "library-select"
const val SELECT_ALL_TAG: String = "library-select-all"
const val MOVE_SELECTED_TAG: String = "library-move-selected"
const val EXPORT_SELECTED_TAG: String = "library-export-selected"
const val DELETE_SELECTED_TAG: String = "library-delete-selected"
const val DRAGGED_NOTES_TAG: String = "library-dragged-notes"

/** From here up there is room for the folders beside the notes; below it they are behind a button. */
private val WIDE_FROM = 700.dp

/** What the library is asking about, one thing at a time. */
private sealed interface Asking {
    data object NewNote : Asking
    data object Join : Asking
    data class NewFolder(val parent: FolderEntry?, val with: List<NoteEntry> = emptyList()) : Asking
    data class RenameNote(val note: NoteEntry) : Asking
    data class RenameFolder(val folder: FolderEntry) : Asking
    data class FolderLook(val folder: FolderEntry) : Asking
    data class MoveNotes(val notes: List<NoteEntry>) : Asking
    data class MoveFolder(val folder: FolderEntry) : Asking

    // Permanent deletion is confirmed, always: it is the one action in the app that cannot be
    // taken back, and it sits one row under "Restore" in the same menu.
    data class DeleteNote(val note: NoteEntry) : Asking
    data class DeleteFolder(val folder: FolderEntry) : Asking
    data object EmptyTrash : Asking
    data object ExportSelected : Asking
}

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenSettings: () -> Unit,
    /**
     * Opens a note in a pane beside this one, when the workspace has room for another.
     *
     * Null on a window too narrow to split, which is how the menu entry disappears rather than
     * being offered and refused.
     */
    onOpenInSplit: ((NoteEntry) -> Unit)? = null,
    /** The button for the notes that are open, where there is no strip above to show them. */
    openNotes: (@Composable () -> Unit)? = null,
) {
    val state by viewModel.state.collectAsState()
    val settings by viewModel.defaults.collectAsState()
    val look by viewModel.look.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val files = rememberFileAccess()
    val share = rememberSharing()
    var asking by remember { mutableStateOf<Asking?>(null) }
    val drag = remember { LibraryDrag() }

    // The storage access framework picks the destination, so exporting needs no permission and
    // can land anywhere the user can write - Downloads, a Syncthing folder, a cloud provider.
    var pendingExport by remember { mutableStateOf<NoteEntry?>(null) }
    val exportLauncher = rememberFileSaver(NoteExporter.MIME_TYPE) { destination ->
        val note = pendingExport
        pendingExport = null
        if (destination != null && note != null) viewModel.exportTo(note, destination, files)
    }

    // Any file, because file managers and cloud apps often report a .inknote as
    // application/octet-stream; a file that is not a note is refused with a message by the import.
    val importLauncher = rememberFilePicker { picked ->
        if (picked != null) viewModel.importPackage(picked, files)
    }

    val pdfLauncher = rememberFilePicker(anySource = true) { picked ->
        if (picked != null) viewModel.createNoteFromPdf(picked, files)
    }
    val onFromPdf = { pdfLauncher(listOf("application/pdf")) }

    // Whoever asked for a picture as a folder icon, told its name once there is one.
    var iconAskedFor by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val iconLauncher = rememberFilePicker { picked ->
        val onAdded = iconAskedFor
        iconAskedFor = null
        if (picked != null && onAdded != null) viewModel.addFolderIcon(picked, files, onAdded)
    }

    // The choices made on the export sheet, kept while the system folder picker is up.
    var batchToFolder by remember { mutableStateOf<ExportOptions?>(null) }
    val batchFolderLauncher = rememberFolderPicker { folder ->
        val options = batchToFolder
        batchToFolder = null
        if (folder != null && options != null) viewModel.exportSelected(options, folder, files)
    }
    LaunchedEffect(viewModel) {
        viewModel.shareRequests.collect { request -> share(request) }
    }

    LaunchedEffect(state.message, state.undo) {
        val message = state.message ?: return@LaunchedEffect
        val undo = state.undo
        val answer = snackbarHostState.showSnackbar(message, actionLabel = if (undo != null) appText(Res.string.action_undo) else null)
        viewModel.dismissMessage()
        if (answer == SnackbarResult.ActionPerformed && undo != null) viewModel.undo(undo)
    }

    val chosen = remember(state.notes, state.selected) { state.notes.filter { it.id in state.selected } }
    val folderActions = remember(viewModel) {
        FolderActions(
            open = viewModel::openFolder,
            rename = { asking = Asking.RenameFolder(it) },
            look = { asking = Asking.FolderLook(it) },
            move = { asking = Asking.MoveFolder(it) },
            newInside = { asking = Asking.NewFolder(it) },
            trash = viewModel::trashFolder,
        )
    }
    val openHistory = LocalOpenHistory.current
    val syncStatus by viewModel.sync.status.collectAsState()
    val lock = LocalNoteLock.current
    /** What shows or changes what is in a note, which takes the password if the note is locked. */
    fun opened(act: (NoteEntry) -> Unit): (NoteEntry) -> Unit = { note -> if (lock == null) act(note) else lock.withOpen(note.id) { act(note) } }
    val noteActions = NoteActions(
        open = { if (state.selecting) viewModel.toggleSelected(it) else if (state.scope != LibraryScope.TRASH) opened(viewModel::open)(it) },
        openInSplit = onOpenInSplit?.let(::opened),
        toggleFavourite = viewModel::toggleFavourite,
        toggleOnWatch = viewModel::toggleOnWatch,
        rename = opened { asking = Asking.RenameNote(it) },
        moveToFolder = { asking = Asking.MoveNotes(listOf(it)) },
        history = opened { openHistory(it.id) },
        sync = if (syncStatus.isOn) opened(viewModel::syncNow) else null,
        lock = lock?.let { { note -> if (it.isLocked(note.id)) it.removeLock(note.id) else it.lock(note.id) } },
        isLocked = { lock?.isLocked(it.id) == true },
        export = {
            pendingExport = it
            exportLauncher(viewModel.exportFileName(it))
        },
        trash = { viewModel.trash(it) },
        restore = viewModel::restore,
        deleteForever = { asking = Asking.DeleteNote(it) },
        pickUp = viewModel::pickUp,
        dropped = { viewModel.dropSelected(it) },
    )
    val newFolder = { asking = Asking.NewFolder(state.currentFolder) }

    var origin by remember { mutableStateOf(Offset.Zero) }
    CompositionLocalProvider(LocalOwnFolderIcons provides viewModel.ownIcons) {
    Surface(Modifier.fillMaxSize(), color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) { BoxWithConstraints(
        // Nothing left of it where a tab strip has already made room.
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).onGloballyPositioned { origin = it.positionInWindow() },
    ) {
        val wide = maxWidth >= WIDE_FROM
        val drawer = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        fun closeDrawer() = scope.launch { drawer.close() }
        BackHandler(enabled = !wide && drawer.isOpen) { closeDrawer() }

        val sidebar: @Composable () -> Unit = {
            LibrarySidebar(
                state = state,
                look = look,
                drag = drag,
                onScope = { viewModel.setScope(it); closeDrawer() },
                onToggleExpanded = viewModel::toggleExpanded,
                onNewFolder = newFolder,
                onOpenSettings = { closeDrawer(); onOpenSettings() },
                folderActions = FolderActions(
                    open = { viewModel.openFolder(it); closeDrawer() },
                    rename = folderActions.rename, look = folderActions.look, move = folderActions.move,
                    newInside = folderActions.newInside, trash = folderActions.trash,
                ),
                modifier = Modifier.background(appColors.side).windowInsetsPadding(WindowInsets.navigationBars),
            )
        }
        val body: @Composable () -> Unit = {
            LibraryBody(
                state = state,
                wide = wide,
                viewModel = viewModel,
                noteActions = noteActions,
                folderActions = folderActions,
                drag = drag,
                snackbarHostState = snackbarHostState,
                onAsk = { asking = it },
                onShowPlaces = { scope.launch { drawer.open() } },
                onImport = { importLauncher(listOf("*/*")) },
                onFromPdf = onFromPdf,
                chosen = chosen,
                openNotes = openNotes,
            )
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                sidebar()
                Box(Modifier.weight(1f)) { body() }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawer,
                // Opened by its button. A swipe from the edge would fight the one that stars a note.
                gesturesEnabled = drawer.isOpen,
                drawerContent = { ModalDrawerSheet(drawerContainerColor = appColors.side) { sidebar() } },
            ) { body() }
        }

        if (drag.isDragging) {
            val at = drag.pointer - origin
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                modifier = Modifier.offset { IntOffset(at.x.roundToInt() + 24, at.y.roundToInt() - 96) }.testTag(DRAGGED_NOTES_TAG),
            ) {
                Text(
                    pluralStringResource(Res.plurals.notes_count, drag.count, drag.count),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    } }

    asking?.let { what ->
        LibraryQuestion(
            what = what,
            state = state,
            settings = settings,
            iconOf = { look.iconOf(it.id) },
            viewModel = viewModel,
            onAsk = { asking = it },
            onExportToFolder = { options ->
                batchToFolder = options
                batchFolderLauncher()
            },
            ownIcons = look.ownIcons,
            onFromPdf = onFromPdf,
            onAddIcon = { onAdded ->
                iconAskedFor = onAdded
                iconLauncher(OwnFolderIcons.MIME_TYPES)
            },
        )
    }
    }
    state.batchProgress?.let { progress -> BatchProgressDialog(progress) }
}

@Composable
private fun LibraryBody(
    state: LibraryViewModel.UiState,
    wide: Boolean,
    viewModel: LibraryViewModel,
    noteActions: NoteActions,
    folderActions: FolderActions,
    drag: LibraryDrag,
    snackbarHostState: SnackbarHostState,
    onAsk: (Asking) -> Unit,
    onShowPlaces: () -> Unit,
    onImport: () -> Unit,
    onFromPdf: () -> Unit,
    chosen: List<NoteEntry>,
    openNotes: (@Composable () -> Unit)?,
) {
    val settings by viewModel.defaults.collectAsState()
    val libraryLook by viewModel.look.collectAsState()
    val metrics = LocalAppMetrics.current
    val today = remember(state.notes) { startOfToday() }
    val groups = remember(state.notes, state.scope, state.sort, settings.noteGrouping, today) {
        libraryGroups(state, settings.noteGrouping, today)
    }
    val dark = LocalIsDarkTheme.current
    val syncStatus by viewModel.sync.status.collectAsState()
    val lock = LocalNoteLock.current
    val lockChanges = lock?.changes?.collectAsState()
    val listLook = remember(lockChanges?.value, state, settings, libraryLook, dark, today, syncStatus.runs, syncStatus.troubledNotes) {
        NoteListLook(
            previews = settings.previews,
            foldersById = state.allFolders.associateBy { it.id },
            startOfToday = today,
            sort = if (state.scope == LibraryScope.RECENT) NoteSort.OPENED else state.sort,
            showFolder = state.scope != LibraryScope.FOLDER,
            inTrash = state.scope == LibraryScope.TRASH,
            specFor = { note -> PreviewSpec.of(note, settings, libraryLook, dark) },
            markOf = viewModel.sync::markOf,
            isLocked = { lock?.isLocked(it.id) == true },
        )
    }
    val side = if (wide) 8.dp else metrics.screenPadding / 2
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = side, end = if (wide) 16.dp else side)) {
            when {
                state.selecting -> SelectionBar(state, chosen, wide, viewModel, onAsk)
                state.searching -> SearchBar(state.query, viewModel::setQuery, viewModel::stopSearching)
                wide -> WideBar(state, settings.noteGrouping, viewModel, onAsk, onImport, onFromPdf, folderActions)
                else -> NarrowBar(state, settings.noteGrouping, viewModel, onAsk, onImport, onFromPdf, onShowPlaces, folderActions, openNotes)
            }
            if (wide && state.showsPlace && !state.searching) state.currentFolder?.let { PlaceTitle(it) { viewModel.navigateUp() } }
            if (!wide && !state.searching && !state.selecting) FolderPills(state, viewModel, drag, libraryLook::iconOf)

            val folderRow: @Composable (FolderEntry) -> Unit = { folder ->
                FolderRow(folder, libraryLook.iconOf(folder.id), folderActions, viewModel::restoreFolder, { onAsk(Asking.DeleteFolder(it)) })
            }
            val padding = PaddingValues(bottom = 104.dp)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(LocalNotePreviews provides viewModel.previews) {
                    when {
                        state.searching -> SearchResults(
                            query = state.query,
                            results = state.results,
                            onOpen = viewModel::openResult,
                            handwriting = state.handwriting,
                            notesBeingRead = state.notesBeingRead,
                            onDownloadModel = viewModel::downloadHandwritingModel,
                            modifier = Modifier.fillMaxSize(),
                        )

                        // Only while there is nothing to show yet. A list being re-read keeps the
                        // list that is there: blanking it on every change is what made it flash.
                        state.loading && state.isBlank -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                        state.isEmpty && !state.showsPlace -> EmptyState(state.scope, Modifier.fillMaxSize())

                        state.view == LibraryView.FOLDERS -> FolderGrid(
                            state = state, look = listLook, iconOf = libraryLook::iconOf, foldersFirst = settings.foldersFirst,
                            actions = noteActions, folderActions = folderActions,
                            onRestore = viewModel::restoreFolder, onDeleteForever = { onAsk(Asking.DeleteFolder(it)) },
                            create = CreateActions(
                                note = { onAsk(Asking.NewNote) },
                                folder = { onAsk(Asking.NewFolder(state.currentFolder)) },
                                import = onImport,
                                fromPdf = onFromPdf,
                            ),
                            drag = drag, contentPadding = padding,
                        )

                        state.view == LibraryView.GRID -> NoteGrid(
                            state, groups, listLook, settings.foldersFirst, noteActions, folderRow, drag, viewModel::toggleCollapsed, padding,
                        )

                        else -> NoteList(
                            state, groups, listLook, settings.foldersFirst, noteActions, folderRow, drag, viewModel::toggleCollapsed, padding,
                        )
                    }
                }
            }
            if (state.selecting && !wide) {
                SelectionActions(
                    chosen, viewModel, onAsk,
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 6.dp), look = ActionLook.STACKED,
                )
            }
        }
        if (state.scope != LibraryScope.TRASH && !state.selecting && !state.searching && !state.showsPlace) {
            ExtendedFloatingActionButton(
                onClick = { onAsk(Asking.NewNote) },
                // The button keeps its words to itself: what TalkBack says is the name of the picture.
                icon = { AppIcon(Res.drawable.ic_add, stringResource(Res.string.action_new_note), tint = MaterialTheme.colorScheme.onPrimary) },
                text = { Text(stringResource(Res.string.action_new_note), fontWeight = FontWeight.SemiBold) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp),
            )
        }
        SnackbarHost(
            snackbarHostState,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = if (state.selecting && !wide) 72.dp else 84.dp),
        )
    }
}

// ---------------------------------------------------------------------------- the top

@Composable
private fun WideBar(
    state: LibraryViewModel.UiState,
    grouping: NoteGrouping,
    viewModel: LibraryViewModel,
    onAsk: (Asking) -> Unit,
    onImport: () -> Unit,
    onFromPdf: () -> Unit,
    folderActions: FolderActions,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(44.dp)
                .clip(CircleShape)
                .background(appColors.card)
                .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.search_notes)) { viewModel.startSearching() }
                .testTag(SEARCH_OPEN_TAG)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(Res.drawable.ic_search, null)
            Text(
                stringResource(Res.string.search_hint_short),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (state.scope == LibraryScope.TRASH) {
            EmptyTrashButton(state, onAsk)
        } else {
            if (state.scope != LibraryScope.RECENT) SortPill(state, viewModel)
            if (state.view != LibraryView.FOLDERS) GroupPill(grouping, viewModel)
            ViewToggle(state.view, viewModel::setView)
        }
        SyncButton(viewModel)
        LibraryMenu(state, viewModel, onAsk, onImport, onFromPdf, folderActions)
    }
}

@Composable
private fun NarrowBar(
    state: LibraryViewModel.UiState,
    grouping: NoteGrouping,
    viewModel: LibraryViewModel,
    onAsk: (Asking) -> Unit,
    onImport: () -> Unit,
    onFromPdf: () -> Unit,
    onShowPlaces: () -> Unit,
    folderActions: FolderActions,
    openNotes: (@Composable () -> Unit)?,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(Res.drawable.ic_menu, stringResource(Res.string.library_places), onShowPlaces, Modifier.testTag(LIBRARY_PLACES_TAG))
        if (state.showsPlace && state.currentFolder != null) {
            IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), { viewModel.navigateUp() }, Modifier.testTag(FOLDER_BACK_TAG))
        }
        Text(
            when (state.scope) {
                LibraryScope.ALL -> stringResource(Res.string.library_all)
                LibraryScope.FOLDER -> state.currentFolder?.name.orEmpty()
                LibraryScope.FAVOURITES -> stringResource(Res.string.library_favourites)
                LibraryScope.RECENT -> stringResource(Res.string.recent)
                LibraryScope.TRASH -> stringResource(Res.string.library_trash)
            },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = if (LocalDensity.current.fontScale > LARGE_TEXT) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        com.example.noteapp.ui.together.VisitorsButton()
        IconAction(Res.drawable.ic_search, stringResource(Res.string.search_notes), viewModel::startSearching, Modifier.testTag(SEARCH_OPEN_TAG))
        if (state.scope == LibraryScope.TRASH) {
            EmptyTrashButton(state, onAsk)
        } else {
            var open by remember { mutableStateOf(false) }
            Box {
                IconAction(Res.drawable.ic_sort, stringResource(Res.string.library_sort_and_group), { open = true })
                AppMenu(open, { open = false }) {
                    if (state.scope != LibraryScope.RECENT) {
                        MenuHeading(stringResource(Res.string.action_sort))
                        SortRows(state, viewModel) { open = false }
                        MenuDivider()
                    }
                    if (state.view != LibraryView.FOLDERS) {
                        MenuHeading(stringResource(Res.string.library_group))
                        GroupRows(grouping, viewModel) { open = false }
                        MenuDivider()
                    }
                    MenuRow(stringResource(Res.string.view_list), { open = false; viewModel.setView(LibraryView.LIST) }, icon = Res.drawable.ic_list_bulleted, trailing = tick(state.view == LibraryView.LIST))
                    MenuRow(stringResource(Res.string.view_grid), { open = false; viewModel.setView(LibraryView.GRID) }, icon = Res.drawable.ic_grid_view, trailing = tick(state.view == LibraryView.GRID))
                    MenuRow(stringResource(Res.string.view_folders), { open = false; viewModel.setView(LibraryView.FOLDERS) }, icon = Res.drawable.ic_folder, trailing = tick(state.view == LibraryView.FOLDERS))
                }
            }
        }
        openNotes?.invoke()
        // A phone's bar has room for it only when something is wrong. Otherwise it is in the menu.
        SyncButton(viewModel, onlyInTrouble = true)
        LibraryMenu(state, viewModel, onAsk, onImport, onFromPdf, folderActions, withSync = true)
    }
}

private fun tick(on: Boolean): DrawableResource? = if (on) Res.drawable.ic_check else null

@Composable
private fun EmptyTrashButton(state: LibraryViewModel.UiState, onAsk: (Asking) -> Unit) {
    if (state.notes.isEmpty() && state.trashedFolders.isEmpty()) return
    TextButton(onClick = { onAsk(Asking.EmptyTrash) }) {
        Text(stringResource(Res.string.action_empty_trash), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp).height(44.dp).clip(CircleShape).background(appColors.card).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.search_close), onClose)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(stringResource(Res.string.search_hint_short), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(SEARCH_FIELD_TAG)
                    .semantics { contentDescription = appText(Res.string.search_hint) },
            )
        }
        if (query.isNotEmpty()) IconAction(Res.drawable.ic_close, stringResource(Res.string.action_clear), { onQuery("") })
    }
}

@Composable
private fun SortPill(state: LibraryViewModel.UiState, viewModel: LibraryViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        PillButton(stringResource(labelFor(state.sort)), { open = true }, icon = Res.drawable.ic_sort)
        AppMenu(open, { open = false }) { SortRows(state, viewModel) { open = false } }
    }
}

@Composable
private fun SortRows(state: LibraryViewModel.UiState, viewModel: LibraryViewModel, onDone: () -> Unit) {
    for (sort in LibraryViewModel.SORT_OPTIONS) {
        MenuRow(
            stringResource(labelFor(sort)),
            onClick = { onDone(); viewModel.setSort(sort, state.direction) },
            trailing = tick(state.sort == sort),
        )
    }
    MenuDivider()
    // What each direction means depends on what is being sorted, so it is said in those words.
    val (up, down) = when (state.sort) {
        NoteSort.TITLE -> stringResource(Res.string.sort_az) to stringResource(Res.string.sort_za)
        NoteSort.TOTAL_TIME -> stringResource(Res.string.sort_least_time) to stringResource(Res.string.sort_most_time)
        else -> stringResource(Res.string.sort_oldest) to stringResource(Res.string.sort_newest)
    }
    MenuRow(down, { onDone(); viewModel.setSort(state.sort, SortDirection.DESCENDING) }, trailing = tick(state.direction == SortDirection.DESCENDING))
    MenuRow(up, { onDone(); viewModel.setSort(state.sort, SortDirection.ASCENDING) }, trailing = tick(state.direction == SortDirection.ASCENDING))
}

@Composable
private fun GroupPill(grouping: NoteGrouping, viewModel: LibraryViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        PillButton(labelFor(grouping), { open = true }, icon = Res.drawable.ic_schedule)
        AppMenu(open, { open = false }) { GroupRows(grouping, viewModel) { open = false } }
    }
}

@Composable
private fun GroupRows(grouping: NoteGrouping, viewModel: LibraryViewModel, onDone: () -> Unit) {
    for (option in NoteGrouping.entries) {
        MenuRow(labelFor(option), { onDone(); viewModel.setGrouping(option) }, trailing = tick(option == grouping))
    }
}

@Composable
private fun ViewToggle(view: LibraryView, onChange: (LibraryView) -> Unit) {
    Row(Modifier.clip(CircleShape).background(appColors.card).padding(horizontal = 2.dp)) {
        IconAction(Res.drawable.ic_list_bulleted, stringResource(Res.string.action_view_list), { onChange(LibraryView.LIST) }, Modifier.size(44.dp), active = view == LibraryView.LIST)
        IconAction(Res.drawable.ic_grid_view, stringResource(Res.string.action_view_grid), { onChange(LibraryView.GRID) }, Modifier.size(44.dp), active = view == LibraryView.GRID)
        IconAction(Res.drawable.ic_folder, stringResource(Res.string.action_view_folders), { onChange(LibraryView.FOLDERS) }, Modifier.size(44.dp), active = view == LibraryView.FOLDERS)
    }
}

@Composable
private fun SyncButton(viewModel: LibraryViewModel, onlyInTrouble: Boolean = false) {
    val status by viewModel.sync.status.collectAsState()
    if (!status.isOn || (onlyInTrouble && status.trouble == null)) return
    IconAction(
        status.icon(), "${stringResource(Res.string.sync_now)}. ${status.words()}", { viewModel.syncNow() },
        Modifier.testTag(SYNC_BUTTON_TAG), tint = if (status.trouble != null) MaterialTheme.colorScheme.error else null,
    )
}

@Composable
private fun LibraryMenu(
    state: LibraryViewModel.UiState,
    viewModel: LibraryViewModel,
    onAsk: (Asking) -> Unit,
    onImport: () -> Unit,
    onFromPdf: () -> Unit,
    folderActions: FolderActions,
    withSync: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    val settings by viewModel.defaults.collectAsState()
    val syncStatus by viewModel.sync.status.collectAsState()
    Box {
        IconAction(Res.drawable.ic_more_vert, stringResource(Res.string.library_menu), { open = true }, Modifier.testTag(LIBRARY_MENU_TAG))
        AppMenu(open, { open = false }) {
            if (withSync && syncStatus.isOn) {
                MenuRow(stringResource(Res.string.sync_now), { open = false; viewModel.syncNow() }, Modifier.testTag(SYNC_MENU_TAG), icon = Res.drawable.ic_sync)
                MenuDivider()
            }
            if (state.scope != LibraryScope.TRASH) {
                MenuRow(stringResource(Res.string.new_note_from_pdf), { open = false; onFromPdf() }, Modifier.testTag(PDF_NOTE_TAG), icon = Res.drawable.ic_picture_as_pdf)
                MenuRow(stringResource(Res.string.library_import), { open = false; onImport() }, Modifier.testTag(IMPORT_NOTE_TAG), icon = Res.drawable.ic_download)
                if (LocalTogether.current != null) {
                    MenuRow(stringResource(Res.string.together_join), { open = false; onAsk(Asking.Join) }, Modifier.testTag(JOIN_NOTE_TAG), icon = Res.drawable.ic_group)
                    com.example.noteapp.ui.together.BrowseRows { open = false }
                }
                if (state.shownNotes.isNotEmpty()) {
                    MenuRow(stringResource(Res.string.library_select), { open = false; viewModel.startSelecting(null) }, Modifier.testTag(SELECT_NOTES_TAG), icon = Res.drawable.ic_select_all)
                }
                MenuRow(stringResource(Res.string.action_new_folder), { open = false; onAsk(Asking.NewFolder(state.currentFolder)) }, icon = Res.drawable.ic_create_new_folder)
                MenuDivider()
            }
            MenuHeading(stringResource(Res.string.library_previews))
            for ((size, label) in listOf(PreviewSize.OFF to stringResource(Res.string.off), PreviewSize.SMALL to stringResource(Res.string.size_small), PreviewSize.LARGE to stringResource(Res.string.size_large))) {
                MenuRow(label, { open = false; viewModel.setPreviewSize(size) }, trailing = tick(settings.previews.size == size))
            }
            LocalOpenGuide.current?.let { openGuide ->
                MenuDivider()
                MenuRow(stringResource(Res.string.guide_title), { open = false; openGuide() }, Modifier.testTag(GUIDE_MENU_TAG), icon = Res.drawable.ic_help)
            }
            state.currentFolder?.let { folder ->
                MenuDivider()
                MenuHeading(folder.name)
                FolderMenuRows({ open = false }, folder, folderActions)
            }
        }
    }
}

/** The folders on a narrow screen: the one open, and the ones that can be opened from here. */
@Composable
private fun FolderPills(state: LibraryViewModel.UiState, viewModel: LibraryViewModel, drag: LibraryDrag, iconOf: (com.example.noteapp.core.common.FolderId) -> String?) {
    if (state.scope == LibraryScope.TRASH) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DropTarget(NoteDrop.OutOfFolders, drag) { over ->
            PillButton(stringResource(Res.string.library_all), { viewModel.setScope(LibraryScope.ALL) }, icon = Res.drawable.ic_description, active = over || state.scope == LibraryScope.ALL)
        }
        val inside = state.currentFolder
        // Down one level the row is the way in and the folders below; at the top, the top folders.
        val shown = state.folderPath + state.allFolders.filter { it.parentId == inside?.id }.sortedBy { it.orderKey }
        for (folder in shown) {
            DropTarget(NoteDrop.Into(folder.id), drag) { over ->
                PillButton(
                    folder.name, { viewModel.openFolder(folder) },
                    icon = FolderLooks.iconOf(iconOf(folder.id)) ?: Res.drawable.ic_folder,
                    iconTint = folderTint(folder),
                    active = over || folder.id == inside?.id,
                    modifier = Modifier.testTag(folderTag(folder.id)),
                    picture = ownFolderIcon(iconOf(folder.id))?.let { { FolderIcon(folder, iconOf(folder.id), size = 18.dp) } },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- choosing notes

/** Room for the title, the four actions in words and "select all", in the longest language. */
private const val WORDS_FROM_DP = 840f

@Composable
private fun SelectionBar(state: LibraryViewModel.UiState, chosen: List<NoteEntry>, wide: Boolean, viewModel: LibraryViewModel, onAsk: (Asking) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Measured, not taken from the screen's width: the folders beside the list may be open.
        val words = maxWidth >= (WORDS_FROM_DP * LocalDensity.current.fontScale).dp
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Res.drawable.ic_close, stringResource(Res.string.library_stop_selecting), viewModel::cancelSelecting)
            Text(
                pluralStringResource(Res.plurals.selected_count, state.selected.size, state.selected.size),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            if (wide) SelectionActions(chosen, viewModel, onAsk, Modifier, if (words) ActionLook.IN_A_ROW else ActionLook.ICONS)
            TextButton(onClick = viewModel::selectAll, modifier = Modifier.testTag(SELECT_ALL_TAG)) { Text(stringResource(Res.string.select_all), maxLines = 1) }
        }
    }
}

/** An action's word under its icon, beside it, or left out where there is no room for it. */
private enum class ActionLook { STACKED, IN_A_ROW, ICONS }

@Composable
private fun SelectionActions(chosen: List<NoteEntry>, viewModel: LibraryViewModel, onAsk: (Asking) -> Unit, modifier: Modifier, look: ActionLook) {
    val lock = LocalNoteLock.current
    val allStarred = chosen.isNotEmpty() && chosen.all { it.favourite }
    Row(modifier, horizontalArrangement = if (look == ActionLook.STACKED) Arrangement.SpaceEvenly else Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        val on = chosen.isNotEmpty()
        BarAction(stringResource(Res.string.action_move), Res.drawable.ic_drive_file_move, on, look, Modifier.testTag(MOVE_SELECTED_TAG)) { onAsk(Asking.MoveNotes(chosen)) }
        BarAction(if (allStarred) stringResource(Res.string.action_unfavourite) else stringResource(Res.string.favourite_mark), if (allStarred) Res.drawable.ic_star_fill else Res.drawable.ic_star, on, look) { viewModel.setFavourite(chosen, !allStarred) }
        BarAction(stringResource(Res.string.action_export_short), Res.drawable.ic_upload, on, look, Modifier.testTag(EXPORT_SELECTED_TAG)) {
            val closed = chosen.firstOrNull { lock?.canOpen(it.id) == false }
            if (lock == null || closed == null) onAsk(Asking.ExportSelected) else lock.withOpen(closed.id) { onAsk(Asking.ExportSelected) }
        }
        BarAction(stringResource(Res.string.action_delete), Res.drawable.ic_delete, on, look, Modifier.testTag(DELETE_SELECTED_TAG), danger = true) { viewModel.trash(chosen) }
    }
}

@Composable
private fun BarAction(label: String, icon: DrawableResource, enabled: Boolean, look: ActionLook, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val base = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val color = if (enabled) base else base.copy(alpha = 0.38f)
    val shape = modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    if (look == ActionLook.ICONS) return IconAction(icon, label, onClick, modifier, enabled = enabled, tint = color)
    if (look == ActionLook.STACKED) {
        Column(shape.padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            AppIcon(icon, null, tint = color)
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
        }
    } else {
        Row(shape.heightIn(min = 40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(icon, null, tint = color)
            Text(label, style = MaterialTheme.typography.labelLarge, color = color)
        }
    }
}

// ---------------------------------------------------------------------------- folders in the list

/**
 * A folder among the notes. Not a place to drop them: the tree beside the list and the pills above
 * it are, and a second place answering for the same folder would leave which one won to chance.
 */
@Composable
private fun FolderRow(
    folder: FolderEntry,
    iconName: String?,
    actions: FolderActions,
    onRestore: (FolderEntry) -> Unit,
    onDeleteForever: (FolderEntry) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(appColors.card)
            .clickable(enabled = !folder.isTrashed, role = Role.Button) { actions.open(folder) }
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FolderIcon(folder, iconName, size = 26.dp)
        Text(folder.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Box {
            IconAction(Res.drawable.ic_more_vert, stringResource(Res.string.action_folder_menu), { menu = true })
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

@Composable
private fun EmptyState(scope: LibraryScope, modifier: Modifier = Modifier) {
    val (title, body) = when (scope) {
        LibraryScope.TRASH -> stringResource(Res.string.empty_trash_title) to stringResource(Res.string.empty_trash_body)
        LibraryScope.FAVOURITES -> stringResource(Res.string.empty_favourites_title) to stringResource(Res.string.empty_favourites_body)
        LibraryScope.RECENT -> stringResource(Res.string.empty_recent_title) to stringResource(Res.string.empty_recent_body)
        LibraryScope.FOLDER -> stringResource(Res.string.empty_folder_title) to stringResource(Res.string.empty_folder_body)
        LibraryScope.ALL -> stringResource(Res.string.empty_library_title) to stringResource(Res.string.empty_library_body)
    }
    Box(modifier.padding(24.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

// ---------------------------------------------------------------------------- questions

@Composable
private fun LibraryQuestion(
    what: Asking,
    state: LibraryViewModel.UiState,
    settings: com.example.noteapp.core.settings.AppSettings,
    iconOf: (FolderEntry) -> String?,
    viewModel: LibraryViewModel,
    onAsk: (Asking?) -> Unit,
    onExportToFolder: (ExportOptions) -> Unit,
    ownIcons: List<String>,
    onAddIcon: ((String) -> Unit) -> Unit,
    onFromPdf: () -> Unit,
) {
    val files = rememberFileAccess()
    val done = { onAsk(null) }
    when (what) {
        Asking.NewNote -> NewNoteDialog(
            defaults = settings,
            onDismiss = done,
            onCreate = { title, canvasMode, pageSize, background, axis ->
                viewModel.createNote(title, canvasMode, pageSize, background, axis)
                done()
            },
            onFromPdf = { done(); onFromPdf() },
        )

        Asking.Join -> LocalTogether.current?.let { com.example.noteapp.ui.together.JoinDialog(it, onDone = done) }

        is Asking.NewFolder -> TextPromptDialog(
            title = when {
                what.with.isNotEmpty() -> pluralStringResource(Res.plurals.new_folder_for, what.with.size, what.with.size)
                what.parent != null -> stringResource(Res.string.new_folder_in, what.parent.name)
                else -> stringResource(Res.string.action_new_folder)
            },
            label = stringResource(Res.string.new_note_name),
            initial = "",
            onDismiss = done,
            onConfirm = { name ->
                if (what.with.isEmpty()) viewModel.createFolder(name, what.parent?.id) else viewModel.createFolderWith(name, what.with, what.parent?.id)
                done()
            },
        )

        is Asking.RenameNote -> TextPromptDialog(
            title = stringResource(Res.string.action_rename),
            label = stringResource(Res.string.new_note_name),
            initial = what.note.title,
            onDismiss = done,
            confirm = stringResource(Res.string.action_rename),
            onConfirm = { viewModel.rename(what.note, it); done() },
        )

        is Asking.RenameFolder -> TextPromptDialog(
            title = stringResource(Res.string.action_rename),
            label = stringResource(Res.string.new_note_name),
            initial = what.folder.name,
            onDismiss = done,
            confirm = stringResource(Res.string.action_rename),
            onConfirm = { viewModel.renameFolder(what.folder, it); done() },
        )

        is Asking.FolderLook -> FolderLookDialog(what.folder, iconOf(what.folder), ownIcons, onAddIcon, viewModel::removeFolderIcon, done) { color, icon ->
            viewModel.setFolderLook(what.folder, color, icon)
            done()
        }

        is Asking.MoveNotes -> FolderPickerDialog(
            title = if (what.notes.size == 1) stringResource(Res.string.move_to_folder_title) else pluralStringResource(Res.plurals.move_notes_title, what.notes.size, what.notes.size),
            state = state,
            iconOf = iconOf,
            without = null,
            onNewFolder = { onAsk(Asking.NewFolder(state.currentFolder, what.notes)) },
            onDismiss = done,
            onPick = { viewModel.move(what.notes, it); done() },
        )

        is Asking.MoveFolder -> FolderPickerDialog(
            title = stringResource(Res.string.move_folder_title, what.folder.name),
            state = state,
            iconOf = iconOf,
            without = what.folder,
            onNewFolder = null,
            onDismiss = done,
            onPick = { viewModel.moveFolder(what.folder, it); done() },
        )

        is Asking.DeleteNote -> ConfirmDialog(
            title = stringResource(Res.string.confirm_delete_note_title),
            body = stringResource(Res.string.confirm_delete_note_body, what.note.shownTitle()),
            confirmLabel = stringResource(Res.string.action_delete_forever),
            onDismiss = done,
            onConfirm = { viewModel.deleteForever(what.note); done() },
        )

        is Asking.DeleteFolder -> ConfirmDialog(
            title = stringResource(Res.string.confirm_delete_folder_title),
            body = stringResource(Res.string.confirm_delete_folder_body, what.folder.name),
            confirmLabel = stringResource(Res.string.action_delete_forever),
            onDismiss = done,
            onConfirm = { viewModel.deleteFolderForever(what.folder); done() },
        )

        Asking.EmptyTrash -> ConfirmDialog(
            title = stringResource(Res.string.confirm_empty_trash_title),
            body = stringResource(Res.string.confirm_empty_trash_body),
            confirmLabel = stringResource(Res.string.action_empty_trash),
            onDismiss = done,
            onConfirm = { viewModel.emptyTrash(); done() },
        )

        Asking.ExportSelected -> ExportSheet(
            paged = false,
            pageCount = 1,
            currentPage = 0,
            heading = pluralStringResource(Res.plurals.export_notes_title, state.selected.size, state.selected.size),
            onShare = { options ->
                done()
                viewModel.exportSelected(options, folder = null, resolver = files)
            },
            onSaveToFolder = { options ->
                done()
                onExportToFolder(options)
            },
            onDismiss = done,
        )
    }
}

/** One confirmation shape for every irreversible action, so none of them can forget the choice. */
@Composable
internal fun ConfirmDialog(title: String, body: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AppDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.card,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

/** Picks a folder out of the whole tree; the top level is always offered first. */
@Composable
private fun FolderPickerDialog(
    title: String,
    state: LibraryViewModel.UiState,
    iconOf: (FolderEntry) -> String?,
    /** A folder being moved, which cannot go into itself or anything below it. */
    without: FolderEntry?,
    onNewFolder: (() -> Unit)?,
    onDismiss: () -> Unit,
    onPick: (FolderEntry?) -> Unit,
) {
    val lines = remember(state.allFolders, state.allNotes, without) {
        val everything = state.allFolders.map { it.id }.toSet()
        FolderTree.lines(state.allFolders, state.allNotes, everything)
            .filter { line -> without == null || FolderTree.pathTo(line.folder.id, state.allFolders).none { it.id == without.id } }
    }
    AppDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.card,
        title = { Text(title) },
        text = {
            LazyColumn {
                if (onNewFolder != null) {
                    item { MenuRow(stringResource(Res.string.new_folder_ellipsis), onNewFolder, icon = Res.drawable.ic_create_new_folder) }
                }
                item { MenuRow(stringResource(Res.string.move_to_root), { onPick(null) }, icon = Res.drawable.ic_description) }
                items(lines, key = { it.folder.id.value }) { line ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { onPick(line.folder) }
                            .heightIn(min = 44.dp)
                            .padding(start = (12 + 20 * line.depth.coerceAtMost(6)).dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FolderIcon(line.folder, iconOf(line.folder))
                        Text(line.folder.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

private fun labelFor(sort: NoteSort): StringResource = when (sort) {
    NoteSort.TITLE -> Res.string.sort_title
    NoteSort.CREATED -> Res.string.sort_created
    NoteSort.MODIFIED -> Res.string.sort_modified
    NoteSort.OPENED -> Res.string.sort_opened
    NoteSort.TOTAL_TIME -> Res.string.sort_total_time
}

private fun labelFor(grouping: NoteGrouping): String = when (grouping) {
    NoteGrouping.DATE -> appText(Res.string.group_by_date)
    NoteGrouping.FOLDER -> appText(Res.string.group_by_folder)
    NoteGrouping.NONE -> appText(Res.string.group_by_none)
}
