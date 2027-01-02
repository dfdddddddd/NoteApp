package com.example.noteapp.ui.note.canvas

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.graphics.lowlatency.LowLatencyCanvasView
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.canvas.ScrollPastEnd
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.ResolvedBackgroundColors
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.LevelOfDetail
import com.example.noteapp.core.ink.LineDasher
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.StrokeSmoother
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.ink.slice
import com.example.noteapp.core.render.PagePainter
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.ink.AndroidInkPainter
import com.example.noteapp.ui.note.ink.AndroidInkPathCache
import com.example.noteapp.ui.note.ink.CanvasPaintTarget
import com.example.noteapp.ui.note.ink.HighlightMix
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.ink.InkPaints
import com.example.noteapp.ui.note.ink.highlightGroundOf
import com.example.noteapp.ui.note.text.NoteTextBinding
import com.example.noteapp.ui.note.text.drawTextFrame
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay

/**
 * The whole note on a front-buffered low-latency surface.
 *
 * ## What this buys, and why it is built this way
 *
 * Compose draws through the normal pipeline: event, recomposition, render thread, composition,
 * display - a frame or two of latency before ink appears. A front-buffered surface renders
 * straight into the buffer being scanned out, skipping most of that. It is the mechanism behind
 * the spec's 4 ms target.
 *
 * ## Two layers
 *
 * **The page** - paper, ruling, text, committed strokes, selection, ruler - is drawn by an ordinary
 * view, [CanvasHostLayout], and is drawn afresh whenever anything in it changes. **The stroke under
 * the pen** goes into the front buffer of a [LowLatencyCanvasView] lying over it, see-through but for
 * that ink, and is taken out once the page showing the finished stroke has reached the screen.
 *
 * The page used to be in that buffer too. The library draws the whole of it only when the surface is
 * made and when the app comes back to the front, and `LowLatencyCanvasView.commit()` - which this
 * file called to redraw - *shows* the buffer and draws nothing. So new ink appeared, being added, and
 * everything else a pen can do was done to the note and not seen until it was opened again.
 *
 * Both layers use the same shared geometry code - [StrokeSmoother],
 * [com.example.noteapp.core.ink.StrokeOutlineBuilder] - so a stroke does not change appearance at the
 * moment it moves from one to the other. And since milestone 3 this surface shares the *input* code
 * too ([CanvasInputHandler]): the two surfaces differ only in how they draw.
 *
 * ## The one real cost: stabilisation now trades against latency
 *
 * A front buffer *preserves* what has been drawn, which is what makes incremental drawing cheap -
 * each batch of samples adds to it rather than redrawing. But nothing can be un-drawn. Our
 * stabiliser is a *centred* filter, so a sample's smoothed position keeps moving until it has
 * neighbours on both sides; committing it to the buffer early and revising it later is exactly
 * what a preserved buffer cannot do.
 *
 * So only *settled* geometry goes into the front buffer (see [StrokeSmoother.settledIndex]), and
 * the stroke tip trails the pen by the stabilisation radius: **zero samples with stabilisation
 * off, two at the default, six at maximum** - about 8 ms at the default on a 240 Hz digitiser,
 * against the frame or two this path saves.
 *
 * Erasing, panning, zooming and anything that moves a selection redraw the page and leave the front
 * buffer alone, because ink *disappearing or moving* is not something a preserved buffer can express.
 *
 * ## Sizing, which is not incidental
 *
 * [LowLatencyCanvasView] is a `ViewGroup` that lays out an internal `SurfaceView` and **does not
 * override `onMeasure`**. Measured with `wrap_content` it collapses to zero pixels - an invisible
 * canvas that cannot be drawn on, which is exactly the fault this path shipped with the first
 * time. It is therefore added with explicit match-parent layout parameters, and the viewport comes
 * from the real laid-out size rather than from whatever existed at the first recomposition.
 */
