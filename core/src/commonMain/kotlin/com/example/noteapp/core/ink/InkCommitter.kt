package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.doc.TiledPoint
import com.example.noteapp.core.doc.AudioMark
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.doc.attachedNoteOf
import com.example.noteapp.core.doc.isLocked
import com.example.noteapp.core.doc.isStacked
import com.example.noteapp.core.doc.inkAttachedTo
import com.example.noteapp.core.doc.wholeGroupsOf
import com.example.noteapp.core.doc.ungroup
import com.example.noteapp.core.doc.stickyColorOf
import com.example.noteapp.core.doc.isAnchoredToText
import com.example.noteapp.core.doc.groupOf
import com.example.noteapp.core.doc.group
import com.example.noteapp.core.doc.carry
import com.example.noteapp.core.doc.carriedWith
import com.example.noteapp.core.doc.canGroup
import com.example.noteapp.core.doc.InkAttachment
import com.example.noteapp.core.doc.brushOf
import com.example.noteapp.core.doc.audioMarkOf
import com.example.noteapp.core.doc.clearPage
import com.example.noteapp.core.doc.clearableOn
import com.example.noteapp.core.doc.setSpec
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.transformOf
import com.example.noteapp.core.oplog.FractionalIndex
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.tools.EraserTarget
import kotlin.math.ceil
import kotlin.math.hypot

/** What an erase actually did, for the status line and for tests. */
data class EraseOutcome(
    val strokesRemoved: Int,
    val fragmentsCreated: Int,
) {
    val changedAnything: Boolean get() = strokesRemoved > 0 || fragmentsCreated > 0

    companion object {
        val NOTHING = EraseOutcome(0, 0)
    }
}

/**
 * Writes ink into a note: new strokes, whole-stroke erasing, and partial erasing.
 *
 * ## Ordering is the whole job
 *
 * Geometry is written and flushed *before* the operation that references it, always. The reverse
 * order would let a crash leave a note holding a stroke whose points do not exist - a hole in the
 * drawing. This way a crash can only orphan a geometry file, which is invisible and gets collected.
 * That rule is why committing ink lives here rather than being spread across the UI.
 *
 * ## One gesture is one undo step
 *
 * An eraser sweep crossing thirty strokes is a single transaction, not thirty. Undo has to match
 * what the user did, not what the implementation did.
 */
