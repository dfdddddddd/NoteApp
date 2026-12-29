package com.example.noteapp.ui.note.canvas

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.CanvasNavigation
import com.example.noteapp.core.canvas.ScrollPastEnd
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.ink.InkSample
import com.example.noteapp.core.tools.GestureSettings
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.ink.ScribbleGesture
import com.example.noteapp.core.ink.PenDoubleTap
import com.example.noteapp.core.ink.LassoSelection
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.LassoPath
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionHandle
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.InputRouter
import com.example.noteapp.core.tools.PointerIntent
import com.example.noteapp.core.tools.PointerTool
import com.example.noteapp.ui.note.ink.CanvasEvent
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.ink.PointerMapping
import com.example.noteapp.ui.note.ink.Pointers
import com.example.noteapp.ui.note.ink.actionIndex
import com.example.noteapp.ui.note.ink.actionMasked
import com.example.noteapp.ui.note.ink.eventTime
import com.example.noteapp.ui.note.ink.findPointerIndex
import com.example.noteapp.ui.note.ink.getHistoricalX
import com.example.noteapp.ui.note.ink.getHistoricalY
import com.example.noteapp.ui.note.ink.getPointerId
import com.example.noteapp.ui.note.ink.getX
import com.example.noteapp.ui.note.ink.getY
import com.example.noteapp.ui.note.ink.historySize
import com.example.noteapp.ui.note.ink.pointerCount
import kotlin.math.hypot

/**
 * Turns raw [CanvasEvent]s into everything the canvas does: ink, erasing, selecting, panning,
 * pinching and moving the ruler.
 *
 * ## Why there is exactly one of these
 *
 * Milestone 2 had the input logic duplicated between the Compose surface and the low-latency one,
 * and that duplication is where several of the bugs lived - a fix applied to one path and not the
 * other looks like an intermittent fault. Both surfaces now host *this* handler and differ only
 * in how they draw.
 *
 * ## The gesture rules, and why
 *
 * * **The pen always wins.** A stylus going down cancels anything a finger had started, because
 *   the hand goes on the page before the pen does.
 * * **A second finger means a gesture, never a second stroke.** If a finger had begun to draw, the
 *   stroke is abandoned rather than committed - a stray mark left behind by a pinch is worse than
 *   a lost one that was never meant.
 * * **A finger on the ruler's body moves the ruler**, while a pen against its edge draws along it.
 *   Two fingers on it rotate it. Those have to be different gestures or one would always be the
 *   other.
 * * **The viewport is clamped after every change**, so the paper can never be thrown off screen -
 *   except on the infinite canvas, which is deliberately unbounded.
 */
