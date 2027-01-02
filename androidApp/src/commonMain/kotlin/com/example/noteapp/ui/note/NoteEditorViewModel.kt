package com.example.noteapp.ui.note

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.assistant.AssistantAbout
import com.example.noteapp.assistant.AssistantService
import com.example.noteapp.assistant.NoteAssistant
import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.AssistantMaterial
import com.example.noteapp.core.assistant.AssistantTrouble
import com.example.noteapp.core.assistant.MathsByAssistant
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.AudioColors
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ScrollAxis
import com.example.noteapp.core.doc.TextConflict
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addOtherText
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.doc.addPicturePage
import com.example.noteapp.core.doc.imagesOn
import com.example.noteapp.core.doc.audioTrackOf
import com.example.noteapp.core.doc.background
import com.example.noteapp.core.doc.bringForward
import com.example.noteapp.core.doc.brushOf
import com.example.noteapp.core.doc.canvasMode
import com.example.noteapp.core.doc.coverPage
import com.example.noteapp.core.doc.defaultPageSize
import com.example.noteapp.core.doc.deletePage
import com.example.noteapp.core.doc.deleteTableColumn
import com.example.noteapp.core.doc.deleteTableRow
import com.example.noteapp.core.doc.dropOtherText
import com.example.noteapp.core.doc.duplicatePage
import com.example.noteapp.core.doc.GraphPlacement
import com.example.noteapp.core.doc.GraphSpec
import com.example.noteapp.core.doc.addGraph
import com.example.noteapp.core.doc.setGraph
import com.example.noteapp.ui.note.graph.GraphPainter
import com.example.noteapp.ui.note.graph.WorkedGraph
import com.example.noteapp.core.doc.graphContent
import com.example.noteapp.core.doc.asShown
import com.example.noteapp.core.doc.describedImagesOn
import com.example.noteapp.core.doc.quarterTurns
import com.example.noteapp.core.doc.setImageAltText
import com.example.noteapp.core.doc.imageContent
import com.example.noteapp.core.doc.insertTableRow
import com.example.noteapp.core.doc.isLocked
import com.example.noteapp.core.doc.lockedOn
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pageNavigation
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.pastePicture
import com.example.noteapp.core.doc.pasteRecording
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.Replaced
import com.example.noteapp.core.doc.TextPlace
import com.example.noteapp.core.doc.replaceText
import com.example.noteapp.core.search.FindInNote
import com.example.noteapp.core.doc.placeAudioTrack
import com.example.noteapp.core.doc.scrollAxis
import com.example.noteapp.core.doc.scrollWidthPoints
import com.example.noteapp.core.doc.sendBackward
import com.example.noteapp.core.doc.setAudioColor
import com.example.noteapp.core.doc.setBackgroundOfEveryPage
import com.example.noteapp.core.doc.setCanvasMode
import com.example.noteapp.core.doc.setCoverPage
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.doc.setObjectTransform
import com.example.noteapp.core.doc.setPageBackground
import com.example.noteapp.core.doc.setPageNavigation
import com.example.noteapp.core.doc.setPageSize
import com.example.noteapp.core.doc.setScrollAxis
import com.example.noteapp.core.doc.setScrollWidth
import com.example.noteapp.core.doc.setSideSpaceOfEveryPage
import com.example.noteapp.core.doc.setTableSpec
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.doc.textConflicts
import com.example.noteapp.core.doc.totalStrokeCount
import com.example.noteapp.core.doc.unplaceAudioTrack
import com.example.noteapp.core.doc.useOtherText
import com.example.noteapp.core.export.TableGrid
import com.example.noteapp.core.export.XlsxWriter
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.InkSession
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionCoverage
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.StrokeClipboard
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.core.recognition.forRecognition
import com.example.noteapp.core.recognition.typeWriting
import com.example.noteapp.core.search.NoteSearchText
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.settings.PreviewPage
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.template.addPageFromTemplate
import com.example.noteapp.core.template.applyTemplate
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.TextClipboard
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.KeyCommand
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.PenPreset
import com.example.noteapp.core.tools.TapeSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.core.tools.ToolPalette
import com.example.noteapp.export.NoteExporter
import com.example.noteapp.export.ShareRequest
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.language.reason
import com.example.noteapp.platform.File
import com.example.noteapp.platform.FileAccess
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.sinkInto
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.wordsForNote
import com.example.noteapp.ui.assistant.InkPicture
import com.example.noteapp.ui.math.marks
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.ink.PenFeel
import com.example.noteapp.ui.note.pdf.openPdf
import com.example.noteapp.ui.note.text.NoteTextController
import com.example.noteapp.ui.note.text.TablePngRenderer
import com.example.noteapp.ui.note.text.TextFormatState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How far an export has got: pages done of pages to do. */
data class ExportProgress(val done: Int, val total: Int)

/** One page, resolved for rendering. */
data class PageInfo(
    val id: ObjectId,
    val index: Int,
    val size: PageSize,
    val background: BackgroundSpec,
)

/** Where what is selected is: a page, and there in its own points. */
data class SelectionPlace(val page: ObjectId, val bounds: RectPt)

/**
 * Holds one note open for editing, and owns the ink stack for it.
 *
 * ## Ownership
 *
 * The note's writer comes from [NoteSessions], so the editor shares one document with anything
 * else looking at it. On top of that sit the three ink pieces: a [PageInkCache] holding geometry
 * for drawing and hit-testing, an [InkCommitter] that writes, and an [InkSession] that turns a
 * gesture into one transaction. They are handed to the canvas through an [InkController] rather
 * than through observable state, because pointer samples must not travel via recomposition.
 *
 * ## Saving
 *
 * There is no save action and nothing here schedules one. A committed transaction is already in
 * the journal and flushed by the time the call returns; [NoteSessions] runs the snapshot
 * compaction that keeps the next open fast.
 *
 * ## Two kinds of refresh
 *
 * Drawing a stroke changes counts and undo state but not the page list, while adding a page
 * changes the page list and needs every page's size and background resolved - which decodes JSON
 * per page. Conflating them would mean doing the expensive work on every pen lift, so
 * [refreshInkState] and [refreshPages] are separate.
 */
