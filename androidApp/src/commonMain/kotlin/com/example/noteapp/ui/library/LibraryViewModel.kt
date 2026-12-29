package com.example.noteapp.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.ScrollAxis
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.PackageImport
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.core.library.FolderTree
import com.example.noteapp.core.library.LibraryLook
import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.library.LibraryShelf
import com.example.noteapp.core.library.LibraryView
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.library.NoteGroupKey
import com.example.noteapp.core.library.NoteGrouping
import com.example.noteapp.core.library.NoteSort
import com.example.noteapp.core.library.SortDirection
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.stats.TimeTotals
import com.example.noteapp.export.NoteExporter
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.language.reason
import com.example.noteapp.language.shownTitle
import com.example.noteapp.platform.FileAccess
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.nameOf
import com.example.noteapp.platform.open
import com.example.noteapp.platform.readAll
import com.example.noteapp.platform.sinkInto
import com.example.noteapp.previews.NotePreviews
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.SyncService
import com.example.noteapp.sync.words
import com.example.noteapp.sync.wordsForNote
import com.example.noteapp.core.doc.becomePdf
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.ui.note.pdf.PdfImportResult
import com.example.noteapp.ui.note.pdf.PdfImporter
import com.example.noteapp.ui.note.pdf.message
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/** How far a batch export has got: notes done of notes to do, and the one in hand. */
data class BatchProgress(val done: Int, val total: Int, val title: String)

/** Which slice of the library is on screen. */
enum class LibraryScope { ALL, FAVOURITES, RECENT, TRASH, FOLDER }

/**
 * State and actions for the library screen.
 *
 * Every filesystem and database call happens off the main thread, and note-store work is
 * serialised behind a mutex. The store holds open file handles and a Lamport clock per note;
 * letting two coroutines create or pack notes at once would interleave journal writes, which is
 * the one class of bug that could actually corrupt a user's work.
 */
