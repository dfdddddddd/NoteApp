package com.example.noteapp.core.ink

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

/** What a drag on the selection does. */
enum class SelectionHandle {
    /** The body of the selection: drag to move it. */
    MOVE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    ROTATE,
    ;

    val isCorner: Boolean
        get() = this == TOP_LEFT || this == TOP_RIGHT || this == BOTTOM_LEFT || this == BOTTOM_RIGHT
}

/**
 * A selection, from the loop that makes it to the drag that moves it.
 *
 * ## Why this mirrors [InkSession]
 *
 * Same reasoning, same shape. Everything interesting about a selection is a decision - what a loop
 * caught, what a corner drag means, how many undo steps a transform becomes - and none of it is
 * platform work. Keeping it here means it is tested, and means a second platform inherits the
 * behaviour rather than reimplementing it from a description.
 *
 * ## One gesture, one undo step, with the result visible throughout
 *
 * A drag is *not* committed as it moves. [pendingTransform] carries it, the renderer applies that
 * to the selected strokes, and the document receives one transaction when the finger lifts. So the
 * user sees the result the whole way through a drag while undo still matches what they did - the
 * same arrangement the eraser uses for the same reason.
 *
 * Single-threaded, like the rest of the document path.
 */
class SelectionSession(
    private val cache: PageInkCache,
    private val committer: InkCommitter,
    private val clipboard: StrokeClipboard,
) {

    /** How much of a stroke a lasso must enclose. */
    var coverage: SelectionCoverage = SelectionCoverage.CONTAINS

    /**
     * The page the selection lives on. A selection never spans pages: one that is dragged onto another
     * page belongs to that one from the moment it is let go of.
     *
     * Every position this class takes or gives is in *this page's* own points, as strokes are - not
     * in the canvas's, which differ by where the page sits. They are the same on the first page,
     * which is how a lasso that worked there could find nothing on any other.
     */
    var pageId: ObjectId? = null
        private set

    private val selected = LinkedHashSet<ObjectId>()

    /** Fired whenever the selection or a pending drag changed, so a renderer can repaint. */
    var onChanged: () -> Unit = {}

    val selectedIds: Set<ObjectId> get() = selected

    val count: Int get() = selected.size

    val isEmpty: Boolean get() = selected.isEmpty()

    /** Pictures, boxes and the like the loop went right round. They are not ink, but can be made a group with it. */
    private val circled = LinkedHashSet<ObjectId>()

    /** What a drag moves: the ink, and what is grouped with it. Worked out when the selection changes, not as it is drawn. */
    var movingStrokes: Set<ObjectId> = emptySet()
        private set
    var movingObjects: Set<ObjectId> = emptySet()
        private set

    /** Where something that is not ink is on its page. Set by whoever lays it out. */
    var objectBounds: (page: ObjectId, id: ObjectId) -> RectPt? = { _, _ -> null }

    /** How many things that are not ink are selected. */
    val objectCount: Int get() = (circled + movingObjects).size

    var canGroup: Boolean = false
        private set
    var canUngroup: Boolean = false
        private set

    /** Only ink can be turned and stretched. */
    val canReshape: Boolean get() = movingObjects.isEmpty()

    private val everything: List<ObjectId> get() = (selected + circled).toList()

    /** Takes in the rest of the groups that are selected in part, and tells. */
    private fun changed() {
        val page = pageId
        if (page == null || (selected.isEmpty() && circled.isEmpty())) {
            movingStrokes = emptySet()
            movingObjects = emptySet()
            canGroup = false
            canUngroup = false
        } else {
            canUngroup = committer.hasGroup(everything)
            if (canUngroup) committer.wholeGroupsOf(everything).forEach { if (cache.get(page, it) != null) selected += it else if (it !in circled) circled += it }
            // Without ink, what was gone round is moved itself. With ink, only what is grouped with it goes along.
            val (strokes, objects) = committer.movedWith(selected.ifEmpty { circled })
            movingStrokes = strokes
            movingObjects = objects
            canGroup = (selected.size + circled.size) >= 2 && committer.canGroup(page, everything)
        }
        onChanged()
    }

    /** After a loop: what is not ink and lies in it. One thing alone is no selection of several: it has handles of its own. */
    fun circle(pageId: ObjectId, objects: Collection<ObjectId>) {
        if (this.pageId != pageId) return
        circled.clear()
        if (selected.isNotEmpty() || objects.size > 1 || committer.hasGroup(objects)) circled += objects
        changed()
    }

    fun group(): Boolean {
        val page = pageId ?: return false
        return committer.group(page, everything).also { changed() }
    }

    fun ungroup(): Boolean = committer.ungroup(everything).also { changed() }

    // ----------------------------------------------------------------- the loop being drawn

    private val lassoX = mutableListOf<Float>()
    private val lassoY = mutableListOf<Float>()
    private var rectangleFromX: Float = 0f
    private var rectangleFromY: Float = 0f
    private var drawingRectangle = false

    /** The loop as drawn so far, for the marching-ants preview. Null when not drawing one. */
    val liveLasso: LassoPath?
        get() = when {
            drawingRectangle -> LassoPath.rectangle(
                rectangleFromX,
                rectangleFromY,
                lassoX.lastOrNull() ?: rectangleFromX,
                lassoY.lastOrNull() ?: rectangleFromY,
            )

            lassoX.size >= 2 -> LassoPath(lassoX.toFloatArray(), lassoY.toFloatArray())
            else -> null
        }

    val isDrawingLasso: Boolean get() = lassoX.isNotEmpty()

    /** How far apart the loop's points are kept. Finer when zoomed in: see [minimumLoopArea]. */
    private var lassoStep = LASSO_STEP_POINTS

    /** The smallest area that is a loop and not a tap, in square points. */
    private var minimumLoopArea = LassoPath.MIN_AREA_POINTS

    /**
     * Starts a loop. [pointsPerPixel] is how much page one pixel covers, so that what counts as a
     * tap is judged on the glass: zoomed in, a loop round one letter is very small on the page.
     */
    fun beginLasso(pageId: ObjectId, x: Float, y: Float, pointsPerPixel: Float? = null) {
        lassoStep = pointsPerPixel?.let { minOf(LASSO_STEP_POINTS, it * LASSO_STEP_PX) } ?: LASSO_STEP_POINTS
        minimumLoopArea = pointsPerPixel?.let { (it * TAP_SIZE_PX) * (it * TAP_SIZE_PX) } ?: LassoPath.MIN_AREA_POINTS
        // What was selected belongs to the page it was on; a loop on another starts from nothing.
        if (this.pageId != pageId) letGo()
        this.pageId = pageId
        drawingRectangle = false
        lassoX.clear()
        lassoY.clear()
        lassoX += x
        lassoY += y
        onChanged()
    }

    private fun letGo() {
        selected.clear()
        circled.clear()
        changed()
    }

    fun beginRectangle(pageId: ObjectId, x: Float, y: Float) {
        minimumLoopArea = LassoPath.MIN_AREA_POINTS
        if (this.pageId != pageId) letGo()
        this.pageId = pageId
        drawingRectangle = true
        rectangleFromX = x
        rectangleFromY = y
        lassoX.clear()
        lassoY.clear()
        lassoX += x
        lassoY += y
        onChanged()
    }

    fun extendLasso(x: Float, y: Float) {
        if (lassoX.isEmpty()) return
        if (drawingRectangle) {
            lassoX[0] = x
            lassoY[0] = y
        } else {
            // Decimate: a loop drawn at 240 Hz carries hundreds of samples a centimetre apart, and
            // containment tests cost one segment each.
            val dx = x - lassoX.last()
            val dy = y - lassoY.last()
            if (dx * dx + dy * dy < lassoStep * lassoStep) return
            lassoX += x
            lassoY += y
        }
        onChanged()
    }

    /**
     * Closes the loop and selects what it caught. Returns how many strokes that was.
     *
     * A loop that encloses nothing - a tap, a flick - clears the selection rather than selecting
     * nothing, which is what tapping away from a selection should do. When touching is enough a
     * line that is no loop selects what it crossed, and a tap selects the stroke under it.
     */
    fun commitLasso(): Int {
        val page = pageId
        val lasso = liveLasso
        val tapped = lassoX.firstOrNull()?.let { it to lassoY.first() }
        lassoX.clear()
        lassoY.clear()
        val byRectangle = drawingRectangle
        drawingRectangle = false
        if (page == null) {
            clear()
            return 0
        }
        if (lasso == null || !isDeliberate(lasso)) {
            clear()
            if (coverage != SelectionCoverage.TOUCHES || byRectangle || tapped == null) return 0
            return if (selectAt(page, tapped.first, tapped.second)) 1 else 0
        }

        val caught = LassoSelection.select(lasso, cache.strokesInDrawOrder(page), coverage)
        selected.clear()
        circled.clear()
        selected += caught
        changed()
        return caught.size
    }

    /** Whether [lasso] says anything, rather than being a tap that wobbled. */
    fun isDeliberate(lasso: LassoPath): Boolean = lasso.encloses(minimumLoopArea) ||
        (coverage == SelectionCoverage.TOUCHES && lasso.isLine && lasso.lengthPoints >= sqrt(minimumLoopArea) * 2f)

    fun cancelLasso() {
        lassoX.clear()
        lassoY.clear()
        drawingRectangle = false
        onChanged()
    }

    // ----------------------------------------------------------------- selecting directly

    /** Selects the topmost stroke under a point. Returns false when there was nothing there. */
    fun selectAt(pageId: ObjectId, x: Float, y: Float, add: Boolean = false): Boolean {
        this.pageId = pageId
        val stroke = LassoSelection.strokeAt(cache.strokesInDrawOrder(pageId), x, y)
        if (stroke == null) {
            if (!add) clear()
            return false
        }
        if (!add) selected.clear()
        circled.clear()
        if (!selected.add(stroke.id)) selected -= stroke.id
        changed()
        return true
    }

    /**
     * Makes exactly these strokes the selection.
     *
     * For a gesture that has already worked out what it means - a scribble, a double-tap - rather
     * than a loop the user is still drawing. Replaces whatever was selected.
     */
    fun selectStrokes(pageId: ObjectId, ids: Collection<ObjectId>) {
        this.pageId = pageId
        selected.clear()
        circled.clear()
        selected.addAll(ids)
        changed()
    }

    fun selectAll(pageId: ObjectId): Int {
        this.pageId = pageId
        selected.clear()
        circled.clear()
        selected += cache.strokesInDrawOrder(pageId).map { it.id }
        changed()
        return selected.size
    }

    fun clear() {
        if (selected.isEmpty() && circled.isEmpty() && pendingTransform.isIdentity) return
        selected.clear()
        circled.clear()
        pendingTransform = StrokeTransform.IDENTITY
        dragHandle = null
        changed()
    }

    /**
     * Lets go of strokes that are gone from the page: erased, or undone. Returns whether any were.
     *
     * The box round a selection is made from its strokes and vanishes with them, but the count did
     * not, and the menu for the selection stayed on the screen with nothing selected.
     */
    fun forgetErased(): Boolean {
        val page = pageId ?: return false
        // A group may have been dissolved, or something of it moved to another page, on another device or by an undo.
        val grouped = circled.isNotEmpty() || canUngroup
        val gone = selected.retainAll { cache.get(page, it) != null } or circled.retainAll { committer.isOn(page, it) }
        if (!gone) {
            if (grouped && !isDragging) changed()
            return false
        }
        if (circled.size == 1 && selected.isEmpty() && !committer.hasGroup(circled)) circled.clear()
        if (selected.isEmpty() && circled.isEmpty()) cancelDrag()
        changed()
        return true
    }

    fun isSelected(strokeId: ObjectId): Boolean = strokeId in selected

    // ----------------------------------------------------------------- bounds and the live drag

    /**
     * Bounds of the selected strokes as the document holds them, with no pending drag applied.
     *
     * Null when nothing is selected, or when the selected strokes have since been erased by
     * another actor - which a sync could do at any moment, so every caller has to handle it.
     */
    fun committedBounds(): RectPt? {
        val page = pageId ?: return null
        var union: RectPt? = null
        for (strokeId in selected) {
            val stroke = cache.get(page, strokeId) ?: continue
            union = union?.union(stroke.bounds) ?: stroke.bounds
        }
        for (thing in movingObjects) {
            val there = objectBounds(page, thing) ?: continue
            union = union?.union(there) ?: there
        }
        return union
    }

    /** Bounds as currently shown, including a drag in progress. */
    fun bounds(): RectPt? = committedBounds()?.let { pendingTransform.apply(it) }

    /** The transform a drag has accumulated but not yet committed. */
    var pendingTransform: StrokeTransform = StrokeTransform.IDENTITY
        private set

    private var dragHandle: SelectionHandle? = null
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragBounds: RectPt? = null

    val isDragging: Boolean get() = dragHandle != null

    /** Starts a drag. Returns false when there is no selection to drag. */
    fun beginDrag(handle: SelectionHandle, x: Float, y: Float): Boolean {
        val bounds = committedBounds() ?: return false
        dragHandle = handle
        dragStartX = x
        dragStartY = y
        dragBounds = bounds
        pendingTransform = StrokeTransform.IDENTITY
        return true
    }

    /**
     * Updates the drag.
     *
     * Each handle is expressed as a transform of the selection's bounds, which is what keeps the
     * four corners consistent: dragging any of them moves that corner to the pointer and leaves
     * the opposite one fixed, because that is what [StrokeTransform.between] of the old and new
     * rectangles does.
     */
    fun dragTo(x: Float, y: Float) {
        val handle = dragHandle ?: return
        val bounds = dragBounds ?: return
        val dx = x - dragStartX
        val dy = y - dragStartY

        pendingTransform = when (handle) {
            SelectionHandle.MOVE -> StrokeTransform.translate(dx, dy)

            SelectionHandle.ROTATE -> {
                val centreX = (bounds.left + bounds.right) / 2f
                val centreY = (bounds.top + bounds.bottom) / 2f
                val before = ShapeGeometry.degreesOf(dragStartX - centreX, dragStartY - centreY)
                val after = ShapeGeometry.degreesOf(x - centreX, y - centreY)
                StrokeTransform.rotateAbout(centreX, centreY, snapAngle(after - before))
            }

            else -> {
                val target = resizedBounds(bounds, handle, dx, dy)
                StrokeTransform.between(bounds, target)
            }
        }
        onChanged()
    }

    /**
     * Ends a drag, writing it to the document as one transaction.
     *
     * Returns false when the drag amounted to nothing, so a tap on the selection does not become
     * an undo step that moves it by half a point.
     *
     * [landing] says where something moved to these bounds of this page ends up: it may have been
     * let go of over another page. See [CanvasLayout.landing].
     */
    fun endDrag(landing: (ObjectId, RectPt) -> CanvasLayout.Landing? = { _, _ -> null }): Boolean {
        val page = pageId
        val handle = dragHandle
        val transform = pendingTransform
        dragHandle = null
        dragBounds = null
        pendingTransform = StrokeTransform.IDENTITY

        if (page == null || handle == null || transform.isIdentity || (movingStrokes.isEmpty() && movingObjects.isEmpty())) {
            onChanged()
            return false
        }
        val label = when {
            handle == SelectionHandle.MOVE -> "Move selection"
            handle == SelectionHandle.ROTATE -> "Rotate selection"
            else -> "Resize selection"
        }
        val lands = if (handle == SelectionHandle.MOVE) committedBounds()?.let { landing(page, transform.apply(it)) } else null
        val whole = if (lands == null) transform else transform.then(StrokeTransform.translate(lands.dx, lands.dy))
        if (lands == null || lands.page == page) {
            committer.transformStrokes(page, movingStrokes, whole, label, movingObjects)
            onChanged()
        } else if (committer.mayChangePage(movingObjects)) {
            moveToPage(lands.page, whole)
        } else {
            onChanged()
            return false
        }
        return true
    }

    fun cancelDrag() {
        dragHandle = null
        dragBounds = null
        pendingTransform = StrokeTransform.IDENTITY
        onChanged()
    }

    /** Which handle a point is on, or null when it is not on the selection at all. */
    fun handleAt(x: Float, y: Float, handleRadiusPoints: Float = HANDLE_RADIUS_POINTS): SelectionHandle? {
        val bounds = bounds() ?: return null
        val corners = listOf(
            SelectionHandle.TOP_LEFT to (bounds.left to bounds.top),
            SelectionHandle.TOP_RIGHT to (bounds.right to bounds.top),
            SelectionHandle.BOTTOM_RIGHT to (bounds.right to bounds.bottom),
            SelectionHandle.BOTTOM_LEFT to (bounds.left to bounds.bottom),
        )
        if (canReshape) for ((handle, position) in corners) {
            val dx = x - position.first
            val dy = y - position.second
            if (dx * dx + dy * dy <= handleRadiusPoints * handleRadiusPoints) return handle
        }
        val rotateX = (bounds.left + bounds.right) / 2f
        val rotateY = bounds.top - ROTATE_HANDLE_OFFSET_POINTS
        val rdx = x - rotateX
        val rdy = y - rotateY
        if (canReshape && rdx * rdx + rdy * rdy <= handleRadiusPoints * handleRadiusPoints) {
            return SelectionHandle.ROTATE
        }
        return if (bounds.inflate(handleRadiusPoints / 2f).contains(x, y)) {
            SelectionHandle.MOVE
        } else {
            null
        }
    }

    /** Where the rotate handle sits, so the renderer and the hit test agree on it. */
    fun rotateHandlePosition(): Pair<Float, Float>? {
        val bounds = bounds()?.takeIf { canReshape } ?: return null
        return (bounds.left + bounds.right) / 2f to bounds.top - ROTATE_HANDLE_OFFSET_POINTS
    }

    // ----------------------------------------------------------------- acting on the selection

    fun delete(): Boolean {
        val page = pageId ?: return false
        if (movingStrokes.isEmpty() && movingObjects.isEmpty()) return false
        committer.eraseWholeStrokes(page, movingStrokes, committer.deletable(movingObjects))
        selected.clear()
        circled.clear()
        changed()
        return true
    }

    fun duplicate(): Boolean {
        val page = pageId ?: return false
        if (selected.isEmpty()) return false
        val copies = committer.duplicateStrokes(page, selected.toList())
        if (copies.isEmpty()) return false
        // Select the copies, so the next drag moves what was just made rather than the original.
        selectStrokes(page, copies)
        return true
    }

    fun copy(): Boolean {
        val page = pageId ?: return false
        val strokes = selected.mapNotNull { cache.get(page, it) }
        if (strokes.isEmpty()) return false
        clipboard.put(strokes)
        return true
    }

    fun cut(): Boolean {
        val page = pageId ?: return false
        if (!copy()) return false
        // Only what was copied: a picture grouped with the ink is not on the clipboard.
        committer.eraseWholeStrokes(page, selected.toList())
        clear()
        return true
    }

    /** Pastes with the content's top-left corner at a point, and selects what arrived. */
    fun paste(pageId: ObjectId, atX: Float, atY: Float): Boolean {
        val content = clipboard.content ?: return false
        val created = committer.pasteStrokes(pageId, content, atX, atY)
        if (created.isEmpty()) return false
        selectStrokes(pageId, created)
        return true
    }

    fun recolour(color: ArgbColor): Boolean {
        val page = pageId ?: return false
        if (selected.isEmpty()) return false
        val changed = committer.restyleStrokes(page, selected.toList(), "Recolour") {
            it.copy(color = color)
        }
        onChanged()
        return changed > 0
    }

    fun setThickness(sizePoints: Float): Boolean {
        val page = pageId ?: return false
        if (selected.isEmpty()) return false
        val changed = committer.restyleStrokes(page, selected.toList(), "Change thickness") {
            it.copy(sizePoints = sizePoints.coerceIn(MIN_THICKNESS_POINTS, MAX_THICKNESS_POINTS))
        }
        onChanged()
        return changed > 0
    }

    fun bringToFront(): Boolean = reorder(toFront = true)

    fun sendToBack(): Boolean = reorder(toFront = false)

    private fun reorder(toFront: Boolean): Boolean {
        val page = pageId ?: return false
        if (movingStrokes.isEmpty() && movingObjects.isEmpty()) return false
        val moved = committer.reorderStrokes(page, movingStrokes, toFront, movingObjects)
        onChanged()
        return moved > 0
    }

    fun straighten(): Boolean {
        val page = pageId ?: return false
        if (selected.isEmpty()) return false
        val changed = committer.straightenStrokes(page, selected.toList())
        onChanged()
        return changed > 0
    }

    /** Moves the selection to another page, keeping it selected there. */
    fun moveToPage(target: ObjectId, transform: StrokeTransform = StrokeTransform.IDENTITY): Boolean {
        val page = pageId ?: return false
        if ((movingStrokes.isEmpty() && movingObjects.isEmpty()) || page == target) return false
        committer.moveStrokesToPage(movingStrokes, page, target, transform, movingObjects)
        pageId = target
        // What was gone round but is in no group with the ink stayed behind.
        circled.retainAll { committer.isOn(target, it) }
        changed()
        return true
    }

    // ----------------------------------------------------------------- internals

    private fun resizedBounds(
        bounds: RectPt,
        handle: SelectionHandle,
        dx: Float,
        dy: Float,
    ): RectPt {
        var left = bounds.left
        var top = bounds.top
        var right = bounds.right
        var bottom = bounds.bottom
        when (handle) {
            SelectionHandle.TOP_LEFT -> {
                left += dx
                top += dy
            }
            SelectionHandle.TOP_RIGHT -> {
                right += dx
                top += dy
            }
            SelectionHandle.BOTTOM_LEFT -> {
                left += dx
                bottom += dy
            }
            SelectionHandle.BOTTOM_RIGHT -> {
                right += dx
                bottom += dy
            }
            else -> Unit
        }
        // A selection dragged through itself must not invert or collapse: a mirrored block of
        // handwriting is never what was meant, and a zero extent could not be dragged back out.
        val minimum = MIN_EXTENT_POINTS
        if (right - left < minimum) {
            if (handle == SelectionHandle.TOP_LEFT || handle == SelectionHandle.BOTTOM_LEFT) {
                left = right - minimum
            } else {
                right = left + minimum
            }
        }
        if (bottom - top < minimum) {
            if (handle == SelectionHandle.TOP_LEFT || handle == SelectionHandle.TOP_RIGHT) {
                top = bottom - minimum
            } else {
                bottom = top + minimum
            }
        }
        return RectPt(left, top, right, bottom)
    }

    /** 15-degree detents while rotating, the same family line snapping and the ruler use. */
    private fun snapAngle(degrees: Float): Float {
        val nearest = round(degrees / ROTATE_DETENT_DEGREES) * ROTATE_DETENT_DEGREES
        return if (abs(degrees - nearest) <= ROTATE_DETENT_TOLERANCE_DEGREES) nearest else degrees
    }

    companion object {
        /** Lasso samples closer than this are dropped; about 1 mm. */
        const val LASSO_STEP_POINTS: Float = 3f

        /** The same on the screen, which is the finer of the two when zoomed in. */
        private const val LASSO_STEP_PX = 5f

        /** A movement that stays within a square of this many pixels is a tap. About 1.5 mm. */
        private const val TAP_SIZE_PX = 16f

        /** About 5 mm: a comfortable finger target at 100%. */
        const val HANDLE_RADIUS_POINTS: Float = 14f

        const val ROTATE_HANDLE_OFFSET_POINTS: Float = 32f

        const val MIN_EXTENT_POINTS: Float = 8f

        const val MIN_THICKNESS_POINTS: Float = 0.2f
        const val MAX_THICKNESS_POINTS: Float = 72f

        const val ROTATE_DETENT_DEGREES: Float = 15f
        const val ROTATE_DETENT_TOLERANCE_DEGREES: Float = 4f
    }
}
