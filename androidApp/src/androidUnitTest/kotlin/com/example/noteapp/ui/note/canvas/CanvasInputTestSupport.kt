package com.example.noteapp.ui.note.canvas

import android.view.InputDevice
import android.view.MotionEvent
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.InkSession
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.StrokeClipboard
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.text.TextClipboard
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.text.NoteTextBinding
import com.example.noteapp.ui.note.text.NoteTextController
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

/** A clock the test drives by hand, so nothing depends on how fast the suite runs. */
class TestClock(private var millis: Long = 1_700_000_000_000) : Clock {
    override fun nowMillis(): Long = millis

    fun advance(by: Long) {
        millis += by
    }
}

/**
 * A real note, a real ink stack and a real input handler, driven by real [MotionEvent]s.
 *
 * ## Why this fixture exists
 *
 * Four of milestone 2's five reported bugs were in the Android input and layout code, which had no
 * tests at all - there is no device or emulator in this environment, and the conclusion drawn at
 * the time was that the layer was untestable. That was wrong: Robolectric provides real `android.*`
 * classes on the JVM, and the bugs were all in *decisions* about pointer events, not in pixels.
 * A stroke being cancelled by a scroll container, a palm starting a stroke, a pen writing on the
 * wrong page - every one of those is reachable from here.
 *
 * What this still cannot see is anything about appearance or timing: whether the ink is in the
 * right place on a screen, whether the front buffer actually beats Compose, whether a gesture
 * feels right. Those remain untested, and the known-issues list says so.
 */