class LibraryViewModel(
    private val repository: LibraryRepository,
    private val noteStore: NoteStore,
    private val sessions: NoteSessions,
    private val settings: SettingsStore,
    private val fileSystem: FileSystem,
    private val exporter: NoteExporter,
    private val exportRunner: com.example.noteapp.export.NoteExportRunner,
    private val noteCopies: com.example.noteapp.storage.NoteCopies,
    private val librarySearch: com.example.noteapp.search.LibrarySearch,
    private val handwriting: com.example.noteapp.recognition.HandwritingReadiness,
    private val lookStore: LibraryLookStore,
    val previews: NotePreviews,
    val sync: SyncService,
    private val shelf: LibraryShelf,
    /** What reads PDFs; a test has a stand-in. */
    private val pdfImporter: (NoteStore.OpenNote) -> PdfImporter = { PdfImporter(it) },
) : ViewModel() {

    /** The last thing done that can be taken back, offered on the message that reports it. */
    sealed interface Undo {
        data class Trashed(val notes: List<NoteId>) : Undo
        data class TrashedFolder(val folder: FolderId) : Undo
        data class Moved(val from: Map<NoteId, FolderId?>) : Undo
        data class Favourite(val notes: List<NoteId>, val favourite: Boolean) : Undo
    }


    data class UiState(
        val scope: LibraryScope = LibraryScope.ALL,
        /** Breadcrumb from the library root to the open folder. */
        val folderPath: List<FolderEntry> = emptyList(),
        val folders: List<FolderEntry> = emptyList(),
        val notes: List<NoteEntry> = emptyList(),
        /** Folders in the trash; shown only in the TRASH scope. */
        val trashedFolders: List<FolderEntry> = emptyList(),
        /** Every live folder, for the move-to-folder dialog. */
        val allFolders: List<FolderEntry> = emptyList(),
        /** Every live note whatever is on screen, for the counts beside the folders. */
        val allNotes: List<NoteEntry> = emptyList(),
        val trashCount: Int = 0,
        /** Folders whose subfolders are listed in the tree. */
        val expanded: Set<FolderId> = emptySet(),
        /** Headings folded away. */
        val collapsed: Set<NoteGroupKey> = emptySet(),
        val sort: NoteSort = NoteSort.MODIFIED,
        val direction: SortDirection = SortDirection.DESCENDING,
        val view: LibraryView = LibraryView.LIST,
        val loading: Boolean = true,
        val message: String? = null,
        /** What the message reports, when that can be undone. */
        val undo: Undo? = null,
        /** True while the person is choosing notes to act on together. */
        val selecting: Boolean = false,
        val selected: Set<NoteId> = emptySet(),
        /** Set while a batch export runs. */
        val batchProgress: BatchProgress? = null,
        /** True while the search box is open. */
        val searching: Boolean = false,
        val query: String = "",
        val results: List<com.example.noteapp.core.search.SearchHit> = emptyList(),
        /** Whether handwriting can be found, and how many notes are still being read. */
        val handwriting: com.example.noteapp.recognition.HandwritingSearch? = null,
        val notesBeingRead: Int = 0,
    ) {
        val currentFolder: FolderEntry? get() = folderPath.lastOrNull()

        /**
         * Whether one place is on screen as the folder view shows it: its folders and the notes in
         * none of them, with a tile to make new ones from. Everywhere else what is listed is what
         * there is, in one list.
         */
        val showsPlace: Boolean get() = view == LibraryView.FOLDERS && (scope == LibraryScope.ALL || scope == LibraryScope.FOLDER)

        // Out of everything rather than out of what was last read, which for a moment after a folder
        // is opened is still the notes of the place before it.
        val shownFolders: List<FolderEntry> get() = if (showsPlace) FolderTree.inside(currentFolder?.id, allFolders) else folders
        val shownNotes: List<NoteEntry>
            get() {
                if (!showsPlace) return notes
                val there = allFolders.mapTo(HashSet()) { it.id }
                return allNotes.filter { note -> note.folderId.takeIf { it in there } == currentFolder?.id }
            }

        val isEmpty: Boolean
            get() = !loading && isBlank

        /** Nothing listed, whether or not there is anything to list. */
        val isBlank: Boolean get() = folders.isEmpty() && notes.isEmpty() && trashedFolders.isEmpty()
    }

    private val storeLock = Mutex()

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    /** New-note defaults, so the creation dialog opens on what the user usually picks. */
    val defaults: StateFlow<AppSettings> = settings.settings

    /** Folder icons, and the page each note was left on. */
    val look: StateFlow<LibraryLook> = lookStore.look

    /** Emits when a note should be opened in the editor. */
    private val _openNote = MutableSharedFlow<NoteId>(extraBufferCapacity = 4)
    val openNote = _openNote.asSharedFlow()

    /**
     * Emits when a note stops being somewhere a tab may point.
     *
     * Trashing a note from the library while it is open in a tab would otherwise leave a tab whose
     * note is not in the library any more - it would still open, because the files are still
     * there, but it would be a tab for something the user has just thrown away. The workspace
     * listens and closes those tabs. Deliberately a note id rather than a refresh signal: the
     * workspace should not have to re-ask the index about every tab on every library change.
     */
    private val _notesRemoved = MutableSharedFlow<NoteId>(extraBufferCapacity = 8)
    val notesRemoved = _notesRemoved.asSharedFlow()

    init {
        viewModelScope.launch {
            val loaded = settings.load()
            _state.update { now -> now.copy(
                sort = loaded.noteSort,
                direction = loaded.sortDirection,
                view = loaded.libraryView,
            ) }
            bootstrap()
            refresh()
            noteCopies.reconcile()
            withContext(ioDispatcher) {
                // Trashed notes keep their pictures: the trash shows them too.
                runCatching { previews.keepOnly((repository.allNotes() + repository.trashedNotes()).map { it.id }.toSet()) }
            }
            librarySearch.start()
            handwriting.prepare()
        }
        // What other devices did shows up as soon as it is here.
        viewModelScope.launch { sync.reports.collect { refresh() } }
        // A note is written into the index some time after it was left, on another thread, and the list
        // on the screen would go on showing its old name and number of pages.
        viewModelScope.launch {
            repository.changes.onEach { delay(SEVERAL_CHANGES_MILLIS) }.flowOn(ioDispatcher).collect { refresh() }
        }
        viewModelScope.launch { sync.removed.collect { _notesRemoved.emit(it) } }
        viewModelScope.launch {
            handwriting.state.collect { _state.update { now -> now.copy(handwriting = it) } }
        }
        viewModelScope.launch {
            librarySearch.reading.collect { _state.update { now -> now.copy(notesBeingRead = it) } }
        }
        viewModelScope.launch {
            // What is found while the search is open shows up without the query being typed again.
            librarySearch.changes.collect {
                val now = _state.value
                if (now.searching && now.query.isNotBlank()) _state.value = now.copy(results = librarySearch.search(now.query))
            }
        }
    }

    /** Fetches the model handwriting is read with, from the search screen. */
    fun downloadHandwritingModel() = handwriting.download()

    /**
     * Brings the index in line with what is actually on disk, then expires old trash.
     *
     * Running this at launch is what makes the index disposable: a note restored by a file-level
     * sync, or recovered after the database was lost, shows up in the library without the user
     * doing anything.
     */
    private suspend fun bootstrap() = withContext(ioDispatcher) {
        storeLock.withLock {
            runCatching {
                // A crashed import may have left a partial staging directory behind; it lives
                // outside notes/ precisely so it never looks like a note, and it goes first.
                noteStore.cleanStaleStaging()
                for (noteId in noteStore.listNoteIds()) {
                    // One at a time: a single damaged note must not keep the rest out of the library.
                    runCatching {
                        if (repository.note(noteId) == null) {
                            repository.registerNote(noteStore.readManifest(noteId))
                            val times = TimeTotals.of(noteStore.readSessions(noteId))
                            repository.updateTimeTotals(noteId, times.openMillis, times.activeMillis, times.sessions)
                        }
                    }
                }
                // Before the trash is looked at: a new index has all that was thrown away among the rest.
                shelf.takeIn()
                repository.rehomeStrays()
                // Directories go before rows: a note whose files could not be removed keeps its
                // row (and its place in the trash) and is retried on the next purge, instead of
                // being re-registered as live by the rescan above.
                repository.purgeExpiredTrash(settings.current.trashRetentionDays) { noteId ->
                    runCatching { noteStore.deleteNoteDirectory(noteId) }.isSuccess
                }
            }
        }
    }

    private var refreshJob: kotlinx.coroutines.Job? = null

    /**
     * Reads the list again. Only the latest reading counts: two can overlap, and the older one
     * finishing last would put back a list without the note that was just made.
     */
    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val snapshot = _state.value
            val result = withContext(ioDispatcher) {
                runCatching {
                    val folderId = snapshot.currentFolder?.id
                    val everyNote = repository.allNotes(snapshot.sort, snapshot.direction)
                    val trashed = repository.trashedNotes()
                    val notes = when (snapshot.scope) {
                        LibraryScope.ALL -> everyNote
                        LibraryScope.FOLDER ->
                            repository.notes(folderId, snapshot.sort, snapshot.direction)
                        LibraryScope.FAVOURITES ->
                            repository.favourites(snapshot.sort, snapshot.direction)
                        LibraryScope.RECENT -> repository.recentlyOpened(RECENT_LIMIT)
                        LibraryScope.TRASH -> trashed
                    }
                    val folders = when (snapshot.scope) {
                        LibraryScope.FOLDER -> repository.folders(folderId)
                        else -> emptyList()
                    }
                    val trashedFolders = repository.trashedFolders()
                    val allFolders = repository.allFolders();
                    { state: UiState ->
                        state.copy(
                            folders = folders,
                            notes = notes,
                            trashedFolders = if (snapshot.scope == LibraryScope.TRASH) trashedFolders else emptyList(),
                            allFolders = allFolders,
                            allNotes = everyNote,
                            trashCount = trashed.size + trashedFolders.size,
                            // The path is made of entries, so a renamed or recoloured folder is read again.
                            folderPath = state.folderPath.map { open -> allFolders.firstOrNull { it.id == open.id } ?: open },
                            loading = false,
                            // Not the message: most of them come with a refresh, and this would wipe
                            // them before they had been read. The screen dismisses it once shown.
                        )
                    }
                }
            }
            result.fold(
                onSuccess = { apply -> _state.value = apply(_state.value) },
                onFailure = { error ->
                    _state.update { now -> now.copy(
                        loading = false,
                        message = appText(Res.string.error_library_unreadable, error.reason()),
                    ) }
                },
            )
            // All that changes it ends in reading the list again. Not before the list is shown: the file is in Documents, which can be slow.
            withContext(ioDispatcher) { shelf.save() }
        }
    }

    fun setScope(scope: LibraryScope) {
        _state.update { now -> now.copy(
            selecting = false,
            selected = emptySet(),
            scope = scope,
            folderPath = if (scope == LibraryScope.FOLDER) now.folderPath else emptyList(),
            loading = true,
        ) }
        refresh()
    }

    /** Opens [folder] wherever it is in the tree, and shows it there. */
    fun openFolder(folder: FolderEntry) {
        val now = _state.value
        val path = FolderTree.pathTo(folder.id, now.allFolders).ifEmpty { listOf(folder) }
        _state.value = now.copy(
            scope = LibraryScope.FOLDER,
            selecting = false,
            selected = emptySet(),
            folderPath = path,
            expanded = now.expanded + path.map { it.id },
            loading = true,
        )
        refresh()
    }

    /** True when the back gesture was consumed by walking up the folder tree. */
    fun navigateUp(): Boolean {
        if (_state.value.selecting) {
            cancelSelecting()
            return true
        }
        if (_state.value.searching) {
            stopSearching()
            return true
        }
        val path = _state.value.folderPath
        if (path.isEmpty()) {
            if (_state.value.scope == LibraryScope.ALL) return false
            setScope(LibraryScope.ALL)
            return true
        }
        val parent = path.dropLast(1)
        _state.update { now -> now.copy(
            folderPath = parent,
            scope = if (parent.isEmpty()) LibraryScope.ALL else LibraryScope.FOLDER,
            loading = true,
        ) }
        refresh()
        return true
    }

    fun setSort(sort: NoteSort, direction: SortDirection) {
        _state.update { now -> now.copy(sort = sort, direction = direction, loading = true) }
        keep { it.copy(noteSort = sort, sortDirection = direction) }
        refresh()
    }

    fun toggleExpanded(folder: FolderId) {
        val now = _state.value
        _state.value = now.copy(expanded = if (folder in now.expanded) now.expanded - folder else now.expanded + folder)
    }

    fun toggleCollapsed(group: NoteGroupKey) {
        val now = _state.value
        _state.value = now.copy(collapsed = if (group in now.collapsed) now.collapsed - group else now.collapsed + group)
    }

    fun setGrouping(grouping: NoteGrouping) {
        keep { it.copy(noteGrouping = grouping) }
    }

    fun setPreviewSize(size: PreviewSize) {
        keep { it.copy(previews = it.previews.copy(size = size)) }
    }

    fun setView(next: LibraryView) {
        _state.update { now -> now.copy(view = next) }
        keep { it.copy(libraryView = next) }
    }

    /** Off the thread that draws: the settings are in a file, and it can be slow. */
    private fun keep(change: (AppSettings) -> AppSettings) {
        // In the order they were chosen, so that the last one holds.
        viewModelScope.launch { keeping.withLock { withContext(ioDispatcher) { settings.update(change) } } }
    }

    private val keeping = Mutex()

    fun createNote(
        title: String,
        canvasMode: CanvasMode,
        pageSize: PageSize,
        background: BackgroundSpec,
        scrollAxis: ScrollAxis = ScrollAxis.VERTICAL,
    ) {
        viewModelScope.launch {
            val folderId = _state.value.currentFolder?.id
            // Without [storeLock]: a new id is in nobody's way, and just after the start the whole library is being looked through.
            val created = withContext(ioDispatcher) {
                runCatching {
                    val noteId = Ids.note()
                    noteStore.create(
                        noteId = noteId,
                        actor = settings.actorId(),
                        title = title,
                        canvasMode = canvasMode,
                        pageSize = pageSize,
                        background = background,
                        scrollAxis = scrollAxis,
                    ).use { note ->
                        repository.registerNote(note.manifest(), folderId)
                    }
                    noteId
                }
            }
            created.fold(
                onSuccess = { noteId ->
                    refresh()
                    librarySearch.noteLeft(noteId)
                    _openNote.tryEmit(noteId)
                },
                onFailure = { error ->
                    _state.update { now -> now.copy(undo = null, message = appText(Res.string.error_note_not_created, error.reason())) }
                },
            )
        }
    }

    /** Makes a note of the PDF [file], called what the file is called. One that cannot be read makes no note. */
    fun createNoteFromPdf(file: FileRef, files: FileAccess) {
        viewModelScope.launch {
            val folderId = _state.value.currentFolder?.id
            val result = withContext(ioDispatcher) {
                runCatching {
                    val bytes = files.readAll(file) ?: error(appText(Res.string.error_could_not_open_file))
                    val title = files.nameOf(file).orEmpty().let { if (it.endsWith(".pdf", ignoreCase = true)) it.dropLast(4) else it }.trim()
                    val noteId = Ids.note()
                    var made = false
                    try {
                        noteStore.create(noteId, settings.actorId(), title).use { note ->
                            val prepared = pdfImporter(note).prepare(bytes)
                            if (prepared !is PdfImportResult.Ready) error(prepared.message())
                            note.document.becomePdf(prepared.asset, prepared.sizes.map { (width, height) -> pdfPageSize(width, height) })
                            repository.registerNote(note.manifest(), folderId)
                            made = true
                        }
                    } finally {
                        if (!made) noteStore.deleteNoteDirectory(noteId)
                    }
                    noteId
                }
            }
            result.fold(
                onSuccess = { noteId ->
                    refresh()
                    librarySearch.noteLeft(noteId)
                    _openNote.tryEmit(noteId)
                },
                onFailure = { error -> _state.update { now -> now.copy(undo = null, message = error.reason()) } },
            )
        }
    }

    fun createFolder(name: String, parent: FolderId? = _state.value.currentFolder?.id) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                runCatching { repository.createFolder(name, parent) }
            }.onFailure { error ->
                _state.update { now -> now.copy(undo = null, message = error.message ?: appText(Res.string.error_folder_not_created)) }
            }
            refresh()
        }
    }

    fun open(note: NoteEntry) {
        // At once. That it was opened is written down by the workspace, for every way there is to open a note.
        _openNote.tryEmit(note.id)
    }

    fun rename(note: NoteEntry, title: String) = mutate {
        repository.renameNote(note.id, title)
        // The document is the source of truth, so the title is changed there too rather than
        // letting the index drift from the file. This goes through NoteSessions so that renaming a
        // note the editor already has open reaches the *live* document instead of opening a second
        // writer on the same journal.
        if (noteStore.exists(note.id)) {
            sessions.withNote(note.id) { open -> open.document.setTitle(title) }
        }
        librarySearch.noteLeft(note.id)
    }

    fun toggleFavourite(note: NoteEntry) = mutate {
        repository.setFavourite(note.id, !note.favourite)
    }

    fun toggleOnWatch(note: NoteEntry) = mutate {
        repository.setOnWatch(note.id, !note.onWatch)
    }

    fun trash(note: NoteEntry) = trash(listOf(note))

    fun trash(notes: List<NoteEntry>) = mutate {
        for (note in notes) {
            repository.trashNote(note.id)
            _notesRemoved.tryEmit(note.id)
            librarySearch.noteRemoved(note.id)
        }
        val what = notes.singleOrNull()?.shownTitle() ?: appCount(Res.plurals.notes_count, notes.size)
        done(appText(Res.string.moved_to_trash, what), Undo.Trashed(notes.map { it.id }))
    }

    fun setFavourite(notes: List<NoteEntry>, favourite: Boolean) = mutate {
        val changed = notes.filter { it.favourite != favourite }.map { it.id }
        changed.forEach { repository.setFavourite(it, favourite) }
        val verb = if (favourite) appText(Res.string.favourite_added) else appText(Res.string.favourite_removed)
        done(verb, Undo.Favourite(changed, favourite))
    }

    /** Moves notes into [folder], or out of any folder when it is null. */
    fun move(notes: List<NoteEntry>, folder: FolderEntry?) = mutate {
        val moved = notes.filter { it.folderId != folder?.id }
        moved.forEach { repository.moveNote(it.id, folder?.id) }
        if (moved.isNotEmpty()) {
            val what = moved.singleOrNull()?.shownTitle() ?: appCount(Res.plurals.notes_count, moved.size)
            val message = when {
                folder != null -> appText(Res.string.moved_to_folder, what, folder.name)
                moved.size == 1 -> appText(Res.string.moved_out_of_folder, what)
                else -> appText(Res.string.moved_out_of_folders, what)
            }
            done(message, Undo.Moved(moved.associate { it.id to it.folderId }))
        }
    }

    /** Makes a folder in [parent] and moves [notes] into it: a folder from what is selected. */
    fun createFolderWith(name: String, notes: List<NoteEntry>, parent: FolderId?) = mutate {
        val folder = repository.createFolder(name, parent)
        notes.forEach { repository.moveNote(it.id, folder.id) }
        done(appText(Res.string.moved_to_folder, appCount(Res.plurals.notes_count, notes.size), name), Undo.Moved(notes.associate { it.id to it.folderId }))
    }

    /** Reports something finished, and ends the choosing it was done to. */
    private fun done(message: String, undo: Undo) {
        _state.update { now -> now.copy(message = message, undo = undo, selecting = false, selected = emptySet()) }
    }

    fun undo(undo: Undo) = mutate {
        when (undo) {
            is Undo.Trashed -> undo.notes.forEach {
                repository.restoreNote(it)
                librarySearch.noteLeft(it)
            }
            is Undo.TrashedFolder -> {
                repository.restoreFolder(undo.folder)
                librarySearch.start()
            }
            is Undo.Moved -> undo.from.forEach { (note, folder) -> repository.moveNote(note, folder) }
            is Undo.Favourite -> undo.notes.forEach { repository.setFavourite(it, !undo.favourite) }
        }
    }

    fun restore(note: NoteEntry) = mutate {
        repository.restoreNote(note.id)
        librarySearch.noteLeft(note.id)
    }

    // ------------------------------------------------------------------ folders

    fun renameFolder(folder: FolderEntry, name: String) = mutate {
        repository.renameFolder(folder.id, name)
    }

    /** Colours a folder and gives it an icon; null for either is the plain one. */
    fun setFolderLook(folder: FolderEntry, color: ArgbColor?, icon: String?) = mutate {
        repository.setFolderColor(folder.id, color)
        lookStore.setFolderIcon(folder.id, icon)
    }

    val ownIcons = OwnFolderIcons(lookStore::iconPicture)

    /** Keeps a picture as an icon, and hands [onAdded] the name to give it to a folder by. */
    fun addFolderIcon(picture: FileRef, resolver: FileAccess, onAdded: (String) -> Unit) {
        viewModelScope.launch {
            val added = withContext(ioDispatcher) {
                runCatching {
                    val bytes = resolver.open(picture)?.use { OwnFolderIcons.readUpTo(it) }
                    bytes?.let(OwnFolderIcons::iconFrom)?.let { lookStore.addIcon(it) }
                }.getOrNull()
            }
            if (added != null) onAdded(added) else _state.update { now -> now.copy(undo = null, message = appText(Res.string.error_icon_unreadable)) }
        }
    }

    fun removeFolderIcon(name: String) {
        viewModelScope.launch { withContext(ioDispatcher) { lookStore.removeIcon(name) } }
    }

    /** Moves a folder into [parent], or to the top level, below what is there already. */
    fun moveFolder(folder: FolderEntry, parent: FolderEntry?) = mutate {
        repository.moveFolder(folder.id, parent?.id, Int.MAX_VALUE)
        _state.update { now -> now.copy(
            expanded = now.expanded + listOfNotNull(parent?.id),
            folderPath = now.currentFolder?.let { FolderTree.pathTo(it.id, repository.allFolders()) }.orEmpty(),
        ) }
    }

    /**
     * Moves a folder and everything in it to the trash.
     *
     * Every note that went with it is announced on [notesRemoved], so the workspace closes their
     * tabs exactly as it does when a note is trashed on its own.
     */
    fun trashFolder(folder: FolderEntry) = mutate {
        val trashedNotes = repository.trashFolder(folder.id)
        trashedNotes.forEach {
            _notesRemoved.tryEmit(it)
            librarySearch.noteRemoved(it)
        }
        // Trashing the folder the user is standing in would leave the breadcrumb pointing at a
        // trashed folder; step out of it first.
        if (_state.value.folderPath.any { it.id == folder.id }) {
            _state.update { now -> now.copy(scope = LibraryScope.ALL, folderPath = emptyList()) }
        }
        done(appText(Res.string.moved_folder_to_trash, folder.name), Undo.TrashedFolder(folder.id))
    }

    /** Brings a trashed folder back, along with the subtree that was trashed with it. */
    fun restoreFolder(folder: FolderEntry) = mutate {
        repository.restoreFolder(folder.id)
        librarySearch.start()
    }

    /** Removes a trashed folder, its subfolders and their notes for good. */
    fun deleteFolderForever(folder: FolderEntry) = mutate {
        purgeTrashedFolder(folder.id)
    }

    private suspend fun purgeTrashedFolder(folderId: FolderId) {
        // A folder in the trash had its notes' tabs closed when it was trashed, so a snapshot of
        // what is still open is enough; anything genuinely open is skipped and retried later.
        val openNow = sessions.openNoteIds()
        val result = storeLock.withLock {
            repository.purgeFolder(folderId) { noteId ->
                noteId !in openNow &&
                    runCatching { noteStore.deleteNoteDirectory(noteId) }.isSuccess
            }
        }
        result.purgedNotes.forEach { _notesRemoved.tryEmit(it) }
    }

    /**
     * Removes a note and its files for good.
     *
     * Only reachable from the trash, and only for a note the user has already deleted once. The
     * two-step path is deliberate: this is the one action in the app that destroys work.
     */
    /**
     * Only reachable from the trash, so the note cannot be open in an editor - a trashed note is
     * not listed anywhere it could be opened from. The guard is still cheap insurance against a
     * future path that forgets that.
     */
    fun deleteForever(note: NoteEntry) = mutate {
        if (!awaitReleased(note.id)) {
            error(appText(Res.string.error_note_still_open))
        }
        // Files first, row second: a removed row with files still on disk would be re-registered
        // as a live note by the next launch's rescan, undoing the deletion.
        storeLock.withLock { noteStore.deleteNoteDirectory(note.id) }
        repository.deleteNoteRow(note.id)
        _notesRemoved.tryEmit(note.id)
        librarySearch.noteRemoved(note.id)
    }

    fun emptyTrash() = mutate {
        for (note in repository.trashedNotes()) {
            if (!awaitReleased(note.id)) continue
            storeLock.withLock { noteStore.deleteNoteDirectory(note.id) }
            repository.deleteNoteRow(note.id)
            _notesRemoved.tryEmit(note.id)
        }
        for (folder in repository.trashedFolders()) {
            purgeTrashedFolder(folder.id)
        }
    }

    /**
     * Waits briefly for a note's writer to be released.
     *
     * Closing a tab releases its note asynchronously - the editor's teardown runs on its own
     * scope - so "trash it, open the trash, delete it" can arrive here a moment before the release
     * lands. A short wait turns that race into the answer the user expects; a note genuinely still
     * open in a tab stays refused.
     */
    private suspend fun awaitReleased(noteId: NoteId): Boolean {
        repeat(RELEASE_WAIT_ROUNDS) {
            if (noteId !in sessions.openNoteIds()) return true
            delay(RELEASE_WAIT_MILLIS)
        }
        return noteId !in sessions.openNoteIds()
    }

    /**
     * Imports a `.inknote` the user opened from outside the app.
     *
     * The package is copied to a scratch file first, because the archive reader needs random
     * access and a `content://` stream gives none. If a note of that id is already in the library
     * the import is given a fresh id rather than overwriting it - two devices can legitimately
     * hold different edits of the same note, and picking a winner here would be data loss.
     */
    fun importPackage(uri: FileRef, contentResolver: FileAccess) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                storeLock.withLock {
                    runCatching {
                        val scratch = noteStore.root / IMPORT_SCRATCH_FILE
                        scratch.parent?.let { fileSystem.createDirectories(it) }
                        try {
                            contentResolver.open(uri)?.use { input ->
                                fileSystem.sink(scratch).buffer().use { out ->
                                    out.writeAll(input)
                                }
                            } ?: error(appText(Res.string.error_could_not_open_file))
                            importScratch(scratch)
                        } finally {
                            // The library is a folder the user looks in; nothing is left behind.
                            runCatching { fileSystem.delete(scratch, mustExist = false) }
                        }
                    }
                }
            }
            result.fold(
                onSuccess = { noteId ->
                    refresh()
                    librarySearch.noteLeft(noteId) // so it can be found before it is first closed
                    _openNote.tryEmit(noteId)
                },
                onFailure = { error ->
                    _state.update { now -> now.copy(
                        message = appText(Res.string.error_file_not_opened, error.reason()),
                    ) }
                },
            )
        }
    }

    private fun importScratch(scratch: okio.Path): NoteId {
        val declared = noteStore.readPackageManifest(scratch)
        val declaredId = declared.noteId
        val local = if (noteStore.exists(declaredId)) {
            // There, but unreadable, is not the same as not there: unpacking over it would destroy
            // whatever could still be saved. Standing in as "older" makes the import a copy.
            runCatching { noteStore.readManifest(declaredId) }.getOrElse { declared.copy(modifiedAtMillis = Long.MIN_VALUE) }
        } else {
            null
        }
        val decision = PackageImport.decide(
            declared = declared,
            local = local,
            localIsTrashed = repository.note(declaredId)?.isTrashed == true,
        )
        // Already in the library, and the file is no newer than it - which is what the single-file
        // copy kept beside each note is. Open the note itself rather than make a duplicate of it.
        if (decision == PackageImport.OpenExisting) return declaredId
        val target = if (decision == PackageImport.AddAsItIs) declaredId else Ids.note()
        noteStore.unpack(scratch, asNoteId = target)
        repository.registerNote(noteStore.readManifest(target))
        return target
    }

    /** Filename to offer in the system "save as" sheet. */
    fun exportFileName(note: NoteEntry): String = exporter.fileName(note.shownTitle())

    /** Writes a `.inknote` copy of [note] to a location the user chose. */
    fun exportTo(note: NoteEntry, destination: FileRef, resolver: FileAccess) {
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) {
                runCatching {
                    val staged = exporter.stage(note.id, note.shownTitle())
                    exporter.copyToUri(staged, destination, resolver)
                }
            }
            _state.update { now -> now.copy(
                message = outcome.fold(
                    onSuccess = { appText(Res.string.export_saved_copy_of, note.shownTitle()) },
                    onFailure = { appText(Res.string.export_failed, it.reason()) },
                ),
            ) }
        }
    }

    /** Asked for with a button, so it is answered: that it has begun, and then how it went. */
    fun syncNow(only: NoteEntry? = null) {
        fun say(words: String) = _state.update { it.copy(undo = null, message = words) }
        say(appText(Res.string.sync_running))
        viewModelScope.launch {
            val outcome = sync.now(only?.id)
            if (outcome != null) say(if (only == null) outcome.words() else outcome.wordsForNote())
        }
    }

    fun dismissMessage() {
        _state.update { now -> now.copy(message = null, undo = null) }
    }

    // ------------------------------------------------------------------ search

    fun startSearching() {
        // Tried again here: the tablet may have been offline when the app was opened.
        handwriting.prepare()
        _state.update { now -> now.copy(searching = true, query = "", results = emptyList()) }
    }

    fun stopSearching() {
        _state.update { now -> now.copy(searching = false, query = "", results = emptyList()) }
    }

    /** Searches as the query changes; the index is in memory, so this is instant. */
    fun setQuery(query: String) {
        _state.update { now -> now.copy(query = query, results = librarySearch.search(query)) }
    }

    /** Opens the note a result is for. */
    fun openResult(hit: com.example.noteapp.core.search.SearchHit) {
        viewModelScope.launch {
            val note = withContext(ioDispatcher) { runCatching { repository.note(com.example.noteapp.core.common.NoteId(hit.noteId)) }.getOrNull() }
            if (note != null) open(note)
        }
    }

    // ------------------------------------------------------------------ choosing and exporting

    private val _shareRequests = MutableSharedFlow<com.example.noteapp.export.ShareRequest>(extraBufferCapacity = 2)
    val shareRequests = _shareRequests.asSharedFlow()

    /** Starts choosing notes, with [first] already chosen when it was a long press on one. */
    fun startSelecting(first: NoteEntry?) {
        _state.update { now -> now.copy(
            selecting = true,
            selected = if (first != null) setOf(first.id) else emptySet(),
        ) }
    }

    /** A long press on a note: starts choosing, or adds it to what is chosen already. */
    fun pickUp(note: NoteEntry) {
        val now = _state.value
        if (now.selecting) _state.value = now.copy(selected = now.selected + note.id) else startSelecting(note)
    }

    /** The chosen notes were let go of over [target], or over nothing, which leaves them chosen. */
    fun dropSelected(target: NoteDrop?) {
        val now = _state.value
        val notes = now.notes.filter { it.id in now.selected }
        when (target) {
            null -> Unit
            NoteDrop.OutOfFolders -> move(notes, null)
            is NoteDrop.Into -> now.allFolders.firstOrNull { it.id == target.folder }?.let { move(notes, it) }
        }
    }

    fun cancelSelecting() {
        _state.update { now -> now.copy(selecting = false, selected = emptySet()) }
    }

    fun toggleSelected(note: NoteEntry) {
        val current = _state.value
        val next = if (note.id in current.selected) current.selected - note.id else current.selected + note.id
        _state.value = current.copy(selected = next)
    }

    /** Chooses every note on screen: the ones in this folder or view, not the whole library. */
    fun selectAll() {
        _state.update { now -> now.copy(selected = now.shownNotes.map { it.id }.toSet()) }
    }

    /**
     * Exports the chosen notes, in the order they are listed, to [folder] or the share sheet.
     *
     * A note that fails, or has nothing to put in the file asked for, is reported by name and the
     * rest are exported regardless. See [com.example.noteapp.export.BatchExporter].
     */
    fun exportSelected(
        options: com.example.noteapp.export.ExportOptions,
        folder: FileRef?,
        resolver: FileAccess,
    ) {
        val current = _state.value
        if (current.batchProgress != null) return
        val notes = current.notes.filter { it.id in current.selected }
            .map { com.example.noteapp.export.BatchNote(it.id, it.shownTitle()) }
        if (notes.isEmpty()) return
        _state.value = current.copy(batchProgress = BatchProgress(0, notes.size, notes.first().title))
        viewModelScope.launch {
            val message = runCatching {
                val outcome = com.example.noteapp.export.BatchExporter(exportRunner::run)
                    .run(notes, options) { done, total, title ->
                        _state.update { now -> now.copy(batchProgress = BatchProgress(done, total, title)) }
                    }
                deliver(outcome, folder, resolver)
            }.getOrElse { appText(Res.string.export_failed, it.reason()) }
            _state.update { now -> now.copy(
                batchProgress = null,
                message = message,
                selecting = false,
                selected = emptySet(),
            ) }
        }
    }

    private suspend fun deliver(
        outcome: com.example.noteapp.export.BatchOutcome,
        folder: FileRef?,
        resolver: FileAccess,
    ): String {
        val problems = com.example.noteapp.export.BatchExporter.problems(outcome)
        if (outcome.files.isEmpty()) return problems.ifBlank { appText(Res.string.export_nothing) }
        if (folder == null) {
            val first = outcome.files.first()
            _shareRequests.tryEmit(
                com.example.noteapp.export.ShareRequest(first.file, first.mimeType, outcome.files.drop(1).map { it.file }),
            )
            return problems
        }
        val delivered = withContext(ioDispatcher) {
            com.example.noteapp.export.ExportDelivery.toFolder(
                outcome.files,
                resolver.sinkInto(folder),
            )
        }
        return com.example.noteapp.export.ExportDelivery.summary(delivered, listOfNotNull(problems.ifBlank { null }))
    }

    private fun mutate(block: suspend () -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) { runCatching { block() } }
            outcome.exceptionOrNull()?.let { error ->
                _state.update { now -> now.copy(undo = null, message = error.message ?: appText(Res.string.error_something)) }
            }
            refresh()
            // Renames, trashing, restoring and deleting all change which files should exist.
            noteCopies.reconcile()
        }
    }

    companion object {
        private const val RECENT_LIMIT = 24
        private const val IMPORT_SCRATCH_FILE = "import.inknote"
        /** Notes that are written one after the other are read once. */
        private const val SEVERAL_CHANGES_MILLIS = 120L
        private const val RELEASE_WAIT_ROUNDS = 20
        private const val RELEASE_WAIT_MILLIS = 150L

        /** The sort keys offered in the UI, with their labels resolved by the screen. */
        val SORT_OPTIONS: List<NoteSort> = listOf(
            NoteSort.MODIFIED,
            NoteSort.CREATED,
            NoteSort.TITLE,
            NoteSort.OPENED,
            NoteSort.TOTAL_TIME,
        )
    }
}
