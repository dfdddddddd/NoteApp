package com.example.noteapp.ui.note.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.toArgb
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.canvas.ScrollPastEnd
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.StrokePredictor
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.platform.Features
import com.example.noteapp.ui.note.ink.CanvasPaintTarget
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.ink.LiveInkBands
import com.example.noteapp.ui.note.ink.canvasEvents
import com.example.noteapp.ui.note.ink.highlightGroundOf
import com.example.noteapp.ui.note.text.NoteTextBinding
import com.example.noteapp.ui.theme.LocalIsDarkTheme

/**
 * The whole note on one pannable, zoomable canvas, drawn through Compose.
 *
 * ## Why this replaced a scrolling list of pages
 *
 * Milestone 2 drew each page as an item in a `LazyColumn`, each fitted to the width. A list item
 * has no transform to zoom, and an infinite canvas has no list to be a row of - so pinch zoom, the
 * two infinite modes and everything that depends on them were impossible to add to that shape. All
 * three modes now resolve to pages placed in one coordinate space by [CanvasLayout], with one
 * [com.example.noteapp.core.ink.Viewport] mapping it to the screen.
 *
 * It also removes a whole class of bug. The page list used to fight the pen for the gesture -
 * a vertical stroke read as a scroll, cancelled, and the half-drawn line vanished. There is no
 * scroll container here to fight: panning *is* the canvas's own gesture.
 *
 * ## Why invalidation is a counter
 *
 * Pointer samples arrive in batches every few milliseconds and mutate
 * [com.example.noteapp.core.ink.InkSession], which is a plain object rather than observable state -
 * deliberately, because routing them through recomposition would put the slowest machinery in the
 * app on its most latency-sensitive path. Reading the counter inside the draw block is the one bit
 * of state Compose needs to repaint when a sample arrives.
 *
 * ## Why there are three layers
 *
 * The note, the stroke under the pen, and the selection and ruler over both. Each has a graphics
 * layer of its own, so that repainting one does not draw the others again, and [CanvasRepaint]
 * makes a pen sample repaint only the stroke. The note's layer is also kept as a finished picture
 * (`Offscreen`): without that the commands would not be recorded again, but the graphics chip would
 * still fill every stroke on the page anew for each frame.
 */