class NoteEditorViewModel(
    private val sessions: NoteSessions,
    private val noteStore: NoteStore,
    private val repository: LibraryRepository,
    private val settings: SettingsStore,
    private val templateStore: com.example.noteapp.core.template.TemplateStore,
    /** One per process, so a picture copied in one tab pastes into another. */
    private val pictureClipboard: com.example.noteapp.core.doc.PictureClipboard,
    private val exporter: NoteExporter,
    private val clipboard: StrokeClipboard,
    /** One per process, so copying text between notes works. See [StrokeClipboard]. */
    private val textClipboard: TextClipboard,
    private val exportRunner: com.example.noteapp.export.NoteExportRunner,
    private val noteCopies: com.example.noteapp.storage.NoteCopies,
    private val timeTracker: com.example.noteapp.stats.NoteTimeTracker,
    private val librarySearch: com.example.noteapp.search.LibrarySearch,
    private val handwriting: com.example.noteapp.recognition.HandwritingReadiness,
    private val audioFactory: com.example.noteapp.audio.AudioControllerFactory,
    private val clock: Clock,
    /**
     * Outlives this view model, so the note can be released off the main thread after
     * [onCleared]. Releasing writes a snapshot, which must never run on the main thread.
     */
    private val teardownScope: CoroutineScope,
    /** Told which page a note was left on, for its picture in the library. */
    private val lastPages: ((NoteId, ObjectId) -> Unit)? = null,
    /** The words of an imported PDF's pages, given where an asset's file is. */
    private val pdfText: (((String) -> File) -> com.example.noteapp.ui.note.pdf.PdfTextSource)? = null,
    private val sync: com.example.noteapp.sync.SyncService? = null,
    private val history: com.example.noteapp.core.format.NoteHistory? = null,
    private val locking: com.example.noteapp.lock.NoteLocking? = null,
    private val maths: com.example.noteapp.recognition.MathsReader? = null,
    private val assistantService: com.example.noteapp.assistant.AssistantService? = null,
    /** Unpacks files of Office. */
    private val deflate: com.example.noteapp.core.common.Deflate = com.example.noteapp.core.common.StoredOnlyDeflate,
    private val writing: com.example.noteapp.recognition.HandwritingService? = null,
    /** A note of another device: not in the library here, and to leave no trace in it. */
    val isLent: Boolean = false,
) : ViewModel() {

    /** Why a note that is there cannot be shown. */
    enum class Barrier { PASSWORD, FETCHING, NOT_HERE }

    /** A page about to be cleared, and how many locked things are on it. */
    data class ClearPageQuestion(val page: ObjectId, val lockedCount: Int)

    data class UiState(
        val noteId: NoteId? = null,
        /** Set while the note is locked, or what is in it has yet to come from another device. */
        val barrier: Barrier? = null,
        val title: String = "",
        val canvasMode: CanvasMode = CanvasMode.PAGED,
        val scrollAxis: ScrollAxis = ScrollAxis.VERTICAL,
        val pageNavigation: PageNavigation = PageNavigation.CONTINUOUS_VERTICAL,
        val scrollWidthPoints: Float = PageSize.DEFAULT.widthPoints,
        val pages: List<PageInfo> = emptyList(),
        /**
         * Where every page sits, resolved once per structural change.
         *
         * Held in the state rather than recomputed by the canvas because four things need it -
         * the canvas, the minimap, the thumbnail sidebar and the page counter - and because it
         * depends on the extent of the ink, which only this side knows.
         */
        val layout: CanvasLayout = CanvasLayout.of(CanvasMode.PAGED, emptyList()),
        val ruler: RulerState = RulerState(),
        val selectionCount: Int = 0,
        /** How many pictures, boxes and the like are selected along with the ink, or without any. */
        val selectedObjects: Int = 0,
        /** Handwriting that was read to be typed, shown to be looked over first. */
        val readWriting: com.example.noteapp.core.recognition.ReadWriting? = null,
        val canGroup: Boolean = false,
        val canUngroup: Boolean = false,
        /** Where it is, for the menu beside it. Null when that is not known. */
        val selectionAt: SelectionPlace? = null,
        /** It is being dragged, or another loop is being drawn: no time for a menu. */
        val selectionBusy: Boolean = false,
        /** Set while a text frame has the caret, which is what puts the keyboard up. */
        val editingText: Boolean = false,
        /** What the formatting bar shows, refreshed on every caret move. */
        val textFormat: TextFormatState = TextFormatState(),
        /**
         * The page the view is looking at, as the screen works it out.
         *
         * Reported back by the editor screen rather than derived here, because "which page" is a
         * question about the viewport and the viewport belongs to the surface. It is in the state
         * so that something *outside* the screen can act on the current page - since the toolbar
         * moved out of the pane to be one bar for the window, "clear this page" is asked from
         * there.
         */
        val currentPageId: ObjectId? = null,
        /** The page chosen as the note's picture in the library. */
        val coverPageId: ObjectId? = null,
        /** Bumped on every caret move, so the soft keyboard is told where the caret went. */
        val textCaretRevision: Int = 0,
        /**
         * The document's own revision as of the last refresh.
         *
         * Two things use it. It is read inside the canvas's draw block, so a change that leaves
         * the page list and the layout identical - a stroke drawn in *another* pane showing the
         * same note - still repaints this one; without it the draw lambda would be memoised on
         * unchanged captures and never invalidated, which is the fault milestone 4 found with the
         * text layer. And it is how [observeDocument] tells an external change from this editor's
         * own, which it has already absorbed.
         */
        val documentRevision: Int = 0,
        /** Set while the user is being asked what clearing a page should do with what is locked. */
        val clearPageQuestion: ClearPageQuestion? = null,
        /** Paragraphs that were written differently on another device, for the person to settle. */
        val textConflicts: List<TextConflict> = emptyList(),
        /**
         * Bumped when a pointer put the caret somewhere, which is when the keyboard is asked for.
         *
         * Deliberately not bumped by typing: see TextInputAnchor's `keyboardRequest`.
         */
        val keyboardRequest: Int = 0,
        /**
         * True when a chain of text frames has more text than its pages can hold.
         *
         * Surfaced rather than silently handled: the alternative is adding pages behind the user's
         * back, and a note that grows itself while you type is worse than one that says it needs
         * another page.
         */
        val textOverflows: Boolean = false,
        /** The preferences the canvas reads: snapping, selection coverage, paper inversion. */
        val settings: AppSettings = AppSettings(),
        val strokeCount: Int = 0,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val undoLabel: String? = null,
        val loading: Boolean = true,
        val message: String? = null,
        val tool: Tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT),
        /** The pens of the whole app, with the one that is in hand here. */
        val palette: ToolPalette = ToolPalette(),
        /** What a pen nobody gave a colour writes in on the paper in view. See [com.example.noteapp.core.doc.ResolvedBackgroundColors.unchosenInk]. */
        val unchosenInk: ArgbColor = ArgbColor.BLACK,
        /** A preset that was just deleted, for as long as that can be taken back. */
        val deletedPen: DeletedPen? = null,
        val invertPaperInDarkTheme: Boolean = true,
        /** Preference only; the surface falls back on its own if the device cannot honour it. */
        val lowLatencyInk: Boolean = false,
        /**
         * Set when opening this note replayed a journal left behind by an abrupt exit. Surfaced as
         * reassurance rather than as an error: the work was recovered.
         */
        val recoveredTransactions: Int = 0,
        val repairedJournalBytes: Long = 0,
        /** Set while an export runs; the screen shows progress and holds editing still. */
        val exportProgress: ExportProgress? = null,
    ) {
        val activeBrush: BrushSpec get() = (tool as? Tool.Pen)?.brush ?: brushOf(palette.penInHand)
        val isErasing: Boolean get() = tool is Tool.Eraser
        val isSelecting: Boolean get() = tool is Tool.Lasso || tool is Tool.RectangleSelect
        val isTyping: Boolean get() = tool is Tool.Text
        val isTaping: Boolean get() = tool is Tool.Tape
        val eraser: EraserSettings get() = (tool as? Tool.Eraser)?.settings ?: palette.eraser
        val hasSelection: Boolean get() = selectionCount > 0 || selectedObjects > 0

        /** [pen] as it writes on the paper in view. */
        fun brushOf(pen: PenPreset): BrushSpec = pen.brushOn(unchosenInk)
    }

    /** What it takes to bring a preset back: itself, and its place on the bar if it had one. */
    data class DeletedPen(val pen: PenPreset, val place: Int?)

    /**
     * The low-latency surface could not be created on this device, so drawing has moved to the
     * Compose path. Said out loud rather than swallowed: the pen will feel slower than it should,
     * and the user deserves to know why rather than assume the app is at fault.
     */
    fun reportLowLatencyUnavailable(error: Throwable) {
        val reason = error.message?.takeIf { it.isNotBlank() }
        _state.update { now -> now.copy(
            lowLatencyInk = false,
            message = if (reason == null) {
                appText(Res.string.low_latency_unavailable)
            } else {
                appText(Res.string.low_latency_unavailable_why, reason)
            },
        ) }
    }

    /**
     * The soft keyboard was asked for and did not come up.
     *
     * Said out loud rather than swallowed. A keyboard that silently fails to appear is the hardest
     * kind of fault to report - there is nothing to describe except "it does not work" - and the
     * framework does tell us whether the request was accepted, so there is no excuse for guessing.
     */
    fun reportKeyboardUnavailable() {
        _state.update { now -> now.copy(
            message = appText(Res.string.keyboard_did_not_open),
        ) }
    }

    private val documentLock = Mutex()
    private var open: NoteStore.OpenNote? = null

    /** Handed to the canvas. Non-null once the note is open. */
    var inkController: InkController? = null
        private set

    /** Recording and playback of audio beside the writing; non-null once the note is open. */
    var audio: com.example.noteapp.audio.NoteAudioController? = null
        private set

    /** The live selection, handed to the canvas alongside the controller. */
    var selection: SelectionSession? = null
        private set

    /**
     * The typed-text stack, handed to the canvas the same way.
     *
     * Non-null once the note is open, but it does nothing - no layout pass, no metrics cache -
     * until the note actually has text in it.
     */
    var textController: NoteTextController? = null
        private set

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    /** Follows the open document's revision, for changes this editor did not make. */
    private var documentJob: kotlinx.coroutines.Job? = null

    private val _shareRequests = MutableSharedFlow<ShareRequest>(extraBufferCapacity = 2)
    val shareRequests = _shareRequests.asSharedFlow()

    /**
     * The open (or close-then-open) in flight, so that two calls cannot interleave.
     *
     * Opening suspends on IO - a journal replay can take a while - and a second call arriving in
     * that window used to race the first: both would acquire, the loser's session was never
     * released, and the editor could land on the wrong note. Each call now waits for the previous
     * one to finish before it starts, so the last request always wins and every acquire is paired
     * with a release.
     */
    private var openJob: kotlinx.coroutines.Job? = null

    init {
        locking?.let { locking ->
            viewModelScope.launch { locking.closing.collect { closeIfLocked() } }
            viewModelScope.launch {
                locking.changes.collect {
                    val now = _state.value
                    if (now.barrier == Barrier.PASSWORD && now.noteId?.let(locking::canOpen) == true) open(now.noteId)
                }
            }
        }
    }

    /** Locked notes lock again. One that is being opened is waited for, and closed. */
    private fun closeIfLocked() {
        val noteId = _state.value.noteId ?: opening ?: return
        if (locking?.isLocked(noteId) != true) return
        val previous = openJob
        openJob = viewModelScope.launch {
            previous?.join()
            closeCurrent()
            _state.value = behind(noteId, Barrier.PASSWORD)
        }
    }

    private fun behind(noteId: NoteId, barrier: Barrier) =
        UiState(noteId = noteId, loading = false, barrier = barrier, title = repository.note(noteId)?.title.orEmpty())

    private var opening: NoteId? = null

    /** What is in the note is on another device, or in the cloud: gets it, and then opens it. */
    fun fetch() {
        val noteId = _state.value.noteId ?: return
        _state.value = behind(noteId, if (sync?.status?.value?.isOn == true) Barrier.FETCHING else Barrier.NOT_HERE)
        val sync = sync?.takeIf { it.status.value.isOn } ?: return
        viewModelScope.launch {
            sync.now(noteId)
            if (_state.value.noteId != noteId || _state.value.barrier != Barrier.FETCHING) return@launch
            if (withContext(ioDispatcher) { noteStore.hasContents(noteId) }) open(noteId) else _state.value = behind(noteId, Barrier.NOT_HERE)
        }
    }

    fun open(noteId: NoteId) {
        if (_state.value.noteId == noteId && open != null) return
        opening = noteId
        val previous = openJob
        openJob = viewModelScope.launch {
            previous?.join()
            // Re-checked after the wait: the previous job may have opened exactly this note.
            if (_state.value.noteId == noteId && open != null) return@launch
            closeCurrent()
            if (locking?.canOpen(noteId) == false) {
                _state.value = behind(noteId, Barrier.PASSWORD)
                return@launch
            }
            val preferences = settings.current
            // From here on this note knows its own pen in hand, whatever is taken up in another.
            val pens = preferences.tools.withTakenUp(preferences.tools.penInHand.id)
            val acquired = MutableStateFlow(false)
            var prepared: PageInkCache? = null
            val result = try {
                withContext(ioDispatcher) {
                    documentLock.withLock {
                        runCatching { sessions.acquire(noteId).also { acquired.value = true } }
                    }.onSuccess { opened ->
                        // What is seen first. Read by whoever draws it, it would be the screen that stands still.
                        prepared = PageInkCache(opened).also { cache ->
                            val (mode, pages) = opened.withDocumentLock { opened.state.canvasMode to opened.state.pages() }
                            for (page in if (mode == CanvasMode.PAGED) pages.take(PAGES_AT_FIRST) else pages) cache.prepare(page)
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // The tab was closed while the note was opening. Nothing else knows it is held, so
                // unless it is let go here it stays open until the app is restarted.
                if (acquired.value) teardownScope.launch { sessions.release(noteId) }
                throw cancelled
            }
            result.fold(
                onSuccess = { opened ->
                    open = opened
                    if (!isLent) timeTracker.opened(noteId)
                    val cache = prepared ?: PageInkCache(opened)
                    inkCache = cache
                    val committer = InkCommitter(opened, cache)
                    selection = SelectionSession(cache, committer, clipboard).apply {
                        coverage = preferences.selectionCoverage
                        objectBounds = { page, id -> textController?.boundsOf(page, id) }
                        onChanged = ::onSelectionChanged
                    }
                    textController = NoteTextController(
                        note = opened.document,
                        clock = clock,
                        clipboard = textClipboard,
                        onChanged = ::onTextChanged,
                        readAsset = opened::readAsset,
                        isMissing = { name -> runCatching { !opened.assetExists(name) }.getOrDefault(false) },
                        imageScope = viewModelScope,
                        openPdf = { name ->
                            // A page whose PDF is gone or unreadable shows as broken, not a crash.
                            runCatching {
                                openPdf(
                                    opened.assetPath(name).asFile(),
                                )
                            }.getOrNull()
                        },
                    )
                    // Ink drawn on a sticky note belongs to it: it moves and goes with the note.
                    textController?.attachInkWith(committer)
                    thumbnails = com.example.noteapp.ui.note.canvas.PageThumbnailRenderer(
                        state = { open?.state },
                        ink = cache,
                        text = { textController },
                    )
                    audio = audioFactory.create(opened, committer, cache)
                    inkController = InkController(
                        session = InkSession(committer, cache, clock),
                        cache = cache,
                        committer = committer,
                        pictures = com.example.noteapp.ui.note.ink.InkPictures(),
                    ).apply {
                        highlightedText = textController?.let {
                            com.example.noteapp.ui.note.ink.HighlightedText(it.frames, it.images, it.pdf, cache, viewModelScope)
                        }
                        palette = pens
                        tool = Tool.Pen(pens.penInHand.brushOn(_state.value.unchosenInk))
                        stylusSettings = preferences.stylus
                        fingerAction = preferences.fingerAction
                        stylusSeen = preferences.stylusSeen
                        onStylusFirstSeen = ::rememberStylusSeen
                        onCommitted = ::onGestureCommitted
                        onStylusCommand = ::handleStylusCommand
                        session.onSnapped = { if (stylusSettings.vibrates) PenFeel.shapeSnapped() }
                    }
                    _state.value = UiState(
                        noteId = noteId,
                        loading = false,
                        tool = Tool.Pen(pens.penInHand.brushOn(_state.value.unchosenInk)),
                        unchosenInk = _state.value.unchosenInk,
                        palette = pens,
                        invertPaperInDarkTheme = preferences.invertPaperInDarkTheme,
                        lowLatencyInk = preferences.lowLatencyInk,
                        // The ruler comes back where it was left, which is what a physical one
                        // would do - but hidden, because a straightedge lying across a note you
                        // have just opened is startling.
                        ruler = preferences.ruler.copy(visible = false),
                        settings = preferences,
                        recoveredTransactions = opened.recoveredTransactions,
                        repairedJournalBytes = opened.repairedJournalBytes,
                        documentRevision = opened.document.revision.value,
                    )
                    // The first pencil line would wait for it otherwise.
                    viewModelScope.launch(ioDispatcher) { com.example.noteapp.core.ink.PencilGrain.prepare() }
                    // Changed in Settings while the note is open in its tab.
                    viewModelScope.launch {
                        settings.settings.collect { now ->
                            inkController?.stylusSettings = now.stylus
                            inkController?.fingerAction = now.fingerAction
                            _state.update { it.copy(settings = now, invertPaperInDarkTheme = now.invertPaperInDarkTheme, lowLatencyInk = now.lowLatencyInk) }
                            // As they are by now, which may be later than [now]: a slider here may have moved on.
                            showPens { mine -> settings.current.tools.copy(inHand = mine) }
                        }
                    }
                    refreshPages()
                    observeDocument(opened)
                    // As it is before anything is changed: it may have come from another device, or
                    // from before there was a history. Quick when the last version is already this.
                    teardownScope.launch { runCatching { history?.keep(noteId) } }
                },
                onFailure = { error ->
                    if (error is com.example.noteapp.core.format.NoteNotHereException) {
                        _state.value = behind(noteId, Barrier.FETCHING)
                        fetch()
                    } else if (error is com.example.noteapp.core.lock.NoteLockedException) {
                        _state.value = behind(noteId, Barrier.PASSWORD)
                    } else _state.value = UiState(
                        noteId = noteId,
                        loading = false,
                        message = appText(Res.string.error_note_not_opened, error.reason()),
                    )
                },
            )
        }
    }

    // ----------------------------------------------------------------- tools

    /** Takes up a preset, or the normal pen. */
    fun selectPen(id: String) {
        changePens { it.withTakenUp(id) }
        selectPen()
    }

    /** Sets the pen in hand, from its own sheet: a preset too is kept as it is set there. */
    fun updateActiveBrush(brush: BrushSpec) = editPen { pen ->
        // The colour it shows may be one the paper gave it, and then nobody has chosen that.
        pen.withBrush(if (brush.color == _state.value.brushOf(pen).color) brush.copy(color = pen.brush.color) else brush)
    }

    fun setPenColor(color: ArgbColor) = editPen { it.withBrush(it.brush.copy(color = color)).copy(followsPaper = false) }

    /** Another kind of pen in the same place, as it was set when it was last one there. */
    fun changePenKind(kind: PenKind) = editPen { it.ofKind(kind) }

    fun resetPen() = editPen { it.asUsual() }

    fun namePen(name: String) = editPen { it.copy(name = name.trim().take(PenPreset.MAX_NAME_LENGTH).ifEmpty { null }) }

    fun setPenPicture(picture: Int) = editPen { it.copy(picture = picture) }

    private fun editPen(change: (PenPreset) -> PenPreset) = changePens { it.edited(it.penInHand.id, change) }

    /**
     * The colour picker moved. A preset stays as it is: the normal pen takes the colour, and is in hand.
     *
     * Deliberately does **not** touch the recent colours. Hunting for a colour drags through
     * dozens of them, and recording each one filled the recents with everything the finger passed
     * over and pushed out the colours actually being used. A colour earns its place by being drawn
     * with - see [rememberUsedColor].
     */
    fun chooseColor(color: ArgbColor) {
        changePens { it.withColor(color) }
        selectPen()
    }

    /** One of the three size buttons. As with a colour, a preset stays as it is. */
    fun pickSize(index: Int) {
        changePens { it.withSizePicked(index) }
        selectPen()
    }

    /** Sets what one of the three size buttons of a kind of pen stands for. The pen in hand [follows] where it wrote in that size. */
    fun setSize(kind: PenKind, index: Int, points: Float, follows: Boolean) = changePens { pens ->
        pens.withSize(kind, index, points).let { if (follows && it.activePen.pen == kind) it.withSizePicked(index) else it }
    }

    fun savePenAsNew() = addPen { it.withSavedAsNew() }

    fun addNewPen() = addPen { it.withNewPreset() }

    private fun addPen(add: (ToolPalette) -> ToolPalette) {
        changePens(add)
        selectPen()
        val pens = _state.value.palette
        if (!pens.isOnBar(pens.penInHand.id)) _state.update { now -> now.copy(message = appText(Res.string.pen_bar_full, ToolPalette.MAX_FAVOURITES)) }
    }

    fun putPenOnBar(id: String, on: Boolean) = changePens { it.withOnBar(id, on) }

    fun movePen(id: String, by: Int) = changePens { it.withMoved(id, by) }

    fun deletePen(id: String) {
        val before = _state.value.palette
        val pen = before.presets.firstOrNull { it.id == id } ?: return
        changePens { it.withDeleted(id) }
        if (_state.value.palette.find(id) == null) _state.update { now -> now.copy(deletedPen = DeletedPen(pen, before.placeOf(id))) }
    }

    fun restoreDeletedPen() {
        val gone = _state.value.deletedPen ?: return
        changePens { it.withRestored(gone.pen, gone.place).withTakenUp(gone.pen.id) }
        forgetDeletedPen()
    }

    fun forgetDeletedPen() = _state.update { now -> now.copy(deletedPen = null) }

    /** Back to the pen the user last had, for the `P` key and the stylus "last pen" action. */
    fun selectPen() = setTool(Tool.Pen(_state.value.run { brushOf(palette.penInHand) }))

    /** Told what the paper in view looks like, which decides what a pen without a colour of its own writes in. */
    fun setUnchosenInk(color: ArgbColor) {
        if (_state.value.unchosenInk == color) return
        _state.update { now -> now.copy(unchosenInk = color) }
        if (_state.value.tool is Tool.Pen) selectPen()
    }

    fun selectEraser(mode: EraserMode? = null) {
        if (mode != null) changePens { it.copy(eraser = it.eraser.copy(mode = mode)) }
        setTool(Tool.Eraser(_state.value.palette.eraser))
    }

    fun updateEraser(settings: EraserSettings) = changePens { it.copy(eraser = settings) }

    fun selectTape() = setTool(Tool.Tape(_state.value.palette.tape))

    fun updateTape(settings: TapeSettings) = changePens { it.copy(tape = settings) }

    /** Shows what every tape in the note hides, or hides it all again. */
    fun showUnderTapes(shown: Boolean) {
        val note = open ?: return
        val tapes = inkController?.session?.tapes ?: return
        if (!shown) return tapes.coverAll()
        tapes.lift(note.withDocumentLock { note.state.pages().flatMap(note.state::strokesOn).filter { note.state.brushOf(it).isTape } })
    }

    /** Switches between the last pen and the eraser, the stylus double-click default. */
    fun togglePenEraser() {
        if (_state.value.isErasing) {
            selectPen()
        } else {
            selectEraser()
        }
    }

    /** Freehand selection: draw a loop round what you want. */
    fun selectLasso() = setTool(Tool.Lasso)

    /** Box selection: drag a rectangle. */
    fun selectRectangle() = setTool(Tool.RectangleSelect)

    // ----------------------------------------------------------------- selection actions

    /**
     * Said while a stroke is being committed on another thread as often as not. Everything in this
     * file changes the state with `update` for that reason: read, then written back, it lost whatever
     * the other thread had put there in between - the menu for a selection that had just been made, or
     * that had just gone.
     */
    private fun onSelectionChanged() {
        _state.update { it.withSelection() }
    }

    /** Not where it is dragged to: that would be another state for every sample of the pen. */
    private fun UiState.withSelection(): UiState {
        val session = selection ?: return copy(selectionCount = 0, selectedObjects = 0, selectionAt = null, selectionBusy = false)
        if (session.isDragging || session.isDrawingLasso) return copy(selectionCount = session.count, selectionBusy = true)
        val page = session.pageId
        val bounds = session.committedBounds()
        return copy(
            selectionCount = session.count, selectionBusy = false,
            selectedObjects = session.objectCount, canGroup = session.canGroup, canUngroup = session.canUngroup,
            selectionAt = if (page != null && bounds != null) SelectionPlace(page, bounds) else null,
        )
    }

    fun clearSelection() {
        selection?.clear()
    }

    fun deleteSelection() = afterSelectionEdit { it.delete() }

    fun duplicateSelection() = afterSelectionEdit { it.duplicate() }

    fun copySelection() {
        selection?.copy()
        _state.update { now -> now.copy(message = appCount(Res.plurals.copied_strokes, selection?.count ?: 0)) }
    }

    fun cutSelection() = afterSelectionEdit { it.cut() }

    /** What the lasso copied last, in this note or another; null when there is nothing. */
    val copiedInk = clipboard.contents

    /**
     * Pastes copied drawings into the middle of [visible], which is what can be seen of the page in
     * its own points, and takes up the lasso so that what arrived can be dragged into place.
     *
     * Pasting at the original coordinates would drop the content off screen as soon as the view had
     * moved.
     */
    fun pasteInk(pageId: ObjectId, visible: RectPt) {
        val paper = _state.value.layout.page(pageId)?.let { _state.value.layout.inkClip(it)?.movedBy(-it.originX, -it.originY) }
        val (x, y) = clipboard.placeFor(pageId, visible, paper) ?: return
        if (!_state.value.isSelecting) setTool(Tool.Lasso)
        afterSelectionEdit { it.paste(pageId, x, y) }
    }

    fun recolourSelection(color: ArgbColor) = afterSelectionEdit { it.recolour(color) }

    fun setSelectionThickness(points: Float) = afterSelectionEdit { it.setThickness(points) }

    fun bringSelectionToFront() = afterSelectionEdit { it.bringToFront() }

    fun sendSelectionToBack() = afterSelectionEdit { it.sendToBack() }

    fun straightenSelection() = afterSelectionEdit { it.straighten() }

    fun groupSelection() = afterSelectionEdit { it.group() }

    fun ungroupSelection() = afterSelectionEdit { it.ungroup() }

    /** The maths in what is selected. */
    val selectedMaths: com.example.noteapp.ui.math.MathsOfSelection? = maths?.let { reader ->
        com.example.noteapp.ui.math.MathsOfSelection(
            viewModelScope, reader::read,
            object : com.example.noteapp.ui.math.MathsOfSelection.Kept {
                override fun load() = open?.let { noteStore.readMaths(it.noteId) } ?: com.example.noteapp.core.math.NoteMaths()
                override fun save(maths: com.example.noteapp.core.math.NoteMaths) { open?.let { noteStore.writeMaths(it.noteId, maths) } }
            },
            angles = { _state.value.settings.angles }, onAngles = { angles -> updateSettings { it.copy(angles = angles) } },
            other = assistantService?.let { service -> MathsByService(service) { open?.let { locking?.isLocked(it.noteId) } != true } },
        )
    }

    /** Questions about this note to the language model that is set up, if there is one. */
    val assistant: NoteAssistant? = assistantService?.let { NoteAssistant(viewModelScope, it, ::materialAbout) }
    private var askedPage: ObjectId? = null
    private var askedRegion: RectPt? = null

    /** [seen] is the part of the page on the screen: a page without an end is not sent whole. */
    fun askAbout(page: ObjectId, seen: RectPt?) {
        askedPage = page
        askedRegion = seen
        assistant?.open(AssistantAbout.PAGE, listOf(AssistantAbout.PAGE, AssistantAbout.NOTE))
    }

    fun askAboutSelection() {
        val at = _state.value.selectionAt ?: return
        askedPage = at.page
        askedRegion = at.bounds.inflate(SELECTION_MARGIN)
        assistant?.open(AssistantAbout.SELECTION, listOf(AssistantAbout.SELECTION))
    }

    private suspend fun materialAbout(about: AssistantAbout): AssistantMaterial? {
        val noteId = open?.noteId ?: return null
        if (about != AssistantAbout.NOTE) return exportRunner.picture(noteId, askedPage ?: return null, askedRegion)?.let { AssistantMaterial(png = it) }
        val note = open?.state ?: return null
        return withContext(ioDispatcher) {
            NoteSearchText.of(note, noteStore.readRecognition(noteId)).substringBefore(NoteSearchText.OTHER_READINGS).trim().ifEmpty { null }?.let { AssistantMaterial(text = it) }
        }
    }

    /** What was answered, as a text box on the page that was asked about. */
    fun putAnswer(text: String) {
        val controller = textController ?: return
        val layout = _state.value.layout
        val page = askedPage?.let(layout::page) ?: return
        // Under what is there where there is room for it, so that it does not lie on it.
        val taken = controller.contentRectsOn(page.id) + inkCache?.strokesInDrawOrder(page.id).orEmpty().map { it.bounds }
        val left = askedRegion?.left?.coerceAtLeast(0f).takeIf { page.isUnbounded } ?: ANSWER_MARGIN
        val width = page.size?.let { (it.widthPoints - 2 * ANSWER_MARGIN).coerceAtLeast(ANSWER_MARGIN) } ?: ANSWER_WIDTH
        val under = (taken.maxOfOrNull { it.bottom } ?: 0f) + ANSWER_MARGIN
        val top = page.size?.let { under.takeIf { y -> y < it.heightPoints * 0.8f } ?: ANSWER_MARGIN } ?: under
        controller.addBoxWith(page.id, left, top, width, text, layout)
        refreshAfterTextStructureChange()
        _state.update { it.copy(message = appText(Res.string.assistant_inserted)) }
    }

    fun readSelectedMaths() {
        val page = selection?.pageId ?: return
        val wanted = selection?.selectedIds?.toSet().orEmpty()
        val ink = inkCache?.strokesInDrawOrder(page).orEmpty().filter { it.id in wanted }.forRecognition()
        if (ink.isEmpty()) _state.update { it.copy(message = appText(Res.string.maths_no_ink)) } else { mathsPage = page; selectedMaths?.open(ink) }
    }

    private var writingPage: ObjectId? = null
    private var typing: kotlinx.coroutines.Job? = null

    /** Reads the handwriting in the selection to be typed text. Nothing changes until [typeWriting]. */
    fun readWritingToType() {
        val reader = writing ?: return
        val page = selection?.pageId ?: return
        val wanted = selection?.selectedIds?.toSet().orEmpty()
        val ink = inkCache?.strokesInDrawOrder(page).orEmpty().filter { it.id in wanted }.forRecognition()
        if (ink.isEmpty()) return say(appText(Res.string.maths_no_ink))
        typing?.cancel()
        typing = viewModelScope.launch {
            if (!obtainModel()) return@launch
            val read = withContext(ioDispatcher) { reader.readForTyping(ink) }
            if (read == null) return@launch say(appText(Res.string.typing_nothing))
            writingPage = page
            _state.update { it.copy(readWriting = read, message = null) }
        }
    }

    /** Puts the [text] that was read, as it was put right, on the page: in place of the handwriting, or below it. */
    fun typeWriting(text: String, keep: Boolean) {
        val read = _state.value.readWriting ?: return
        _state.update { it.copy(readWriting = null) }
        val page = writingPage ?: return
        val document = open?.document ?: return
        val width = _state.value.layout.page(page)?.size?.widthPoints
        viewModelScope.launch {
            val box = withContext(ioDispatcher) { documentLock.withLock { document.typeWriting(page, read, text, keep, width) } } ?: return@launch
            selection?.clear()
            inkCache?.refresh(page)
            textController?.selectObject(box)
            refreshAfterTextStructureChange()
        }
    }

    fun leaveWriting() {
        _state.update { it.copy(readWriting = null) }
    }

    /** Waits for the model of the language, and says so when it has to come from the network or cannot be had. */
    private suspend fun obtainModel(): Boolean = kotlinx.coroutines.coroutineScope {
        val language = com.example.noteapp.recognition.RecognitionLanguages.nameOf(handwriting.language)
        say(appText(Res.string.reading_started))
        val slow = launch {
            kotlinx.coroutines.delay(SLOW_MODEL_MILLIS)
            say(appText(Res.string.reading_model_first, language))
        }
        val ready = handwriting.obtain()
        slow.cancel()
        if (!ready) say(appText(Res.string.reading_model_failed, language))
        ready
    }

    /** Where the maths is that was read last. */
    var mathsPage: ObjectId? = null
        private set

    /** Where the mistakes are now, one list for each. One that has been erased or written anew is gone. */
    fun mathsMarks(mistakes: List<com.example.noteapp.core.math.check.ReadLine>): List<List<com.example.noteapp.ui.math.MathsMark>> {
        val wanted = mistakes.flatMapTo(HashSet()) { it.marked }
        if (wanted.isEmpty()) return emptyList()
        val where = mathsPage?.let { inkCache?.strokesInDrawOrder(it) }.orEmpty().filter { it.id.value in wanted }.associate { it.id.value to it.bounds }
        return mistakes.map { it.marks(where::get) }.filter { it.isNotEmpty() }
    }

    /**
     * Runs a selection edit off the main thread and refreshes.
     *
     * Selection edits write to the journal, which is a file write, and the drag that preceded it
     * has already been felt as instant - so the write must not be what makes the gesture stutter.
     */
    private fun afterSelectionEdit(block: (SelectionSession) -> Boolean) {
        val session = selection ?: return
        viewModelScope.launch {
            val changed = withContext(ioDispatcher) {
                documentLock.withLock { runCatching { block(session) }.getOrDefault(false) }
            }
            if (changed) refreshPages() else onSelectionChanged()
        }
    }

    // ----------------------------------------------------------------- ruler

    fun toggleRuler() {
        val current = _state.value.ruler
        val updated = if (current.visible) {
            current.copy(visible = false)
        } else {
            current.copy(visible = true)
        }
        _state.update { now -> now.copy(ruler = updated) }
        persistRuler(updated)
    }

    /**
     * The ruler moved or turned.
     *
     * Not persisted here: this fires on every frame of a drag, and a settings write per frame
     * would put a file write on the gesture path. [rememberRuler] saves it when the gesture ends.
     */
    fun updateRuler(ruler: RulerState) {
        _state.update { now -> now.copy(ruler = ruler) }
    }

    /** Called when a canvas gesture ends, so the ruler's resting place is remembered. */
    fun rememberRuler() {
        persistRuler(_state.value.ruler)
    }

    private fun persistRuler(ruler: RulerState) {
        keep { it.copy(ruler = ruler) }
        _state.update { now -> now.copy(settings = now.settings.copy(ruler = ruler)) }
    }

    /** Whether one finger draws right now: what the toolbar's finger toggle shows. */
    fun fingerDraws(): Boolean {
        val controller = inkController ?: return false
        return com.example.noteapp.core.tools.fingerDraws(controller.fingerAction, controller.stylusSeen)
    }

    /**
     * Turns drawing with a finger on or off, for this note at once and as the preference for every
     * note after. Two fingers pan and pinch whichever it is.
     */
    fun setFingerDrawing(draws: Boolean) {
        val action = com.example.noteapp.core.tools.fingerActionFor(draws)
        inkController?.fingerAction = action
        _state.update { now -> now.copy(settings = now.settings.copy(fingerAction = action)) }
        keep { it.copy(fingerAction = action) }
    }

    fun setShapeSnapEnabled(enabled: Boolean) = updateSettings { it.copy(shapeSnapEnabled = enabled) }

    /** A setting changed from a tool's own sheet: at once in this note, and kept. */
    fun updateSettings(change: (AppSettings) -> AppSettings) {
        _state.update { now -> now.copy(settings = change(now.settings)) }
        keep(change)
    }

    /** Whether the lasso has to go round a thing or only touch it, from the lasso's own sheet. */
    fun setSelectionCoverage(coverage: SelectionCoverage) {
        _state.update { now -> now.copy(settings = now.settings.copy(selectionCoverage = coverage)) }
        keep { it.copy(selectionCoverage = coverage) }
    }

    // ----------------------------------------------------------------- canvas mode

    fun setCanvasMode(
        mode: CanvasMode,
        scrollAxis: ScrollAxis = _state.value.scrollAxis,
        scrollWidthPoints: Float? = null,
    ) = editPages {
        it.document.setCanvasMode(mode, scrollAxis, scrollWidthPoints)
    }

    fun setPageNavigation(navigation: PageNavigation) =
        editPages { it.document.setPageNavigation(navigation) }

    fun setScrollAxis(axis: ScrollAxis) = editPages { it.document.setScrollAxis(axis) }

    fun setScrollWidth(points: Float) = editPages { it.document.setScrollWidth(points) }

    private fun setTool(tool: Tool) {
        inkController?.tool = tool
        _state.update { now -> now.copy(tool = tool) }
    }

    /**
     * Changes the pens, the eraser or the tape for the whole app. [change] is given them as they are now, with
     * the pen that is in hand here, and touches only what is to be different: a note that came with a copy of
     * its own once put back what had been set in another.
     */
    private fun changePens(change: (ToolPalette) -> ToolPalette) {
        val hand = _state.value.palette.penInHand.id
        val changed = keep { it.copy(tools = change(it.tools.copy(inHand = hand))) }.tools
        showPens { mine -> changed.copy(inHand = if (changed.inHand == hand) mine else changed.inHand) }
    }

    /** Has this note use [pens], which are given the pen in hand here, and its tool be what they say. */
    private fun showPens(pens: (inHand: String) -> ToolPalette) {
        _state.update { now -> now.copy(palette = pens(now.palette.penInHand.id)) }
        val now = _state.value
        inkController?.palette = now.palette
        when (now.tool) {
            is Tool.Pen -> selectPen()
            is Tool.Eraser -> setTool(Tool.Eraser(now.palette.eraser))
            is Tool.Tape -> selectTape()
            else -> Unit
        }
    }

    /**
     * Changes the settings at once and writes them off the main thread. They outlive the note, so the writing
     * does not stop with it.
     */
    private fun keep(change: (AppSettings) -> AppSettings): AppSettings {
        val now = settings.change(change)
        teardownScope.launch(ioDispatcher) { settings.save() }
        return now
    }

    private fun rememberStylusSeen() {
        // Under AUTO this is the moment a finger stops drawing: the toggle has to show it.
        _state.update { now -> now.copy(settings = now.settings.copy(stylusSeen = true)) }
        keep { it.copy(stylusSeen = true) }
    }

    /**
     * A one-shot stylus-button command, from the pen's own button.
     *
     * Public because the canvas recognises the click and the view model decides what it means -
     * the mapping is a preference, and preferences live here.
     */
    fun applyStylusAction(action: StylusButtonAction) = handleStylusCommand(action)

    private fun handleStylusCommand(action: StylusButtonAction) {
        when (action) {
            StylusButtonAction.UNDO -> undo()
            StylusButtonAction.REDO -> redo()
            StylusButtonAction.TOGGLE_PEN_ERASER -> togglePenEraser()
            StylusButtonAction.LAST_PEN -> selectPen()
            // Once more, and it is the pen again.
            StylusButtonAction.LASSO -> if (_state.value.tool == Tool.Lasso) selectPen() else selectLasso()
            else -> Unit
        }
    }

    // ----------------------------------------------------------------- document edits

    fun setTitle(title: String) = editPages { it.document.setTitle(title) }

    fun addPage(after: ObjectId? = null) = editPages { it.document.addPage(after = after) }

    /**
     * Adds a page after the last one. What scrolling past the end of a paged note asks for.
     *
     * Paged only: an infinite note already grows with what is written on it, and in infinite mode
     * there is no "end" to pull past. The message is the acknowledgement - a page added below the
     * fold would otherwise be a gesture with no visible result - and undo takes it straight back
     * out, because adding a page is one transaction like any other edit.
     */
    fun addPageAtEnd() {
        if (_state.value.canvasMode != CanvasMode.PAGED) return
        val last = _state.value.pages.lastOrNull()?.id ?: return
        addPage(after = last)
        _state.update { now -> now.copy(message = appText(Res.string.page_added)) }
    }

    fun duplicatePage(page: ObjectId) = editPages { it.document.duplicatePage(page) }

    fun deletePage(page: ObjectId) = editPages { it.document.deletePage(page) }

    /** Every template the picker offers: the built-ins, then the person's own. */
    val templates: kotlinx.coroutines.flow.StateFlow<List<com.example.noteapp.core.template.PageTemplate>> =
        templateStore.userTemplates
            .map { com.example.noteapp.core.template.BuiltInTemplates.ALL + it }
            .stateIn(
                viewModelScope,
                kotlinx.coroutines.flow.SharingStarted.Eagerly,
                templateStore.all(),
            )

    /** Adds a page made from [template] after [after] (or at the end), and shows it. */
    fun addPageFromTemplate(template: com.example.noteapp.core.template.PageTemplate) =
        editTemplatedPage {
            it.document.addPageFromTemplate(template, fallbackSize = it.state.defaultPageSize)
        }

    /** Re-papers [page] with [template] and adds the template's text; nothing already there goes. */
    fun applyTemplate(page: ObjectId, template: com.example.noteapp.core.template.PageTemplate) =
        editTemplatedPage { it.document.applyTemplate(page, template) }

    /**
     * Saves how [page] is set up - paper, size, text boxes - as a template of the person's own.
     * The ink on it is deliberately not part of one.
     */
    fun saveTemplateFromPage(page: ObjectId, name: String) {
        val note = open ?: return
        viewModelScope.launch {
            val template = withContext(ioDispatcher) {
                documentLock.withLock {
                    com.example.noteapp.core.template.PageTemplate.capture(note.state, page, id = "", name = name.ifBlank { appText(Res.string.template_untitled) })
                }
            }
            withContext(ioDispatcher) { templateStore.save(template) }
            _state.update { now -> now.copy(message = appText(Res.string.template_saved)) }
        }
    }

    fun deleteTemplate(template: com.example.noteapp.core.template.PageTemplate) {
        viewModelScope.launch(ioDispatcher) { templateStore.delete(template.id) }
    }

    /** A page edit that may also have created text boxes, so the text layer is rebuilt after it. */
    private fun editTemplatedPage(block: (NoteStore.OpenNote) -> Unit) {
        val note = open ?: return
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) {
                documentLock.withLock { runCatching { block(note) } }
            }
            outcome.exceptionOrNull()?.let { error ->
                _state.update { now -> now.copy(message = error.message ?: appText(Res.string.error_edit_failed)) }
            }
            refreshAfterTextStructureChange()
            refreshPages()
        }
    }

    fun setPageBackground(page: ObjectId, background: BackgroundSpec) =
        editPages { it.document.setPageBackground(page, background) }

    fun setPageSize(page: ObjectId, size: PageSize) =
        editPages { it.document.setPageSize(page, size) }

    fun setSideSpaceOfEveryPage(like: PageSize) =
        editPages { it.document.setSideSpaceOfEveryPage(like) }

    fun setNoteBackground(background: BackgroundSpec) =
        editPages { it.document.setBackgroundOfEveryPage(background) }

    /** Records which page the view is on. See [UiState.currentPageId]. */
    fun setCurrentPage(page: ObjectId?) {
        if (_state.value.currentPageId == page) return
        _state.update { now -> now.copy(currentPageId = page) }
        prepareAround(page)
        val note = _state.value.noteId ?: return
        if (page == null || lastPages == null) return
        // Once the view has settled: scrolling through a long note passes over every page of it.
        lastPageJob?.cancel()
        lastPageJob = teardownScope.launch(ioDispatcher) {
            kotlinx.coroutines.delay(SETTLED_MILLIS)
            runCatching { lastPages.invoke(note, page) }
        }
    }

    private var lastPageJob: kotlinx.coroutines.Job? = null

    /** Whether [page] can be drawn at once. If not, [readInk] sees to it. */
    fun isInkRead(page: ObjectId): Boolean = inkCache?.isRead(page) != false
    suspend fun readInk(page: ObjectId) { withContext(ioDispatcher) { inkCache?.prepare(page) } }

    /** Reads the ink of the pages next to [page] before they are scrolled to. */
    private fun prepareAround(page: ObjectId?) {
        prepareJob?.cancel()
        val cache = inkCache ?: return
        val pages = _state.value.pages.map { it.id }
        val at = pages.indexOf(page).takeIf { it >= 0 } ?: return
        prepareJob = viewModelScope.launch(ioDispatcher) {
            for (ahead in listOf(0, 1, 2, -1, 3, 4, -2)) {
                if (!isActive) return@launch
                pages.getOrNull(at + ahead)?.let(cache::prepare)
            }
        }
    }
    private var prepareJob: kotlinx.coroutines.Job? = null

    /** The settings as they are now, for what follows a change made while the note is open. */
    val appSettings: kotlinx.coroutines.flow.StateFlow<AppSettings> get() = settings.settings

    fun setPagesShown(shown: Boolean) {
        viewModelScope.launch {
            withContext(ioDispatcher) { settings.update { it.copy(previews = it.previews.copy(sidebarShown = shown)) } }
        }
    }

    private val _onWatch = MutableStateFlow(false)

    /** Whether the note is chosen for the watch, as of the last [readOnWatch]. */
    val onWatch = _onWatch.asStateFlow()

    fun readOnWatch() = changeOnWatch { it }

    fun toggleOnWatch() = changeOnWatch { !it }

    private fun changeOnWatch(to: (Boolean) -> Boolean) {
        val id = _state.value.noteId ?: return
        viewModelScope.launch {
            _onWatch.value = withContext(ioDispatcher) {
                val now = repository.note(id)?.onWatch == true
                to(now).also { if (it != now) repository.setOnWatch(id, it) }
            }
        }
    }

    /**
     * Makes [page] the note's picture in the library, or stops it being that.
     *
     * Choosing one says that the library should show chosen pages, so it does from then on if it was
     * showing first pages: a note with none chosen shows its first page either way.
     */
    fun toggleCoverPage(page: ObjectId) {
        val chosen = _state.value.coverPageId != page
        editPages { it.document.setCoverPage(if (chosen) page else null) }
        val which = settings.current.previews.page
        if (chosen && which == PreviewPage.FIRST) {
            viewModelScope.launch {
                withContext(ioDispatcher) { settings.update { it.copy(previews = it.previews.copy(page = PreviewPage.CHOSEN)) } }
            }
        }
        _state.update { now -> now.copy(
            message = when {
                !chosen -> appText(Res.string.cover_removed)
                which == PreviewPage.LAST_VIEWED -> appText(Res.string.cover_chosen_last_viewed)
                else -> appText(Res.string.cover_chosen)
            },
        ) }
    }

    /** Clears the page the view is on, for a toolbar that is not inside the pane. */
    fun clearCurrentPage() {
        val page = _state.value.currentPageId ?: _state.value.pages.firstOrNull()?.id ?: return
        clearPage(page)
    }

    /**
     * Clears a page in one undoable step.
     *
     * [includeLocked] says what happens to locked things. Left out, the user decides: if there are
     * any, nothing is cleared yet and [UiState.clearPageQuestion] asks.
     */
    fun clearPage(page: ObjectId, includeLocked: Boolean? = null) {
        val controller = inkController ?: return
        val note = open ?: return
        if (includeLocked == null) {
            val locked = note.withDocumentLock { note.state.lockedOn(page).size }
            if (locked > 0) {
                _state.update { now -> now.copy(clearPageQuestion = ClearPageQuestion(page, locked)) }
                return
            }
        }
        _state.update { now -> now.copy(clearPageQuestion = null) }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                documentLock.withLock { runCatching { controller.committer.clearPage(page, includeLocked ?: true) } }
            }
            refreshInkState()
        }
    }

    fun dismissClearPageQuestion() {
        _state.update { now -> now.copy(clearPageQuestion = null) }
    }

    fun undo() = editPages { it.document.undo() }

    fun redo() = editPages { it.document.redo() }

    enum class TextChoice { THIS, OTHER, BOTH }

    fun settle(conflict: TextConflict, choice: TextChoice) = editPages {
        when (choice) {
            TextChoice.THIS -> it.document.dropOtherText(conflict)
            TextChoice.OTHER -> it.document.useOtherText(conflict)
            TextChoice.BOTH -> it.document.addOtherText(conflict)
        }
    }

    fun dismissMessage() {
        _state.update { now -> now.copy(message = null, recoveredTransactions = 0) }
    }

    // ----------------------------------------------------------------- export

    fun exportFileName(): String = exporter.fileName(state.value.title)

    fun exportTo(destination: FileRef, resolver: FileAccess) {
        val noteId = state.value.noteId ?: return
        val title = state.value.title
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) {
                runCatching {
                    val staged = exporter.stage(noteId, title)
                    exporter.copyToUri(staged, destination, resolver)
                }
            }
            _state.update { now -> now.copy(
                message = outcome.fold(
                    onSuccess = { appText(Res.string.export_saved) },
                    onFailure = { appText(Res.string.export_failed, it.reason()) },
                ),
            ) }
        }
    }

    /**
     * A table as a picture, handed to the share sheet.
     *
     * The picture has the table, the text typed into it and the handwriting over it - the same
     * layers the canvas draws, in the same order. Through the same share route as exporting a
     * note, which is what makes "save to Files", "send to Drive" and "paste into a message" one
     * mechanism rather than three.
     */
    fun exportTableAsPng(table: ObjectId) {
        val controller = textController ?: return
        val (placed, paper) = controller.tableOnItsPaper(table, _state.value.layout) ?: run {
            _state.update { now -> now.copy(message = appText(Res.string.table_gone)) }
            return
        }
        val strokes = strokesOnPageOf(table)
        val title = state.value.title
        viewModelScope.launch {
            val outcome = runCatching {
                // Encoding is the expensive half and touches no document state, so it runs off
                // the main thread; the table was already laid out before we got here.
                val bytes = withContext(Dispatchers.Default) {
                    TablePngRenderer.encode(placed, controller.metrics, strokes = strokes, background = paper)
                }
                withContext(ioDispatcher) {
                    exporter.asFile(
                        exporter.stageBytes(
                            exporter.fileName(title, "png", suffix = "-table"),
                            bytes,
                        ),
                    )
                }
            }
            outcome.fold(
                onSuccess = { file ->
                    _shareRequests.tryEmit(ShareRequest(file, TablePngRenderer.MIME_TYPE))
                },
                onFailure = { error ->
                    _state.update { now -> now.copy(
                        message = appText(Res.string.table_picture_failed, error.reason()),
                    ) }
                },
            )
        }
    }

    /**
     * A table as a spreadsheet.
     *
     * One sheet of text, flattened by [TableGrid], with columns and rows the table's own size. A
     * cell cannot hold a pen stroke, so when there is handwriting over the table it goes in as a
     * transparent picture laid over the cells - see [XlsxWriter] for what that does and does not
     * promise. Every cell stays text rather than becoming whatever Excel would have guessed.
     */
    fun exportTableAsSpreadsheet(table: ObjectId) {
        val note = open ?: return
        val controller = textController ?: return
        val title = state.value.title
        val rows = TableGrid.of(note.document.state, table)
        if (rows.isEmpty()) {
            _state.update { now -> now.copy(message = appText(Res.string.table_no_cells)) }
            return
        }
        val placed = controller.placedTable(table)
        val spec = note.document.state.tableSpecOf(table)
        val strokes = strokesOnPageOf(table)
        viewModelScope.launch {
            val outcome = runCatching {
                val picture = placed?.let { laidOut ->
                    withContext(Dispatchers.Default) {
                        TablePngRenderer.inkOnly(laidOut, strokes)?.let { png ->
                            XlsxWriter.SheetPicture(
                                png = png,
                                widthPoints = laidOut.bounds.width,
                                heightPoints = laidOut.bounds.height,
                            )
                        }
                    }
                }
                val geometry = placed?.let {
                    XlsxWriter.SheetGeometry(spec.columnWidthsPoints, it.layout.rowHeightsPoints)
                }
                withContext(ioDispatcher) {
                    val bytes = XlsxWriter.write(rows, title, geometry, picture)
                    exporter.asFile(
                        exporter.stageBytes(
                            exporter.fileName(title, "xlsx", suffix = "-table"),
                            bytes,
                        ),
                    )
                }
            }
            outcome.fold(
                onSuccess = { file ->
                    _shareRequests.tryEmit(ShareRequest(file, XlsxWriter.MIME_TYPE))
                },
                onFailure = { error ->
                    _state.update { now -> now.copy(
                        message = appText(Res.string.table_sheet_failed, error.reason()),
                    ) }
                },
            )
        }
    }

    /** Every stroke on the page a table is on, in the order the canvas draws them. */
    private fun strokesOnPageOf(table: ObjectId): List<com.example.noteapp.core.ink.LoadedStroke> {
        val page = textController?.pageIdOf(table) ?: return emptyList()
        return inkController?.cache?.strokesInDrawOrder(page).orEmpty()
    }

    /**
     * Exports the note as a PDF, pictures, a Word document or plain text.
     *
     * To [folder] when one was chosen - every file goes into it - or to the share sheet when it was
     * not. The note is exported from its own committed state by a runner with its own drawing
     * stack, so this editor's caches are untouched and nothing the person typed is missing.
     */
    fun exportAs(
        options: com.example.noteapp.export.ExportOptions,
        folder: FileRef?,
        resolver: FileAccess,
    ) {
        val noteId = state.value.noteId ?: return
        if (_state.value.exportProgress != null) return
        _state.update { now -> now.copy(exportProgress = ExportProgress(0, 0)) }
        viewModelScope.launch {
            val outcome = runCatching {
                exportRunner.run(noteId, options) { done, total ->
                    _state.update { now -> now.copy(exportProgress = ExportProgress(done, total)) }
                }
            }
            val message = outcome.fold(
                onSuccess = { result -> deliverExport(result, folder, resolver) },
                onFailure = { appText(Res.string.export_failed, it.reason()) },
            )
            _state.update { now -> now.copy(exportProgress = null, message = message) }
        }
    }

    private suspend fun deliverExport(
        result: com.example.noteapp.export.ExportOutcome,
        folder: FileRef?,
        resolver: FileAccess,
    ): String? {
        result.nothingToExport?.let { return it }
        if (folder == null) {
            val first = result.files.first()
            _shareRequests.tryEmit(
                ShareRequest(first.file, first.mimeType, result.files.drop(1).map { it.file }),
            )
            return result.warnings.joinToString(" ").ifBlank { null }
        }
        val delivered = withContext(ioDispatcher) {
            com.example.noteapp.export.ExportDelivery.toFolder(
                result.files,
                resolver.sinkInto(folder),
            )
        }
        return com.example.noteapp.export.ExportDelivery.summary(delivered, result.warnings)
    }

    // ------------------------------------------------------------------ searching in the note

    /** Looking for words in this note. */
    val finder = com.example.noteapp.ui.note.find.NoteFinder(
        viewModelScope,
        object : com.example.noteapp.ui.note.find.NoteFinder.Note {
            override fun pages() = _state.value.layout.pages

            override fun framesOn(page: ObjectId): List<com.example.noteapp.ui.note.text.PlacedTextFrame> {
                val controller = textController ?: return emptyList()
                controller.sync(_state.value.layout)
                return controller.frames.editableFramesOn(page)
            }

            override fun paragraphsOf(container: ObjectId) = open?.state?.paragraphIdsOf(container).orEmpty()

            override suspend fun replace(places: List<TextPlace>, find: FindInNote, with: String): Replaced {
                val note = open ?: return Replaced(0, 0)
                // A caret in one of the paragraphs would type on in what is no longer there.
                exitText()
                val replaced = withContext(ioDispatcher) { documentLock.withLock { runCatching { note.document.replaceText(places, find, with) } } }
                refreshAfterTextStructureChange()
                return replaced.getOrElse { error ->
                    say(error.message ?: appText(Res.string.error_edit_failed))
                    Replaced(0, 0)
                }
            }

            override fun typedOn(page: com.example.noteapp.core.canvas.PlacedPage): String {
                val note = open?.state ?: return ""
                val index = note.pages().indexOf(page.id).takeIf { it >= 0 } ?: return ""
                return com.example.noteapp.core.export.PlainTextExporter
                    .export(note, "", com.example.noteapp.core.export.PageSelection.Only(listOf(index))).text
            }

            override fun hasInk() = open?.state?.let { note -> note.pages().any { note.strokesOn(it).isNotEmpty() } } == true

            override suspend fun recognition() = open?.let { noteStore.readRecognition(it.noteId) }

            override fun boundsOf(page: ObjectId, strokes: List<ObjectId>): com.example.noteapp.core.doc.RectPt? {
                val wanted = strokes.toHashSet()
                return inkCache?.strokesInDrawOrder(page).orEmpty().filter { it.id in wanted }
                    .map { it.bounds }.reduceOrNull { a, b -> a.union(b) }
            }

            override fun pdfsOn(page: com.example.noteapp.core.canvas.PlacedPage): List<Pair<com.example.noteapp.core.doc.PdfPageRef, com.example.noteapp.core.doc.RectPt>> = buildList {
                val note = open?.state ?: return@buildList
                note.pdfPageOf(page.id)?.let { ref ->
                    page.size?.let { add(ref to com.example.noteapp.core.doc.RectPt(0f, 0f, it.widthPoints, it.heightPoints)) }
                }
                textController?.pdf?.placedOn(page.id)?.forEach { add(it.ref to it.transform.bounds) }
            }

            override fun picturesOn(page: ObjectId) = open?.state?.describedImagesOn(page).orEmpty()
                .map { it.altText to (textController?.placementOf(it.id) ?: it.transform).asShown().bounds }

            override fun openPdfs() = open?.let { note -> pdfText?.invoke { note.assetPath(it).asFile() } }
        },
    )

    init {
        viewModelScope.launch { librarySearch.changes.collect { finder.refresh() } }
        sync?.let { viewModelScope.launch { it.reports.collect { textController?.filesArrived() } } }
    }

    fun find() {
        exitText()
        val page = _state.value.currentPageId
        finder.open(_state.value.pages.indexOfFirst { it.id == page }.coerceAtLeast(0))
    }

    /** Puts [with] in place of the words the search stands on. Heard of only when it could not be. */
    fun replaceFound(with: String) = finder.replaceCurrent(with) { if (it.locked > 0) say(appCount(Res.plurals.find_replace_locked, it.locked)) }

    fun replaceAllFound(with: String) = finder.replaceAll(with) { replaced ->
        val said = listOfNotNull(
            appCount(Res.plurals.find_replaced, replaced.count).takeIf { replaced.count > 0 },
            appCount(Res.plurals.find_replace_locked, replaced.locked).takeIf { replaced.locked > 0 },
        )
        if (said.isNotEmpty()) say(said.joinToString(" "))
    }

    /**
     * Reads this note's handwriting now, whatever the settings say about doing it unasked, and
     * says what came of it - including what was read, which is the only way to see why a word
     * that was plainly written is not found.
     */
    fun readHandwritingNow() {
        val noteId = state.value.noteId ?: return
        viewModelScope.launch {
            if (!obtainModel()) return@launch
            val reading = librarySearch.readNow(noteId, inkCache)
            val text = reading?.recognition?.text().orEmpty().lines().filter { it.isNotBlank() }.joinToString(" · ")
            say(
                when {
                    reading == null || reading.failed > 0 && text.isEmpty() -> appText(Res.string.reading_failed)
                    text.isEmpty() -> appText(Res.string.reading_nothing)
                    text.length <= READ_PREVIEW_LENGTH -> appText(Res.string.reading_result, text)
                    else -> appText(Res.string.reading_result_cut, text.take(READ_PREVIEW_LENGTH).trim())
                },
            )
        }
    }

    /** Whether there is anything to sync this note with. */
    val canSync: Boolean get() = sync?.status?.value?.isOn == true

    fun syncThisNote() {
        val noteId = state.value.noteId ?: return
        val sync = sync ?: return
        say(appText(Res.string.sync_running))
        viewModelScope.launch { sync.now(noteId)?.let { say(it.wordsForNote()) } }
    }

    private fun say(message: String) {
        _state.update { now -> now.copy(message = message) }
    }

    fun prepareShare() {
        val noteId = state.value.noteId ?: return
        val title = state.value.title
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) {
                runCatching { exporter.asFile(exporter.stage(noteId, title)) }
            }
            outcome.fold(
                onSuccess = { file -> _shareRequests.tryEmit(ShareRequest(file)) },
                onFailure = { error ->
                    _state.update { now -> now.copy(
                        message = appText(Res.string.share_not_prepared, error.reason()),
                    ) }
                },
            )
        }
    }

    // ----------------------------------------------------------------- state refresh

    private fun editPages(block: (NoteStore.OpenNote) -> Unit) {
        val note = open ?: return
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) {
                documentLock.withLock { runCatching { block(note) } }
            }
            outcome.exceptionOrNull()?.let { error ->
                _state.update { now -> now.copy(message = error.message ?: appText(Res.string.error_edit_failed)) }
            }
            refreshPages()
        }
    }

    /**
     * Cheap refresh after a stroke: counts and undo state only.
     *
     * Called from the input path on every pen lift, so it must not touch the page list - resolving
     * a page's size and background decodes JSON, and a 200-page note would do that 200 times per
     * stroke.
     */
    /** A gesture finished and was committed. */
    private fun onGestureCommitted() {
        if (!isLent) state.value.noteId?.let(timeTracker::activity)
        refreshInkState()
        rememberUsedColor()
    }

    /**
     * Records the colour a stroke was just drawn with as a recent one.
     *
     * Skipped when the colour is already at the front of the list, which is the usual case while
     * writing - so this costs a settings write only when the colour genuinely changes, not once per
     * stroke. Erasing records nothing, since an eraser has no colour.
     */
    private fun rememberUsedColor() {
        val pen = _state.value.tool as? Tool.Pen ?: return
        if (_state.value.palette.recentColors.firstOrNull()?.packed == pen.brush.color.packed) return
        changePens { it.withRecentColor(pen.brush.color) }
    }

    // ----------------------------------------------------------------- typed text

    /** The text tool: a tap enters a frame, or makes one on bare paper. */
    fun selectTextTool() = setTool(Tool.Text)

    /**
     * Leaves text editing and goes back to the pen.
     *
     * Both halves matter: staying in the text tool after Escape would mean the next tap started
     * typing again, which is not what Escape means.
     */
    fun exitText() {
        textController?.exit()
        if (_state.value.tool is Tool.Text) selectPen()
        refreshTextState()
    }

    /** Runs a resolved key command against the text editor. Returns whether it was handled. */
    fun runTextCommand(command: KeyCommand, extendSelection: Boolean): Boolean {
        val controller = textController ?: return false
        val pageHeight = _state.value.pages.firstOrNull()?.size?.heightPoints ?: 0f
        val handled = controller.execute(command, extendSelection, pageHeight)
        if (handled) refreshTextState()
        return handled
    }

    /** Types characters from a hardware keyboard. The soft keyboard goes through the bridge. */
    fun typeText(text: String) {
        val controller = textController ?: return
        controller.type(text)
        refreshTextState()
    }

    fun toggleTextBold() = withTextEditor { it.toggleBold() }
    fun toggleTextItalic() = withTextEditor { it.toggleItalic() }
    fun toggleTextUnderline() = withTextEditor { it.toggleUnderline() }
    fun toggleTextStrikethrough() = withTextEditor { it.toggleStrikethrough() }
    fun clearTextFormatting() = withTextEditor { it.clearCharacterStyle() }
    fun setTextRole(role: StyleRole) = withTextEditor { it.setRole(role) }
    fun setTextAlignment(align: TextAlign) = withTextEditor { it.setAlignment(align) }
    fun toggleTextList(
        kind: ListKind,
        marker: com.example.noteapp.core.text.ListMarkerStyle =
            com.example.noteapp.core.text.ListMarkerStyle.AUTO,
    ) = withTextEditor { it.toggleList(kind, marker) }

    /** Changes what the markers look like without changing what the list is. */
    fun setTextListMarker(marker: com.example.noteapp.core.text.ListMarkerStyle) =
        withTextEditor { it.setListMarker(marker) }
    fun indentText() = withTextEditor { it.indent() }
    fun outdentText() = withTextEditor { it.outdent() }
    fun toggleTextChecked() = withTextEditor { it.toggleChecked() }

    fun setTextColor(color: ArgbColor) = withTextEditor {
        it.applyCharacterStyle(
            com.example.noteapp.core.text.CharacterStyle(color = color),
            "Text colour",
        )
    }

    fun setTextSize(points: Float) = withTextEditor {
        it.applyCharacterStyle(
            com.example.noteapp.core.text.CharacterStyle(sizePoints = points),
            "Text size",
        )
    }

    /** Adds a text box at a point in page coordinates and starts typing in it. */
    fun addTextBoxAt(page: ObjectId, x: Float, y: Float) {
        val controller = textController ?: return
        controller.addBoxAt(page, x, y, _state.value.layout)
        refreshAfterTextStructureChange()
    }

    /** Adds a sticky note at a point in page coordinates and starts typing in it. */
    fun addStickyNoteAt(page: ObjectId, x: Float, y: Float) {
        val controller = textController ?: return
        controller.addStickyAt(page, x, y, _state.value.layout)
        refreshAfterTextStructureChange()
    }

    fun setStickyColor(id: ObjectId, color: ArgbColor) {
        if (open?.state?.audioTrackOf(id) != null) {
            open?.document?.setAudioColor(id, color.takeIf { it != AudioColors.DEFAULT })
            refreshAfterTextStructureChange()
            return
        }
        textController?.setStickyColor(id, color, _state.value.layout)
        refreshAfterTextStructureChange()
    }

    /** Inserts a table at a point, as wide as the page's body. */
    fun insertTableAt(page: ObjectId, x: Float, y: Float, rows: Int, columns: Int) {
        val controller = textController ?: return
        val pageWidth = _state.value.pages.firstOrNull { it.id == page }?.size?.widthPoints
            ?: _state.value.scrollWidthPoints
        val width = (pageWidth - com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS * 2f)
            .coerceAtLeast(120f)
        controller.addTableAt(page, x, y, rows, columns, width, _state.value.layout)
        refreshAfterTextStructureChange()
    }

    // ------------------------------------------------------- graphs of equations

    /** What the graph [id] is of, or null when it is no graph, or there no longer. */
    fun graphOf(id: ObjectId): GraphSpec? = open?.state?.graphContent(id)?.spec

    /** Puts a graph on [page] with its sliders, selected as a new picture would be. */
    fun addGraphAt(page: ObjectId, x: Float, y: Float, spec: GraphSpec) {
        val opened = open ?: return
        val graph = opened.document.addGraph(page, spec, newGraphPlace(page, x, y, spec))
        textController?.selectObject(graph)
        refreshAfterTextStructureChange()
    }

    /** Puts a picture of a graph on [page]: an ordinary one, which any version shows. False if none could be made. */
    fun addGraphPicture(page: ObjectId, x: Float, y: Float, spec: GraphSpec): Boolean {
        val opened = open ?: return false
        val bytes = GraphPainter.picture(spec) ?: return false
        val picture = opened.document.addImage(page, opened.writeAsset(bytes, "png"), newGraphPlace(page, x, y, spec).bounds, altText = spec.equation)
        textController?.selectObject(picture)
        refreshAfterTextStructureChange()
        return true
    }

    private fun newGraphPlace(page: ObjectId, x: Float, y: Float, spec: GraphSpec): Transform {
        val size = _state.value.pages.firstOrNull { it.id == page }?.size
        return GraphPlacement.at(
            x, y, WorkedGraph(spec).letters.size,
            maxWidth = ((size?.widthPoints ?: _state.value.scrollWidthPoints) - x * 2f).coerceAtLeast(MIN_IMAGE_EXTENT_POINTS),
            maxHeight = ((size?.heightPoints ?: UNBOUNDED_IMAGE_HEIGHT_POINTS) - y * 2f).coerceAtLeast(MIN_IMAGE_EXTENT_POINTS),
        )
    }

    /** Edit: another equation or other ranges. It gets taller or shorter with the number of its sliders. */
    fun changeGraph(id: ObjectId, spec: GraphSpec) {
        val opened = open ?: return
        val current = opened.state.graphContent(id) ?: return
        val (before, after) = WorkedGraph(current.spec).letters.size to WorkedGraph(spec).letters.size
        val place = GraphPlacement.withSliders(current.transform, before, after, pageOfObject(id)?.let(::pageBoundsOf))
        opened.document.setGraph(id, spec, place.takeIf { it != current.transform })
        refreshAfterTextStructureChange()
    }

    /** A slider was moved. A whole drag has one [dragKey], see [beginObjectDrag], and is one step to undo. */
    fun setGraphValue(id: ObjectId, letter: String, value: Double, dragKey: String) {
        val opened = open ?: return
        val current = opened.state.graphContent(id) ?: return
        opened.document.setGraph(id, current.spec.withValue(letter, value), coalesceKey = dragKey)
        refreshAfterTextStructureChange()
    }

    // ------------------------------------------------------- pictures: copy, paste, arrange

    /** True while there is a picture copied in this app to paste. */
    val hasCopiedPicture: Boolean get() = pictureClipboard.hasPicture

    /**
     * Copies a picture: its bytes, so it can be pasted into another note, and its size and turn,
     * so the paste looks like the original. Returns the entry so the screen can also offer it to
     * other apps through the system clipboard; null if the picture's file cannot be read.
     */
    fun copyPicture(id: ObjectId): com.example.noteapp.core.doc.PictureClipboard.Entry? {
        val opened = open ?: return null
        opened.state.audioTrackOf(id)?.let { return copyRecording(opened, it) }
        opened.state.graphContent(id)?.let { graph ->
            // Other apps get a picture of it, and this one the graph itself.
            val picture = GraphPainter.picture(graph.spec) ?: return null
            val entry = com.example.noteapp.core.doc.PictureClipboard.Entry(picture, "png", graph.transform, graph = graph.spec)
            pictureClipboard.copy(entry)
            _state.update { now -> now.copy(message = appText(Res.string.graph_copied)) }
            return entry
        }
        val content = opened.state.imageContent(id) ?: return null
        val bytes = runCatching { opened.readAsset(content.asset) }.getOrNull() ?: return null
        val entry = com.example.noteapp.core.doc.PictureClipboard.Entry(
            bytes = bytes,
            extension = content.asset.substringAfterLast('.', "png"),
            transform = content.transform,
            crop = content.crop,
            altText = content.altText,
        )
        pictureClipboard.copy(entry)
        _state.update { now -> now.copy(message = appText(Res.string.picture_copied)) }
        return entry
    }

    /** A recording is copied as a picture is, but offered to no other app: null, always. */
    private fun copyRecording(
        opened: NoteStore.OpenNote,
        recording: com.example.noteapp.core.doc.AudioTrack,
    ): com.example.noteapp.core.doc.PictureClipboard.Entry? {
        val at = recording.placement?.transform ?: return null
        val bytes = runCatching { opened.readAsset(recording.asset) }.getOrNull() ?: return null
        pictureClipboard.copy(
            com.example.noteapp.core.doc.PictureClipboard.Entry(
                bytes = bytes,
                extension = recording.asset.substringAfterLast('.', "ogg"),
                transform = at,
                recording = recording,
            ),
        )
        _state.update { now -> now.copy(message = appText(Res.string.audio_copied)) }
        return null
    }

    /** True while what is copied in this app is a recording, which no system clipboard knows of. */
    val hasCopiedRecording: Boolean get() = pictureClipboard.entry?.recording != null

    /** Puts the recording on [page], in the middle of what is [visible], selected as a new picture would be. */
    fun placeRecording(track: ObjectId, page: ObjectId, visible: com.example.noteapp.core.doc.RectPt) {
        val opened = open ?: return
        if (opened.state.audioTrackOf(track) == null) return
        opened.document.placeAudioTrack(
            track, page, com.example.noteapp.core.doc.RecordingShape.placedIn(visible, pageBoundsOf(page)),
        )
        textController?.selectObject(track)
        refreshAfterTextStructureChange()
    }

    /** Takes a recording off its page and back to the bar. It is not deleted. */
    fun takeRecordingOffPage(track: ObjectId) {
        val opened = open ?: return
        if (opened.state.isLocked(track)) {
            _state.update { now -> now.copy(message = appText(Res.string.locked_off_page)) }
            return
        }
        opened.document.unplaceAudioTrack(track)
        textController?.clearObjectSelection()
        refreshAfterTextStructureChange()
    }

    /** Records what the screen put on the system clipboard for the current copy. */
    fun rememberSystemClipboardToken(token: String) {
        pictureClipboard.entry?.let { pictureClipboard.copy(it.withToken(token)) }
    }

    /** What the system clipboard holds of ours, to tell our own copy from another app's. */
    val systemClipboardToken: String? get() = pictureClipboard.entry?.systemToken

    /** Pastes the picture copied in this app onto [page], keeping its size. False if none. */
    fun pasteCopiedPicture(page: ObjectId): Boolean {
        val opened = open ?: return false
        val entry = pictureClipboard.entry ?: return false
        val at = com.example.noteapp.core.doc.PictureClipboard.placementFor(entry.transform, pageBoundsOf(page))
        entry.graph?.let { spec ->
            textController?.selectObject(opened.document.addGraph(page, spec, at))
            refreshAfterTextStructureChange()
            return true
        }
        val asset = opened.writeAsset(entry.bytes, entry.extension)
        val image = entry.recording?.let { opened.document.pasteRecording(page, asset, it, at) }
            ?: opened.document.pastePicture(page, asset, at, entry.crop, entry.altText)
        textController?.selectObject(image)
        refreshAfterTextStructureChange()
        return true
    }

    /** Anchors a picture to the page's text so it moves with its paragraph, or frees it. */
    fun setPictureAnchoredToText(id: ObjectId, anchoredToText: Boolean) {
        val controller = textController ?: return
        controller.sync(_state.value.layout)
        if (!controller.setAnchoredToText(id, anchoredToText)) {
            _state.update { now -> now.copy(message = appText(Res.string.anchor_no_text)) }
        }
        refreshAfterTextStructureChange()
    }

    /** The sidebar's page thumbnails, with what is on each page. Null until a note is open. */
    var thumbnails: com.example.noteapp.ui.note.canvas.PageThumbnailRenderer? = null
        private set

    /** Moves with every edit to the note: what the sidebar watches to know a page may have changed. */
    val documentRevision: kotlinx.coroutines.flow.StateFlow<Int>?
        get() = open?.document?.revision

    /** One step up or down the page's stack of floating objects. */
    fun bringForward(id: ObjectId) {
        if (open?.document?.bringForward(id) == true) refreshAfterTextStructureChange()
    }

    fun sendBackward(id: ObjectId) {
        if (open?.document?.sendBackward(id) == true) refreshAfterTextStructureChange()
    }

    /**
     * Puts a picture back to the size it arrived at: its own proportions, fitted inside the page's
     * margins and never enlarged, its top-left corner where it is. Turned and cut it stays.
     */
    fun resetPictureSize(id: ObjectId) {
        val opened = open ?: return
        opened.state.audioTrackOf(id)?.placement?.transform?.let { current ->
            opened.document.setObjectTransform(
                id,
                current.copy(
                    width = com.example.noteapp.core.doc.RecordingShape.WIDTH_POINTS,
                    height = com.example.noteapp.core.doc.RecordingShape.HEIGHT_POINTS,
                ),
            )
            refreshAfterTextStructureChange()
            return
        }
        opened.state.graphContent(id)?.let { graph ->
            val usual = newGraphPlace(pageOfObject(id) ?: return, com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS, com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS, graph.spec)
            opened.document.setObjectTransform(id, graph.transform.copy(width = usual.width, height = usual.height))
            refreshAfterTextStructureChange()
            return
        }
        val content = opened.state.imageContent(id) ?: return
        if (content.locked) return
        val bytes = runCatching { opened.readAsset(content.asset) }.getOrNull() ?: return
        val (pixelWidth, pixelHeight) = com.example.noteapp.ui.note.image.ImageImporter.pixelSize(bytes) ?: return
        val page = pageOfObject(id) ?: return
        val bounds = pageBoundsOf(page)?.let { _state.value.pages.first { info -> info.id == page }.size }
        val margin = com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS
        val reset = com.example.noteapp.core.doc.ImageFit.reset(
            current = content.transform,
            pixelWidth = pixelWidth,
            pixelHeight = pixelHeight,
            maxWidth = ((bounds?.widthPoints ?: _state.value.scrollWidthPoints) - margin * 2f).coerceAtLeast(MIN_IMAGE_EXTENT_POINTS),
            maxHeight = ((bounds?.heightPoints ?: UNBOUNDED_IMAGE_HEIGHT_POINTS) - margin * 2f).coerceAtLeast(MIN_IMAGE_EXTENT_POINTS),
            crop = content.crop,
        )
        opened.document.setObjectTransform(id, reset)
        refreshAfterTextStructureChange()
    }

    /** A picture on the page, or null when [id] is none, or is there no longer. */
    fun pictureOf(id: ObjectId): com.example.noteapp.core.doc.ImageContent? =
        open?.state?.takeIf { it.typeOf(id) == ObjectTypes.IMAGE && !it.isDeleted(id) }?.imageContent(id)

    fun turnPicture(id: ObjectId) {
        textController?.turnPicture(id, pageOfObject(id)?.let(::pageBoundsOf))
        refreshAfterTextStructureChange()
    }

    fun cropPicture(id: ObjectId, part: com.example.noteapp.core.doc.ImageCrop) {
        textController?.cropPicture(id, part)
        refreshAfterTextStructureChange()
    }

    fun describePicture(id: ObjectId, words: String) {
        open?.document?.setImageAltText(id, words)
        refreshAfterTextStructureChange()
    }

    /** The whole of a picture, turned as it is on the page, to choose a part of. Null when it cannot be read. */
    suspend fun wholePicture(id: ObjectId): com.example.noteapp.graphics.Bitmap? {
        val opened = open ?: return null
        val content = pictureOf(id) ?: return null
        return withContext(ioDispatcher) {
            runCatching { com.example.noteapp.ui.note.image.PictureCutter.wholeTurned(opened.readAsset(content.asset), content.transform.quarterTurns, com.example.noteapp.ui.note.image.ImageLayer.MAX_EDGE_PIXELS) }.getOrNull()
        }
    }

    /** The paper of [page], or null where there is no edge (an infinite canvas). */
    private fun pageBoundsOf(page: ObjectId): com.example.noteapp.core.doc.RectPt? {
        val size = _state.value.pages.firstOrNull { it.id == page }?.size ?: return null
        if (_state.value.canvasMode == CanvasMode.INFINITE_CANVAS) return null
        return size.paper
    }

    private fun pageOfObject(id: ObjectId): ObjectId? =
        (open?.state?.field(id, com.example.noteapp.core.oplog.StructuralFields.PARENT)
            as? com.example.noteapp.core.oplog.FieldValue.Ref)?.value

    /**
     * Imports a PDF as pages at the end of the note. Returns what to tell the person.
     *
     * The slow part - storing the file and asking the renderer about every page - runs on a
     * background thread; only the edit that creates the pages runs on the caller's, which is the
     * one that draws the note. A PDF that cannot be read leaves the note exactly as it was.
     */
    suspend fun importPdf(
        bytes: ByteArray,
        /** What the person is looking at, in page points - where an infinite canvas puts the PDF. */
        visible: com.example.noteapp.core.doc.RectPt? = null,
    ): com.example.noteapp.ui.note.pdf.PdfImportResult {
        val opened = open ?: return com.example.noteapp.ui.note.pdf.PdfImportResult.Unreadable
        val importer = com.example.noteapp.ui.note.pdf.PdfImporter(opened)
        val prepared = withContext(ioDispatcher) { importer.prepare(bytes) }
        if (prepared !is com.example.noteapp.ui.note.pdf.PdfImportResult.Ready) return prepared
        val mode = _state.value.canvasMode
        // A paged note gets a page per PDF page. A note with one page - endless or infinite -
        // gets the PDF pages placed on it as objects, after what is already there.
        val result = if (mode == CanvasMode.PAGED) {
            importer.commit(prepared)
        } else {
            val page = opened.state.pages().first()
            textController?.sync(_state.value.layout)
            val content = com.example.noteapp.core.doc.PdfPlacement.union(contentRectsOn(page))
            importer.commitPlaced(prepared, page) { sizes ->
                when {
                    mode == CanvasMode.INFINITE_CANVAS ->
                        placesOnCanvas(page, sizes, visible)
                    _state.value.scrollAxis == ScrollAxis.HORIZONTAL ->
                        com.example.noteapp.core.doc.PdfPlacement.forSidewaysScroll(
                            sizes, _state.value.scrollWidthPoints, content?.right,
                        )
                    else ->
                        com.example.noteapp.core.doc.PdfPlacement.forEndlessScroll(
                            sizes, _state.value.scrollWidthPoints, content?.bottom,
                        )
                }
            }
        }
        return result.also { refreshAfterTextStructureChange() }
    }

    /** Imports an Excel file, each sheet as a table where it can be one. As [importPdf] otherwise. */
    suspend fun importSheets(bytes: ByteArray, visible: com.example.noteapp.core.doc.RectPt? = null): com.example.noteapp.ui.note.office.OfficeImportResult =
        importOffice(visible) { importer, room -> importer.prepareSheets(bytes, room) }

    /** Imports a PowerPoint file, each slide as a page or as a thing on one. As [importPdf] otherwise. */
    suspend fun importSlides(bytes: ByteArray, asPictures: Boolean, visible: com.example.noteapp.core.doc.RectPt? = null): com.example.noteapp.ui.note.office.OfficeImportResult =
        importOffice(visible) { importer, room -> importer.prepareSlides(bytes, room, asPictures) }

    private suspend fun importOffice(
        visible: com.example.noteapp.core.doc.RectPt?,
        prepare: (com.example.noteapp.ui.note.office.OfficeImporter, com.example.noteapp.ui.note.office.ImportRoom) -> com.example.noteapp.ui.note.office.OfficeImportResult,
    ): com.example.noteapp.ui.note.office.OfficeImportResult {
        val opened = open ?: return com.example.noteapp.ui.note.office.OfficeImportResult.Refused(com.example.noteapp.core.office.OfficeProblem.DAMAGED)
        val state = _state.value
        val room = when (state.canvasMode) {
            CanvasMode.PAGED -> com.example.noteapp.ui.note.office.ImportRoom.Pages(opened.state.defaultPageSize)
            CanvasMode.INFINITE_CANVAS -> com.example.noteapp.ui.note.office.ImportRoom.Canvas
            else -> com.example.noteapp.ui.note.office.ImportRoom.Scroll(state.scrollWidthPoints, sideways = state.scrollAxis == ScrollAxis.HORIZONTAL)
        }
        val look = com.example.noteapp.ui.note.office.numberLookFor(com.example.noteapp.language.presentLanguage())
        val importer = com.example.noteapp.ui.note.office.OfficeImporter(opened, deflate, look)
        val prepared = withContext(ioDispatcher) { prepare(importer, room) }
        if (prepared !is com.example.noteapp.ui.note.office.OfficeImportResult.Ready) return prepared
        val page = opened.state.pages().first()
        if (room !is com.example.noteapp.ui.note.office.ImportRoom.Pages) textController?.sync(_state.value.layout)
        val done = when (room) {
            is com.example.noteapp.ui.note.office.ImportRoom.Pages -> importer.commit(prepared)
            is com.example.noteapp.ui.note.office.ImportRoom.Scroll -> importer.commitOnScroll(prepared, page, room, com.example.noteapp.core.doc.PdfPlacement.union(contentRectsOn(page)))
            com.example.noteapp.ui.note.office.ImportRoom.Canvas -> importer.commitOnCanvas(prepared, page) { placesOnCanvas(page, it, visible) }
        }
        refreshAfterTextStructureChange()
        return done
    }

    /** Where things of these [sizes] go on an infinite canvas somebody is looking at [visible] of. */
    private fun placesOnCanvas(page: ObjectId, sizes: List<Pair<Float, Float>>, visible: com.example.noteapp.core.doc.RectPt?): List<Transform> =
        com.example.noteapp.core.doc.PdfPlacement.forInfiniteCanvas(
            sizes, visible, com.example.noteapp.core.doc.PdfPlacement.union(contentRectsOn(page)),
            paper = _state.value.layout.bounds,
            pdfs = textController?.pdf?.placedOn(page).orEmpty().map { it.transform.bounds },
            others = contentRectsOn(page, pdf = false),
        )

    /** Everything on [page] - ink, text, boxes, tables, pictures, PDF pages - as rectangles. */
    private fun contentRectsOn(page: ObjectId, pdf: Boolean = true): List<com.example.noteapp.core.doc.RectPt> =
        inkController?.cache?.strokesInDrawOrder(page).orEmpty().map { it.bounds } +
            textController?.contentRectsOn(page, pdf).orEmpty()

    /**
     * Puts a picture on a page, sized to fit inside its margins, and selects it so its handles
     * appear. Returns false when the bytes are not a picture, or there is no note open.
     *
     * The file is written *before* the operation that names it - see
     * [com.example.noteapp.core.format.NoteStore.OpenNote.writeAsset] - and the read is the
     * caller's, on whatever thread it chooses: this is only the placement.
     */
    fun insertImage(page: ObjectId, bytes: ByteArray): Boolean {
        val opened = open ?: return false
        val controller = textController ?: return false
        val imported = com.example.noteapp.ui.note.image.ImageImporter.fromBytes(bytes) ?: return false
        val info = _state.value.pages.firstOrNull { it.id == page }
        val margin = com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS
        val pageWidth = info?.size?.widthPoints ?: _state.value.scrollWidthPoints
        val pageHeight = info?.size?.heightPoints ?: UNBOUNDED_IMAGE_HEIGHT_POINTS
        val (width, height) = com.example.noteapp.core.doc.ImageFit.size(
            pixelWidth = imported.widthPixels,
            pixelHeight = imported.heightPixels,
            maxWidth = (pageWidth - margin * 2f).coerceAtLeast(MIN_IMAGE_EXTENT_POINTS),
            maxHeight = (pageHeight - margin * 2f).coerceAtLeast(MIN_IMAGE_EXTENT_POINTS),
        )
        val asset = opened.writeAsset(imported.bytes, imported.extension)
        val image = opened.document.addImage(
            page,
            asset,
            com.example.noteapp.core.doc.RectPt(margin, margin, margin + width, margin + height),
        )
        controller.selectObject(image)
        refreshAfterTextStructureChange()
        return true
    }

    /**
     * Puts one scan of several in the note. In a note of pages each has a page of its own: [current] if that is still
     * empty, otherwise a new one after it. Elsewhere they go one below the other. [previous] is what this returned for the
     * scan before; null means that it could not be added.
     */
    fun insertScan(bytes: ByteArray, current: ObjectId?, previous: ObjectId?, visible: com.example.noteapp.core.doc.RectPt? = null): ObjectId? {
        val opened = open ?: return null
        val imported = com.example.noteapp.ui.note.image.ImageImporter.fromBytes(bytes) ?: return null
        val state = _state.value
        val page = current ?: opened.state.pages().firstOrNull() ?: return null
        val asset = opened.writeAsset(imported.bytes, imported.extension)
        val added = if (state.canvasMode == CanvasMode.PAGED) {
            // Gone if it was undone or deleted in between.
            val after = previous?.takeIf { it in opened.state.pages() }
            textController?.sync(state.layout)
            val empty = after == null && contentRectsOn(page).isEmpty() && opened.state.pdfPageOf(page) == null
            opened.document.addPicturePage(
                asset, imported.widthPixels, imported.heightPixels, opened.state.defaultPageSize,
                on = page.takeIf { empty }, after = after ?: page,
            )
        } else {
            textController?.sync(state.layout)
            val size = listOf(imported.widthPixels * SCAN_POINTS_A_PIXEL to imported.heightPixels * SCAN_POINTS_A_PIXEL)
            val content = com.example.noteapp.core.doc.PdfPlacement.union(contentRectsOn(page))
            val before = previous?.takeIf { it in opened.state.imagesOn(page) }?.let { opened.state.transformOfObject(it) }
            val place = when {
                state.canvasMode == CanvasMode.INFINITE_CANVAS ->
                    before?.let { Transform(it.x, it.y + it.height + com.example.noteapp.core.doc.PdfPlacement.GAP_POINTS, size[0].first, size[0].second) }
                        ?: placesOnCanvas(page, size, visible).single()
                state.scrollAxis == ScrollAxis.HORIZONTAL -> com.example.noteapp.core.doc.PdfPlacement.forSidewaysScroll(size, state.scrollWidthPoints, content?.right).single()
                else -> com.example.noteapp.core.doc.PdfPlacement.forEndlessScroll(size, state.scrollWidthPoints, content?.bottom).single()
            }
            opened.document.addImage(page, asset, place.bounds)
        }
        refreshAfterTextStructureChange()
        refreshPages()
        return added
    }

    // ------------------------------------------------------- moving and resizing an object

    /**
     * Starts a drag of a box or a table, and returns the key that makes it one undo step.
     *
     * A handle reports a new transform several times a frame. Each report is its own transaction -
     * that is what makes a drag durable at every moment - but they share a coalesce key so the
     * undo stack sees one move, and the key is new for each drag so two moves stay two steps.
     */
    fun beginObjectDrag(): String {
        objectDragSequence += 1
        return "object-drag-$objectDragSequence"
    }

    private var objectDragSequence = 0

    /**
     * Moves or resizes a text box or a table.
     *
     * Through the controller, which holds a table entirely on its page - see
     * [NoteTextController.moveObject]. The page rule lives there rather than in the handles so it
     * holds for any caller.
     */
    fun setTextObjectTransform(
        target: ObjectId,
        transform: Transform,
        coalesceKey: String? = null,
    ) {
        val controller = textController ?: return
        controller.moveObject(target, transform, _state.value.layout, coalesceKey)
        refreshAfterTextStructureChange()
    }

    /** Sets a column's width, as dragging its border does. Capped at the page's right edge. */
    fun setTableColumnWidth(
        table: ObjectId,
        column: Int,
        points: Float,
        coalesceKey: String? = null,
    ) {
        val controller = textController ?: return
        if (controller.setColumnWidth(table, column, points, _state.value.layout, coalesceKey)) {
            refreshAfterTextStructureChange()
        }
    }

    /** Sets a row's least height, as dragging its border does. Capped at the page's bottom. */
    fun setTableRowMinHeight(
        table: ObjectId,
        row: Int,
        points: Float,
        coalesceKey: String? = null,
    ) {
        val controller = textController ?: return
        if (controller.setRowMinHeight(table, row, points, _state.value.layout, coalesceKey)) {
            refreshAfterTextStructureChange()
        }
    }

    // ------------------------------------------------------- the object menu

    /**
     * Edit: switches typing on for the selected table or box - the caret goes in and the keyboard
     * comes up - or off again if it is already on.
     *
     * Typing into a table happens only in this mode. The keyboard is asked for only when it was
     * switched *on*; switching off hands it back through the ordinary editing-ended refresh.
     */
    fun toggleEditSelectedObject() {
        val controller = textController ?: return
        if (controller.toggleEditSelected()) onTextGesture() else refreshAfterTextStructureChange()
    }

    /** Delete: removes a table or box. Undoable, and refused for a locked object. */
    fun deleteObject(target: ObjectId) {
        val controller = textController ?: return
        val type = open?.document?.state?.typeOf(target)
        if (!controller.deleteObject(target)) {
            _state.update { now -> now.copy(message = appText(Res.string.locked_delete)) }
            return
        }
        refreshAfterTextStructureChange()
        _state.update { now -> now.copy(
            message = when (type) {
                ObjectTypes.TABLE -> appText(Res.string.table_deleted)
                ObjectTypes.IMAGE -> appText(Res.string.picture_deleted)
                ObjectTypes.GRAPH -> appText(Res.string.graph_deleted)
                ObjectTypes.PDF_PAGE -> appText(Res.string.pdf_page_deleted)
                ObjectTypes.AUDIO_TRACK -> appText(Res.string.audio_deleted)
                else -> appText(Res.string.text_box_deleted)
            },
        ) }
    }

    private inline fun retableTable(
        table: ObjectId,
        coalesceKey: String?,
        change: (TableSpec) -> TableSpec,
    ) {
        val note = open ?: return
        val spec = note.document.state.tableSpecOf(table)
        val updated = change(spec)
        if (updated == spec) return
        note.document.setTableSpec(table, updated, coalesceKey)
        refreshAfterTextStructureChange()
    }

    /**
     * Pins a box or a table against being moved, resized, reshaped or typed into.
     *
     * The document enforces it - see `setObjectLocked` - so the lock holds against a keyboard
     * shortcut as well as against the handles.
     */
    fun setObjectLocked(target: ObjectId, locked: Boolean) {
        val note = open ?: return
        // Locking ends editing first: a caret left in a locked table is a way to type into it.
        if (locked) textController?.releaseEditing(target)
        note.document.setObjectLocked(target, locked)
        refreshAfterTextStructureChange()
    }

    /** A table's shape and appearance as it now stands, for a sheet to show. */
    fun tableSpecOf(table: ObjectId): TableSpec? =
        open?.document?.state?.takeIf { it.exists(table) }?.tableSpecOf(table)

    /** Whether an object is pinned against being changed. */
    fun isLocked(target: ObjectId): Boolean = open?.document?.state?.isLocked(target) == true

    /** A table's own appearance: borders, grid lines, the header row. */
    fun setTableStyle(table: ObjectId, change: (TableSpec) -> TableSpec) =
        retableTable(table, coalesceKey = null, change = change)

    fun insertTableRowBelowCaret() = withTable { table, position ->
        open?.document?.let { it.insertTableRow(table, position.row + 1) }
    }

    fun insertTableColumnAfterCaret() = withTable { table, position ->
        // Kept on the page: a column that would push the table over the edge scales it to fit.
        textController?.insertColumnKeepingOnPage(table, position.column + 1, _state.value.layout)
    }

    fun deleteTableRowAtCaret() = withTable { table, position ->
        open?.document?.let { it.deleteTableRow(table, position.row) }
    }

    fun deleteTableColumnAtCaret() = withTable { table, position ->
        open?.document?.let { it.deleteTableColumn(table, position.column) }
    }

    private inline fun withTable(
        action: (ObjectId, com.example.noteapp.core.text.CellPosition) -> Unit,
    ) {
        val cell = textController?.activeCell ?: return
        action(cell.first, cell.second)
        refreshAfterTextStructureChange()
    }

    private inline fun withTextEditor(action: (com.example.noteapp.core.text.TextEditor) -> Unit) {
        val editor = textController?.editor ?: return
        action(editor)
        refreshTextState()
    }

    private fun onTextChanged() {
        if (!isLent) state.value.noteId?.let(timeTracker::activity)
        refreshTextState()
        audio?.objectSelected(textController?.selectedObjectId)
    }

    /**
     * A pointer gesture changed the text or the caret.
     *
     * Separate from [onTextChanged] because entering a frame can *create* one, which changes the
     * note's structure and so needs the page layout rebuilding - an infinite note's extent is
     * derived from its content.
     */
    fun onTextGesture() {
        refreshAfterTextStructureChange()
        // A tap is also the one moment to ask for the keyboard again. A keyboard the user
        // dismissed leaves everything else looking as though it is still up.
        _state.update { now -> now.copy(keyboardRequest = now.keyboardRequest + 1) }
    }

    /**
     * Refreshes what the toolbar shows and whether the keyboard should be up.
     *
     * Deliberately separate from [refreshInkState] and [refreshPages], for the same reason those
     * two are separate from each other: a keystroke changes the formatting state and the undo
     * labels, and nothing else. Resolving every page's background on each letter typed would make
     * typing cost what adding a page costs.
     */
    private fun refreshTextState() {
        val note = open ?: return
        val controller = textController
        val editor = controller?.editor
        // Typing changes how much is written without changing the ink, and the "jump to content"
        // button asks about all of it. Only the endless modes need it, and only when it moved.
        val layout = if (_state.value.canvasMode == CanvasMode.PAGED) {
            _state.value.layout
        } else {
            note.withDocumentLock { buildLayout(_state.value.pages) }
                .takeIf { it.written != _state.value.layout.written || it.bounds != _state.value.layout.bounds }
                ?: _state.value.layout
        }
        _state.update { now -> now.copy(
            layout = layout,
            editingText = editor != null,
            textFormat = TextFormatState.of(editor, inTable = controller?.activeCell != null),
            textCaretRevision = now.textCaretRevision + 1,
            textOverflows = controller?.frames?.overflowingChains?.isNotEmpty() == true,
            canUndo = note.document.undoManager.canUndo,
            canRedo = note.document.undoManager.canRedo,
            undoLabel = note.document.undoManager.undoLabel,
        ) }
    }

    /** A text edit that changed the note's structure: pages may need to grow with it. */
    private fun refreshAfterTextStructureChange() {
        textController?.invalidate()
        refreshInkState()
        refreshTextState()
        audio?.refreshTracks()
        audio?.objectSelected(textController?.selectedObjectId)
    }

    /**
     * Watches the document for changes this editor did not make.
     *
     * Since milestone 5 the same note can be open in two panes - that is what splitting is for -
     * and both share one writer, so a stroke drawn in one is in the other's document the instant
     * it is committed. What was missing was anything telling the other pane to look: its page
     * list, stroke count, canvas extent and text frames are all derived state, computed when *it*
     * edits something.
     *
     * The guard is the revision itself rather than a flag, which is what makes this free on the
     * pen path. An editor that caused the change has already refreshed synchronously by the time
     * this collector is dispatched, so its own edits arrive with the revision already recorded and
     * are skipped; only a change from elsewhere does any work.
     */
    private fun observeDocument(note: NoteStore.OpenNote) {
        documentJob?.cancel()
        documentJob = viewModelScope.launch {
            val opened = note.document.revision.value
            note.document.revision.collect { revision ->
                if (open !== note) return@collect
                val cache = inkCache
                if (cache != null && revision != opened && !isLent) librarySearch.noteChanged(note.noteId, cache)
                if (revision == _state.value.documentRevision) return@collect
                // Text frames are laid out from the document, so the cache has to go as well -
                // otherwise a paragraph typed in the other pane would be absent until something
                // else invalidated it.
                textController?.invalidate()
                refreshPages()
            }
        }
    }

    private fun refreshInkState() {
        val note = open ?: return
        note.withDocumentLock { refreshInkStateLocked(note) }
    }

    private fun refreshInkStateLocked(note: NoteStore.OpenNote) {
        selection?.forgetErased()
        _state.update { now ->
            now.copy(
                strokeCount = note.state.totalStrokeCount(),
                documentRevision = note.document.revision.value,
                // An infinite note's extent is derived from its ink, so committing a stroke near the
                // bottom has to lengthen the canvas - otherwise writing would stop at an invisible edge.
                layout = if (now.canvasMode == CanvasMode.PAGED) now.layout else buildLayout(now.pages),
                canUndo = note.document.undoManager.canUndo,
                canRedo = note.document.undoManager.canRedo,
                undoLabel = note.document.undoManager.undoLabel,
            ).withSelection()
        }
    }

    /** Full refresh, for edits that change the page structure. */
    private fun refreshPages() {
        val note = open ?: return
        // Reads here fill the document's derived caches (sorted children, ink geometry), so they
        // must not interleave with a writer on another thread.
        note.withDocumentLock { refreshPagesLocked(note) }
        // An undo, or an edit in another pane, may have added, moved or removed a recording.
        audio?.refreshTracks()
    }

    private fun refreshPagesLocked(note: NoteStore.OpenNote) {
        selection?.forgetErased()
        val state = note.state
        val pages = state.pages().mapIndexed { index, pageId ->
            PageInfo(
                id = pageId,
                index = index,
                size = state.pageSize(pageId),
                background = state.background(pageId),
            )
        }
        _state.update { now -> now.copy(
            title = state.noteTitle,
            documentRevision = note.document.revision.value,
            coverPageId = state.coverPage,
            textConflicts = state.textConflicts(),
            canvasMode = state.canvasMode,
            scrollAxis = state.scrollAxis,
            pageNavigation = state.pageNavigation,
            scrollWidthPoints = state.scrollWidthPoints,
            pages = pages,
            layout = buildLayout(pages),
            strokeCount = state.totalStrokeCount(),
            canUndo = note.document.undoManager.canUndo,
            canRedo = note.document.undoManager.canRedo,
            undoLabel = note.document.undoManager.undoLabel,
            loading = false,
        ).withSelection() }
    }

    /**
     * Places the pages, and works out how far the ink reaches.
     *
     * The extent matters because it is what an infinite note's length is derived from: the canvas
     * grows a page past the lowest stroke so there is always room to keep writing. Taken from the
     * ink cache rather than from the document, because the cache has the geometry in memory and
     * answers an unchanged page without touching it.
     */
    private fun buildLayout(pages: List<PageInfo>): CanvasLayout {
        val note = open ?: return CanvasLayout.of(CanvasMode.PAGED, emptyList())
        val state = note.state
        val cache = inkController?.cache
        var contentBounds: RectPt? = null
        // Pages are as large as they are, whatever is on them. Asking all the same would read the ink of the whole note
        // before the first page is shown.
        if (cache != null && state.canvasMode != CanvasMode.PAGED) {
            for (page in pages) {
                val bounds = cache.contentBounds(page.id) ?: continue
                contentBounds = contentBounds?.union(bounds) ?: bounds
            }
        }
        // Everything written, for "is there anything in view?": the ink, and the typed text,
        // boxes, tables, pictures and PDF pages the text controller knows about. Only the
        // endless modes ask, and there a page's own coordinates are the canvas's.
        val written: RectPt?
        var besidesPdf = contentBounds
        var pdfPages: RectPt? = null
        if (state.canvasMode != CanvasMode.PAGED) {
            val controller = textController
            if (controller != null) {
                for (page in pages) {
                    for (rect in controller.contentRectsOn(page.id, pdf = false)) besidesPdf = besidesPdf?.union(rect) ?: rect
                    for (placed in controller.pdf.placedOn(page.id)) {
                        val rect = placed.transform.bounds
                        pdfPages = pdfPages?.union(rect) ?: rect
                    }
                }
            }
        }
        written = besidesPdf?.let { all -> pdfPages?.let(all::union) ?: all } ?: pdfPages
        return CanvasLayout.of(
            mode = state.canvasMode,
            pages = pages.map { PageDescriptor(it.id, it.size, it.background) },
            navigation = state.pageNavigation,
            scrollAxis = state.scrollAxis,
            scrollWidthPoints = state.scrollWidthPoints,
            contentBounds = contentBounds,
            written = written,
            pdfPages = pdfPages,
            besidesPdf = besidesPdf,
        )
    }

    /** The open note's ink, for reading its handwriting without loading it a second time. */
    private var inkCache: PageInkCache? = null

    /** Writes what the library shows of this note into its index while the note stays open, when it is different. */
    fun fileInLibrary() {
        val note = open?.takeIf { !isLent } ?: return
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                val manifest = note.withDocumentLock { note.manifest() }
                val filed = repository.note(note.noteId) ?: return@launch
                val isSame = filed.title == manifest.title && filed.pageCount == manifest.pageCount && filed.strokeCount == manifest.strokeCount &&
                    filed.canvasMode == manifest.canvasMode && filed.modifiedAtMillis == manifest.modifiedAtMillis
                if (!isSame) repository.registerNote(manifest)
            }
        }
    }

    private suspend fun closeCurrent() {
        documentJob?.cancel()
        documentJob = null
        finder.close()
        inkCache = null
        prepareJob?.cancel()
        val note = open ?: return
        open = null
        // A recording in progress is stored in the note before the note is let go.
        audio?.release()
        audio = null
        // The renderer holds the PDF's file descriptor open.
        textController?.pdf?.close()
        thumbnails?.clear()
        inkController = null
        selection = null
        // Not cancellable: [open] is already null, so nothing would ever try again.
        withContext(NonCancellable + ioDispatcher) {
            documentLock.withLock { releaseAndReindex(note.noteId) }
        }
    }

    private suspend fun releaseAndReindex(noteId: NoteId) {
        // While it is still held, or it would have to be opened again for this. A version that
        // cannot be written - no space left - must not keep the note from being let go.
        runCatching { history?.keep(noteId) }
        sessions.release(noteId)
        if (isLent) return
        timeTracker.closed(noteId)
        runCatching { repository.registerNote(noteStore.readManifest(noteId)) }
        // The note was left: its single-file copy is brought up to date, in the background.
        noteCopies.noteLeft(noteId)
        librarySearch.noteLeft(noteId)
        sync?.request()
    }

    override fun onCleared() {
        super.onCleared()
        val note = open ?: return
        open = null
        audio?.release()
        audio = null
        // As in [closeCurrent]: the renderer holds the PDF's file descriptor open.
        textController?.pdf?.close()
        thumbnails?.clear()
        inkController = null
        selection = null
        // onCleared cannot suspend, and releasing the note writes a snapshot - which for a large
        // document must not happen on the main thread. So it runs on a scope that outlives this
        // view model, and NonCancellable so navigating away cannot abandon it half-done. Nothing
        // is at risk if it fails: every committed transaction is already durable in the journal.
        teardownScope.launch {
            withContext(NonCancellable + ioDispatcher) { releaseAndReindex(note.noteId) }
        }
    }
}

