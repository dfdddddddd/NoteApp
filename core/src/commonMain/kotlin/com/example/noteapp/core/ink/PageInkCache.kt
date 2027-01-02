package com.example.noteapp.core.ink

import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.withNoteLock
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.doc.boundsOf
import com.example.noteapp.core.doc.brushOf
import com.example.noteapp.core.doc.floatingObjectsOn
import com.example.noteapp.core.doc.isStacked
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.transformOf
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints

/**
 * A stroke with its geometry in memory, ready to draw or hit-test.
 *
 * ## The transform is already applied
 *
 * [points] are the stored samples with the stroke's [transform] baked in, and [brush] is the
 * stored brush with the transform's width scale baked in. Everything downstream - the renderer,
 * the eraser, the lasso, bounds, export - therefore works in one coordinate system and needs no
 * knowledge of transforms at all. That is deliberate: applying it here is one place to get right
 * instead of a dozen, and it is why moving a selection costs one small operation rather than
 * rewriting geometry. See [StrokeTransform].
 */
class LoadedStroke(
    val id: ObjectId,
    val dataId: String,
    /** Samples with [transform] already applied. */
    val points: StrokePoints,
    /** The brush exactly as the document stores it. */
    val storedBrush: BrushSpec,
    val transform: StrokeTransform = StrokeTransform.IDENTITY,
    /** Whether it lies among the pictures and boxes, and not over them. See [PageInkCache.stackedInk]. */
    val isStacked: Boolean = false,
) {
    /** The brush as drawn: the stored brush, thickened or thinned by the transform. */
    val brush: BrushSpec =
        if (transform.isIdentity) storedBrush
        else storedBrush.scaledBy(transform.widthScale)

    /** Kept, because how a stroke is drawn is decided from it on every frame. */
    val halfWidth: Float = StrokeSplitter.maxHalfWidth(points, brush.sizePoints)

    /** Bounds including the drawn width, so hit tests and redraw regions agree. */
    val bounds: RectPt = StrokeGeometry.bounds(points, halfWidth)

    /** True when this stroke composites below the ink layer. */
    val drawsBeneathInk: Boolean get() = brush.drawsBeneathInk
}

/**
 * The ink of a page that was sent to the back, by where it lies among what floats there. Nearly always empty.
 */
class StackedInk(
    /** Under everything that floats, and under the page's own text. */
    val lowest: List<LoadedStroke>,
    /** Over at least one floating object, by the one it lies directly over. */
    val over: Map<ObjectId, List<LoadedStroke>>,
) {
    val isEmpty: Boolean get() = lowest.isEmpty() && over.isEmpty()

    companion object {
        val NONE = StackedInk(emptyList(), emptyMap())
    }
}

/**
 * Geometry of the pages currently on screen, loaded once and shared.
 *
 * ## Why a cache rather than reading on demand
 *
 * Three features need the same stroke geometry: drawing the page, deciding what an eraser is
 * touching, and deciding what a tap selected. Reading a stroke's file for each of those, on each
 * input sample, would mean thousands of disk reads a second during an eraser sweep. Loading each
 * stroke once and keeping it is not an optimisation so much as the only workable arrangement.
 *
 * ## Staying in step with the document
 *
 * The document, not this cache, is the source of truth. [sync] reconciles the two by loading what
 * has appeared and dropping what has been tombstoned, which makes it cheap to call after every
 * commit - the common case is a single added stroke. The [PageStrokeIndex] is maintained alongside,
 * so an eraser query never scans the page.
 *
 * ## Threading
 *
 * Reconciliation runs under the note's own lock, the same one every writer takes. It has to: the
 * draw path syncs on the main thread while selection edits commit from a background dispatcher,
 * and both mutate these maps - and the sync itself reads document state whose derived caches a
 * concurrent writer would be filling. Uncontended, the lock costs nanoseconds per frame;
 * contended, it is doing exactly the job it exists for.
 */