@Composable
fun LowLatencyCanvasSurface(
    layout: CanvasLayout,
    controller: InkController,
    selection: SelectionSession,
    viewportState: CanvasViewportState,
    ruler: RulerState,
    onRulerChange: (RulerState) -> Unit,
    settings: AppSettings,
    onMultiFingerTap: (fingers: Int) -> Unit,
    onStylusCommand: (StylusButtonAction) -> Unit,
    onGestureActive: (Boolean) -> Unit,
    /** The user pulled past the bottom of the last page, asking for another one. */
    onPullPastEnd: () -> Unit = {},
    /** Called if the surface cannot be created, so the caller can fall back to Compose. */
    onUnavailable: (Throwable) -> Unit,
    /** The typed-text layer, or null for a note with no text objects. */
    text: NoteTextBinding? = null,
    /** Bumped on every change to the text, which is what lets a keystroke repaint. See [NoteCanvas]. */
    textRevision: Int = 0,
    /** The document's revision, so an edit from another pane redraws the scene. See [NoteCanvas]. */
    documentRevision: Int = 0,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val accent = MaterialTheme.colorScheme.primary
    val canvasBackground = MaterialTheme.colorScheme.surfaceVariant
    val selectionColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
    var failure by remember { mutableStateOf<Throwable?>(null) }

    val renderer = remember(controller, selection) {
        LowLatencyCanvasRenderer(controller, selection)
    }
    renderer.viewportOf = { viewportState.viewport }

    // In this screen's pixels: the pull past the end is a finger crossing glass, so it is a
    // distance on the screen rather than a distance in the document.
    val pullPastEndThresholdPx = with(LocalDensity.current) {
        ScrollPastEnd.DEFAULT_THRESHOLD_DP.dp.toPx()
    }

    // The handler is built once and outlives the composition that built it, so what it is given
    // has to be read through these: a layout captured here would go on being the one the note had
    // when it was opened, whatever pages it has gained since.
    val currentLayout by rememberUpdatedState(layout)
    val currentGestureActive by rememberUpdatedState(onGestureActive)
    val handler = remember(controller, selection) {
        CanvasInputHandler(
            controller = controller,
            selection = selection,
            viewportOf = { viewportState.viewport },
            setViewport = { updated ->
                viewportState.set(updated)
                renderer.onSceneChanged()
            },
            viewSize = { viewportState.widthPx to viewportState.heightPx },
            setRuler = { updated ->
                onRulerChange(updated)
                renderer.onSceneChanged()
            },
            invalidate = renderer::onInkChanged,
            onHover = renderer::onHover,
            onMultiFingerTap = onMultiFingerTap,
            onDoubleTap = {
                viewportState.apply(currentLayout) { current ->
                    com.example.noteapp.core.canvas.CanvasNavigation.resetZoom(
                        current,
                        currentLayout,
                        viewportState.widthPx,
                        viewportState.heightPx,
                    )
                }
                renderer.onSceneChanged()
            },
            onStylusCommand = onStylusCommand,
            onGestureActive = { currentGestureActive(it) },
            text = text,
            onPullPastEnd = onPullPastEnd,
            pullPastEndThresholdPx = pullPastEndThresholdPx,
        )
    }

    renderer.activePageOf = { handler.activePageId }

    // Everything the renderer draws from, handed over after each composition - and again when the
    // surface is measured, which must use what is current then and not what it was created with.
    val showScene by rememberUpdatedState {
        renderer.update(
            layout = layout,
            ruler = ruler,
            accentColor = accent,
            backgroundColor = canvasBackground,
            simplifyDistantInk = settings.simplifyDistantInk,
            colorsOf = { page ->
                page.background.resolveColors(
                    darkTheme = isDark,
                    invertPaperPreference = settings.invertPaperInDarkTheme,
                )
            },
            text = text?.layerState(
                // Always shown on this path; the Compose path blinks it.
                caretVisible = true,
                selectionColor = com.example.noteapp.core.doc.ArgbColor(selectionColor.toArgb()),
            ),
        )
    }

    // Everything that can change under the renderer and the handler, pushed each composition.
    SideEffect {
        handler.layout = layout
        handler.ruler = ruler
        handler.gestures = settings.gestures
        controller.session.ruler = ruler
        controller.session.shapeSnapHoldMillis =
            if (settings.shapeSnapEnabled) settings.shapeSnapHoldMillis else 0L
        controller.session.shapeAdjust = settings.shapeAdjust
        selection.coverage = settings.selectionCoverage
        // The paper first: a change of it lays the text out afresh, and set after the sync it left a
        // note just opened with no typed text until something else redrew it.
        text?.controller?.setDarkPaper(isDark && settings.invertPaperInDarkTheme)
        text?.sync()
        showScene()
    }

    // Taking these as parameters is what makes a keystroke, or an edit in another pane, compose this
    // again; the SideEffect above then has the page redrawn. Read here so that dropping one from the
    // signature breaks the build rather than the drawing.
    @Suppress("UNUSED_EXPRESSION")
    textRevision
    @Suppress("UNUSED_EXPRESSION")
    documentRevision

    // The view is also moved from outside: the zoom bar, a tap in the page sidebar, jump to content.
    OnInkPictures(controller.pictures, renderer::onSceneChanged)
    LaunchedEffect(renderer) {
        snapshotFlow { viewportState.viewport }.collect { renderer.onSceneChanged() }
    }

    // Reported from an effect rather than from the factory: the callback writes view-model state,
    // and writing state while composing is how recomposition loops start.
    LaunchedEffect(failure) { failure?.let(onUnavailable) }

    if (failure != null) return

    // Safety net. The failure this guards against is the one that actually happened: a surface
    // that is created without complaint and is then never asked to draw, leaving a page that takes no
    // ink until the pen lifts. A path that cannot be tested here must at least not fail silently.
    LaunchedEffect(renderer) {
        delay(SILENT_FAILURE_TIMEOUT_MILLIS)
        if (!renderer.isSurfaceReady) {
            failure = IllegalStateException("the low-latency surface was created but never drew")
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            runCatching {
                val host = CanvasHostLayout(context, renderer)
                val surface = LowLatencyCanvasView(context)
                surface.setRenderCallback(renderer)
                // Explicit match-parent: the view has no intrinsic size, and wrap_content would
                // collapse it to nothing.
                host.addView(
                    surface,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                host.ink = surface
                renderer.attach(host)

                host.onMotion = { event ->
                    // A pen reports several times a frame, and Android saves the reports up for
                    // the start of the next one. Ink drawn straight to the screen has no frame to
                    // wait for, so they are asked for as they come. (The ordinary surface draws
                    // once a frame whatever it is told, and has nothing to gain from this.)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        host.requestUnbufferedDispatch(event)
                    }
                    val handled = handler.handle(event)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        // One line per gesture, which is what distinguishes "no events arrive"
                        // from "events arrive and are rejected" - the two shapes of a pen that
                        // appears to do nothing.
                        Log.d(
                            LOG_TAG,
                            "pointer down: tool=${event.getToolType(0)} handled=$handled",
                        )
                    }
                    handled
                }
                host.onSized = { widthPx, heightPx ->
                    viewportState.onSized(IntSize(widthPx, heightPx), currentLayout)
                    showScene()
                }
                host
            }.getOrElse { error ->
                failure = error
                // A plain layout, so Compose has something to place while the caller switches.
                FrameLayout(context)
            }
        },
        onRelease = { renderer.release() },
    )
}