class CanvasInputHandler(
    private val controller: InkController,
    private val selection: SelectionSession,
    private val viewportOf: () -> Viewport?,
    private val setViewport: (Viewport) -> Unit,
    private val viewSize: () -> Pair<Float, Float>,
    private val setRuler: (RulerState) -> Unit,
    /** Something changed that affects the drawing. */
    private val invalidate: () -> Unit,
    private val onHover: (canvasX: Float, canvasY: Float, visible: Boolean) -> Unit,
    /** Two fingers tapped for undo, three for redo. */
    private val onMultiFingerTap: (fingers: Int) -> Unit,
    /** A finger double-tapped: back to 100%. */
    private val onDoubleTap: () -> Unit,
    private val onStylusCommand: (com.example.noteapp.core.tools.StylusButtonAction) -> Unit,
    /** A gesture that marks or selects started (true) or finished (false). */
    private val onGestureActive: (Boolean) -> Unit,
    /** The typed-text layer's share of the pointer, or null in a note with no text. */
    private val text: TextGestures? = null,
    /**
     * The user pulled past the bottom of the last page, asking for another one.
     *
     * Only ever called in paged mode, and only by a pan the clamp refused - see [ScrollPastEnd],
     * which holds the arithmetic and the reasons it stays silent.
     */
    private val onPullPastEnd: () -> Unit = {},
    /** How far past the end counts as asking, in this screen's pixels. */
    pullPastEndThresholdPx: Float = ScrollPastEnd.DEFAULT_THRESHOLD_PX,
) {

    private val pullPastEnd = ScrollPastEnd.Gesture(pullPastEndThresholdPx)

    /** 0 to 1, how close the current drag is to adding a page. For the overlay that says so. */
    val pullPastEndProgress: Float get() = pullPastEnd.progress

    /**
     * The layout and the ruler as they currently are.
     *
     * Plain mutable properties refreshed by the composable, rather than lambdas captured when the
     * handler was built. A captured lambda would hold the layout from the composition that created
     * it, so a page added or a note grown would leave the handler writing on a page that had moved
     * - a stale-capture bug that is invisible until the note changes shape.
     */
    var layout: CanvasLayout = CanvasLayout.of(
        mode = com.example.noteapp.core.doc.CanvasMode.PAGED,
        pages = emptyList(),
    )

    var ruler: RulerState = RulerState()

    /**
     * What a scribble and a double-tap do. Pushed each composition, like [layout].
     *
     * Setting it also tells the session, which is what recognises a scribble and a pen double-tap:
     * the session decides *that* one happened, and this handler says what is *under* it.
     */
    var gestures: GestureSettings = GestureSettings()
        set(value) {
            field = value
            controller.session.scribbleAction = value.effectiveScribble
            controller.session.doubleTapAction = value.doubleTap
            controller.session.doubleTapSlopPoints = value.doubleTapSlopPoints
            controller.session.doubleTapWindowMillis = value.doubleTapWindow
        }

    init {
        controller.session.onScribble = ::actOnScribble
        controller.session.onPenDoubleTap = ::actOnPenDoubleTap
        controller.session.objectsInLoop = { page, loop -> text?.takeErasableIn(page, loop).orEmpty() }
        controller.session.onObjectsErased = { text?.objectsErased() }
    }

    private enum class Mode { IDLE, INK, SELECT, DRAG_SELECTION, PAN, RULER, TEXT }

    private var mode = Mode.IDLE

    /** The page the current ink or selection gesture belongs to. */
    var activePageId: ObjectId? = null
        private set

    private var activePointerId = -1
    private var activePointerIsStylus = false

    // Pan and pinch anchors, in screen pixels.
    private var anchorCount = 0
    private var anchorCentreX = 0f
    private var anchorCentreY = 0f
    private var anchorSpread = 0f

    // Ruler drag anchors, in canvas points.
    private var rulerAnchorX = 0f
    private var rulerAnchorY = 0f
    private var rulerAtGrab: RulerState = RulerState()

    // Tap recognition. Deliberately strict: a tap is fingers down and up quickly without
    // travelling, so a pan or a pinch is never mistaken for one.
    private var tapFingerCount = 0
    private var tapStartTime = 0L
    private var tapStartX = 0f
    private var tapStartY = 0f
    private var tapTravelled = false
    private var lastSingleTapTime = 0L
    private var lastSingleTapX = 0f
    private var lastSingleTapY = 0f

    /**
     * A finger on text that has not yet shown what it is there for. Lifted, it was a tap and puts the caret there; moved
     * off, it moves the page, as in anything else that can be read; held still first, it selects. A pen and
     * a mouse select at once: the page is moved by other means there.
     */
    private class TextTouch(val x: Float, val y: Float, val time: Long, val begin: () -> Unit)

    private var textTouch: TextTouch? = null

    /** A finger went down beside the text being typed. A tap there is being done with it; moving the page is not. */
    private var leavesTextOnTap = false

    private var lastButtonClickAt = 0L

    /** When the side button went down over the paper, until it is let go or the pen touches. */
    private var buttonPressedAt: Long? = null

    /** True while a pan, pinch, stroke or selection is in flight. Drives the tiled preview. */
    val isGestureActive: Boolean get() = mode != Mode.IDLE

    fun handle(event: CanvasEvent): Boolean = when (event.actionMasked) {
        Pointers.ACTION_DOWN -> {
            // The button is being held to erase, not clicked.
            buttonPressedAt = null
            trackTapDown(event)
            onFirstDown(event)
        }

        Pointers.ACTION_POINTER_DOWN -> {
            // A second finger makes it a pinch. Beside a pen it is only the hand.
            if (!activePointerIsStylus) tapeTap = null
            trackTapDown(event)
            onExtraDown(event)
        }

        Pointers.ACTION_MOVE -> {
            trackTapMove(event)
            trackTapeTap(event)
            onMove(event)
        }

        Pointers.ACTION_POINTER_UP -> finishTapeTap(event) || onPointerUp(event)

        Pointers.ACTION_UP -> {
            if (finishTapeTap(event)) {
                true
            } else {
                // Before the tap is looked at: a double tap selects the word the caret was put into.
                val wasOnText = finishTextTap()
                val wasTap = trackTapUp(event)
                onUp(event) || wasTap || wasOnText
            }
        }

        Pointers.ACTION_CANCEL -> {
            cancelEverything()
            true
        }

        Pointers.ACTION_HOVER_ENTER,
        Pointers.ACTION_HOVER_MOVE,
        -> {
            if (controller.stylusSettings.showHoverCursor) {
                val viewport = viewportOf() ?: return false
                onHover(
                    viewport.toPageX(event.getX(0)),
                    viewport.toPageY(event.getY(0)),
                    true,
                )
            }
            false
        }

        Pointers.ACTION_HOVER_EXIT -> {
            onHover(0f, 0f, false)
            false
        }

        Pointers.ACTION_BUTTON_PRESS -> onButtonPress(event)
        Pointers.ACTION_BUTTON_RELEASE -> onButtonRelease(event)
        Pointers.ACTION_PEN_TAPPED -> onPencil(controller.stylusSettings.sideTapAction)
        Pointers.ACTION_PEN_SQUEEZED -> {
            isSqueezed = true
            wasUsedSqueezed = false
            true
        }
        Pointers.ACTION_PEN_LET_GO -> {
            val counts = isSqueezed && !wasUsedSqueezed
            isSqueezed = false
            counts && onPencil(controller.stylusSettings.squeezeAction)
        }
        Pointers.ACTION_PEN_SQUEEZE_LOST -> {
            isSqueezed = false
            false
        }

        else -> false
    }

    // ----------------------------------------------------------------- the first pointer

    private fun onFirstDown(event: CanvasEvent): Boolean {
        val pointerTool = PointerMapping.toolTypeOf(event, 0)
        val viewport = viewportOf() ?: return false
        val canvasX = viewport.toPageX(event.getX(0))
        val canvasY = viewport.toPageY(event.getY(0))

        if (pointerTool == PointerTool.STYLUS || pointerTool == PointerTool.ERASER_TIP) {
            controller.noteStylusSeen()
            // The hand was already down and had started drawing. Throw that away rather than
            // leaving a stray line beside the writing.
            if (controller.session.isActive && !activePointerIsStylus) abandonInk()
        }

        // A finger on the ruler's body picks it up. Checked before anything else, because the
        // ruler sits on top of the page and a tool that drew through it would be unusable.
        if (pointerTool == PointerTool.FINGER &&
            ruler.grabs(canvasX, canvasY, RulerState.DEPTH_POINTS)
        ) {
            mode = Mode.RULER
            rulerAnchorX = canvasX
            rulerAnchorY = canvasY
            rulerAtGrab = ruler
            rememberPanPointers(event)
            return true
        }

        // A squeezed Pencil is a pen whose button is held.
        val squeezedToErase = isSqueezed && controller.stylusSettings.squeezeAction == StylusButtonAction.ERASER
        if (isStylus(event)) wasUsedSqueezed = true
        val intent = InputRouter.decide(
            pointer = pointerTool,
            activeTool = controller.tool,
            palette = controller.palette,
            stylusSettings = if (squeezedToErase) controller.stylusSettings.copy(holdAction = StylusButtonAction.ERASER) else controller.stylusSettings,
            fingerAction = controller.fingerAction,
            stylusSeen = controller.stylusSeen,
            stylusButtonDown = squeezedToErase || PointerMapping.isStylusButtonDown(event),
            stylusCurrentlyDown = false,
            concurrentPointers = event.pointerCount,
        )

        // A tape is on top of everything, text and pictures too, so it is asked first. Only a tap is
        // its: whatever else the pointer goes on to do is started below as it always is.
        tapeTap = tapeTapAt(event, pointerTool, intent, canvasX, canvasY)
        if (tapeTap != null && text?.isEditing() == true && controller.tool !is com.example.noteapp.core.tools.Tool.Text) text.exit()

        // Typed text gets the pointer before the drawing tools do, under two conditions that are
        // deliberately narrow.
        //
        // With the text tool chosen, every pointer belongs to text: that is what choosing it
        // means. Otherwise text only takes a *finger or mouse* tap that lands inside the frame
        // being edited - a stylus keeps drawing, because writing on top of typed text is a real
        // thing to want and is how a user annotates their own notes.
        //
        // A tap outside the edited frame leaves text editing and is then routed normally, so one
        // tap gets back to drawing rather than two.
        // A palm never reaches the text layer either. This branch runs before InputRouter.decide,
        // which is where palm rejection normally lives, so the rule has to be restated here - and
        // a palm that put the caret somewhere, or created a text frame, would be worse than a
        // stray mark, because it would also raise the keyboard.
        if (text != null && pointerTool != PointerTool.PALM && tapeTap == null) {
            val page = layout.pageForInput(canvasX, canvasY)
            val wantsTool = controller.tool is com.example.noteapp.core.tools.Tool.Text
            if (page != null) {
                val pageX = page.toPageX(canvasX)
                val pageY = page.toPageY(canvasY)
                val insideEdited = text.isEditing() && text.hitTest(page.id, pageX, pageY)
                val byHand = pointerTool == PointerTool.FINGER || pointerTool == PointerTool.MOUSE
                // A box or a table is a *thing*, so a finger on one selects it, whether or not
                // anything is being edited. Selecting never types: the handles and the menu
                // appear and the text is left alone. That is what makes one reachable again
                // after tapping away, and it leaves the stylus free to draw across it.
                val onAnObject = byHand && !wantsTool && text.objectAt(page.id, pageX, pageY)
                // Typing is a mode, switched on by the menu's Edit. While it is on for an
                // object, *every* pointer on that object types - the pen included, because while
                // you are typing into a table a pen tap that drew a dot instead of moving the
                // caret would be the wrong half of the choice. Switch it off and the pen draws.
                val inEditMode = text.isEditModeAt(page.id, pageX, pageY)
                if (wantsTool || (insideEdited && byHand) || inEditMode || onAnObject) {
                    mode = Mode.TEXT
                    activePageId = page.id
                    activePointerId = event.getPointerId(0)
                    activePointerIsStylus = pointerTool == PointerTool.STYLUS
                    val mayEnter = wantsTool || insideEdited || inEditMode
                    val begin = {
                        text.selectObjectAt(page.id, pageX, pageY)
                        if (mayEnter && !text.enterAt(page.id, pageX, pageY) && wantsTool) {
                            text.createAt(page.id, pageX, pageY)
                        }
                    }
                    if (pointerTool == PointerTool.FINGER && (mayEnter || intent == PointerIntent.Pan)) {
                        textTouch = TextTouch(event.getX(0), event.getY(0), event.eventTime, begin)
                    } else {
                        begin()
                    }
                    onGestureActive(true)
                    return true
                }
                if (pointerTool == PointerTool.FINGER && intent == PointerIntent.Pan && text.isEditing()) leavesTextOnTap = true
                // A tap on bare paper is also what drops an object selection: the handles belong
                // to the thing the user is working on, and they have just said it is not that.
                if (byHand && !leavesTextOnTap) text.clearObjectSelection()
            }
            if (text.isEditing() && !wantsTool && !leavesTextOnTap) text.exit()
        }

        return when (intent) {
            is PointerIntent.Draw, is PointerIntent.Erase ->
                beginInk(event, pointerTool, intent, canvasX, canvasY)

            is PointerIntent.Select -> beginSelect(event, intent, canvasX, canvasY)

            PointerIntent.Pan -> {
                // A finger that only moves the page draws no loop, but may still move what the pen has selected.
                val selects = controller.tool.let { it == com.example.noteapp.core.tools.Tool.Lasso || it == com.example.noteapp.core.tools.Tool.RectangleSelect }
                if (selects && pointerTool == PointerTool.FINGER && event.pointerCount == 1 && grabSelection(event, canvasX, canvasY)) return true
                mode = Mode.PAN
                rememberPanPointers(event)
                true
            }

            // A palm. Swallowed rather than passed on, so it cannot start a pan either.
            PointerIntent.Ignore -> true
        }
    }

    /** A pointer that went down on a cover tape and has not yet turned out to be anything but a tap. */
    private class TapeTap(val tape: ObjectId, val pointer: Int, val x: Float, val y: Float, val time: Long)

    private var tapeTap: TapeTap? = null

    /**
     * A tape that is down comes off for any pointer. One that is lifted goes back for a finger and for
     * the tools that do not write; a pen there is writing, and dotting an i must not cover the word.
     */
    private fun tapeTapAt(event: CanvasEvent, pointerTool: PointerTool, intent: PointerIntent, canvasX: Float, canvasY: Float): TapeTap? {
        if (pointerTool == PointerTool.PALM || intent is PointerIntent.Erase) return null
        val page = layout.pageForInput(canvasX, canvasY) ?: return null
        val tapes = controller.session.tapes
        val tape = tapes.at(controller.cache.tapesOn(page.id), page.toPageX(canvasX), page.toPageY(canvasY)) ?: return null
        if (tapes.isLifted(tape.id)) {
            val byHand = pointerTool == PointerTool.FINGER || pointerTool == PointerTool.MOUSE
            val tool = controller.tool
            val covers = tool !is com.example.noteapp.core.tools.Tool.Text &&
                (byHand || intent is PointerIntent.Select || tool is com.example.noteapp.core.tools.Tool.Tape)
            if (!covers) return null
        }
        return TapeTap(tape.id, event.getPointerId(0), event.getX(0), event.getY(0), event.eventTime)
    }

    private fun trackTapeTap(event: CanvasEvent) {
        val tap = tapeTap ?: return
        val index = event.findPointerIndex(tap.pointer)
        if (index < 0 || hypot(event.getX(index) - tap.x, event.getY(index) - tap.y) > TAP_SLOP_PX) tapeTap = null
    }

    /** Lifts or covers the tape that was tapped, and takes back what the tap had started. */
    private fun finishTapeTap(event: CanvasEvent): Boolean {
        val tap = tapeTap ?: return false
        if (event.getPointerId(event.actionIndex) != tap.pointer) return false
        trackTapeTap(event)
        if (tapeTap == null || event.eventTime - tap.time > TAPE_TAP_MILLIS) {
            tapeTap = null
            return false
        }
        cancelEverything()
        lastSingleTapTime = 0L
        controller.session.tapes.toggle(tap.tape)
        invalidate()
        return true
    }

    private fun beginInk(
        event: CanvasEvent,
        pointerTool: PointerTool,
        intent: PointerIntent,
        canvasX: Float,
        canvasY: Float,
    ): Boolean {
        val page = layout.pageForInput(canvasX, canvasY) ?: return false
        val viewport = viewportOf() ?: return false
        // The ruler lies on the canvas and the samples are the page's: from the second page on the
        // two differ by where the page sits, and the pen went past the ruler without noticing it.
        controller.session.ruler = ruler.movedBy(-page.originX, -page.originY)
        val sample = PointerMapping.currentSample(
            event = event,
            pointerIndex = 0,
            viewport = page.viewportIn(viewport),
            reportsStylusAxes = PointerMapping.reportsStylusAxes(pointerTool),
        )
        if (!controller.session.begin(page.id, intent, sample)) return false

        mode = Mode.INK
        activePageId = page.id
        activePointerId = event.getPointerId(0)
        activePointerIsStylus =
            pointerTool == PointerTool.STYLUS || pointerTool == PointerTool.ERASER_TIP
        onGestureActive(true)
        invalidate()
        return true
    }

    private fun beginSelect(
        event: CanvasEvent,
        intent: PointerIntent.Select,
        canvasX: Float,
        canvasY: Float,
    ): Boolean {
        if (grabSelection(event, canvasX, canvasY)) return true

        // The nearest page, however far: a loop round writing at the edge of a page starts well
        // outside the paper as often as not.
        val page = layout.pageForInput(canvasX, canvasY, tolerancePoints = CanvasLayout.OPEN_EDGE_POINTS) ?: return false
        val x = page.toPageX(canvasX)
        val y = page.toPageY(canvasY)
        if (intent.rectangle) {
            selection.beginRectangle(page.id, x, y)
        } else {
            selection.beginLasso(page.id, x, y, pointsPerPixel = viewportOf()?.scale?.takeIf { it > 0f }?.let { 1f / it })
        }
        mode = Mode.SELECT
        activePageId = page.id
        activePointerId = event.getPointerId(0)
        activePointerIsStylus = isStylus(event)
        onGestureActive(true)
        invalidate()
        return true
    }

    /**
     * Takes hold of what is selected, by a handle or inside its box, to move or reshape it. Asked before a
     * new loop is begun: otherwise a selection could never be adjusted, only replaced.
     */
    private fun grabSelection(event: CanvasEvent, canvasX: Float, canvasY: Float): Boolean {
        val on = selection.pageId?.let(layout::page) ?: return false
        val x = on.toPageX(canvasX)
        val y = on.toPageY(canvasY)
        val handle = selection.handleAt(x, y, handleRadiusPoints()) ?: return false
        if (!selection.beginDrag(handle, x, y)) return false
        mode = Mode.DRAG_SELECTION
        activePageId = on.id
        activePointerId = event.getPointerId(0)
        activePointerIsStylus = isStylus(event)
        onGestureActive(true)
        invalidate()
        return true
    }

    private fun isStylus(event: CanvasEvent) = when (PointerMapping.toolTypeOf(event, 0)) {
        PointerTool.STYLUS, PointerTool.ERASER_TIP -> true
        else -> false
    }

    // ----------------------------------------------------------------- extra pointers

    private fun onExtraDown(event: CanvasEvent): Boolean {
        val pointerTool = PointerMapping.toolTypeOf(event, event.actionIndex)
        leavesTextOnTap = false

        when (mode) {
            Mode.INK -> {
                // A stylus is writing: every finger is the hand resting on the page.
                if (activePointerIsStylus) return true
                // A finger was drawing and a second has arrived: that is a gesture, not a second
                // line. The half-drawn stroke is abandoned rather than committed.
                abandonInk()
                mode = Mode.PAN
                rememberPanPointers(event)
                return true
            }

            Mode.SELECT -> {
                // The hand coming to rest beside the pen, as while writing. Taking it for a second
                // finger threw the loop away half drawn and moved the page instead.
                if (activePointerIsStylus) return true
                selection.cancelLasso()
                mode = Mode.PAN
                rememberPanPointers(event)
                invalidate()
                return true
            }

            Mode.DRAG_SELECTION -> return true

            // A second finger while typing is a pan, not a second caret. The text stays where it
            // is; only the view moves.
            Mode.TEXT -> {
                textTouch = null
                mode = Mode.PAN
                rememberPanPointers(event)
                return true
            }

            Mode.RULER -> {
                // A second finger on the ruler turns the gesture into a rotation.
                rememberPanPointers(event)
                rulerAtGrab = ruler
                return true
            }

            Mode.PAN, Mode.IDLE -> {
                if (pointerTool == PointerTool.PALM) return true
                mode = Mode.PAN
                rememberPanPointers(event)
                return true
            }
        }
    }

    // ----------------------------------------------------------------- movement

    private fun onMove(event: CanvasEvent): Boolean = when (mode) {
        Mode.INK -> moveInk(event)
        Mode.SELECT -> moveSelect(event)
        Mode.DRAG_SELECTION -> moveSelectionDrag(event)
        Mode.PAN -> movePan(event)
        Mode.RULER -> moveRuler(event)
        Mode.TEXT -> moveText(event)
        Mode.IDLE -> false
    }

    /** The finger lifted where it went down: the caret goes there, or typing is over. False when it was no tap on or beside text. */
    private fun finishTextTap(): Boolean {
        val touch = textTouch
        val leaves = leavesTextOnTap && !tapTravelled
        textTouch = null
        leavesTextOnTap = false
        if (touch != null) {
            touch.begin()
            mode = Mode.IDLE
        } else if (leaves) {
            text?.clearObjectSelection()
            text?.exit()
        }
        return touch != null || leaves
    }

    /** A drag inside text extends the selection, as dragging in any text field does. */
    private fun moveText(event: CanvasEvent): Boolean {
        val gestures = text ?: return false
        textTouch?.let { touch ->
            val at = event.findPointerIndex(activePointerId)
            if (at < 0) return false
            val isHeld = event.eventTime - touch.time >= TEXT_HOLD_MILLIS
            if (!isHeld && hypot(event.getX(at) - touch.x, event.getY(at) - touch.y) <= TAP_SLOP_PX) return true
            textTouch = null
            if (!isHeld) {
                mode = Mode.PAN
                rememberPanPointers(event)
                // From where it went down, so that the paper stays under the finger.
                anchorCentreX = touch.x
                anchorCentreY = touch.y
                return movePan(event)
            }
            touch.begin()
        }
        val page = activePageId?.let { layout.page(it) } ?: return false
        val viewport = viewportOf() ?: return false
        val index = event.findPointerIndex(activePointerId)
        if (index < 0) return false
        val canvasX = viewport.toPageX(event.getX(index))
        val canvasY = viewport.toPageY(event.getY(index))
        gestures.dragTo(page.id, page.toPageX(canvasX), page.toPageY(canvasY))
        invalidate()
        return true
    }

    private fun moveInk(event: CanvasEvent): Boolean {
        if (!controller.session.isActive) return false
        val page = activePageId?.let { layout.page(it) } ?: return false
        val viewport = viewportOf() ?: return false
        val index = event.findPointerIndex(activePointerId)
        if (index < 0) {
            // The pointer vanished without an up event, which happens when the system steals it.
            abandonInk()
            return true
        }
        val pointerTool = PointerMapping.toolTypeOf(event, index)
        controller.session.extend(
            PointerMapping.inkSamplesFrom(
                event = event,
                pointerIndex = index,
                viewport = page.viewportIn(viewport),
                reportsStylusAxes = PointerMapping.reportsStylusAxes(pointerTool),
            ),
        )
        invalidate()
        return true
    }

    private fun moveSelect(event: CanvasEvent): Boolean {
        val index = event.findPointerIndex(activePointerId)
        if (index < 0) return false
        val page = activePageId?.let(layout::page) ?: return false
        val viewport = viewportOf()?.let(page::viewportIn) ?: return false
        // Every point the pen reported, not only the newest: a busy moment hands over many at once,
        // and a loop that skips some cuts its corners - through the very ink it was drawn round.
        for (past in 0 until event.historySize) {
            selection.extendLasso(
                viewport.toPageX(event.getHistoricalX(index, past)),
                viewport.toPageY(event.getHistoricalY(index, past)),
            )
        }
        selection.extendLasso(
            viewport.toPageX(event.getX(index)),
            viewport.toPageY(event.getY(index)),
        )
        invalidate()
        return true
    }

    private fun moveSelectionDrag(event: CanvasEvent): Boolean {
        val index = event.findPointerIndex(activePointerId)
        if (index < 0) return false
        val page = activePageId?.let(layout::page) ?: return false
        val viewport = viewportOf()?.let(page::viewportIn) ?: return false
        selection.dragTo(
            viewport.toPageX(event.getX(index)),
            viewport.toPageY(event.getY(index)),
        )
        invalidate()
        return true
    }

    private fun movePan(event: CanvasEvent): Boolean {
        val (centreX, centreY, spread, count) = centroidOf(event)
        if (count == 0) return false
        var viewport = viewportOf() ?: return false

        // Two fingers: pinch and pan together, about the point between them. Zooming about the
        // fingers rather than the screen centre is what makes it feel like moving paper.
        if (count >= 2 && anchorCount >= 2 && anchorSpread > MIN_PINCH_SPREAD_PX && spread > 0f) {
            viewport = viewport.zoomedAbout(centreX, centreY, spread / anchorSpread)
        }
        viewport = viewport.translatedBy(centreX - anchorCentreX, centreY - anchorCentreY)

        val (width, height) = viewSize()
        val clamped = CanvasNavigation.clamp(viewport, layout, width, height)
        setViewport(clamped)

        // Whatever the clamp refused at the bottom is the user asking for more paper. Measured
        // here rather than from the viewport's position, because "at the bottom" is true for as
        // long as you are reading the last page, while "the clamp had to refuse that" is only
        // true while you are pulling.
        if (pullPastEnd.pull(
                ScrollPastEnd.refusedPastBottomPx(viewport, clamped, layout, height),
            )
        ) {
            onPullPastEnd()
        }

        anchorCentreX = centreX
        anchorCentreY = centreY
        anchorSpread = spread
        anchorCount = count
        invalidate()
        return true
    }

    private fun moveRuler(event: CanvasEvent): Boolean {
        val viewport = viewportOf() ?: return false
        val (centreX, centreY, spread, count) = centroidOf(event)
        if (count == 0) return false

        val canvasX = viewport.toPageX(centreX)
        val canvasY = viewport.toPageY(centreY)
        var updated = rulerAtGrab.movedBy(canvasX - rulerAnchorX, canvasY - rulerAnchorY)

        if (count >= 2 && anchorCount >= 2 && spread > MIN_PINCH_SPREAD_PX) {
            val rotation = RulerState.rotationBetween(
                fromX1 = panAnchorX1, fromY1 = panAnchorY1,
                fromX2 = panAnchorX2, fromY2 = panAnchorY2,
                toX1 = event.getX(0), toY1 = event.getY(0),
                toX2 = event.getX(1), toY2 = event.getY(1),
            )
            updated = updated.rotatedTo(rulerAtGrab.angleDegrees + rotation).withAngleSnapped()
        }

        setRuler(updated)
        invalidate()
        return true
    }

    // ----------------------------------------------------------------- lifting

    private fun onPointerUp(event: CanvasEvent): Boolean {
        when (mode) {
            Mode.INK -> {
                // The drawing pointer lifted while others remain, which is the hand still resting.
                if (event.getPointerId(event.actionIndex) == activePointerId) finishInk(event)
                return true
            }

            Mode.PAN, Mode.RULER -> {
                // Re-anchor on whatever fingers are left, or the view jumps as one lifts.
                reanchorExcluding(event, event.actionIndex)
                return true
            }

            Mode.SELECT, Mode.DRAG_SELECTION -> {
                // The pen lifted and the hand is still down. The loop is finished now, not when
                // the hand goes too.
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    finishSelecting(event)
                    mode = Mode.IDLE
                    activePointerId = -1
                    activePointerIsStylus = false
                    onGestureActive(false)
                    invalidate()
                }
                return true
            }

            Mode.TEXT, Mode.IDLE -> return true
        }
    }

    private fun onUp(event: CanvasEvent): Boolean {
        val handled = when (mode) {
            Mode.INK -> {
                finishInk(event)
                true
            }

            Mode.SELECT, Mode.DRAG_SELECTION -> {
                finishSelecting(event)
                true
            }

            Mode.PAN -> {
                // One-page-at-a-time notes settle on a page rather than resting between two.
                val (width, height) = viewSize()
                viewportOf()?.let { current ->
                    CanvasNavigation.snapToNearestPage(current, layout, width, height)
                        ?.let(setViewport)
                }
                // A pull that did not reach the threshold is over, not paused: the next drag
                // starts from nothing, so two short tugs never add up to a page.
                pullPastEnd.release()
                true
            }

            Mode.RULER -> {
                moveRuler(event)
                true
            }

            Mode.TEXT -> {
                // The final position, for the same reason a selection drag needs it: committing
                // where the previous MOVE landed stops the selection a fraction short.
                moveText(event)
                true
            }

            Mode.IDLE -> false
        }
        mode = Mode.IDLE
        activePointerId = -1
        anchorCount = 0
        onGestureActive(false)
        invalidate()
        return handled
    }

    private fun finishSelecting(event: CanvasEvent) {
        // The last position matters: a drag that committed where the previous MOVE landed would
        // stop a fraction short of where the finger was lifted, and a loop would stay that much open.
        if (mode == Mode.DRAG_SELECTION) {
            moveSelectionDrag(event)
            val objects = selection.movingObjects.isNotEmpty()
            if (selection.endDrag(layout::landing) && objects) text?.objectsMoved()
            return
        }
        moveSelect(event)
        // The loop is read before it is committed, because committing consumes it.
        val loop = selection.liveLasso?.takeIf(selection::isDeliberate)
        val strokes = selection.commitLasso()
        val page = activePageId
        if (loop == null || page == null) return
        // A box or a table the loop touched becomes the selected object; strokes are the selection
        // session's business, so a loop can do both. But once it has caught ink, an object has to
        // be gone round to be meant too: words circled on an imported page are not the page.
        val inside = text?.objectsIn(page, loop).orEmpty()
        selection.circle(page, inside)
        // Of several things none is the one with the handles: they are selected together.
        if (selection.objectCount > 1) {
            text?.clearObjectSelection()
            return
        }
        val caught = text?.selectObjectIn(page, loop, wholly = strokes > 0) == true
        if (!caught) text?.clearObjectSelection()
    }

    private fun finishInk(event: CanvasEvent) {
        val page = activePageId?.let { layout.page(it) }
        val viewport = viewportOf()
        val index = event.findPointerIndex(activePointerId)
        val finalSample: InkSample? = if (page != null && viewport != null && index >= 0) {
            PointerMapping.currentSample(
                event = event,
                pointerIndex = index,
                viewport = page.viewportIn(viewport),
                reportsStylusAxes = PointerMapping.reportsStylusAxes(
                    PointerMapping.toolTypeOf(event, index),
                ),
            )
        } else {
            null
        }
        controller.session.end(finalSample)
        activePointerId = -1
        activePointerIsStylus = false
        onGestureActive(false)
        controller.onCommitted()
        invalidate()
    }

    private fun abandonInk() {
        controller.session.cancel()
        activePointerId = -1
        activePointerIsStylus = false
        onGestureActive(false)
        invalidate()
    }

    private fun cancelEverything() {
        tapeTap = null
        textTouch = null
        leavesTextOnTap = false
        pullPastEnd.release()
        if (controller.session.isActive) controller.session.cancel()
        if (selection.isDrawingLasso) selection.cancelLasso()
        if (selection.isDragging) selection.cancelDrag()
        mode = Mode.IDLE
        activePointerId = -1
        activePointerIsStylus = false
        anchorCount = 0
        tapFingerCount = 0
        onGestureActive(false)
        invalidate()
    }

    // ----------------------------------------------------------------- stylus button

    /**
     * The side button clicked while hovering.
     *
     * Click and double-click are one-shot commands rather than modes, dispatched upward when the
     * button is let go: a press may as well be the start of holding it, and undoing a stroke each
     * time someone reaches for the eraser would be worse than being a moment late. A second click
     * inside the window is a double-click.
     */
    private fun onButtonPress(event: CanvasEvent): Boolean {
        if (mode != Mode.IDLE || !PointerMapping.isStylusButtonDown(event)) return false
        buttonPressedAt = event.eventTime
        return true
    }

    /** An Apple Pencil Pro is held squeezed. */
    private var isSqueezed = false

    /** Something was written or erased during the squeeze, so letting go is only that: Undo would take the line back. */
    private var wasUsedSqueezed = false

    /** A tap on the side of an Apple Pencil, or a squeeze that is over. Not in the middle of a line. */
    private fun onPencil(action: StylusButtonAction): Boolean {
        // Erasing while it is squeezed has been done by then.
        if (mode != Mode.IDLE || action == StylusButtonAction.NONE || action == StylusButtonAction.ERASER) return false
        onStylusCommand(action)
        return true
    }

    private fun onButtonRelease(event: CanvasEvent): Boolean {
        val pressedAt = buttonPressedAt ?: return false
        buttonPressedAt = null
        val now = event.eventTime
        if (now - pressedAt > CLICK_MILLIS) return false
        val isDoubleClick = now - lastButtonClickAt <= DOUBLE_CLICK_WINDOW_MILLIS
        lastButtonClickAt = if (isDoubleClick) 0L else now

        val action = if (isDoubleClick) {
            controller.stylusSettings.doubleClickAction
        } else {
            controller.stylusSettings.clickAction
        }
        if (!InputRouter.isMomentary(action)) return false
        onStylusCommand(action)
        return true
    }

    // ----------------------------------------------------------------- taps

    private fun trackTapDown(event: CanvasEvent) {
        // Only fingers: a stylus plus a resting hand must never be read as a gesture.
        if (PointerMapping.toolTypeOf(event, event.actionIndex) != PointerTool.FINGER) {
            tapFingerCount = 0
            return
        }
        if (event.actionMasked == Pointers.ACTION_DOWN) {
            tapFingerCount = 1
            tapStartTime = event.eventTime
            tapStartX = event.getX(0)
            tapStartY = event.getY(0)
            tapTravelled = false
        } else if (tapFingerCount > 0) {
            tapFingerCount = maxOf(tapFingerCount, event.pointerCount)
        }
    }

    private fun trackTapMove(event: CanvasEvent) {
        if (tapFingerCount == 0 || tapTravelled) return
        val dx = event.getX(0) - tapStartX
        val dy = event.getY(0) - tapStartY
        if (dx * dx + dy * dy > TAP_SLOP_PX * TAP_SLOP_PX) tapTravelled = true
    }

    /** Fires on the last finger lifting. Returns true when the gesture was a recognised tap. */
    private fun trackTapUp(event: CanvasEvent): Boolean {
        val fingers = tapFingerCount
        tapFingerCount = 0
        if (fingers == 0 || tapTravelled) return false
        if (event.eventTime - tapStartTime > TAP_TIMEOUT_MILLIS) return false

        if (fingers == 1) {
            // A double tap goes back to 100%, the spec's gesture. A single tap does nothing on
            // purpose: on a page of handwriting there is nothing for it to mean, and making it
            // clear a selection would make a mis-tap during a selection lose the selection.
            val quick = event.eventTime - lastSingleTapTime <= DOUBLE_TAP_WINDOW_MILLIS
            val near = hypot(event.getX(0) - lastSingleTapX, event.getY(0) - lastSingleTapY) <=
                DOUBLE_TAP_SLOP_PX
            if (quick && near) {
                lastSingleTapTime = 0L
                // A double-tap on text or handwriting does what the user chose; on bare paper it
                // is still the zoom reset it always was.
                if (!actOnFingerDoubleTap(event.getX(0), event.getY(0))) onDoubleTap()
                return true
            }
            lastSingleTapTime = event.eventTime
            lastSingleTapX = event.getX(0)
            lastSingleTapY = event.getY(0)
            return false
        }

        if (fingers > 3) return false
        onMultiFingerTap(fingers)
        invalidate()
        return true
    }

    // ----------------------------------------------------------------- gestures on text

    /**
     * A scribble the session recognised: erase what is under it. Handwriting first, then typed
     * text.
     *
     * Handwriting first because it is what the pen was already drawing on and the more precise
     * answer. Erasing is the selection session's own delete - one transaction, the same code as
     * selecting something and pressing delete - so one undo brings back everything the scribble
     * took, and nothing else.
     */
    private fun actOnScribble(gesture: ScribbleGesture): Boolean {
        if (gesture.coveredStrokeIds.isNotEmpty()) {
            selection.selectStrokes(gesture.pageId, gesture.coveredStrokeIds)
            selection.delete()
            invalidate()
            return true
        }
        return text?.actOnTextIn(gesture.pageId, gesture.bounds, gesture.action) == true
    }

    /**
     * A pen double-tap, which has already had its first tap's dot taken back.
     *
     * Toggling the eraser needs nothing under the tip. Select and remove act on handwriting under
     * the tip, else on the typed word under it.
     *
     * The tolerance for handwriting is tight - the tip has to land *on* the stroke. A pen tap is
     * how a full stop is made, and a full stop sits beside a letter all the time; at the finger's
     * looser reach, two quick dots after a word would be taken for a double-tap on its last
     * letter. Landing on a stroke is something a full stop does not do.
     */
    private fun actOnPenDoubleTap(tap: PenDoubleTap): Boolean {
        if (tap.action == GestureAction.TOGGLE_ERASER) {
            onStylusCommand(StylusButtonAction.TOGGLE_PEN_ERASER)
            return true
        }
        val stroke = LassoSelection.strokeAt(
            controller.cache.strokesInDrawOrder(tap.pageId),
            tap.x,
            tap.y,
            tolerancePoints = PEN_DOUBLE_TAP_REACH_POINTS,
        )
        if (stroke != null) {
            actOnStroke(tap.pageId, stroke.id, tap.action)
            return true
        }
        return text?.actOnWordAt(tap.pageId, tap.x, tap.y, tap.action) == true
    }

    /** Selects or removes one handwritten stroke, as a double-tap on it asks. */
    private fun actOnStroke(pageId: ObjectId, strokeId: ObjectId, action: GestureAction) {
        selection.selectStrokes(pageId, listOf(strokeId))
        if (action == GestureAction.REMOVE) selection.delete()
        invalidate()
    }

    /**
     * A finger double-tap at a screen point: the stroke under it, else the word under it.
     *
     * Returns whether the double-tap has been dealt with. False - leaving the caller to reset the
     * zoom - when the gesture is off or there is nothing under the point.
     *
     * A finger that is *drawing* is a third case. It leaves a dot with every tap, so its
     * double-tap is the session's tap logic, which sees the dots and takes the first one back. It
     * is reported as dealt with all the same: otherwise the word would be acted on and the zoom
     * reset as well, and a view that jumps to 100% under a selection is a bug. The price is that
     * on a device where nothing but a finger has ever been used, a double-tap on bare paper makes
     * two dots and no longer resets the zoom - while this setting is on.
     */
    private fun actOnFingerDoubleTap(screenX: Float, screenY: Float): Boolean {
        val action = gestures.doubleTap
        // Toggling the eraser is the pen's: a finger's double-tap on paper stays the zoom reset.
        if (action == GestureAction.OFF || action == GestureAction.TOGGLE_ERASER) return false
        if (fingerWouldDraw()) return true
        val viewport = viewportOf() ?: return false
        val canvasX = viewport.toPageX(screenX)
        val canvasY = viewport.toPageY(screenY)
        val page = layout.pageForInput(canvasX, canvasY) ?: return false
        val pageX = page.toPageX(canvasX)
        val pageY = page.toPageY(canvasY)

        val strokes = controller.cache.strokesInDrawOrder(page.id)
        val stroke = LassoSelection.strokeAt(strokes, pageX, pageY)
        if (stroke != null) {
            actOnStroke(page.id, stroke.id, action)
            return true
        }
        return text?.actOnWordAt(page.id, pageX, pageY, action) == true
    }

    /** Whether a finger on this canvas right now makes ink, as opposed to panning or selecting. */
    private fun fingerWouldDraw(): Boolean = InputRouter.decide(
        pointer = PointerTool.FINGER,
        activeTool = controller.tool,
        palette = controller.palette,
        stylusSettings = controller.stylusSettings,
        fingerAction = controller.fingerAction,
        stylusSeen = controller.stylusSeen,
        stylusButtonDown = false,
        stylusCurrentlyDown = false,
        concurrentPointers = 1,
    ) is PointerIntent.Draw

    // ----------------------------------------------------------------- pointer bookkeeping

    private var panAnchorX1 = 0f
    private var panAnchorY1 = 0f
    private var panAnchorX2 = 0f
    private var panAnchorY2 = 0f

    private fun rememberPanPointers(event: CanvasEvent) {
        val (centreX, centreY, spread, count) = centroidOf(event)
        anchorCentreX = centreX
        anchorCentreY = centreY
        anchorSpread = spread
        anchorCount = count
        panAnchorX1 = if (event.pointerCount > 0) event.getX(0) else 0f
        panAnchorY1 = if (event.pointerCount > 0) event.getY(0) else 0f
        panAnchorX2 = if (event.pointerCount > 1) event.getX(1) else 0f
        panAnchorY2 = if (event.pointerCount > 1) event.getY(1) else 0f
        if (mode == Mode.RULER) {
            val viewport = viewportOf() ?: return
            rulerAnchorX = viewport.toPageX(centreX)
            rulerAnchorY = viewport.toPageY(centreY)
        }
    }

    /** Re-anchors on the pointers that will remain after [leavingIndex] lifts. */
    private fun reanchorExcluding(event: CanvasEvent, leavingIndex: Int) {
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (index in 0 until event.pointerCount) {
            if (index == leavingIndex) continue
            sumX += event.getX(index)
            sumY += event.getY(index)
            count += 1
        }
        if (count == 0) return
        anchorCentreX = sumX / count
        anchorCentreY = sumY / count
        anchorCount = count
        anchorSpread = if (count >= 2) spreadExcluding(event, leavingIndex) else 0f
        if (mode == Mode.RULER) {
            val viewport = viewportOf() ?: return
            rulerAnchorX = viewport.toPageX(anchorCentreX)
            rulerAnchorY = viewport.toPageY(anchorCentreY)
            rulerAtGrab = ruler
        }
    }

    private fun spreadExcluding(event: CanvasEvent, leavingIndex: Int): Float {
        val remaining = (0 until event.pointerCount).filter { it != leavingIndex }
        if (remaining.size < 2) return 0f
        val a = remaining[0]
        val b = remaining[1]
        return hypot(event.getX(a) - event.getX(b), event.getY(a) - event.getY(b))
    }

    private data class Centroid(
        val x: Float,
        val y: Float,
        val spread: Float,
        val count: Int,
    )

    private fun centroidOf(event: CanvasEvent): Centroid {
        val count = event.pointerCount
        if (count == 0) return Centroid(0f, 0f, 0f, 0)
        var sumX = 0f
        var sumY = 0f
        for (index in 0 until count) {
            sumX += event.getX(index)
            sumY += event.getY(index)
        }
        val spread = if (count >= 2) {
            hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
        } else {
            0f
        }
        return Centroid(sumX / count, sumY / count, spread, count)
    }

    /** Handles are a fixed size on screen, so their reach in points shrinks as the note zooms in. */
    private fun handleRadiusPoints(): Float {
        val scale = viewportOf()?.scale ?: 1f
        return if (scale <= 0f) SelectionSession.HANDLE_RADIUS_POINTS
        else (HANDLE_TOUCH_RADIUS_PX / scale).coerceAtLeast(2f)
    }

    private operator fun Centroid.component1() = x
    private operator fun Centroid.component2() = y
    private operator fun Centroid.component3() = spread
    private operator fun Centroid.component4() = count

    companion object {
        const val DOUBLE_CLICK_WINDOW_MILLIS: Long = 300L

        /** A side button held longer than this was not clicked. */
        const val CLICK_MILLIS: Long = 500L

        /** A tap has to be quick, or a deliberate two-finger hold would undo. */
        const val TAP_TIMEOUT_MILLIS: Long = 250L

        /** Travel beyond this is a pan or a pinch, not a tap. */
        const val TAP_SLOP_PX: Float = 24f

        /** Longer than another tap may take: nothing else is meant by resting on a tape for a moment. */
        const val TAPE_TAP_MILLIS: Long = 500L

        /** A finger that rested this long on text before it moved is selecting, as everywhere else. */
        const val TEXT_HOLD_MILLIS: Long = 400L

        const val DOUBLE_TAP_WINDOW_MILLIS: Long = 300L
        const val DOUBLE_TAP_SLOP_PX: Float = 48f

        /**
         * How close a pen double-tap must land to a stroke to be on it, in points: about 1.4 mm.
         * The finger's reach is 9. See [actOnPenDoubleTap].
         */
        const val PEN_DOUBLE_TAP_REACH_POINTS: Float = 4f

        /** Below this the two fingers are close enough that their ratio is mostly noise. */
        const val MIN_PINCH_SPREAD_PX: Float = 24f

        /** Selection handles are drawn at a fixed pixel size, so they are grabbed at one too. */
        const val HANDLE_TOUCH_RADIUS_PX: Float = 32f
    }
}