class PageInkCache(
    private val note: NoteStore.OpenNote,
    private val cellSizePoints: Float = PageStrokeIndex.DEFAULT_CELL_SIZE_POINTS,
) {

    private val lock: NoteLock = note.lock

    private class PageEntry {
        val strokes = HashMap<ObjectId, LoadedStroke>()

        /** The strokes of the page in document order. */
        var order: List<ObjectId> = emptyList()
        var index = PageStrokeIndex()
        var orderedCache: List<LoadedStroke>? = null

        /** What was sent to the back, bottom first; it is not in [orderedCache]. */
        var stacked: List<LoadedStroke> = emptyList()
        /** [stacked] and [orderedCache] in one, once somebody has asked for it. */
        var allCache: List<LoadedStroke>? = null
        /** Where [stacked] lies, which what else is on the page decides, as it was at [placedAt] operations. */
        var placed: StackedInk = StackedInk.NONE
        var placedAt: Long = -1L

        /** What of [orderedCache] is beneath the ink, and the rest of it, as it was when it was [splitOf]. */
        var highlights: List<LoadedStroke> = emptyList()
        var overHighlights: List<LoadedStroke> = emptyList()
        var splitOf: List<LoadedStroke>? = null

        /** How many in [orderedCache] are beneath the ink, and how many over it. */
        var beneath = 0
        var tapes = 0

        /**
         * The document's operation count when this page was last reconciled.
         *
         * The reason the cache can be asked for its strokes on every frame. Without it, [sync]
         * walked every live stroke on the page per call - fine at a hundred strokes and the
         * difference between 60 fps and a slideshow at ten thousand, which is the size the
         * acceptance criteria name. The document counts operations monotonically, so equality
         * here means nothing can have changed.
         */
        var syncedAtOperations: Long = -1L
        var contentBounds: RectPt? = null
    }

    private val pages = HashMap<ObjectId, PageEntry>()

    /** Strokes whose geometry file was missing. Diagnostics; normally empty. */
    val missingGeometry = LinkedHashSet<ObjectId>()

    /**
     * Brings [pageId] in line with the document and returns its strokes in draw order.
     *
     * Highlighter strokes sort first regardless of when they were drawn, which is how the spec's
     * "highlighter never darkens what it crosses" is actually achieved: compositing order, not a
     * blend mode. Cover tapes sort last for the opposite reason. Within each layer, document order is
     * preserved. What was sent to the back comes before all of them.
     *
     * For drawing a page this is [inkOnTop], and [stackedInk] among the pictures and boxes.
     */
    fun strokesInDrawOrder(pageId: ObjectId): List<LoadedStroke> = lock.withNoteLock {
        val onTop = inkOnTop(pageId)
        val entry = pages.getValue(pageId)
        if (entry.stacked.isEmpty()) onTop else entry.allCache ?: (entry.stacked + onTop).also { entry.allCache = it }
    }

    /** The ink that lies over everything else on the page, in draw order: all of it but [stackedInk]. */
    fun inkOnTop(pageId: ObjectId): List<LoadedStroke> = lock.withNoteLock {
        val entry = sync(pageId)
        entry.orderedCache?.let { return@withNoteLock it }
        val stacked = ArrayList<LoadedStroke>()
        val beneath = ArrayList<LoadedStroke>()
        val ink = ArrayList<LoadedStroke>(entry.order.size)
        val tapes = ArrayList<LoadedStroke>()
        for (id in entry.order) {
            val stroke = entry.strokes[id] ?: continue
            (if (stroke.isStacked) stacked else if (stroke.drawsBeneathInk) beneath else if (stroke.brush.isTape) tapes else ink) += stroke
        }
        val ordered = if (beneath.isEmpty() && tapes.isEmpty()) ink else beneath + ink + tapes
        entry.orderedCache = ordered
        entry.stacked = stacked
        entry.allCache = null
        entry.placedAt = -1L
        entry.beneath = beneath.size
        entry.tapes = tapes.size
        ordered
    }

    /** The highlighters of [inkOnTop], which are mixed with what they lie on, and so are drawn apart from the rest. */
    fun highlightsOn(pageId: ObjectId): List<LoadedStroke> = lock.withNoteLock { split(pageId).highlights }

    /** [inkOnTop] without [highlightsOn]. */
    fun inkOverHighlights(pageId: ObjectId): List<LoadedStroke> = lock.withNoteLock { split(pageId).overHighlights }

    private fun split(pageId: ObjectId): PageEntry {
        val all = inkOnTop(pageId)
        val entry = pages.getValue(pageId)
        // The same lists for as long as nothing changes: whoever keeps pictures of them goes by that.
        if (entry.splitOf !== all) {
            entry.splitOf = all
            entry.highlights = if (entry.beneath == 0) emptyList() else all.subList(0, entry.beneath)
            entry.overHighlights = if (entry.beneath == 0) all else all.subList(entry.beneath, all.size)
        }
        return entry
    }

    /** The ink that was sent to the back. Asked for in every frame, so a page without any costs nothing. */
    fun stackedInk(pageId: ObjectId): StackedInk = lock.withNoteLock {
        inkOnTop(pageId)
        val entry = pages.getValue(pageId)
        if (entry.stacked.isEmpty()) return@withNoteLock StackedInk.NONE
        if (entry.placedAt == entry.syncedAtOperations) return@withNoteLock entry.placed
        val strokes = entry.stacked.associateBy { it.id }
        val floating = note.state.floatingObjectsOn(pageId).toSet()
        val lowest = ArrayList<LoadedStroke>()
        val over = HashMap<ObjectId, MutableList<LoadedStroke>>()
        var under: ObjectId? = null
        for (id in note.state.children(pageId)) {
            if (id in floating) { under = id; continue }
            val stroke = strokes[id] ?: continue
            (under?.let { over.getOrPut(it) { ArrayList() } } ?: lowest) += stroke
        }
        entry.placedAt = entry.syncedAtOperations
        StackedInk(lowest, over).also { entry.placed = it }
    }

    /** The cover tapes among them, without a look at the others: every touch and lift of the pen asks for these. */
    fun tapesOn(pageId: ObjectId): List<LoadedStroke> = lock.withNoteLock {
        val all = strokesInDrawOrder(pageId)
        all.takeLast(pages.getValue(pageId).tapes)
    }

    /** Candidate strokes along an eraser's path, already narrowed by the spatial index. */
    fun candidatesAlong(pageId: ObjectId, eraser: EraserPath): List<LoadedStroke> =
        lock.withNoteLock {
            val entry = sync(pageId)
            entry.index.candidatesAlong(eraser).mapNotNull { entry.strokes[it] }
        }

    fun candidatesNear(pageId: ObjectId, x: Float, y: Float, radius: Float): List<LoadedStroke> =
        lock.withNoteLock {
            val entry = sync(pageId)
            entry.index.candidatesNear(x, y, radius).mapNotNull { entry.strokes[it] }
        }

    fun get(pageId: ObjectId, strokeId: ObjectId): LoadedStroke? =
        lock.withNoteLock { sync(pageId).strokes[strokeId] }

    fun strokeCount(pageId: ObjectId): Int = lock.withNoteLock { sync(pageId).strokes.size }

    /** Forgets a page, so the next access reloads it from scratch. */
    fun invalidate(pageId: ObjectId): Unit = lock.withNoteLock {
        pages.remove(pageId)
    }

    fun invalidateAll(): Unit = lock.withNoteLock {
        pages.clear()
        missingGeometry.clear()
    }

    /**
     * Loads strokes that have appeared and drops strokes that have gone.
     *
     * Deliberately a diff rather than a reload: after drawing one stroke the work is loading one
     * stroke, not re-reading the page.
     */
    /** Public form: reconciles the cache with the document and reports nothing. */
    fun refresh(pageId: ObjectId): Unit = lock.withNoteLock {
        sync(pageId)
    }

    private fun sync(pageId: ObjectId): PageEntry {
        val entry = pages.getOrPut(pageId) { PageEntry() }
        val operations = note.state.appliedOperations
        val syncedAt = entry.syncedAtOperations
        if (syncedAt == operations) return entry
        entry.syncedAtOperations = operations

        val live = note.state.strokesOn(pageId)
        if (takeInNewInk(entry, live, syncedAt)) return entry
        var changed = false
        var held = 0
        // Ink that is only added to can only reach further than it did.
        var extent = entry.contentBounds
        for (strokeId in live) {
            val existing = entry.strokes[strokeId]
            // Most strokes have not been written to since the last time, and need no reading:
            // comparing what the document says of each of ten thousand takes longer than a frame.
            if (existing != null && (note.state.lastChangeOf(strokeId) <= syncedAt || isUnchanged(existing))) {
                held += 1
                continue
            }
            // Either new, or its transform or brush was edited - a moved, resized, recoloured or
            // restyled stroke has different geometry to draw and hit-test, so it is reloaded.
            val loaded = load(strokeId) ?: continue
            extent = if (existing == null) extent?.union(loaded.bounds) else null
            entry.strokes[strokeId] = loaded
            entry.index.put(strokeId, loaded.bounds)
            held += 1
            changed = true
        }

        if (entry.strokes.size != held) {
            val liveIds = live.toHashSet()
            val gone = entry.strokes.keys.filterNot { it in liveIds }
            extent = null
            for (strokeId in gone) {
                entry.strokes.remove(strokeId)
                entry.index.remove(strokeId)
                changed = true
            }
        }

        if (changed || live != entry.order) {
            entry.order = live
            entry.orderedCache = null
            entry.contentBounds = extent
        }
        return entry
    }

    /**
     * The quick way when nothing has happened but that strokes were written: they come last, and none
     * of the others is looked at. This is what every lift of the pen waits for, so it must not take
     * longer the more there is on the page. False, with nothing done, when it is not as simple as that.
     */
    private fun takeInNewInk(entry: PageEntry, live: List<ObjectId>, syncedAt: Long): Boolean {
        // Something is missing its geometry, which may be there by now.
        if (entry.strokes.size != entry.order.size) return false
        val changed = note.state.changedSince(syncedAt) ?: return false
        if (changed.any { it in entry.strokes }) return false
        val before = entry.order.size
        val new = live.subList(before.coerceAtMost(live.size), live.size).toList()
        if (live.size != before + new.size || new.any { it !in changed }) return false
        if (new.isEmpty()) return true

        val loaded = new.map { load(it) ?: return false }
        // From another device, or an undo.
        if (loaded.any { it.isStacked }) return false
        val ordered = entry.orderedCache?.let { ArrayList<LoadedStroke>(it.size + new.size).apply { addAll(it) } }
        for (stroke in loaded) {
            entry.strokes[stroke.id] = stroke
            entry.index.put(stroke.id, stroke.bounds)
            entry.contentBounds = if (entry.strokes.size == 1) stroke.bounds else entry.contentBounds?.union(stroke.bounds)
            when {
                stroke.drawsBeneathInk -> ordered?.add(entry.beneath++, stroke)
                stroke.brush.isTape -> { ordered?.add(stroke); entry.tapes++ }
                else -> ordered?.add(ordered.size - entry.tapes, stroke)
            }
        }
        entry.orderedCache = ordered
        entry.allCache = null
        entry.order = live
        return true
    }

    /**
     * Whether a loaded stroke still matches what the document says about it.
     *
     * All of these can change under a stroke that keeps its identity: its geometry
     * reference (straightening rewrites the samples in place), its transform (a selection was
     * moved), its brush (a selection was recoloured) and whether it lies over
     * everything (it was sent to the back). Missing any one of them leaves the old
     * geometry on screen until the note is reopened - which is exactly what happened to
     * straightening before the geometry reference was checked here.
     */
    private fun isUnchanged(stroke: LoadedStroke): Boolean {
        val state = note.state
        return state.strokeDataIdOf(stroke.id) == stroke.dataId &&
            state.transformOf(stroke.id) == stroke.transform &&
            state.brushOf(stroke.id) == stroke.storedBrush &&
            state.isStacked(stroke.id) == stroke.isStacked
    }

    /** Strokes that were read ahead of the page they are on being needed. See [prepare]. */
    private var ready: HashMap<ObjectId, LoadedStroke>? = null

    /**
     * Gets [pageId] ready for being drawn, so that whoever draws it need not wait for the files. For a background thread: the note is
     * held only to see what is on the page and to take in what was read. Does nothing for a page that is here already.
     */
    fun prepare(pageId: ObjectId) {
        val wanted = lock.withNoteLock {
            if (pageId in pages) return
            val state = note.state
            state.strokesOn(pageId).mapNotNull { id -> state.strokeDataIdOf(id)?.let { Wanted(id, it, state.brushOf(id), state.transformOf(id), state.isStacked(id)) } }
        }
        val read = HashMap<ObjectId, LoadedStroke>(wanted.size * 2)
        for (it in wanted) {
            // What cannot be read is asked for again when the page is needed, which also keeps count of what is missing.
            val points = runCatching { note.readStrokeAside(it.dataId) }.getOrNull() ?: continue
            read[it.id] = LoadedStroke(it.id, it.dataId, it.transform.apply(points), it.brush, it.transform, it.isStacked)
        }
        note.keepInk()
        lock.withNoteLock {
            if (pageId in pages) return
            ready = read
            try { sync(pageId) } finally { ready = null }
        }
    }
    private class Wanted(val id: ObjectId, val dataId: String, val brush: BrushSpec, val transform: StrokeTransform, val isStacked: Boolean)

    /** Whether [pageId] can be drawn without reading anything but what has changed. */
    fun isRead(pageId: ObjectId): Boolean = lock.withNoteLock { pageId in pages }

    /** Whether [pageId]'s geometry is in memory already, for [other]'s copy of the document. */
    fun holds(other: NoteStore.OpenNote, pageId: ObjectId): Boolean =
        other === note && lock.withNoteLock { pageId in pages }

    private fun load(strokeId: ObjectId): LoadedStroke? {
        if (note.state.strokeDataIdOf(strokeId) == null) return null
        // Read ahead, and not changed since.
        ready?.get(strokeId)?.takeIf(::isUnchanged)?.let { return it }
        return runCatching { note.loadStroke(strokeId) }.getOrElse {
            // A stroke whose geometry is unreadable is skipped rather than fatal: the rest of the
            // note is still worth showing, and the document keeps the reference so a later sync
            // that restores the file brings the stroke back.
            missingGeometry += strokeId
            null
        }
    }

    /**
     * Extent of the ink on a page, or null when it is empty.
     *
     * Cached alongside the strokes because the canvas layout needs it on every layout pass - an
     * infinite note's length is derived from it - and recomputing it would mean walking every
     * stroke each time.
     */
    fun contentBounds(pageId: ObjectId): RectPt? = lock.withNoteLock {
        val entry = sync(pageId)
        entry.contentBounds?.let { return@withNoteLock it }
        if (entry.strokes.isEmpty()) return@withNoteLock null
        var union: RectPt? = null
        for (stroke in entry.strokes.values) {
            union = union?.union(stroke.bounds) ?: stroke.bounds
        }
        entry.contentBounds = union
        union
    }

    /** Bounds recorded on the object, used when geometry has not been loaded. */
    fun recordedBounds(strokeId: ObjectId): RectPt? = note.state.boundsOf(strokeId)
}

/**
 * One stroke with its geometry, read from the note's files; null when it is not a stroke any more.
 * Throws when the geometry is missing or unreadable.
 */
fun NoteStore.OpenNote.loadStroke(strokeId: ObjectId): LoadedStroke? = lock.withNoteLock {
    val document = state
    val dataId = document.strokeDataIdOf(strokeId) ?: return@withNoteLock null
    val transform = document.transformOf(strokeId)
    LoadedStroke(
        id = strokeId,
        dataId = dataId,
        points = transform.apply(readStrokeData(dataId)),
        storedBrush = document.brushOf(strokeId),
        transform = transform,
        isStacked = document.isStacked(strokeId),
    )
}