/** How long to wait for the first scene draw before giving up on this path. */
private const val SILENT_FAILURE_TIMEOUT_MILLIS = 1_500L

/** Filter logcat on this to see how far the low-latency path got: `adb logcat -s NoteAppInk`. */
private const val LOG_TAG = "NoteAppInk"

/** What the renderer asks of the screen: see "Two layers" on [LowLatencyCanvasSurface]. */
internal interface CanvasLayers {
    /** The page has changed. Asking often costs nothing: it is drawn once a frame at most. */
    fun redrawPage()

    /** There are new samples of the stroke under the pen. */
    fun drawLiveInk()

    /** The stroke under the pen is finished: its ink goes once the page that has it is on the screen. */
    fun finishLiveInk()

    /** The ink under the pen is wrong - it became a shape, or was given up. It goes now. */
    fun clearLiveInk()
}

/**
 * Draws the page, holds the low-latency surface over it, takes its input, and reports its size.
 *
 * [LowLatencyCanvasView] is final, so the events are intercepted by the parent instead of being
 * handled in a subclass. All three motion paths are taken: touch for drawing, hover for the pen
 * cursor, and generic motion for the barrel button, which arrives while hovering rather than
 * touching.
 */
private class CanvasHostLayout(
    context: Context,
    private val renderer: LowLatencyCanvasRenderer,
) : FrameLayout(context), CanvasLayers {

    var onMotion: ((MotionEvent) -> Boolean)? = null
    var onSized: ((widthPx: Int, heightPx: Int) -> Unit)? = null
    var ink: LowLatencyCanvasView? = null

    /** Set from the end of a stroke until its ink is taken out of the front buffer. */
    private var finished: Any? = null

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(0, 0, width, height)
        renderer.drawPage(canvas, width, height)
        canvas.restore()
    }

    override fun redrawPage() = invalidate()

    override fun drawLiveInk() {
        // The pen is back before the last stroke's ink was taken out.
        if (finished != null) clearLiveInk()
        ink?.renderFrontBufferedLayer()
    }

    override fun finishLiveInk() {
        // Taken out at once, the ink would be gone for the frame or two the page needs to arrive.
        val stroke = Any()
        finished = stroke
        if (!isHardwareAccelerated) return clearLiveInk()
        viewTreeObserver.registerFrameCommitCallback {
            post { postOnAnimation { if (finished === stroke) clearLiveInk() } }
        }
        invalidate()
    }

    override fun clearLiveInk() {
        finished = null
        ink?.clear()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        onSized?.invoke(width, height)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean =
        onMotion?.invoke(event) ?: super.onTouchEvent(event)

    // Hover and generic motion are dispatched to children before the parent is asked, and the
    // surface is a ViewGroup that may swallow them. Taken here first so the pen cursor and the
    // barrel button work the same way they do on the Compose path.
    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        onMotion?.invoke(event) ?: super.dispatchHoverEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        onMotion?.invoke(event) ?: super.dispatchGenericMotionEvent(event)
}

/**
 * What the render thread draws of the stroke under the pen.
 *
 * Handed over whole. The session goes on being changed by the UI thread while the render thread
 * draws, and a sample list caught in the middle of growing would put a line to the page's corner
 * into a buffer that cannot be un-drawn.
 */
private class LiveStroke(
    val key: Any,
    val pageId: ObjectId,
    val points: StrokePoints,
    val brush: BrushSpec,
    /** The shape it has settled into while the pen was held still, or null. */
    val shape: Any?,
    /** Where the page is, so that every part of a stroke is drawn in the same place. */
    val place: Place,
    val progress: Progress,
) {
    data class Place(val page: Viewport, val clip: Rect?)

    /**
     * The last sample already in the buffer.
     *
     * An object of its own for each stroke, and for each time the buffer is started afresh, so
     * that a draw still under way for what went before cannot mark samples of this one as drawn.
     */
    class Progress {
        @Volatile
        var drawnUpTo = -1
    }
}

/**
 * Draws the page and the stroke under the pen.
 *
 * Everything here belongs to the UI thread but [onRedrawRequested] and [onDrawFrontBufferedLayer],
 * which the surface calls on its own. Those two read [live] and nothing else.
 */