/** Finding out that a model is here is quick; past this it is being downloaded, and that is worth saying. */
private const val SLOW_MODEL_MILLIS = 700L

/** How long a page has to be looked at before it is where the note was left. */
        private const val PAGES_AT_FIRST = 2
private const val SETTLED_MILLIS = 800L

/** As much of what was read as fits in a message. */
private const val READ_PREVIEW_LENGTH = 120

/** Where a picture is sized to on a canvas that has no page height to fit. */
private const val UNBOUNDED_IMAGE_HEIGHT_POINTS = 600f

/** About the size of the sheet itself, for a photo as sharp as the scanner keeps it. */
private const val SCAN_POINTS_A_PIXEL = 0.35f

/** The least room a picture is fitted into, so a very narrow page still shows something. */
private const val MIN_IMAGE_EXTENT_POINTS = 48f

private const val SELECTION_MARGIN = 8f
private const val ANSWER_MARGIN = 36f
private const val ANSWER_WIDTH = 480f

/** Handwritten maths shown to the language model that is set up. */
private class MathsByService(private val service: AssistantService, private val isAllowed: () -> Boolean) : com.example.noteapp.ui.math.MathsOfSelection.OtherReader {
    override val place get() = service.plan.value.place.takeIf { isAllowed() && service.ready() != null }
    override suspend fun read(ink: List<InkStroke>, own: MathReading?): MathReading? {
        val assistant = service.ready() ?: throw AssistantFailed(AssistantTrouble.KEY)
        val picture = withContext(Dispatchers.Default) { InkPicture.of(ink) } ?: return null
        val answer = assistant.ask(MathsByAssistant.question(picture)).last()
        return withContext(Dispatchers.Default) { MathsByAssistant.reading(answer.text, own) }
    }
}