/**
 * The typed-text layer's share of the pointer.
 *
 * An interface rather than a direct dependency, so the input handler knows nothing about the text
 * engine and the Robolectric tests can drive the text path with a fake. Every method takes page
 * coordinates, because that is what the handler already has and what a frame is placed in.
 */
interface TextGestures {

    /** Whether a text frame is currently being edited. */
    fun isEditing(): Boolean

    /** Whether a point lands inside the frame being edited. */
    fun hitTest(pageId: ObjectId, pageX: Float, pageY: Float): Boolean

    /**
     * Puts the caret at a point, entering whatever frame is there.
     *
     * Returns false when there is no frame at that point, which is what tells the handler to
     * create one if the text tool asked for it.
     */
    fun enterAt(pageId: ObjectId, pageX: Float, pageY: Float): Boolean

    /** Creates a frame at a point and starts editing it. */
    fun createAt(pageId: ObjectId, pageX: Float, pageY: Float)

    /** Extends the selection to a point. */
    fun dragTo(pageId: ObjectId, pageX: Float, pageY: Float)

    /** Leaves text editing. */
    fun exit()

    /**
     * Whether a point lands on a text box or a table at all - not only the one being edited.
     *
     * What makes a box or a table reachable again after tapping away from it. Before this, the
     * only pointer that could get back into one was the text tool's, so clicking off a table made
     * it unreachable furniture until the tool was changed.
     */
    fun objectAt(pageId: ObjectId, pageX: Float, pageY: Float): Boolean