internal class LowLatencyCanvasRenderer(
    private val controller: InkController,
    private val selection: SelectionSession,
) : LowLatencyCanvasView.Callback {

    /**
     * The page the gesture in flight is on, asked for when it is needed.
     *
     * It used to be handed over with each composition, and putting the pen down does not compose
     * anything: the first stroke on a page was drawn into no page at all, and so not until it ended.
     */
    var activePageOf: () -> ObjectId? = { null }

    private val activePageId: ObjectId? get() = activePageOf()

    private var layout: CanvasLayout = CanvasLayout.of(
        mode = com.example.noteapp.core.doc.CanvasMode.PAGED,
        pages = emptyList(),
    )
    /** Asked for when drawing: a pan or a zoom does not compose anything either. */
    var viewportOf: () -> Viewport? = { null }
    private var ruler: RulerState = RulerState()
    private var accent: Int = 0
    private var background: Int = 0
    private var simplify: Boolean = true
    private var text: TextLayerState? = null
    private var colorsOf: (PlacedPage) -> ResolvedBackgroundColors = {
        it.background.resolveColors(darkTheme = false)
    }

    private var layers: CanvasLayers? = null

    private val painter = AndroidInkPainter()
    private val paintTarget = CanvasPaintTarget()
    private val pagePaints = painter.paints
    private val livePaints = InkPaints()
    private val fillPaint = pagePaints.fill
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }

    /** Whether the surface has ever asked for its content. Written on its thread, read on the UI's. */
    @Volatile
    var isSurfaceReady: Boolean = false
        private set

    /** The stroke under the pen, as the UI thread last left it. See [LiveStroke]. */
    @Volatile
    private var live: LiveStroke? = null

    @Volatile
    private var loggedFirstFrontBufferDraw = false

    private var hoverX = 0f
    private var hoverY = 0f
    private var hoverVisible = false

    fun attach(layers: CanvasLayers) {
        this.layers = layers
        Log.d(LOG_TAG, "low-latency canvas created")
    }

    fun release() {
        layers = null
        painter.paths.clear()
    }

    fun update(
        layout: CanvasLayout,
        ruler: RulerState,
        accentColor: Color,
        backgroundColor: Color,
        simplifyDistantInk: Boolean,
        colorsOf: (PlacedPage) -> ResolvedBackgroundColors,
        text: TextLayerState?,
    ) {
        this.text = text
        this.layout = layout
        this.ruler = ruler
        this.accent = accentColor.toArgb()
        this.background = backgroundColor.toArgb()
        this.simplify = simplifyDistantInk
        this.colorsOf = colorsOf
        onSceneChanged()
    }

    /**
     * The typed-text layer of one page, on a bare `android.graphics.Canvas`.
     *
     * Called inside the page's own transform, so everything here is in page points. The layout
     * itself is shared with the Compose path - this walks the same [TextLayout] objects - so the
     * two surfaces cannot disagree about where a line goes.
     */
    private fun drawTextLayerOn(
        canvas: Canvas,
        page: PlacedPage,
        state: TextLayerState,
        pageVisible: com.example.noteapp.core.doc.RectPt,
        pxPerPoint: Float = 1f,
        /** Draws the ink that was sent to the back, where its turn comes. */
        drawInk: (List<LoadedStroke>) -> Unit = {},
    ) {
        val stacked = controller.cache.stackedInk(page.id)
        val frames = state.cache.framesOn(page.id)
        val tableById = state.cache.tablesOn(page.id).associateBy { it.id }
        val boxById = frames.filter { it.kind == com.example.noteapp.ui.note.text.TextFrameKind.BOX }.associateBy { it.id }
        val pictureById = state.images?.imagesOn(page.id).orEmpty().associateBy { it.id }
        val pdfById = state.pdf?.placedOn(page.id).orEmpty().associateBy { it.id }
        val recordingById = state.recordings?.recordingsOn(page.id).orEmpty().associateBy { it.id }
        val graphById = state.graphs?.graphsOn(page.id).orEmpty().associateBy { it.id }
        val order = state.floatingOrder(page.id)
        val ordered = order.filter { it in tableById || it in boxById || it in pictureById || it in pdfById || it in recordingById || it in graphById || it in stacked.over } +
            (tableById.keys + boxById.keys + pictureById.keys + pdfById.keys + recordingById.keys + graphById.keys).filterNot { it in order.toSet() }

        if (stacked.lowest.isNotEmpty()) drawInk(stacked.lowest)
        // The page's own text first, then everything that floats in its one stacking order - the
        // same order the Compose surface draws, so the two cannot disagree about what is in front.
        for (frame in frames) {
            if (frame.kind != com.example.noteapp.ui.note.text.TextFrameKind.BODY) continue
            if (!frame.outer.intersects(pageVisible)) continue
            drawFrameOn(canvas, frame, state, pageVisible)
        }
        val moving = selection.takeIf { it.pageId == page.id && !it.pendingTransform.isIdentity }?.movingObjects.orEmpty()
        for (id in ordered) {
            val by = if (id in moving) selection.pendingTransform else null
            if (by != null) { canvas.save(); canvas.translate(by.tx, by.ty) }
            // What is dragged is grouped with the ink and drawn where it is by now.
            val pageVisible = if (by == null) pageVisible else pageVisible.movedBy(-by.tx, -by.ty)
            tableById[id]?.let { table -> if (table.bounds.intersects(pageVisible)) drawTableOn(canvas, table, state) }
            boxById[id]?.let { frame -> if (frame.outer.intersects(pageVisible)) drawFrameOn(canvas, frame, state, pageVisible) }
            pictureById[id]?.let { picture -> state.images?.drawOne(canvas, picture, pageVisible, pxPerPoint) }
            pdfById[id]?.let { placed -> state.pdf?.drawPlaced(canvas, placed, pxPerPoint, pageVisible) }
            recordingById[id]?.let { recording -> state.recordings?.drawOne(canvas, recording, pageVisible) }
            graphById[id]?.let { graph -> state.graphs?.drawOne(canvas, graph, pageVisible) }
            if (by != null) canvas.restore()
            stacked.over[id]?.let(drawInk)
        }
    }

    private fun drawTableOn(
        canvas: Canvas,
        table: com.example.noteapp.ui.note.text.PlacedTable,
        state: TextLayerState,
    ) {
        val spec = table.spec
        for (cell in table.cells) {
            val fill = cell.style.fill
                ?: spec.headerFill?.takeIf { spec.headerRow && cell.position.row == 0 }
            if (fill != null) {
                fillPaint.color = fill.packed
                canvas.drawRect(
                    cell.frame.outer.left,
                    cell.frame.outer.top,
                    cell.frame.outer.right,
                    cell.frame.outer.bottom,
                    fillPaint,
                )
            }
        }
        if (spec.borderWidthPoints > 0f) {
            linePaint.color = spec.borderColor.packed
            linePaint.strokeWidth = spec.borderWidthPoints
            for (cell in table.cells) {
                canvas.drawRect(
                    cell.frame.outer.left,
                    cell.frame.outer.top,
                    cell.frame.outer.right,
                    cell.frame.outer.bottom,
                    linePaint,
                )
            }
            linePaint.strokeWidth = 2f
        }
        for (cell in table.cells) {
            drawFrameOn(canvas, cell.frame, state, table.bounds)
        }
    }

    private fun drawFrameOn(
        canvas: Canvas,
        frame: com.example.noteapp.ui.note.text.PlacedTextFrame,
        state: TextLayerState,
        pageVisible: com.example.noteapp.core.doc.RectPt,
    ) {
        frame.spec.fill?.let { fill ->
            // The note itself, before the early return below: an empty sticky is still a square.
            fillPaint.color = 0x2E000000
            canvas.drawRect(
                frame.outer.left + 2f, frame.outer.top + 3f,
                frame.outer.right + 2f, frame.outer.bottom + 3f, fillPaint,
            )
            fillPaint.color = fill.packed
            canvas.drawRect(
                frame.outer.left, frame.outer.top, frame.outer.right, frame.outer.bottom, fillPaint,
            )
        }
        if (frame.layout.isEmpty) return
        val isActive = frame.id == state.activeFrame?.id &&
            frame.container == state.activeFrame.container
        val selection = if (isActive) {
            state.selection?.let { range ->
                frame.fromContainerPosition(range.start)?.let { start ->
                    frame.fromContainerPosition(range.end)?.let { end ->
                        com.example.noteapp.core.text.TextRange(start, end)
                    }
                }
            }
        } else {
            null
        }
        val caret = if (isActive && state.caretVisible && state.selection?.isEmpty == true) {
            frame.fromContainerPosition(state.selection.focus)
                ?.let { frame.layout.caretRect(it) }
        } else {
            null
        }
        canvas.drawTextFrame(
            layout = frame.layout,
            metrics = state.metrics,
            originX = frame.textOriginX,
            originY = frame.textOriginY,
            visible = com.example.noteapp.core.doc.RectPt(
                pageVisible.left - frame.textOriginX,
                pageVisible.top - frame.textOriginY,
                pageVisible.right - frame.textOriginX,
                pageVisible.bottom - frame.textOriginY,
            ),
            selection = selection,
            selectionColor = state.selectionColor,
            caret = caret,
            caretColor = frame.ink,
            fillPaint = fillPaint,
        )
    }

    /** Something in the page changed - or it moved, and the ink under the pen has to move with it. */
    fun onSceneChanged() {
        live?.let { stroke -> if (placeOf(stroke.pageId) != stroke.place) onInkChanged() }
        layers?.redrawPage()
    }

    /** The ring that shows where the pen is hovering, and how thick it writes. */
    fun onHover(canvasX: Float, canvasY: Float, visible: Boolean) {
        hoverX = canvasX
        hoverY = canvasY
        hoverVisible = visible
        layers?.redrawPage()
    }

    /**
     * Something about the ink changed.
     *
     * Drawing adds to the front buffer, which is the cheap path. Everything else - erasing,
     * committing, selecting, dragging a selection - is a change to the page.
     */
    fun onInkChanged() {
        val session = controller.session
        val points = session.liveStroke
        val brush = session.liveBrush
        val key = session.liveStrokeKey
        val pageId = activePageId
        val place = pageId?.let(::placeOf)

        if (session.liveStrokeIsRedrawn) {
            // It changes all over with every sample, and what is in the front buffer cannot be
            // drawn over. So the page draws it, and the buffer's copy goes once the page has it.
            if (live != null) {
                live = null
                layers?.finishLiveInk()
            }
            layers?.redrawPage()
            return
        }

        if (points != null && brush != null && key != null && place != null) {
            val shape = session.snappedShape
            val previous = live
            val same = previous?.takeIf { it.key === key && it.shape === shape && it.place == place }
            if (same == null) {
                // What is in the buffer is another stroke, or this one before it became a shape.
                if (previous != null) layers?.clearLiveInk()
                loggedFirstFrontBufferDraw = false
                // The hover ring goes when a stroke starts.
                layers?.redrawPage()
            }
            live = LiveStroke(key, pageId, points, brush, shape, place, same?.progress ?: LiveStroke.Progress())
            layers?.drawLiveInk()
            return
        }

        if (live != null) {
            live = null
            layers?.finishLiveInk()
        }
        layers?.redrawPage()
    }

    private fun placeOf(pageId: ObjectId): LiveStroke.Place? {
        val viewport = viewportOf() ?: return null
        val page = layout.page(pageId) ?: return null
        val clip = layout.inkClip(page)?.let(viewport::toScreenRect)
        return LiveStroke.Place(page.viewportIn(viewport), clip?.let { Rect(it.left, it.top, it.right, it.bottom) })
    }

    // ----------------------------------------------------------------- the page

    /** Draws everything but the stroke under the pen. */
    fun drawPage(canvas: Canvas, width: Int, height: Int) = pictureFrame(text) { paintPage(canvas, width, height) }

    private fun paintPage(canvas: Canvas, width: Int, height: Int) {
        val current = viewportOf() ?: return canvas.drawColor(background)
        canvas.drawColor(background)

        val session = controller.session
        val visible = current.visiblePageRect(width.toFloat(), height.toFloat())

        val pages = layout.visiblePages(visible)
        val pictures = controller.pictures
        val plans = pictures?.plan(
            pages, layout, current, width.toFloat(), height.toFloat(), controller, activePageId, selection, simplify,
        ).orEmpty()

        for (page in pages) {
            val colors = colorsOf(page)
            PagePainter.paint(
                target = paintTarget.on(canvas),
                background = page.background,
                colors = colors,
                frame = page.frameIn(current, width.toFloat(), height.toFloat()),
            )

            val pageViewport = page.viewportIn(current)
            val pageVisible = page.visibleRectIn(current, width.toFloat(), height.toFloat())
            canvas.save()
            // Ink is held to the paper, exactly as on the Compose surface: the stored samples are
            // untouched, the drawing stops at the edge of the sheet. See CanvasLayout.inkClip.
            clipToPaper(canvas, page, current)
            fun toPagePoints() {
                canvas.save()
                canvas.translate(pageViewport.offsetXPx, pageViewport.offsetYPx)
                canvas.scale(pageViewport.scale, pageViewport.scale)
            }
            toPagePoints()
            val dragged = if (page.id == selection.pageId && !selection.pendingTransform.isIdentity) selection.movingStrokes else emptySet()

            val hidden = controller.hiddenStrokes
            fun drawInk(strokes: List<LoadedStroke>, mix: HighlightMix? = null) {
                for (stroke in strokes) {
                    // Written later in the recording than the point being listened to.
                    if (stroke.id in hidden) continue
                    if (stroke.id in dragged) continue
                    if (!stroke.bounds.intersects(pageVisible)) continue
                    if (page.id == activePageId && session.isPendingErased(stroke.id)) continue

                    val preview = if (page.id == activePageId) session.previewOf(stroke.id) else null
                    if (preview != null) {
                        // Partially erased: draw what will survive, so the cut is visible before
                        // release.
                        for (fragment in preview) {
                            for (band in AndroidInkPathCache.buildBandsInProgress(fragment, stroke.brush, pageViewport.scale)) {
                                pagePaints.fill(canvas, band, stroke.brush, pageViewport.scale, mix)
                            }
                        }
                        continue
                    }
                    drawStroke(canvas, stroke, pageViewport.scale, mix)
                }
            }

            // Typed text, inside the page's transform, and under the ink rather than over
            // it: handwriting across typed text has to stay visible. See CanvasPainter.
            text?.pdf?.let { pdf ->
                page.size?.let { size ->
                    pdf.draw(canvas, page.id, size.widthPoints, size.heightPoints, pageViewport.scale, pageVisible)
                }
            }
            val typed = text
            if (typed == null) {
                if (!controller.cache.stackedInk(page.id).isEmpty) drawInk(controller.cache.strokesInDrawOrder(page.id).filter { it.isStacked })
            } else {
                drawTextLayerOn(canvas, page, typed, pageVisible, pageViewport.scale) { drawInk(it) }
            }

            controller.pageShown(page.id)
            // What the page draws of the stroke under the pen, and not the front buffer.
            val liveBrush = session.liveBrush?.takeIf { page.id == activePageId && session.liveStrokeIsRedrawn }
            fun drawLive(brush: BrushSpec, mix: HighlightMix? = null) {
                val points = session.liveStroke ?: return
                for (band in AndroidInkPathCache.buildBandsInProgress(points, brush, pageViewport.scale)) pagePaints.fill(canvas, band, brush, pageViewport.scale, mix)
            }
            val highlights = controller.cache.highlightsOn(page.id)
            val liveHighlight = liveBrush?.takeIf { it.drawsBeneathInk }
            if (highlights.isNotEmpty() || liveHighlight != null) {
                val ground = highlightGroundOf(page.id, colors.paper, typed?.highlightable)
                fun drawOn(mix: HighlightMix) {
                    drawInk(highlights, mix)
                    liveHighlight?.let { drawLive(it, mix) }
                }
                val elsewhere = ground.elsewhere?.asAndroidPath()
                canvas.save()
                if (elsewhere != null) canvas.clipOutPath(elsewhere)
                drawOn(ground.mix)
                canvas.restore()
                if (elsewhere != null) {
                    canvas.save()
                    canvas.clipPath(elsewhere)
                    drawOn(ground.mix.opposite)
                    canvas.restore()
                }
            }

            val all = controller.cache.inkOverHighlights(page.id)
            val plan = plans[page.id]
            if (plan != null) {
                // The pictures are placed in the screen's pixels, their strokes in the page's points.
                canvas.restore()
                pictures!!.draw(canvas, plan, pageViewport) { strokes ->
                    toPagePoints()
                    for (stroke in strokes) {
                        if (stroke.bounds.intersects(pageVisible)) painter.draw(canvas, stroke, pageViewport.scale, simplify)
                    }
                    canvas.restore()
                }
                toPagePoints()
            }
            drawInk(if (plan == null) all else controller.drawnApart(all))

            if (liveHighlight == null) liveBrush?.let { drawLive(it) }

            canvas.restore()
            canvas.restore()

            if (page.id == activePageId) {
                session.liveEraser?.let { eraser ->
                    linePaint.color = colors.line.packed
                    val last = eraser.size - 1
                    canvas.drawCircle(
                        pageViewport.toScreenX(eraser.x[last]),
                        pageViewport.toScreenY(eraser.y[last]),
                        eraser.radiusPoints * pageViewport.scale,
                        linePaint,
                    )
                }
                session.liveEraseLoop?.let { drawLoop(canvas, it, pageViewport, ERASE_LOOP_COLOR.toArgb()) }
            }
        }

        drawDragged(canvas, current)
        drawOverlays(canvas, current)
        drawHover(canvas, current)
    }

    /**
     * The selection under a drag, through the transform that has not been written yet. Over all pages
     * and not held to the paper: see [com.example.noteapp.ui.note.ink.drawDraggedInk].
     */
    private fun drawDragged(canvas: Canvas, current: Viewport) {
        val pending = selection.pendingTransform
        if (pending.isIdentity) return
        val page = selection.pageId?.let(layout::page) ?: return
        val viewport = page.viewportIn(current)
        canvas.save()
        canvas.translate(viewport.offsetXPx, viewport.offsetYPx)
        canvas.scale(viewport.scale, viewport.scale)
        canvas.concat(pending.toAndroidMatrix())
        for (stroke in controller.cache.strokesInDrawOrder(page.id)) {
            if (stroke.id in selection.movingStrokes) drawStroke(canvas, stroke, viewport.scale)
        }
        canvas.restore()
    }

    // ------------------------------------------------- the front buffer, on its own thread

    /** The buffer is new, or the app is back at the front. It is see-through but for the live ink. */
    override fun onRedrawRequested(canvas: Canvas, width: Int, height: Int) {
        canvas.drawColor(android.graphics.Color.TRANSPARENT, BlendMode.CLEAR)
        live?.progress?.drawnUpTo = -1
        if (!isSurfaceReady) {
            isSurfaceReady = true
            Log.d(LOG_TAG, "surface ready, ${width}x$height px")
        }
    }

    override fun onDrawFrontBufferedLayer(canvas: Canvas, width: Int, height: Int) {
        val stroke = live ?: return
        val points = stroke.points
        val brush = stroke.brush
        val drawnUpTo = stroke.progress.drawnUpTo

        // Only geometry that will never move again may go into a buffer that cannot be un-drawn.
        // A shape is finished when it appears.
        val settled = if (stroke.shape != null) points.size - 1 else StrokeSmoother.settledIndex(points.size, brush)
        if (settled <= drawnUpTo) return

        val render = StrokeSmoother.toRenderStroke(points, brush)
        if (render.isEmpty) return

        // Start one sample back so consecutive segments meet rather than leaving a gap.
        val from = drawnUpTo.coerceAtLeast(0)
        val to = settled.coerceAtMost(render.size - 1)
        if (to <= from) return
        val segment = render.slice(from, to)
        if (segment.isEmpty) return

        val pageViewport = stroke.place.page
        canvas.save()
        // The same clip as the page. Without it the stroke under the pen would run off the
        // paper in the front buffer and then be cut back when the gesture ended, which reads as
        // the app having eaten part of the line.
        stroke.place.clip?.let { canvas.clipRect(it.left, it.top, it.right, it.bottom) }
        canvas.translate(pageViewport.offsetXPx, pageViewport.offsetYPx)
        canvas.scale(pageViewport.scale, pageViewport.scale)
        // From the already-smoothed slice: re-smoothing it would shift the segment so it no
        // longer met the geometry already in the buffer.
        // Where the slice meets the ink already in the buffer, a round join covers the notch two
        // butt ends leave at a sharp turn - but it overlaps that ink by half a nib, which is
        // invisible for opaque ink and a darker spot for a pencil or a highlighter. So an opaque
        // brush gets the join and a translucent one keeps the exact abutment it has always had;
        // the corner the latter can still notch is made good when the stroke commits. The far end
        // is not the end of the stroke, unless it is a shape: the tip is capped by the page on lift.
        val overlapIsInvisible = brush.opacity >= 1f && !brush.pen.modulatesOpacityWithPressure
        val isThin = LevelOfDetail.detailInProgress(points, brush, pageViewport.scale) == LevelOfDetail.Detail.HAIRLINE
        val bands = if (isThin) {
            // Finished ink is a line of the samples as they came, so this is too.
            AndroidInkPathCache.buildBandsInProgress(StrokePoints(points.x.copyOfRange(from, to + 1), points.y.copyOfRange(from, to + 1)), brush, pageViewport.scale)
        } else {
            AndroidInkPathCache.buildBandsFromRender(
                render = segment,
                brush = brush,
                startsTheStroke = from == 0 || overlapIsInvisible,
                endsTheStroke = stroke.shape != null,
                distanceBefore = if (brush.line == null) 0f else LineDasher.distanceTo(render, from),
                isLast = stroke.shape != null,
            )
        }
        for (band in bands) {
            livePaints.fill(canvas, band, brush, pageViewport.scale)
        }
        canvas.restore()

        stroke.progress.drawnUpTo = to
        if (!loggedFirstFrontBufferDraw) {
            loggedFirstFrontBufferDraw = true
            Log.d(LOG_TAG, "front buffer took samples $from..$to of ${render.size}")
        }
    }

    /**
     * Narrows [canvas] to the paper of [page], where that page has an edge.
     *
     * In screen space, before the page's own transform, so it is one rectangle rather than
     * something every path has to carry.
     */
    private fun clipToPaper(canvas: Canvas, page: PlacedPage, viewport: Viewport) {
        val clip = layout.inkClip(page) ?: return
        val screen = viewport.toScreenRect(clip)
        canvas.clipRect(screen.left, screen.top, screen.right, screen.bottom)
    }

    private fun drawStroke(canvas: Canvas, stroke: LoadedStroke, scale: Float, mix: HighlightMix? = null) =
        painter.draw(canvas, stroke, scale, simplify, lifted = controller.session.tapes.isLifted(stroke.id), mix = mix)

    /**
     * Selection and ruler chrome.
     *
     * A second, smaller implementation of what [drawSelectionOverlay] and [drawRuler] do in
     * Compose. The duplication is deliberately shallow: *where* everything goes comes from shared
     * code - the selection's bounds, its handle positions, the ruler's endpoints - so the two
     * surfaces cannot disagree about geometry, only about how a dashed line looks.
     */
    private fun drawOverlays(canvas: Canvas, current: Viewport) {
        // The selection's positions are its page's own, so they are drawn through that page.
        selection.pageId?.let(layout::page)?.let { drawSelection(canvas, it.viewportIn(current)) }

        if (ruler.visible) {
            val start = ruler.startPoint
            val end = ruler.endPoint
            linePaint.color = accent
            linePaint.strokeWidth = if (ruler.isOnDetent()) 3f else 1.8f
            canvas.drawLine(
                current.toScreenX(start.x),
                current.toScreenY(start.y),
                current.toScreenX(end.x),
                current.toScreenY(end.y),
                linePaint,
            )
            linePaint.strokeWidth = 2f
        }
    }

    private fun drawLoop(canvas: Canvas, lasso: com.example.noteapp.core.ink.LassoPath, on: Viewport, color: Int) {
        if (lasso.size < 2) return
        dashPaint.color = color
        val path = android.graphics.Path()
        path.moveTo(on.toScreenX(lasso.x[0]), on.toScreenY(lasso.y[0]))
        for (index in 1 until lasso.size) path.lineTo(on.toScreenX(lasso.x[index]), on.toScreenY(lasso.y[index]))
        // A line that is no loop is not joined up, so that it looks like what it will do.
        if (!lasso.isLine) path.close()
        canvas.drawPath(path, dashPaint)
    }

    private fun drawSelection(canvas: Canvas, current: Viewport) {
        selection.liveLasso?.let { drawLoop(canvas, it, current, accent) }

        selection.bounds()?.let { bounds ->
            val screen = current.toScreenRect(bounds)
            dashPaint.color = accent
            canvas.drawRect(screen.left, screen.top, screen.right, screen.bottom, dashPaint)
            linePaint.color = accent
            for (corner in listOf(
                screen.left to screen.top,
                screen.right to screen.top,
                screen.right to screen.bottom,
                screen.left to screen.bottom,
            )) {
                canvas.drawCircle(corner.first, corner.second, HANDLE_RADIUS_PX, linePaint)
            }
            selection.rotateHandlePosition()?.let { (x, y) ->
                canvas.drawCircle(
                    current.toScreenX(x),
                    current.toScreenY(y),
                    HANDLE_RADIUS_PX,
                    linePaint,
                )
            }
        }
    }

    private fun drawHover(canvas: Canvas, current: Viewport) {
        if (!hoverVisible || controller.session.isActive) return
        val brush = (controller.tool as? Tool.Pen)?.brush ?: return
        val page = layout.pageForInput(hoverX, hoverY) ?: return
        linePaint.color = colorsOf(page).line.packed
        canvas.drawCircle(
            current.toScreenX(hoverX),
            current.toScreenY(hoverY),
            (brush.sizePoints * 0.5f * current.scale).coerceAtLeast(2f),
            linePaint,
        )
    }

    private companion object {
        const val HANDLE_RADIUS_PX = 11f
    }
}

/** The same affine transform, for `android.graphics`. */
private fun com.example.noteapp.core.doc.StrokeTransform.toAndroidMatrix(): android.graphics.Matrix {
    val matrix = android.graphics.Matrix()
    matrix.setValues(
        floatArrayOf(
            a, c, tx,
            b, d, ty,
            0f, 0f, 1f,
        ),
    )
    return matrix
}
