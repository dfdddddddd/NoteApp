package com.example.noteapp.core.ink

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.EraserTarget
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.PointerIntent
import kotlin.math.hypot

/** The first and the last sample alone: a straight line, which needs none of those between. */
private fun StrokePoints.endsOnly(): StrokePoints {
    if (size <= 2) return this
    val last = size - 1
    return StrokePoints(
        x = floatArrayOf(x[0], x[last]),
        y = floatArrayOf(y[0], y[last]),
        timeOffsetsMillis = timeOffsetsMillis?.let { intArrayOf(it[0], it[last]) },
        startTimeMillis = startTimeMillis,
    )
}

/** A highlighter that is held straight, this far from level or upright, is made level or upright. As a slope: 3 degrees. */
private const val NEARLY_LEVEL = 0.052f

/** As far as a highlighter has to be drawn to be held straight or to look for text, and to look again. In points. */
private const val GUIDED_FROM = 2f
private const val LOOKED_EVERY = 3f

/**
 * One pen or eraser gesture, from touch to lift.
 *
 * ## Why the gesture is a state machine in shared code
 *
 * Everything interesting about a gesture is a decision, not a drawing: when a stroke is committed,
 * what the user is shown before it is, and how many undo steps the gesture becomes. Keeping that
 * here means it is tested, and means iOS and the desktop inherit identical behaviour rather than
 * reimplementing it from a description.
 *
 * ## One gesture, one undo step - without hiding the result
 *
 * The obvious implementations of erasing are both wrong. Committing as the eraser moves gives the
 * user immediate feedback and thirty undo steps for one sweep. Committing only on release gives one
 * undo step and no feedback at all until they let go.
 *
 * So nothing is committed until the gesture ends, and the *renderer* is told what the result will
 * be: [isPendingErased] hides strokes the eraser has swallowed, and [previewOf] returns the
 * fragments a partially-erased stroke has been cut into. The user sees the final result the whole
 * time, and the document receives exactly one transaction.
 */