    /** Selects the box or table at a point, or drops the selection if there is none there. */
    fun selectObjectAt(pageId: ObjectId, pageX: Float, pageY: Float)

    /**
     * Whether a point is on the box or table whose *Edit* has been switched on.
     *
     * The one thing that lets a pointer type into an object it merely tapped. See the handler for
     * why it is a mode and not a tap.
     */
    fun isEditModeAt(pageId: ObjectId, pageX: Float, pageY: Float): Boolean

    /**
     * Selects the box or table a lasso caught, given in the page's points. Only part of it has to
     * be inside the loop, unless [wholly].
     */
    fun selectObjectIn(pageId: ObjectId, lasso: LassoPath, wholly: Boolean = false): Boolean

    /**
     * The pictures, tables, boxes and sticky notes [loop] goes right round, which are about to be
     * erased: any being edited or selected is let go of. Nothing locked, and no PDF page or
     * recording - those are too much to lose to an eraser, and have a Delete of their own.
     */
    fun takeErasableIn(pageId: ObjectId, loop: LassoPath): List<ObjectId>

    /** What [takeErasableIn] gave has been deleted. */
    fun objectsErased()

    /** The pictures, tables, boxes and the like that [loop] goes right round. */
    fun objectsIn(pageId: ObjectId, loop: LassoPath): List<ObjectId> = emptyList()

    /** Things on the page were moved together with the ink they are grouped with. */
    fun objectsMoved() = Unit

    /** Drops the object selection, so its handles go away. */
    fun clearObjectSelection()

    /**
     * Applies a gesture's action to the typed word at a point. False when there is no word there.
     *
     * "At", not "nearest": a gesture that deletes must not act on the last word because the tap
     * landed in the margin beneath it.
     */
    fun actOnWordAt(pageId: ObjectId, pageX: Float, pageY: Float, action: GestureAction): Boolean

    /**
     * Applies a gesture's action to the typed text a scribble over [area] covers, in page points.
     * False when it covers none, which is what lets the scribble stay an ordinary stroke.
     */
    fun actOnTextIn(pageId: ObjectId, area: RectPt, action: GestureAction): Boolean
}