@Composable
fun CanvasSurface(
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
    /** The typed-text layer, or null for a note with no text objects. */
    text: NoteTextBinding? = null,
    /** Bumped on every change to the text, which is what lets a keystroke repaint. See [NoteCanvas]. */
    textRevision: Int = 0,
    /**
     * The document's revision, so a change made somewhere else repaints this surface.
     *
     * The same note can be open in two panes, and a stroke drawn in one leaves the other's page
     * list and layout identical - so nothing the draw lambda captures would change and the
     * memoised lambda would never be invalidated. See [NoteCanvas].
     */
    documentRevision: Int = 0,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val accent = MaterialTheme.colorScheme.primary
    val canvasBackground = MaterialTheme.colorScheme.surfaceVariant
    // A translucent accent, so the glyphs stay readable through the highlight.
    val selectionColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
    val repaint = remember(controller) {
        // An eraser is drawn by the note's layer, which shows what it has taken; only a pen
        // stroke has something of its own to draw.
        CanvasRepaint { controller.session.liveBrush != null }
    }
    val liveBands = remember(controller) { LiveInkBands() }
    var paintedPictures by remember { mutableStateOf(0) }
    OnInkPictures(controller.pictures) { paintedPictures += 1 }
    var hover by remember { mutableStateOf<Offset?>(null) }
    val paper = remember { CanvasPaintTarget() }
    val colorsOf = { page: PlacedPage ->
        page.background.resolveColors(darkTheme = isDark, invertPaperPreference = settings.invertPaperInDarkTheme)
    }

    // The gesture machinery reads the ruler and the snap delay when a stroke begins, so they are
    // pushed onto the session rather than passed through every call.
    SideEffect {
        controller.session.ruler = ruler
        controller.session.shapeSnapHoldMillis =
            if (settings.shapeSnapEnabled) settings.shapeSnapHoldMillis else 0L
        controller.session.shapeAdjust = settings.shapeAdjust
        selection.coverage = settings.selectionCoverage
        // Unstyled text is light on dark paper. Before the sync, because this lays the text out
        // afresh. See NoteTextController.setDarkPaper.
        text?.controller?.setDarkPaper(isDark && settings.invertPaperInDarkTheme)
        // The text layer's layout depends on the page rectangles, so it is brought up to date
        // after the layout is known and before anything draws. Cheap on an unchanged note.
        text?.sync()
    }

    // The caret blinks only while a frame is being edited, so an idle canvas does no work. Half a
    // second each way is the platform's own rate.
    var caretVisible by remember { mutableStateOf(true) }
    val editing = text?.controller?.isEditing == true
    LaunchedEffect(editing) {
        if (!editing) {
            caretVisible = true
            return@LaunchedEffect
        }
        while (true) {
            caretVisible = true
            kotlinx.coroutines.delay(CARET_ON_MILLIS)
            caretVisible = false
            kotlinx.coroutines.delay(CARET_OFF_MILLIS)
        }
    }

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
            setViewport = viewportState::set,
            viewSize = { viewportState.widthPx to viewportState.heightPx },
            setRuler = onRulerChange,
            invalidate = repaint::changed,
            onHover = { x, y, visible -> hover = if (visible) Offset(x, y) else null },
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
            },
            onStylusCommand = onStylusCommand,
            onGestureActive = { currentGestureActive(it) },
            text = text,
            onPullPastEnd = onPullPastEnd,
            pullPastEndThresholdPx = pullPastEndThresholdPx,
        )
    }
    // The handler must see the current layout and ruler, not the ones that existed when it was
    // built - a page added or a note grown would otherwise leave it writing on a page that moved.
    SideEffect {
        handler.layout = layout
        handler.ruler = ruler
        handler.gestures = settings.gestures
    }

    Box(
        modifier = modifier
            .onSizeChanged { viewportState.onSized(it, layout) }
            .then(if (Features.mouse) Modifier.pointerHoverIcon(cursorOver(controller.tool)) else Modifier)
            .mouseNavigation(viewportState, layout)
            .canvasEvents { event -> viewportState.isReady && handler.handle(event) },
    ) {
        Canvas(
            Modifier.fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            // Establishes the dependency that makes a pointer sample repaint the canvas. The text
            // revision is a parameter rather than state, so what repaints on a keystroke is the
            // recomposition this function goes through when it changes - it is read here so that
            // removing it from the signature breaks the build rather than the drawing.
            @Suppress("UNUSED_EXPRESSION")
            repaint.note
            @Suppress("UNUSED_EXPRESSION")
            paintedPictures
            @Suppress("UNUSED_EXPRESSION")
            textRevision
            @Suppress("UNUSED_EXPRESSION")
            documentRevision

            val viewport = viewportState.viewport ?: return@Canvas

            drawCanvas(
                layout = layout,
                viewport = viewport,
                controller = controller,
                selection = selection,
                activePageId = handler.activePageId,
                colorsOf = colorsOf,
                canvasBackground = canvasBackground,
                simplifyDistantInk = settings.simplifyDistantInk,
                paper = paper,
                text = text?.layerState(
                    caretVisible = caretVisible,
                    selectionColor = ArgbColor(selectionColor.toArgb()),
                ),
            )
        }

        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                clip = true
                @Suppress("UNUSED_EXPRESSION")
                repaint.stroke
                // A highlighter looks as if it were under the text from the start, and not only once it is lifted.
                val page = handler.activePageId?.let(layout::page)
                blendMode = if (page == null || controller.session.liveBrush?.drawsBeneathInk != true) BlendMode.SrcOver
                else highlightGroundOf(page.id, colorsOf(page).paper, text?.controller?.highlightable, mayBeNothing = true).mix.blend
            },
        ) {
            @Suppress("UNUSED_EXPRESSION")
            repaint.stroke
            val viewport = viewportState.viewport ?: return@Canvas
            drawLiveInk(
                layout = layout,
                viewport = viewport,
                session = controller.session,
                activePageId = handler.activePageId,
                bands = liveBands,
                lookaheadMillis = if (settings.drawAheadOfPen) StrokePredictor.DEFAULT_LOOKAHEAD_MILLIS else 0f,
            )
        }

        Canvas(Modifier.fillMaxSize().graphicsLayer(clip = true)) {
            @Suppress("UNUSED_EXPRESSION")
            repaint.note
            // Whatever repaints the note repaints this too: a selection is not observable state,
            // and is changed from places that tell the canvas nothing about it.
            @Suppress("UNUSED_EXPRESSION")
            textRevision
            @Suppress("UNUSED_EXPRESSION")
            documentRevision
            @Suppress("UNUSED_EXPRESSION")
            layout
            @Suppress("UNUSED_EXPRESSION")
            settings
            val viewport = viewportState.viewport ?: return@Canvas
            // Here and not with the note: a pen in the hand hovers all the time, and moving the ring
            // must not draw the note again.
            hover?.let { drawHover(layout, viewport, controller, it, colorsOf) }
            selection.pageId?.let(layout::page)?.let { on ->
                drawSelectionOverlay(selection, on.viewportIn(viewport), accent)
            }
            drawRuler(ruler, viewport, accent, onDetent = ruler.isOnDetent())
        }
    }
}

/** How long the caret shows and hides, matching the platform's own blink. */
private const val CARET_ON_MILLIS = 500L
private const val CARET_OFF_MILLIS = 500L