class InkSession(
    private val committer: InkCommitter,
    private val cache: PageInkCache,
    private val clock: Clock,
) {

    private sealed interface Gesture {
        class Drawing(
            val pageId: ObjectId,
            val builder: StrokeBuilder,
            /** Non-null when this stroke began against the ruler's edge and is held to it. */
            val guide: RulerGuide?,
            var stillSinceMillis: Long,
            var stillX: Float,
            var stillY: Float,
            /** The shape the held stroke has settled into, or null while it is still a stroke. */
            var snapped: SnapResult? = null,
            /** Resizes and turns [snapped] with the pen, when [shapeAdjust] is on. */
            var adjuster: ShapeAdjuster? = null,
            var adjusted: SnapResult? = null,
            /** A box from the first point to the last. Only a cover tape is drawn like this. */
            val rectangle: Boolean = false,
            val startX: Float = 0f,
            val startY: Float = 0f,
            var lastX: Float = startX,
            var lastY: Float = startY,
        ) : Gesture {
            /** The shape as it is now shown, or null while this is still a stroke. */
            val shape: SnapResult? get() = adjusted ?: snapped

            /** The samples of [shape]. A strip of tape is its two ends, which makes its ends square. */
            val shapePoints: StrokePoints?
                get() = shape?.let { if (builder.brush.isTape && it.shape == SnapShape.LINE) it.points.endsOnly() else it.points }

            /** The brush it is laid with: only what has an inside is filled. */
            val brush: BrushSpec
                get() = builder.brush.asDrawn.let { if (it.filled && shape?.outline?.closed != true) it.copy(filled = false) else it }

            /** The text a highlighter runs along, and where the pen was when it was last looked for. */
            var textLine: TextLine? = null
            var lookedAtX: Float = Float.NaN
            var lookedAtY: Float = Float.NaN
        }

        class Erasing(
            val pageId: ObjectId,
            val settings: EraserSettings,
            val xs: MutableList<Float> = mutableListOf(),
            val ys: MutableList<Float> = mutableListOf(),
            val swallowed: MutableSet<ObjectId> = LinkedHashSet(),
            /** Cached split previews, keyed by stroke, invalidated as the path grows. */
            val previews: MutableMap<ObjectId, List<StrokePoints>> = LinkedHashMap(),
            var previewedUpTo: Int = 0,
            /** When the touch began and when it was last seen, for telling a tap from a sweep. */
            var startMillis: Long = -1L,
            var endMillis: Long = 0L,
        ) : Gesture {
            val isCircling: Boolean get() = settings.mode == EraserMode.CIRCLE
        }
    }

    private var gesture: Gesture? = null

    /**
     * How long the pen must be held still for a stroke to settle into a shape. Zero turns it off.
     *
     * Set by the editor from the user's preference rather than fixed, because the spec makes the
     * delay configurable and because it is the one number that decides whether shape snapping
     * feels helpful or feels like the app second-guessing you.
     */
    var shapeSnapHoldMillis: Long = 0L

    /** Which cover tapes are lifted, which decides what the eraser and the gestures can reach. */
    val tapes: CoverTapes = CoverTapes()

    var shapeSnapSettings: ShapeSnapSettings = ShapeSnapSettings.DEFAULT

    /**
     * Whether a pen that moves on after its stroke became a shape resizes and turns the shape. Off,
     * it takes the shape away again and goes on drawing.
     */
    var shapeAdjust: Boolean = false

    /**
     * What a scribble does. [GestureAction.OFF] means a scribble is just a stroke.
     *
     * Set by the editor from the user's preference, like [shapeSnapHoldMillis]: the session
     * recognises the gesture, and what is *under* it - handwriting, typed text - is for whoever
     * set [onScribble] to say.
     */
    var scribbleAction: GestureAction = GestureAction.OFF

    /** The strict reading of a scribble: used when no handwriting is under it. */
    var scribbleSettings: ScribbleSettings = ScribbleSettings.DEFAULT

    /** The lenient reading: used when the user's own handwriting is under it. */
    var scribbleOverInkSettings: ScribbleSettings = ScribbleSettings.OVER_INK

    /**
     * Called when a stroke that has just ended is a scribble, before anything is committed.
     *
     * Returns whether it did something with it. True means the gesture was consumed: the scribble
     * is *not* stored, so a struck-out word does not keep the scrawl that struck it out. False -
     * there was nothing under it to act on - and the scribble is an ordinary stroke.
     */
    var onScribble: (ScribbleGesture) -> Boolean = { false }

    /**
     * What a double-tap with the pen does. [GestureAction.OFF] leaves a tap as a dot.
     *
     * Turning it on makes the session watch for two taps in a row, which costs nothing until a
     * second tap arrives.
     */
    var doubleTapAction: GestureAction = GestureAction.OFF

    /**
     * Called when two pen taps in quick succession land on the same spot, with the first tap's dot
     * already taken back.
     *
     * Returns whether it acted. False and the dot is put back and the second one is stored, so two
     * dots - an ellipsis, a pair of full stops - are exactly what they were.
     */
    var onPenDoubleTap: (PenDoubleTap) -> Boolean = { false }

    /**
     * How far apart two taps may land and still be a double-tap, in points.
     *
     * Set from the user's preference rather than fixed: it is the number a hand disagrees about.
     */
    var doubleTapSlopPoints: Float = DEFAULT_DOUBLE_TAP_SLOP_POINTS

    /**
     * The longest gap between two taps for them to be a double-tap, in milliseconds.
     *
     * Also set from the user's preference: how fast a hand taps is as personal as how steady it is.
     */
    var doubleTapWindowMillis: Long = DEFAULT_DOUBLE_TAP_WINDOW_MILLIS

    /** The last pen tap, kept only while [doubleTapAction] is on. */
    private var lastTap: TapRecord? = null

    /**
     * The ruler, as the editor currently has it.
     *
     * Read when a stroke begins and then captured for its lifetime: a stroke either started
     * against the edge or it did not, and re-deciding per sample would make a line snap in and out
     * along its length.
     */
    var ruler: RulerState = RulerState()

    /**
     * The line of text that a highlighter drawn from one place on a page to another runs along, or null where there is
     * none: page, x and y of the one place, x and y of the other. Asked again and again while the pen moves, so whoever
     * answers must not take long. The session knows strokes; what else is on a page is for the editor to say.
     */
    var textLineUnder: (ObjectId, Float, Float, Float, Float) -> TextLine? = { _, _, _, _, _ -> null }

    /**
     * What a highlighter makes of the way the pen went: a straight line, or one over the middle of the text and as thick
     * as that is high. Null for everything else, and for one that has settled into a shape.
     */
    private fun guided(drawing: Gesture.Drawing, samples: StrokePoints?): Pair<StrokePoints, BrushSpec>? {
        val held = drawing.builder.brush
        if (!held.isGuided || drawing.snapped != null || samples == null || samples.size < 2) return null
        val last = samples.size - 1
        val x0 = samples.x[0]; val y0 = samples.y[0]; val x1 = samples.x[last]; val y1 = samples.y[last]
        val extent = samples.bounds()
        if (hypot(extent.width, extent.height) < GUIDED_FROM) return null

        if (held.fitsText && !(hypot(x1 - drawing.lookedAtX, y1 - drawing.lookedAtY) < LOOKED_EVERY && isActive)) {
            drawing.textLine = textLineUnder(drawing.pageId, x0, y0, x1, y1)
            drawing.lookedAtX = x1
            drawing.lookedAtY = y1
        }
        val line = drawing.textLine
        val brush = if (line == null) drawing.brush else drawing.brush.copy(sizePoints = line.height)

        if (held.straight && hypot(x1 - x0, y1 - y0) >= GUIDED_FROM) {
            val points = samples.endsOnly()
            if (line != null) {
                for (i in 0..1) line.raised(points.x[i], points.y[i], line.offset(points.x[i], points.y[i])).let { (x, y) -> points.x[i] = x; points.y[i] = y }
            } else if (drawing.guide == null) {
                val dx = kotlin.math.abs(x1 - x0)
                val dy = kotlin.math.abs(y1 - y0)
                if (dy <= dx * NEARLY_LEVEL) points.y[1] = y0 else if (dx <= dy * NEARLY_LEVEL) points.x[1] = x0
            }
            return points to brush
        }
        if (line == null) return samples to brush
        val by = (0..last).sumOf { line.offset(samples.x[it], samples.y[it]).toDouble() }.toFloat() / samples.size
        val moved = (0..last).map { line.raised(samples.x[it], samples.y[it], by) }
        return StrokePoints(
            x = FloatArray(samples.size) { moved[it].first },
            y = FloatArray(samples.size) { moved[it].second },
            pressure = samples.pressure,
            tilt = samples.tilt,
            orientation = samples.orientation,
            timeOffsetsMillis = samples.timeOffsetsMillis,
            startTimeMillis = samples.startTimeMillis,
        ) to brush
    }

    /** Called when a held stroke settles into a shape, so the UI can acknowledge it. */
    var onSnapped: (SnapShape) -> Unit = {}

    /** True while a pen or eraser gesture is in flight. */
    val isActive: Boolean get() = gesture != null

    /** The shape the stroke in flight has settled into, or null. */
    val snappedShape: SnapShape?
        get() = (gesture as? Gesture.Drawing)?.snapped?.shape

    /** True once the pen is resizing or turning that shape, which changes it with every sample. */
    val isAdjustingShape: Boolean get() = (gesture as? Gesture.Drawing)?.adjusted != null

    /** Whether the live stroke changes all over with every sample, instead of growing at its end. */
    val liveStrokeIsRedrawn: Boolean
        get() = isAdjustingShape || (gesture as? Gesture.Drawing)?.let { it.rectangle || it.builder.brush.isGuided || (it.snapped != null && it.builder.brush.isTape) } == true

    /** True while the stroke in flight is being held against the ruler's edge. */
    val isOnRuler: Boolean get() = (gesture as? Gesture.Drawing)?.guide != null

    /**
     * The stroke being drawn right now, for the live preview. Null when not drawing.
     *
     * Once the stroke has settled into a shape this returns the *shape*, not the samples. That is
     * what makes snapping visible before it is committed: the user sees the circle while the pen
     * is still down, and lifting the pen keeps what they can already see.
     */
    val liveStroke: StrokePoints?
        get() = (gesture as? Gesture.Drawing)?.let { drawing ->
            if (drawing.rectangle) boxOf(drawing)?.first
            else drawing.shapePoints ?: drawing.builder.snapshot().let { guided(drawing, it)?.first ?: it }
        }

    /** Tells one live stroke from the next. The same object for as long as the pen is down. */
    val liveStrokeKey: Any?
        get() = (gesture as? Gesture.Drawing)?.builder

    val liveBrush: BrushSpec?
        get() = (gesture as? Gesture.Drawing)?.let { if (it.rectangle) boxOf(it)?.second else guided(it, it.builder.snapshot())?.second ?: it.brush }

    /** The tape over the box the pen has opened so far, or null while it is no bigger than a tap. */
    private fun boxOf(drawing: Gesture.Drawing): Pair<StrokePoints, BrushSpec>? = with(drawing.builder) {
        CoverTapes.rectangle(brush, drawing.startX, drawing.startY, drawing.lastX, drawing.lastY, startTimeMillis)
    }

    /** Bounds of the live stroke, so a renderer can invalidate only the affected region. */
    val liveBounds: RectPt?
        get() = (gesture as? Gesture.Drawing)?.builder?.bounds()

    /** The eraser's path so far, for drawing its outline. Null when not erasing. */
    val liveEraser: EraserPath?
        get() = (gesture as? Gesture.Erasing)?.takeUnless { it.isCircling }?.let { eraserPathOf(it) }

    /** The loop being drawn by the circling eraser, in the page's points. Null when there is none. */
    val liveEraseLoop: LassoPath?
        get() = (gesture as? Gesture.Erasing)?.takeIf { it.isCircling && it.xs.size >= 2 }?.let(::loopOf)

    /**
     * The placed things - pictures, tables, boxes - the circling eraser takes along with the ink.
     * Asked when the loop is finished; whoever answers lets go of them first, for they are about to
     * be deleted. The session knows ink, and what else is on a page is the text layer's.
     */
    var objectsInLoop: (ObjectId, LassoPath) -> List<ObjectId> = { _, _ -> emptyList() }

    /** Called after [objectsInLoop] gave something and it has been deleted. */
    var onObjectsErased: () -> Unit = {}

    /**
     * Starts a gesture. Returns false when the intent is not one this session handles - panning
     * and ignored pointers are the caller's business.
     */
    fun begin(pageId: ObjectId, intent: PointerIntent, sample: InkSample): Boolean {
        cancel()
        return when (intent) {
            is PointerIntent.Draw -> {
                val guide = RulerGuide(ruler).takeIf { it.engagedAt(sample.x, sample.y) }
                val first = guide?.hold(sample) ?: sample
                val builder = StrokeBuilder(
                    brush = intent.brush,
                    startTimeMillis = if (sample.timeMillis > 0) sample.timeMillis else clock.nowMillis(),
                )
                builder.add(first)
                gesture = Gesture.Drawing(
                    pageId = pageId,
                    builder = builder,
                    guide = guide,
                    stillSinceMillis = first.timeMillis,
                    stillX = first.x,
                    stillY = first.y,
                    rectangle = intent.rectangle,
                    startX = first.x,
                    startY = first.y,
                )
                true
            }

            is PointerIntent.Erase -> {
                val erasing = Gesture.Erasing(pageId, intent.settings)
                gesture = erasing
                extendErase(erasing, listOf(sample))
                true
            }

            // Selection gestures are the selection session's business, not this one's.
            is PointerIntent.Select, PointerIntent.Pan, PointerIntent.Ignore -> false
        }
    }

    /** Adds samples. A [MotionEvent]'s historical samples should all be passed, not just the latest. */
    fun extend(samples: List<InkSample>) {
        if (samples.isEmpty()) return
        when (val current = gesture) {
            is Gesture.Drawing -> extendDrawing(current, samples)
            is Gesture.Erasing -> extendErase(current, samples)
            null -> Unit
        }
    }

    /**
     * Adds samples to a stroke, holding it to the ruler and watching for a hold-to-snap.
     *
     * The snap is re-evaluated rather than latched: if the pen moves again after settling, the
     * shape is dropped and the stroke carries on from the samples it always had. Latching would
     * mean a user who paused mid-stroke could not continue, which is a worse failure than a snap
     * that does not stick.
     *
     * But "moves again" is two different questions before and after the shape appears, which is
     * why there are two radii. Before: the user is being asked to hold still, so any wander
     * outside [SNAP_STILL_RADIUS_POINTS] restarts the hold. After: the shape is on screen and the
     * user is deciding whether to keep it, so it takes a deliberate movement -
     * [SNAP_ESCAPE_RADIUS_POINTS] - to take it away again.
     *
     * With one radius for both, a hand holding a pen against glass drifts out of it within a
     * frame or two and the shape vanishes as soon as it appears - which is exactly what a device
     * reported. The escape radius is also what makes lifting the pen reliable, because a stylus
     * usually slides a little on the way up.
     */
    private fun extendDrawing(current: Gesture.Drawing, samples: List<InkSample>) {
        for (raw in samples) {
            val adjuster = current.adjuster
            if (adjuster != null) {
                adjuster.at(raw.x, raw.y)?.let { current.adjusted = it }
                continue
            }
            val sample = current.guide?.hold(raw) ?: raw
            current.builder.add(sample)
            current.lastX = sample.x
            current.lastY = sample.y
            // A box is a shape already.
            if (current.rectangle) continue

            val dx = sample.x - current.stillX
            val dy = sample.y - current.stillY
            val radius = if (current.snapped == null) {
                SNAP_STILL_RADIUS_POINTS
            } else {
                SNAP_ESCAPE_RADIUS_POINTS
            }
            if (dx * dx + dy * dy > radius * radius) {
                current.stillX = sample.x
                current.stillY = sample.y
                current.stillSinceMillis = sample.timeMillis
                current.snapped = null
                continue
            }

            if (current.snapped != null) continue
            if (shapeSnapHoldMillis <= 0L) continue
            // A stroke already held to the ruler is a straight line by construction; recognising
            // it again would only risk turning it into something else.
            if (current.guide != null || (current.builder.brush.isGuided && current.builder.brush.straight)) continue
            if (sample.timeMillis - current.stillSinceMillis < shapeSnapHoldMillis) continue

            val snapshot = current.builder.snapshot() ?: continue
            val result = ShapeSnapper.recognise(snapshot, shapeSnapSettings) ?: continue
            current.snapped = result
            if (shapeAdjust) current.adjuster = ShapeAdjuster(result, sample.x, sample.y)
            onSnapped(result.shape)
        }
    }

    fun extend(sample: InkSample) = extend(listOf(sample))

    /**
     * Ends the gesture and commits it as one transaction.
     *
     * Returns the id of a committed stroke when drawing, or null when erasing or when there was
     * nothing to commit.
     */
    fun end(finalSample: InkSample? = null): ObjectId? {
        val current = gesture ?: return null
        gesture = null

        return when (current) {
            is Gesture.Drawing -> {
                if (current.rectangle) {
                    finalSample?.let { current.guide?.hold(it) ?: it }?.let {
                        current.lastX = it.x
                        current.lastY = it.y
                    }
                    val (points, brush) = boxOf(current) ?: return null
                    return committer.commitStroke(pageId = current.pageId, points = points, brush = brush)
                }
                // A settled shape is what the user is looking at, so it is what gets committed -
                // the final sample would only drag a corner of it back to where the pen happened
                // to be.
                val points = current.shapePoints
                    ?: current.builder.finish(
                        finalSample?.let { current.guide?.hold(it) ?: it },
                    )
                    ?: return null
                if (consumedAsGesture(current, points)) return null
                val (laid, brush) = guided(current, points) ?: (points to current.brush)
                val committed = committer.commitStroke(pageId = current.pageId, points = laid, brush = brush)
                liftTapesUnder(current, points)
                rememberTap(current.pageId, points, committed)
                committed
            }

            is Gesture.Erasing -> {
                finalSample?.let { extendErase(current, listOf(it)) }
                if (consumedAsEraserDoubleTap(current)) return null
                val before = committer.mark()
                commitErase(current)
                rememberEraserTap(current, wrote = committer.mark() != before)
                null
            }
        }
    }

    /** Writing that begins on a tape would vanish under it, so the tape comes off instead. */
    private fun liftTapesUnder(current: Gesture.Drawing, points: StrokePoints) {
        if (current.builder.brush.isTape) return
        val under = cache.tapesOn(current.pageId).filter { tapes.hides(it) && CoverTapes.covers(it, points.x[0], points.y[0]) }
        if (under.isNotEmpty()) tapes.lift(under.map { it.id })
    }

    /**
     * Whether the stroke that just ended was a gesture that was acted on, and so is not stored.
     *
     * A stroke held to the ruler or settled into a shape is deliberate drawing and is never a
     * gesture - it was already something else. A highlighter is excluded as well: scribbling with
     * one is shading, and shading over text is marking it, not striking it out.
     */
    private fun consumedAsGesture(current: Gesture.Drawing, points: StrokePoints): Boolean {
        if (current.guide != null || current.snapped != null || current.builder.brush.isTape) return false
        // Nor on top of a tape, where it would act on what cannot be seen.
        val bounds = points.bounds()
        if (tapes.isHidden(cache.tapesOn(current.pageId), (bounds.left + bounds.right) / 2f, (bounds.top + bounds.bottom) / 2f)) return false
        return consumedAsScribble(current, points) || consumedAsPenDoubleTap(current, points)
    }

    private fun consumedAsScribble(current: Gesture.Drawing, points: StrokePoints): Boolean {
        val action = scribbleAction
        if (action == GestureAction.OFF || current.builder.brush.pen == PenKind.HIGHLIGHTER) {
            return false
        }
        // Two readings of the same stroke. Handwriting under it first, read leniently: a zigzag
        // over strokes already on the page is the user doing something to them, so it needs little
        // proof of its own. Only if there is none does it fall back to the strict reading, which is what
        // stands between ordinary writing and a deleted paragraph of typed text.
        val loose = ScribbleDetector.detect(points, scribbleOverInkSettings) ?: return false
        val covered = ScribbleTargets.strokesCovered(
            cache.strokesInDrawOrder(current.pageId).filterNot { it.brush.isTape },
            loose.bounds,
        )
        if (covered.isNotEmpty()) {
            return onScribble(
                ScribbleGesture(
                    pageId = current.pageId,
                    bounds = loose.bounds,
                    coveredStrokeIds = covered.map { it.id },
                    action = action,
                ),
            )
        }
        val strict = ScribbleDetector.detect(points, scribbleSettings) ?: return false
        return onScribble(
            ScribbleGesture(
                pageId = current.pageId,
                bounds = strict.bounds,
                coveredStrokeIds = emptyList(),
                action = action,
            ),
        )
    }

    /**
     * A pen double-tap: this tap, and the one before it, in the same place.
     *
     * The first tap was committed as a dot, because nothing could know it was the first of two.
     * Finding out now, the dot is taken back *before* the action runs, so that an action which
     * edits (removing a word) leaves one clean undo step behind it and one which does not
     * (selecting) is not followed by a Redo that brings a dot back. If nothing is there to act on,
     * the dot goes back and both taps are stored - they were never a gesture.
     */
    private fun consumedAsPenDoubleTap(current: Gesture.Drawing, points: StrokePoints): Boolean {
        val action = doubleTapAction
        if (action == GestureAction.OFF || lastTap == null || !isTap(points)) return false
        return resolveDoubleTap(
            pageId = current.pageId,
            x = points.x[0],
            y = points.y[0],
            startMillis = points.startTimeMillis,
            action = action,
        )
    }

    /**
     * A double-tap with the eraser: toggling back to the pen.
     *
     * The same gesture as with the pen, and it has to be recognised on this path too. An erase is a
     * different gesture from a stroke, so a touch with the eraser on never reaches the pen's tap
     * logic - and the result was a double-tap that switched *to* the eraser and could not switch
     * back.
     *
     * Only toggling means anything here. With the eraser in the hand, a tap is an erase, and
     * select-the-word or remove-the-word would be an erase that also does something else.
     */
    private fun consumedAsEraserDoubleTap(current: Gesture.Erasing): Boolean {
        if (doubleTapAction != GestureAction.TOGGLE_ERASER || lastTap == null) return false
        if (!isTap(current)) return false
        return resolveDoubleTap(
            pageId = current.pageId,
            x = current.xs[0],
            y = current.ys[0],
            startMillis = current.startMillis,
            action = GestureAction.TOGGLE_ERASER,
        )
    }

    /**
     * Whether the tap that is ending is the second of a pair, and if so, acts on it.
     *
     * The first tap has already been committed - as a dot, or as an erase - because nothing could
     * know it was the first of two. Finding out now, what it did is taken back *before* the action
     * runs, so that an action which edits leaves one clean undo step behind it and one which does
     * not is not followed by a Redo that brings the first tap's work back.
     *
     * **Only if the first tap wrote anything.** A pen tap always commits a dot, but an eraser tap
     * over empty paper erases nothing and writes nothing, and undoing *then* would reverse whatever
     * the user did before - the stroke they drew a moment ago. The same goes for the redo stack,
     * which belongs to the user and is only cleared when this took something out of it.
     *
     * If nothing wants the tap the work is put back and the taps stand as they were.
     */
    private fun resolveDoubleTap(
        pageId: ObjectId,
        x: Float,
        y: Float,
        startMillis: Long,
        action: GestureAction,
    ): Boolean {
        val first = lastTap ?: return false
        lastTap = null
        val quick = startMillis - first.endMillis <= doubleTapWindowMillis
        val near = hypot(x - first.x, y - first.y) <= doubleTapSlopPoints
        if (first.pageId != pageId || !quick || !near) return false

        val retracted = first.wrote
        if (retracted && !committer.retractIfUnchangedSince(first.markAfter, pageId)) return false

        if (onPenDoubleTap(PenDoubleTap(pageId, x, y, action))) {
            if (retracted) committer.forgetRedo()
            return true
        }
        if (retracted) committer.restoreRetracted(pageId)
        return false
    }

    /** Remembers a stroke that was a tap, so the next one can find out it was the second. */
    private fun rememberTap(pageId: ObjectId, points: StrokePoints, committed: ObjectId?) {
        if (doubleTapAction == GestureAction.OFF || committed == null || !isTap(points)) {
            lastTap = null
            return
        }
        lastTap = TapRecord(
            pageId = pageId,
            x = points.x[0],
            y = points.y[0],
            endMillis = points.startTimeMillis + points.durationMillis(),
            markAfter = committer.mark(),
            wrote = true,
        )
    }

    /** Remembers an eraser tap, and whether it erased anything. See [resolveDoubleTap]. */
    private fun rememberEraserTap(erasing: Gesture.Erasing, wrote: Boolean) {
        if (doubleTapAction != GestureAction.TOGGLE_ERASER || !isTap(erasing)) {
            lastTap = null
            return
        }
        lastTap = TapRecord(
            pageId = erasing.pageId,
            x = erasing.xs[0],
            y = erasing.ys[0],
            endMillis = erasing.endMillis,
            markAfter = committer.mark(),
            wrote = wrote,
        )
    }

    /** A touch with the eraser is a tap if it barely moved and was over quickly. */
    private fun isTap(erasing: Gesture.Erasing): Boolean {
        if (erasing.xs.isEmpty()) return false
        val travelX = (erasing.xs.max() - erasing.xs.min())
        val travelY = (erasing.ys.max() - erasing.ys.min())
        if (hypot(travelX, travelY) > TAP_MAX_TRAVEL_POINTS) return false
        return erasing.endMillis - erasing.startMillis <= TAP_MAX_MILLIS
    }

    /** A tap is a dot: it barely moved, and it was over quickly. */
    private fun isTap(points: StrokePoints): Boolean {
        if (points.size == 0) return false
        val bounds = points.bounds()
        if (hypot(bounds.width, bounds.height) > TAP_MAX_TRAVEL_POINTS) return false
        return !points.hasTimestamps || points.durationMillis() <= TAP_MAX_MILLIS
    }

    private class TapRecord(
        val pageId: ObjectId,
        val x: Float,
        val y: Float,
        val endMillis: Long,
        val markAfter: Long,
        /** Whether this tap changed the note, and so has something to take back. */
        val wrote: Boolean,
    )

    /**
     * Abandons the gesture without committing.
     *
     * Used when the platform cancels a gesture - a palm landing mid-stroke, the window losing
     * focus. Nothing is written, so there is nothing to undo.
     */
    fun cancel() {
        gesture = null
    }

    // ----------------------------------------------------------------- render hints

    /** Whether the eraser has already swallowed this stroke, so the renderer should skip it. */
    fun isPendingErased(strokeId: ObjectId): Boolean =
        (gesture as? Gesture.Erasing)?.swallowed?.contains(strokeId) == true

    /**
     * Fragments to draw in place of a stroke the eraser has cut, or null to draw it unchanged.
     *
     * This is what makes partial erasing look immediate while still committing once.
     */
    fun previewOf(strokeId: ObjectId): List<StrokePoints>? =
        (gesture as? Gesture.Erasing)?.previews?.get(strokeId)

    /** Every stroke the eraser has taken or cut so far: the ones that are not drawn as the note has them. */
    val touchedByEraser: Set<ObjectId>
        get() = (gesture as? Gesture.Erasing)?.let { it.swallowed + it.previews.keys }.orEmpty()

    // ----------------------------------------------------------------- internals

    private fun extendErase(erasing: Gesture.Erasing, samples: List<InkSample>) {
        for (sample in samples) {
            // Before the decimation below, which drops samples: the *time* of a touch is the time
            // of its last sample, not of the last one kept.
            val at = if (sample.timeMillis > 0) sample.timeMillis else clock.nowMillis()
            if (erasing.startMillis < 0) erasing.startMillis = at
            erasing.endMillis = at
            // Decimate: an eraser disc is tens of points across, so sub-point moves add nothing
            // but cost. Without this, a slow sweep would re-split its candidates hundreds of times.
            val lastIndex = erasing.xs.lastIndex
            if (lastIndex >= 0) {
                val dx = sample.x - erasing.xs[lastIndex]
                val dy = sample.y - erasing.ys[lastIndex]
                val step = if (erasing.isCircling) LOOP_STEP_POINTS else erasing.settings.radiusPoints * ERASER_STEP_FRACTION
                if (dx * dx + dy * dy < step * step) continue
            }
            erasing.xs += sample.x
            erasing.ys += sample.y
        }
        // Nothing goes until the loop is finished, so there is nothing to work out on the way.
        if (erasing.xs.size == erasing.previewedUpTo || erasing.isCircling) return
        refreshPreview(erasing)
    }

    /** Recomputes what the eraser has done so far, for the live preview. */
    private fun refreshPreview(erasing: Gesture.Erasing) {
        val path = eraserPathOf(erasing) ?: return
        erasing.previewedUpTo = erasing.xs.size

        val near = cache.candidatesAlong(erasing.pageId, path)
        val candidates = near.filter { committer.isWithinReach(it, near, path, erasing.settings.target, tapes) }

        when (erasing.settings.mode) {
            EraserMode.WHOLE_STROKE -> {
                for (stroke in committer.strokesTouching(
                    erasing.pageId,
                    path,
                    erasing.settings.target,
                    tapes,
                )) {
                    erasing.swallowed += stroke.id
                }
            }

            EraserMode.PARTIAL -> {
                for (stroke in candidates) {
                    if (stroke.id in erasing.swallowed) continue
                    if (stroke.brush.isTape) {
                        if (committer.touches(stroke, path)) erasing.swallowed += stroke.id
                        continue
                    }
                    when (
                        val result = StrokeSplitter.erase(stroke.points, path, stroke.halfWidth)
                    ) {
                        StrokeSplitter.Result.Untouched -> Unit
                        StrokeSplitter.Result.FullyErased -> {
                            erasing.swallowed += stroke.id
                            erasing.previews.remove(stroke.id)
                        }
                        is StrokeSplitter.Result.Split ->
                            erasing.previews[stroke.id] = result.fragments
                    }
                }
            }

            EraserMode.CIRCLE -> Unit
        }
    }

    private fun commitErase(erasing: Gesture.Erasing) {
        val path = eraserPathOf(erasing)
        when (erasing.settings.mode) {
            EraserMode.WHOLE_STROKE ->
                if (erasing.swallowed.isNotEmpty()) {
                    committer.eraseWholeStrokes(erasing.pageId, erasing.swallowed.toList())
                }

            EraserMode.PARTIAL ->
                if (path != null) {
                    committer.erasePartial(
                        pageId = erasing.pageId,
                        eraser = path,
                        target = erasing.settings.target,
                        tapes = tapes,
                    )
                }

            EraserMode.CIRCLE -> {
                val loop = loopOf(erasing)
                // A line that never came round, or a tap, is not a loop. Nothing is erased by one:
                // guessing at what it was meant to go round would be guessing at what to delete.
                if (loop.isLine || !loop.encloses(MIN_LOOP_AREA_POINTS)) return
                val target = erasing.settings.target
                val objects = if (target == EraserTarget.EVERYTHING) objectsInLoop(erasing.pageId, loop) else emptyList()
                committer.eraseInLoop(erasing.pageId, loop, target, objects, tapes)
                if (objects.isNotEmpty()) onObjectsErased()
            }
        }
    }

    private fun loopOf(erasing: Gesture.Erasing) = LassoPath(erasing.xs.toFloatArray(), erasing.ys.toFloatArray())

    private fun eraserPathOf(erasing: Gesture.Erasing): EraserPath? {
        if (erasing.xs.isEmpty()) return null
        return EraserPath(
            x = erasing.xs.toFloatArray(),
            y = erasing.ys.toFloatArray(),
            radiusPoints = erasing.settings.radiusPoints.coerceAtLeast(MIN_ERASER_RADIUS),
        )
    }

    companion object {
        /**
         * Eraser samples closer than this fraction of its radius are dropped. A quarter of the
         * radius cannot skip a stroke, and keeps the live re-splitting affordable.
         */
        const val ERASER_STEP_FRACTION: Float = 0.25f

        const val MIN_ERASER_RADIUS: Float = 1f

        /** The circling eraser keeps its loop this fine, so that zoomed in it still goes where it was drawn. */
        private const val LOOP_STEP_POINTS = 1f

        /** A loop smaller than this, about 1.5 mm square, is a tap. */
        private const val MIN_LOOP_AREA_POINTS = 20f

        /**
         * How far the pen may wander and still count as held still, in points.
         *
         * About 2 mm. A stylus resting on glass reports jitter of a few tenths of a point, but a
         * hand holding a pen still drifts rather more than that, and the anchor does not follow
         * the drift - so this has to cover the whole wander over the hold, not the step between
         * two samples. It was 1 mm, which a real hand leaves well before the hold completes.
         */
        /** How far a pen may move and still be a tap, in points. About a millimetre. */
        const val TAP_MAX_TRAVEL_POINTS: Float = 3f

        /** How long a tap may last. A tap is over before a stroke would have begun. */
        const val TAP_MAX_MILLIS: Int = 250

        /** The gap between two taps that makes them one double-tap. */
        const val DEFAULT_DOUBLE_TAP_WINDOW_MILLIS: Long = 350L

        /**
         * How far apart two taps may land, in points: about 3 mm.
         *
         * Tight on purpose. A pen double-tap shares its motion with an ellipsis, where the dots are
         * a few points apart and written quickly - and a looser radius would take the second dot of
         * "..." for the second half of a gesture.
         */
        const val DEFAULT_DOUBLE_TAP_SLOP_POINTS: Float = 8f

        const val SNAP_STILL_RADIUS_POINTS: Float = 6f

        /**
         * How far the pen must travel to undo a shape that has already settled, in points.
         *
         * About 8 mm: far enough that no amount of holding still shakes the shape off, short
         * enough that carrying on with the stroke is obviously carrying on. The gap between this
         * and [SNAP_STILL_RADIUS_POINTS] is the whole fix for a shape that appeared and then
         * reverted to the drawing while the pen was still down.
         */
        const val SNAP_ESCAPE_RADIUS_POINTS: Float = 24f
    }
}

/** A scribble the session recognised, and what it was scribbled over. */
class ScribbleGesture(
    val pageId: ObjectId,
    /** The area scribbled over, in page points. */
    val bounds: RectPt,
    /** Handwriting strokes the scribble covers. Typed text is not known to the session. */
    val coveredStrokeIds: List<ObjectId>,
    val action: GestureAction,
)

/** Two pen taps in the same place, in page points. */
class PenDoubleTap(
    val pageId: ObjectId,
    val x: Float,
    val y: Float,
    val action: GestureAction,
)