class InkCommitter(
    private val note: NoteStore.OpenNote,
    private val cache: PageInkCache,
) {

    /**
     * A marker for "nothing has been written since", to hand back to [retractIfUnchangedSince].
     *
     * The document's own count of applied operations, so it moves for any write at all - a stroke
     * from another pane, a text edit, an undo - and not only for the writes this class makes.
     */
    /**
     * Where the sticky notes on a page are, bottom of the stacking order first - what decides which
     * note, if any, a new stroke is attached to. Set by the platform, which is the layer that knows
     * how tall a growing note has become; null means nothing is ever attached.
     */
    var attachmentCandidates: ((ObjectId) -> List<Pair<ObjectId, RectPt>>)? = null

    private fun noteFor(pageId: ObjectId, bounds: RectPt): ObjectId? {
        val candidates = attachmentCandidates?.invoke(pageId) ?: return null
        return InkAttachment.targetFor(bounds, candidates)
    }

    fun mark(): Long = note.state.appliedOperations

    /**
     * Takes back the last transaction, but only if nothing has been written since [mark].
     *
     * What a pen double-tap needs: the first tap has already been committed as a dot, and the
     * second one discovers that the pair was a gesture and not two dots. Taking the dot back is an
     * undo, so it is only safe when that dot is still the last thing done - which is what the mark
     * checks. Anything else in between and it declines, and the dot stays.
     */
    fun retractIfUnchangedSince(mark: Long, pageId: ObjectId): Boolean {
        if (note.state.appliedOperations != mark) return false
        val undone = note.document.undo()
        if (undone) cache.refresh(pageId)
        return undone
    }

    /** Puts back what [retractIfUnchangedSince] took, for a gesture that was not one. */
    fun restoreRetracted(pageId: ObjectId): Boolean {
        val redone = note.document.redo()
        if (redone) cache.refresh(pageId)
        return redone
    }

    /** Drops the redo stack. See [UndoManager.clearRedo]. */
    fun forgetRedo() = note.document.undoManager.clearRedo()

    /**
     * Stores a finished stroke.
     *
     * Returns the new stroke's id, or null for a stroke with no samples - which happens when a
     * stylus reports a touch and a lift with nothing in between.
     */
    /**
     * Where in a running audio recording "now" is, or null when nothing is being recorded. Set by
     * whoever owns the recorder; a stroke committed while it answers is tagged with its position,
     * which is what lets a tap on writing jump the recording to it.
     */
    var audioPosition: (() -> AudioMark?)? = null

    /**
     * The tag for a stroke committed *now* that took [points].durationMillis to write: its start,
     * not its end, is the moment worth jumping to.
     */
    private fun audioMark(points: StrokePoints): AudioMark? {
        val now = audioPosition?.invoke() ?: return null
        val began = (now.atMillis - points.durationMillis()).coerceAtLeast(0L)
        return AudioMark(now.track, began)
    }

    fun commitStroke(
        pageId: ObjectId,
        points: StrokePoints,
        brush: BrushSpec,
        anchor: TiledPoint? = null,
    ): ObjectId? {
        if (points.size == 0) return null

        // One locked unit: between writing the geometry and committing the operation that names
        // it, the file is indistinguishable from an orphan, and the garbage collector sweeping in
        // that window would take it. Durable-first ordering inside the unit is unchanged.
        val strokeId = note.withDocumentLock {
            val dataId = note.writeStrokeData(points)
            note.document.addStroke(
                page = pageId,
                strokeDataId = dataId,
                brush = brush,
                bounds = points.bounds(),
                anchor = anchor,
                attachedTo = noteFor(pageId, points.bounds()),
                audio = audioMark(points),
            )
        }
        cache.refresh(pageId)
        return strokeId
    }

    /** Tombstones whole strokes. Reversible in one step. */
    fun eraseWholeStrokes(pageId: ObjectId, strokeIds: Collection<ObjectId>, objects: Collection<ObjectId> = emptyList()): EraseOutcome {
        if (strokeIds.isEmpty() && objects.isEmpty()) return EraseOutcome.NOTHING
        note.document.edit("Erase") {
            strokeIds.forEach { delete(it) }
            objects.forEach { delete(it) }
        }
        cache.refresh(pageId)
        return EraseOutcome(strokesRemoved = strokeIds.size, fragmentsCreated = 0)
    }

    /**
     * Removes everything a loop was drawn round, as one step to undo: each stroke any part of which
     * is in it, whole, and [objects] - the placed things found in it - with the ink a sticky note
     * among them carries. Anything locked stays, and so does ink on a sticky note that is locked.
     */
    fun eraseInLoop(
        pageId: ObjectId,
        loop: LassoPath,
        target: EraserTarget = EraserTarget.EVERYTHING,
        objects: List<ObjectId> = emptyList(),
        tapes: CoverTapes = CoverTapes(),
    ): EraseOutcome {
        val strokes = cache.strokesInDrawOrder(pageId)
            // A loop takes what a tape hides along with the tape; a tape that is lifted stays.
            .filter { mayTake(it, target, tapes) }
            .filter { LassoSelection.matches(loop, it, SelectionCoverage.TOUCHES) }
            .map { it.id }
            .filterNot { note.state.isLocked(it) || note.state.attachedNoteOf(it)?.let(note.state::isLocked) == true }
        val things = objects.filterNot(note.state::isLocked)
        val gone = LinkedHashSet(strokes)
        things.forEach { gone += note.state.inkAttachedTo(it) }
        if (gone.isEmpty() && things.isEmpty()) return EraseOutcome.NOTHING
        note.document.edit("Erase") {
            things.forEach { delete(it) }
            gone.forEach { delete(it) }
        }
        cache.refresh(pageId)
        return EraseOutcome(strokesRemoved = gone.size, fragmentsCreated = 0)
    }

    /**
     * Strokes the eraser is actually touching.
     *
     * Two stages: the spatial index rejects everything far away, then each remaining stroke gets a
     * precise distance test against its centre line, widened by half its drawn width so erasing a
     * thick marker feels the same as erasing a thin pen.
     */
    fun strokesTouching(
        pageId: ObjectId,
        eraser: EraserPath,
        target: EraserTarget = EraserTarget.EVERYTHING,
        tapes: CoverTapes = CoverTapes(),
    ): List<LoadedStroke> {
        val candidates = cache.candidatesAlong(pageId, eraser)
        return candidates.filter { stroke ->
            isWithinReach(stroke, candidates, eraser, target, tapes) && touches(stroke, eraser)
        }
    }

    /**
     * Whether the eraser may take this one at all.
     *
     * What a tape hides is safe from it, for nobody can see what they would be rubbing out: the tape
     * goes and the writing stays. Over a lifted tape it is the other way round, since there it is the
     * writing that is being corrected.
     */
    internal fun isWithinReach(
        stroke: LoadedStroke,
        candidates: List<LoadedStroke>,
        eraser: EraserPath,
        target: EraserTarget,
        tapes: CoverTapes,
    ): Boolean {
        if (!mayTake(stroke, target, tapes)) return false
        if (stroke.brush.isTape) return true
        val covering = candidates.filter(tapes::hides)
        if (covering.isEmpty()) return true
        val reach = eraser.radiusPoints + stroke.halfWidth
        return !stroke.points.anyAlong(reach / 2f) { x, y ->
            eraser.distanceSquaredTo(x, y) <= reach * reach && tapes.isHidden(covering, x, y)
        }
    }

    private fun mayTake(stroke: LoadedStroke, target: EraserTarget, tapes: CoverTapes): Boolean = when (target) {
        EraserTarget.EVERYTHING -> !stroke.brush.isTape || tapes.hides(stroke)
        EraserTarget.HIGHLIGHTER -> stroke.drawsBeneathInk
        // Asked for by name, a lifted one is meant too.
        EraserTarget.TAPE -> stroke.brush.isTape
    }

    internal fun touches(stroke: LoadedStroke, eraser: EraserPath): Boolean {
        if (stroke.brush.isTape && CoverTapes.isRectangle(stroke.points)) return CoverTapes.isMetBy(stroke, eraser)
        // One that goes in and out again crosses the line, so it is enough to look where it has been.
        if (stroke.brush.isFilledTape && (0 until eraser.size).any { CoverTapes.isInside(stroke.points, eraser.x[it], eraser.y[it]) }) return true
        val reach = eraser.radiusPoints + stroke.halfWidth
        return stroke.points.anyAlong(reach / 2f) { x, y -> eraser.distanceSquaredTo(x, y) <= reach * reach }
    }

    /**
     * Whether [test] holds anywhere along the line, looked at in steps no longer than [step].
     *
     * Not at the samples alone: a fast pen leaves them far apart, and a straightened line has just
     * the two at its ends.
     */
    private inline fun StrokePoints.anyAlong(step: Float, test: (Float, Float) -> Boolean): Boolean {
        for (index in 0 until size) if (test(x[index], y[index])) return true
        for (index in 0 until size - 1) {
            val dx = x[index + 1] - x[index]
            val dy = y[index + 1] - y[index]
            val pieces = ceil(hypot(dx, dy) / step).toInt().coerceIn(2, MAX_PIECES)
            for (piece in 1 until pieces) {
                val at = piece.toFloat() / pieces
                if (test(x[index] + dx * at, y[index] + dy * at)) return true
            }
        }
        return false
    }

    /**
     * Cuts strokes where the eraser crossed them, keeping the rest.
     *
     * Fragments are ordinary strokes of raw samples, so an erased stroke still re-renders at any
     * zoom, exports as vectors and converges under sync. See
     * [StrokeSplitter] for why splitting beats masking.
     */
    fun erasePartial(
        pageId: ObjectId,
        eraser: EraserPath,
        target: EraserTarget = EraserTarget.EVERYTHING,
        tapes: CoverTapes = CoverTapes(),
    ): EraseOutcome {
        val near = cache.candidatesAlong(pageId, eraser)
        val candidates = near.filter { isWithinReach(it, near, eraser, target, tapes) }
        if (candidates.isEmpty()) return EraseOutcome.NOTHING

        // One locked unit, so fragment geometry cannot be collected as orphaned between being
        // written and being referenced. See [commitStroke].
        val outcome = note.withDocumentLock {
            val fullyErased = mutableListOf<ObjectId>()
            val splits = mutableListOf<PendingSplit>()

            for (stroke in candidates) {
                // A tape is peeled off, not cut up.
                if (stroke.brush.isTape) {
                    if (touches(stroke, eraser)) fullyErased += stroke.id
                    continue
                }
                when (
                    val result = StrokeSplitter.erase(stroke.points, eraser, stroke.halfWidth)
                ) {
                    StrokeSplitter.Result.Untouched -> Unit
                    StrokeSplitter.Result.FullyErased -> fullyErased += stroke.id
                    is StrokeSplitter.Result.Split -> {
                        // All fragment geometry is durable before any operation mentions it.
                        val written = result.fragments.map { fragment ->
                            WrittenFragment(note.writeStrokeData(fragment), fragment)
                        }
                        splits += PendingSplit(stroke.id, stroke.brush, written)
                    }
                }
            }

            if (fullyErased.isEmpty() && splits.isEmpty()) return@withDocumentLock EraseOutcome.NOTHING

            var created = 0
            note.document.edit("Erase") {
                fullyErased.forEach { delete(it) }
                for (split in splits) {
                    delete(split.original)
                    val attached = note.state.attachedNoteOf(split.original)
                    val group = note.state.groupOf(split.original)
                    // ...and still ink that was written at that point in the recording.
                    val audio = note.state.audioMarkOf(split.original)
                    // What was behind a picture is not in front of it for having been cut.
                    val behind = note.state.isStacked(split.original)
                    for (fragment in split.fragments) {
                        val fragmentId = create(type = ObjectTypes.STROKE, parent = pageId, order = if (behind) note.state.orderOf(split.original) else null)
                        if (behind) setBool(fragmentId, Fields.STACKED, true)
                        // What is left of ink on a sticky note is still on the note.
                        attached?.let { set(fragmentId, Fields.ATTACHED_TO, FieldValue.Ref(it)) }
                        group?.let { set(fragmentId, Fields.GROUP, FieldValue.Ref(it)) }
                        audio?.let {
                            set(fragmentId, Fields.AUDIO_REF, FieldValue.Ref(it.track))
                            setLong(fragmentId, Fields.AUDIO_AT, it.atMillis)
                        }
                        setText(fragmentId, Fields.STROKE_DATA, fragment.dataId)
                        setSpec(fragmentId, Fields.BRUSH, split.brush)
                        setSpec(fragmentId, Fields.BOUNDS, fragment.points.bounds())
                        created += 1
                    }
                }
            }
            EraseOutcome(
                strokesRemoved = fullyErased.size + splits.size,
                fragmentsCreated = created,
            )
        }

        if (outcome.changedAnything) cache.refresh(pageId)
        return outcome
    }


    // ----------------------------------------------------------------- selections

    /**
     * Records that a selection was moved, resized or rotated.
     *
     * The transform is *composed* onto whatever each stroke already carried, rather than replacing
     * it, so a drag after a rotate behaves like a drag after a rotate and not like a drag of the
     * original. Geometry is not rewritten - see [StrokeTransform] for why - which is what makes
     * dragging a page of handwriting one small operation rather than a rewrite of megabytes.
     *
     * The cached bounds are updated with it, because they are what a spatial query uses before a
     * stroke's geometry has been loaded; leaving them behind would make a moved stroke
     * un-erasable until the note was reopened.
     */
    fun transformStrokes(
        pageId: ObjectId,
        strokeIds: Collection<ObjectId>,
        transform: StrokeTransform,
        label: String = "Move",
        /** What is not ink and goes along, where [transform] only moves. */
        objects: Set<ObjectId> = emptySet(),
    ): Int {
        if ((strokeIds.isEmpty() && objects.isEmpty()) || transform.isIdentity) return 0
        val state = note.state
        note.document.edit(label) {
            carry(objects, transform.tx, transform.ty, moved = strokeIds)
            for (strokeId in strokeIds) {
                // Read before the transform is written. The cache reloads a stroke from the
                // document, so once the new transform is in, its bounds are *already* moved, and
                // applying the move to them again stored bounds twice as far away as the stroke.
                val moved = cache.get(pageId, strokeId)?.bounds?.let { transform.apply(it) }
                val existing = state.transformOf(strokeId)
                setSpec(strokeId, Fields.TRANSFORM, existing.then(transform))
                if (moved != null) {
                    setSpec(strokeId, Fields.BOUNDS, moved)
                    // A note that comes along keeps its ink; where it is now, [noteFor] does not know yet.
                    if (state.attachedNoteOf(strokeId) !in objects) reattach(strokeId, noteFor(pageId, moved))
                }
            }
        }
        cache.refresh(pageId)
        return strokeIds.size + objects.size
    }

    /** Recolours or re-sizes the pens of a selection. One transaction, one undo step. */
    fun restyleStrokes(
        pageId: ObjectId,
        strokeIds: Collection<ObjectId>,
        label: String,
        update: (BrushSpec) -> BrushSpec,
    ): Int {
        if (strokeIds.isEmpty()) return 0
        val state = note.state
        var changed = 0
        note.document.edit(label) {
            for (strokeId in strokeIds) {
                val current = state.brushOf(strokeId)
                val updated = update(current)
                if (updated == current) continue
                setSpec(strokeId, Fields.BRUSH, updated)
                changed += 1
            }
        }
        cache.refresh(pageId)
        return changed
    }

    /**
     * Copies a selection in place, offset a little so the copy is visible.
     *
     * The copies reference the *same* geometry files as the originals and differ only by a
     * transform, so duplicating a densely drawn selection costs a few hundred bytes. The store's
     * collector only removes a geometry file once nothing references it.
     */
    fun duplicateStrokes(
        pageId: ObjectId,
        strokeIds: Collection<ObjectId>,
        offsetX: Float = DUPLICATE_OFFSET_POINTS,
        offsetY: Float = DUPLICATE_OFFSET_POINTS,
    ): List<ObjectId> {
        if (strokeIds.isEmpty()) return emptyList()
        val state = note.state
        val offset = StrokeTransform.translate(offsetX, offsetY)
        val created = mutableListOf<ObjectId>()
        note.document.edit("Duplicate") {
            for (strokeId in strokeIds) {
                val dataId = state.strokeDataIdOf(strokeId) ?: continue
                val copy = create(type = ObjectTypes.STROKE, parent = pageId)
                setText(copy, Fields.STROKE_DATA, dataId)
                setSpec(copy, Fields.BRUSH, state.brushOf(strokeId))
                setSpec(copy, Fields.TRANSFORM, state.transformOf(strokeId).then(offset))
                // The original is untouched, so its cached bounds are still where it is.
                cache.get(pageId, strokeId)?.let { loaded ->
                    val moved = offset.apply(loaded.bounds)
                    setSpec(copy, Fields.BOUNDS, moved)
                    noteFor(pageId, moved)?.let { set(copy, Fields.ATTACHED_TO, FieldValue.Ref(it)) }
                }
                created += copy
            }
        }
        cache.refresh(pageId)
        return created
    }

    /**
     * Pastes clipboard content with its top-left corner at a point.
     *
     * Geometry is written fresh rather than shared, because the clipboard's strokes may have come
     * from another note whose files this one cannot reference.
     */
    fun pasteStrokes(
        pageId: ObjectId,
        content: ClipContent,
        atX: Float,
        atY: Float,
    ): List<ObjectId> {
        if (content.strokes.isEmpty()) return emptyList()
        val dx = atX - content.bounds.left
        val dy = atY - content.bounds.top
        // One locked unit; see [commitStroke].
        val created = note.withDocumentLock {
            val written = content.strokes.map { clip ->
                val moved = StrokeTransform.translate(dx, dy).apply(clip.points)
                Triple(note.writeStrokeData(moved), moved, clip.brush)
            }
            val pasted = mutableListOf<ObjectId>()
            note.document.edit("Paste") {
                for ((dataId, points, brush) in written) {
                    val stroke = create(type = ObjectTypes.STROKE, parent = pageId)
                    setText(stroke, Fields.STROKE_DATA, dataId)
                    setSpec(stroke, Fields.BRUSH, brush)
                    setSpec(stroke, Fields.BOUNDS, points.bounds())
                    noteFor(pageId, points.bounds())?.let { set(stroke, Fields.ATTACHED_TO, FieldValue.Ref(it)) }
                    pasted += stroke
                }
            }
            pasted
        }
        cache.refresh(pageId)
        return created
    }

    /**
     * Brings a selection in front of everything on the page, or sends it behind everything.
     *
     * Ordering is a fractional index, so this writes to what is selected and touches nothing else on the
     * page - which is the whole reason the document orders siblings that way.
     *
     * Ink is drawn over all that floats, so a place in the order is not enough to put it behind a picture:
     * what is sent to the back is marked as lying among those things, and brought to the front it is
     * ordinary ink again. See [isStacked]. A cover tape stays over what it covers.
     *
     * [objects] are what is not ink and goes along. All of it keeps the order it has among itself.
     */
    fun reorderStrokes(
        pageId: ObjectId,
        strokeIds: Collection<ObjectId>,
        toFront: Boolean,
        objects: Collection<ObjectId> = emptyList(),
    ): Int {
        // One locked unit: nothing may come between reading the order and writing the new one.
        val count = note.withDocumentLock {
            val state = note.state
            val (moving, others) = (strokeIds + objects).toSet().let { chosen -> state.children(pageId).partition { it in chosen } }
            if (moving.isEmpty()) return@withDocumentLock 0
            // As they are seen, bottom first: what floats and the ink among it, then the ink over all that.
            val ink = cache.strokesInDrawOrder(pageId).filterNot { it.isStacked }.map { it.id }.toSet()
            val seen = moving.filterNot { it in ink } + moving.toSet().let { chosen -> ink.filter { it in chosen } }

            note.document.edit(if (toFront) "Bring to front" else "Send to back") {
                if (toFront) {
                    var last = state.orderOf(others.lastOrNull() ?: moving.last())
                    for (id in seen) {
                        last = FractionalIndex.after(last)
                        setOrder(id, last)
                        if (state.isStacked(id)) clear(id, Fields.STACKED)
                    }
                } else {
                    val first = state.orderOf(others.firstOrNull() ?: moving.first()) ?: FractionalIndex.after(null)
                    seen.zip(FractionalIndex.severalBefore(first, seen.size)) { id, key ->
                        setOrder(id, key)
                        if (state.typeOf(id) == ObjectTypes.STROKE && !state.isStacked(id) && !state.brushOf(id).isTape) setBool(id, Fields.STACKED, true)
                    }
                }
            }
            seen.size
        }
        cache.refresh(pageId)
        return count
    }

    /**
     * Straightens a selection: each stroke is replaced by the shape it was evidently meant to be.
     *
     * The spec lists "straighten" among the selection actions without defining it, and there are
     * two readings: tidy each shape, or line handwriting up on a baseline. This is the first -
     * it reuses the shape recogniser, so a wobbly circle becomes a circle and a shaky line becomes
     * a line, and anything the recogniser does not recognise is left exactly as drawn.
     *
     * The stroke object survives and only its geometry reference changes, so a selection stays
     * selected across the operation and undo puts the original samples back.
     */
    fun straightenStrokes(pageId: ObjectId, strokeIds: Collection<ObjectId>): Int {
        if (strokeIds.isEmpty()) return 0
        // One locked unit; see [commitStroke].
        val replaced = note.withDocumentLock {
            val replacements = mutableListOf<Triple<ObjectId, String, StrokePoints>>()
            for (strokeId in strokeIds) {
                val loaded = cache.get(pageId, strokeId) ?: continue
                if (loaded.brush.isTape) continue
                val snapped = ShapeSnapper.recognise(loaded.points) ?: continue
                replacements += Triple(strokeId, note.writeStrokeData(snapped.points), snapped.points)
            }
            if (replacements.isEmpty()) return@withDocumentLock 0

            note.document.edit("Straighten") {
                for ((strokeId, dataId, points) in replacements) {
                    setText(strokeId, Fields.STROKE_DATA, dataId)
                    setSpec(strokeId, Fields.BOUNDS, points.bounds())
                    // The new samples are already where the stroke appeared, so any transform it
                    // was carrying has been absorbed and must not be applied a second time.
                    setSpec(strokeId, Fields.TRANSFORM, StrokeTransform.IDENTITY)
                }
            }
            replacements.size
        }
        if (replaced > 0) cache.refresh(pageId)
        return replaced
    }

    /** Moves strokes to another page, e.g. dragging a selection across a page break. */
    fun moveStrokesToPage(
        strokeIds: Collection<ObjectId>,
        fromPage: ObjectId,
        toPage: ObjectId,
        transform: StrokeTransform = StrokeTransform.IDENTITY,
        objects: Set<ObjectId> = emptySet(),
    ): Int {
        if ((strokeIds.isEmpty() && objects.isEmpty()) || fromPage == toPage) return 0
        val state = note.state
        note.document.edit("Move to page") {
            carry(objects, transform.tx, transform.ty, moved = strokeIds, page = toPage)
            for (strokeId in strokeIds) {
                // Before anything is written, for the reason in [transformStrokes].
                val moved = cache.get(fromPage, strokeId)?.bounds?.let { transform.apply(it) }
                setParent(strokeId, toPage)
                if (!transform.isIdentity) {
                    setSpec(strokeId, Fields.TRANSFORM, state.transformOf(strokeId).then(transform))
                    if (moved != null) setSpec(strokeId, Fields.BOUNDS, moved)
                }
                // A note on the old page cannot carry ink that is now on another; the new page's
                // notes may.
                if (state.attachedNoteOf(strokeId) !in objects) reattach(strokeId, moved?.let { noteFor(toPage, it) })
            }
        }
        cache.refresh(fromPage)
        cache.refresh(toPage)
        return strokeIds.size + objects.size
    }

    // ----------------------------------------------------------------- groups

    /** What is selected together with [things]: the rest of their groups. */
    fun wholeGroupsOf(things: Collection<ObjectId>): List<ObjectId> = note.withDocumentLock { note.state.wholeGroupsOf(things) }

    /** Everything that is moved when [things] are, themselves included: strokes, then what is not ink. */
    fun movedWith(things: Collection<ObjectId>): Pair<Set<ObjectId>, Set<ObjectId>> = note.withDocumentLock {
        val state = note.state
        val ink = things.filter { state.stickyColorOf(it) != null }.flatMap(state::inkAttachedTo)
        val own = LinkedHashSet(things + ink)
        val (strokes, objects) = (own + state.carriedWith(own)).partition { state.typeOf(it) == ObjectTypes.STROKE }
        strokes.toSet() to objects.filterNot(state::isLocked).toSet()
    }

    /** Whether [objects] can leave their page. A picture anchored to the text of one cannot. */
    fun mayChangePage(objects: Collection<ObjectId>): Boolean = objects.none(note.state::isAnchoredToText)

    fun canGroup(pageId: ObjectId, things: Collection<ObjectId>): Boolean = note.withDocumentLock { note.state.canGroup(pageId, things) }

    fun hasGroup(things: Collection<ObjectId>): Boolean = things.any { note.state.groupOf(it) != null }

    fun group(pageId: ObjectId, things: Collection<ObjectId>): Boolean = note.document.group(pageId, things) != null

    fun ungroup(things: Collection<ObjectId>): Boolean = note.document.ungroup(things)

    /** Whether [thing] is still on [pageId]. */
    fun isOn(pageId: ObjectId, thing: ObjectId): Boolean = note.state.parentOf(thing) == pageId && !note.state.isDeleted(thing)

    /** Those of [objects] that a selection's Delete takes. A recording has a Delete of its own, as with the eraser. */
    fun deletable(objects: Collection<ObjectId>): List<ObjectId> = objects.filter { note.state.typeOf(it) != ObjectTypes.AUDIO_TRACK }

    /** Clears a page. One transaction, so one undo brings it all back. */
    fun clearPage(pageId: ObjectId, includeLocked: Boolean = true): EraseOutcome {
        // What is cleared is decided in one place, [NoteDocument.clearPage]: this used to have its own
        // rule, and took the imported PDF with it.
        val content = note.state.clearableOn(pageId, includeLocked)
        if (content.isEmpty()) return EraseOutcome.NOTHING
        note.document.clearPage(pageId, includeLocked)
        cache.refresh(pageId)
        return EraseOutcome(strokesRemoved = content.size, fragmentsCreated = 0)
    }

    /** Points [stroke] at [target], or at nothing, writing only when that changes. */
    private fun NoteDocument.Editor.reattach(stroke: ObjectId, target: ObjectId?) {
        if (note.state.attachedNoteOf(stroke) == target && (target != null || note.state.field(stroke, Fields.ATTACHED_TO) == null)) return
        if (target == null) clear(stroke, Fields.ATTACHED_TO) else set(stroke, Fields.ATTACHED_TO, FieldValue.Ref(target))
    }

    private class PendingSplit(
        val original: ObjectId,
        val brush: BrushSpec,
        val fragments: List<WrittenFragment>,
    )

    private class WrittenFragment(val dataId: String, val points: StrokePoints)

    companion object {
        /** About 4 mm. Far enough that a duplicate is visibly a second copy, near enough to drag. */
        const val DUPLICATE_OFFSET_POINTS: Float = 12f
    }
}

/** A line across the largest page with the smallest eraser needs far fewer; a broken one must not hang the pen. */
private const val MAX_PIECES = 4_096