class CanvasInputFixture(
    pageCount: Int = 2,
    navigation: PageNavigation = PageNavigation.CONTINUOUS_VERTICAL,
    settings: AppSettings = AppSettings(),
    /** Attaches the typed-text layer, as the editor does for every note. */
    withText: Boolean = false,
    /** Opens an imported PDF by asset name, for notes that have PDF pages. */
    openPdf: (String) -> com.example.noteapp.ui.note.pdf.PdfPageSource? = { null },
    /** What crowded pages are drawn from, for the tests about that. */
    pictures: com.example.noteapp.ui.note.ink.InkPictures? = null,
) {
    val clock = TestClock()
    val store = NoteStore(
        FakeFileSystem().apply {
            allowDeletingOpenFiles = true
            allowClobberingEmptyDirectories = true
        },
        "/library".toPath(),
        clock,
        random = kotlin.random.Random(5),
    )
    val note: NoteStore.OpenNote = store.create(
        noteId = NoteId("note000000000009"),
        actor = ActorId("actorAAAAAAA"),
        title = "Canvas",
    )
    val cache = PageInkCache(note)
    val committer = InkCommitter(note, cache)
    val clipboard = StrokeClipboard()

    val controller = InkController(
        session = InkSession(committer, cache, clock),
        cache = cache,
        committer = committer,
        pictures = pictures,
    )
    val selection = SelectionSession(cache, committer, clipboard)

    val pageSize: PageSize = PageSize.of(PaperFormat.A4)

    init {
        repeat(pageCount - 1) { note.document.addPage() }
    }

    val pageIds: List<ObjectId> get() = note.state.pages()

    private val navigation = navigation

    var layout: CanvasLayout = CanvasLayout.of(
        mode = CanvasMode.PAGED,
        pages = emptyList(),
        navigation = navigation,
    )
        private set

    var viewport: Viewport = Viewport(scale = 1f)
    var ruler: RulerState = RulerState()
    private var handlerReady = false
    var viewWidth = 1_000f
    var viewHeight = 1_400f

    var invalidations = 0
        private set
    var gestureActiveEvents = mutableListOf<Boolean>()
        private set
    var multiFingerTaps = mutableListOf<Int>()
        private set
    var doubleTaps = 0
        private set
    var stylusCommands = mutableListOf<StylusButtonAction>()
        private set
    var hover: Pair<Float, Float>? = null
        private set

    /** How many times a pan has pulled far enough past the last page to ask for another. */
    var pullsPastEnd = 0
        private set

    /** The typed-text stack, when the fixture was asked for one. */
    val textController: NoteTextController? = if (!withText) {
        null
    } else {
        NoteTextController(
            note = note.document,
            clock = clock,
            clipboard = TextClipboard(),
            onChanged = { textChanges += 1 },
            readAsset = note::readAsset,
            // Decoded on the calling thread, so a test sees the picture the moment it asks.
            imageScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            imageDecoding = kotlinx.coroutines.Dispatchers.Unconfined,
            openPdf = openPdf,
        )
    }

    var textChanges = 0
        private set

    init {
        textController?.attachInkWith(committer)
        controller.highlightedText = textController?.let {
            com.example.noteapp.ui.note.ink.HighlightedText(
                it.frames, it.images, it.pdf, cache,
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), kotlinx.coroutines.Dispatchers.Unconfined,
            )
        }
    }

    val textBinding: NoteTextBinding? = textController?.let { controller ->
        NoteTextBinding(
            controller = controller,
            layoutOf = { layout },
            onChanged = { textChanges += 1 },
        )
    }

    val handler: CanvasInputHandler

    init {
        layout = CanvasLayout.of(
            mode = CanvasMode.PAGED,
            pages = pageIds.map { PageDescriptor(it, pageSize, BackgroundSpec.BLANK) },
            navigation = navigation,
        )
        handler = CanvasInputHandler(
            controller = controller,
            selection = selection,
            viewportOf = { viewport },
            setViewport = { viewport = it },
            viewSize = { viewWidth to viewHeight },
            setRuler = { ruler = it; handler.ruler = it },
            invalidate = { invalidations += 1 },
            onHover = { x, y, visible -> hover = if (visible) x to y else null },
            onMultiFingerTap = { multiFingerTaps += it },
            onDoubleTap = { doubleTaps += 1 },
            onStylusCommand = { stylusCommands += it },
            onGestureActive = { gestureActiveEvents += it },
            text = textBinding,
            onPullPastEnd = { pullsPastEnd += 1 },
            pullPastEndThresholdPx = PULL_PAST_END_THRESHOLD_PX,
        )
        handlerReady = true
        handler.layout = layout
        handler.ruler = ruler
        controller.session.shapeSnapHoldMillis =
            if (settings.shapeSnapEnabled) settings.shapeSnapHoldMillis else 0L
        controller.session.shapeAdjust = settings.shapeAdjust
    }

    /**
     * Recomputes the layout, as the editor does when a page is added or a note grows.
     *
     * [handler] is told separately, because the handler holding a stale layout is exactly the bug
     * this fixture exists to catch.
     */
    fun rebuildLayout() {
        layout = CanvasLayout.of(
            mode = CanvasMode.PAGED,
            pages = pageIds.map { PageDescriptor(it, pageSize, BackgroundSpec.BLANK) },
            navigation = navigation,
        )
        handlerOrNull?.layout = layout
    }

    private val handlerOrNull: CanvasInputHandler? get() = if (handlerReady) handler else null

    /** Puts the ruler on the canvas, as the editor does when the toolbar toggle is tapped. */
    fun placeRuler(state: RulerState) {
        ruler = state
        handler.ruler = state
        controller.session.ruler = state
    }

    /** Brings the text layout up to date, as the surface's SideEffect does each composition. */
    fun syncText() {
        textBinding?.sync()
    }

    fun strokeCountOn(page: ObjectId): Int = note.state.strokesOn(page).size

    val totalStrokes: Int get() = pageIds.sumOf { strokeCountOn(it) }

    // ----------------------------------------------------------------- events

    private var time = 1_000L

    /** Screen position of a canvas point, for placing a gesture where the test means it. */
    fun screenOf(canvasX: Float, canvasY: Float): Pair<Float, Float> =
        viewport.toScreenX(canvasX) to viewport.toScreenY(canvasY)

    fun send(
        action: Int,
        pointers: List<Pointer>,
        actionIndex: Int = 0,
        afterMillis: Long = 8L,
        buttonState: Int = 0,
        /** Where the first pointer has been since the last event, handed over with this one. */
        bundled: List<Pair<Float, Float>> = emptyList(),
    ): Boolean {
        time += afterMillis
        val properties = pointers.map { pointer ->
            MotionEvent.PointerProperties().apply {
                id = pointer.id
                toolType = pointer.toolType
            }
        }.toTypedArray()
        val coords = pointers.map { pointer ->
            MotionEvent.PointerCoords().apply {
                x = pointer.x
                y = pointer.y
                pressure = pointer.pressure
            }
        }.toTypedArray()

        val masked = action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val event = MotionEvent.obtain(
            /* downTime = */ 1_000L,
            /* eventTime = */ time,
            /* action = */ masked,
            /* pointerCount = */ pointers.size,
            /* pointerProperties = */ properties,
            /* pointerCoords = */ bundled.firstOrNull()?.let { arrayOf(coordsAt(it, coords[0])) } ?: coords,
            /* metaState = */ 0,
            /* buttonState = */ buttonState,
            /* xPrecision = */ 1f,
            /* yPrecision = */ 1f,
            /* deviceId = */ 0,
            /* edgeFlags = */ 0,
            /* source = */ InputDevice.SOURCE_TOUCHSCREEN,
            /* flags = */ 0,
        )
        for (next in bundled.drop(1)) event.addBatch(time++, arrayOf(coordsAt(next, coords[0])), 0)
        if (bundled.isNotEmpty()) event.addBatch(time++, coords, 0)
        return try {
            handler.handle(event)
        } finally {
            event.recycle()
        }
    }

    private fun coordsAt(position: Pair<Float, Float>, like: MotionEvent.PointerCoords) =
        MotionEvent.PointerCoords(like).apply {
            x = position.first
            y = position.second
        }

    data class Pointer(
        val id: Int,
        val x: Float,
        val y: Float,
        val toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
        val pressure: Float = 0.6f,
    )

    /** A complete one-pointer drag along the given screen positions. */
    fun drag(
        toolType: Int,
        path: List<Pair<Float, Float>>,
        stepMillis: Long = 8L,
    ): Boolean {
        require(path.size >= 2) { "a drag needs at least two positions" }
        var handled = send(
            MotionEvent.ACTION_DOWN,
            listOf(Pointer(0, path[0].first, path[0].second, toolType)),
            afterMillis = stepMillis,
        )
        for (index in 1 until path.size - 1) {
            send(
                MotionEvent.ACTION_MOVE,
                listOf(Pointer(0, path[index].first, path[index].second, toolType)),
                afterMillis = stepMillis,
            )
        }
        val last = path.last()
        handled = send(
            MotionEvent.ACTION_UP,
            listOf(Pointer(0, last.first, last.second, toolType)),
            afterMillis = stepMillis,
        ) || handled
        return handled
    }

    companion object {
        /** Short, so a test's drag does not have to be longer than the fixture's view. */
        const val PULL_PAST_END_THRESHOLD_PX: Float = 60f
    }

    /** A straight drag in screen pixels, sampled every few pixels as a digitiser would. */
    fun straightDrag(
        toolType: Int,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        steps: Int = 12,
    ): Boolean = drag(
        toolType,
        (0..steps).map { step ->
            val t = step.toFloat() / steps
            (fromX + (toX - fromX) * t) to (fromY + (toY - fromY) * t)
        },
    )
}
