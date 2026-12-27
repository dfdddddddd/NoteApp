package com.example.noteapp.core.ink

import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.withNoteLock
import com.example.noteapp.core.doc.RectPt
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Whole pixels of a page drawn at [scale] pixels to the point: what one picture of ink shows. */
data class InkRegion(val scale: Float, val left: Int, val top: Int, val width: Int, val height: Int) {
    /** The same in page points. */
    val area: RectPt get() = RectPt(left / scale, top / scale, (left + width) / scale, (top + height) / scale)

    /**
     * Where the bounds of a stroke have to reach for it to show in here. More than [area], for a
     * line thinner than a pixel is drawn a pixel wide, and one too small to see as a dot.
     */
    val reach: RectPt get() = (REACH_PIXELS / scale).let { more ->
        area.let { RectPt(it.left - more, it.top - more, it.right + more, it.bottom + more) }
    }

    val bytes: Long get() = width.toLong() * height * 4

    /**
     * Where this goes on a screen seen through its page's [viewport], as left, top, right, bottom.
     *
     * In whole pixels, or a picture of ink would be smeared over two of them each way; and each edge
     * on its own, so that neighbours share theirs with neither a gap nor an overlap. At [scale] it
     * comes out exactly as large as the picture is.
     */
    fun on(viewport: Viewport): IntArray {
        val zoom = viewport.scale.toDouble() / scale
        fun edge(offset: Float, pixel: Int) = floor(offset + pixel * zoom + 0.5).toInt()
        return intArrayOf(
            edge(viewport.offsetXPx, left),
            edge(viewport.offsetYPx, top),
            edge(viewport.offsetXPx, left + width),
            edge(viewport.offsetYPx, top + height),
        )
    }

    private companion object {
        const val REACH_PIXELS = 2f
    }
}

/** One thing to draw for a page's ink, inside [clip] where that is given. */
sealed interface InkPart<out P> {
    val clip: InkRegion?

    class Picture<P>(val picture: P, val region: InkRegion, override val clip: InkRegion?) : InkPart<P>
    class Strokes(val strokes: List<LoadedStroke>, override val clip: InkRegion?) : InkPart<Nothing>
}

/**
 * Pictures of finished ink, so that a page with thousands of strokes on the screen is drawn as a few
 * dozen pictures instead.
 *
 * ## Only where there is a crowd
 *
 * With fewer than [Limits.dense] strokes on the screen nothing here is used: the strokes are drawn
 * themselves. From there on pictures are painted, and shown once they are as sharp as the strokes.
 * Ones that are not - in the middle of a pinch - are shown only where there are more strokes than
 * [Limits.smooth], too many to draw in every frame without falling behind the fingers.
 *
 * ## What is seen is always right, and never waited for
 *
 * Pictures are painted in the background. Until the ones for this zoom are there, those of the last
 * zoom are shown larger or smaller; where there are none, a picture of the whole page. A place whose
 * picture is out of date is drawn from its strokes if they are few enough for one frame. New strokes
 * are drawn over the old picture until the pen has rested, because painting one anew after every
 * stroke would have the tablet working hardest exactly while someone writes.
 *
 * [frame] says what to draw. It must be called for everything on the screen at once, for what is on
 * the screen is never dropped to make room.
 *
 * @param scope where the painting is done; not the thread that draws.
 * @param onReady called there when it is worth drawing again.
 * @param paint draws strokes, given in draw order, to a picture of a region; null if it cannot.
 */
class InkTiles<P : Any>(
    private val scope: CoroutineScope,
    private val lock: NoteLock,
    private val limits: Limits = Limits(),
    private val onReady: () -> Unit,
    private val paint: (strokes: List<LoadedStroke>, region: InkRegion) -> P?,
) {
    data class Limits(
        /** Strokes on the screen from which pictures are used. */
        val dense: Int = 150,
        /**
         * Strokes on the screen that can be drawn in every frame. The tablet this was measured on takes
         * about 0.02 ms for one, and has 16 ms for everything.
         */
        val smooth: Int = 300,
        /** A page with fewer than this on the screen is drawn from its strokes all the same. */
        val few: Int = 40,
        /** Strokes that may be drawn in one frame where a picture is missing or out of date. */
        val direct: Int = 1_500,
        val tilePixels: Int = 512,
        val bytes: Long = 96L * 1024 * 1024,
        /** The longer side of the picture of a whole page, at most and at least. */
        val largestOverview: Int = 2_048,
        val smallestOverview: Int = 512,
        /** How long the zoom has to stay the same before pictures are painted for it. */
        val settleMillis: Long = 120,
        /** How long after the last change new strokes are painted into the pictures they lie over. */
        val restMillis: Long = 1_000,
        /** So many new strokes over one picture are painted into it without waiting. */
        val mostOverPicture: Int = 64,
    )

    /** One page as it is on the screen. */
    class View(
        val page: ObjectId,
        /** All its strokes in draw order: the same list for as long as nothing has changed. */
        val strokes: List<LoadedStroke>,
        /** The ones not to be shown, because they are hidden or drawn in some other way. */
        val without: Set<ObjectId>,
        val scale: Float,
        val visible: RectPt,
    )

    private class Change(val removed: List<LoadedStroke>, val added: List<LoadedStroke>, val onTop: Set<LoadedStroke>)

    /** @param whole true for the picture of a whole page, which has no edge: all of the page's ink is its. */
    private inner class Cell(var region: InkRegion, val whole: Boolean = false) {
        var ready = false
        var picture: P? = null
        /** Drawn over the picture, which was painted before them. */
        var over = ArrayList<LoadedStroke>()
        /** Something in the picture is no longer so. */
        var outdated = false
        /** The strokes that are still in the picture and should not be. */
        var gone = HashSet<LoadedStroke>()
        var failed = false
        var dropped = false
        var usedAt = 0L
        /** What has happened since the painting now going on began. */
        var painting: Cell? = null

        val bytes: Long get() = if (picture == null) 0 else region.bytes
        val isCurrent: Boolean get() = ready && !outdated

        fun needsPainting(rested: Boolean): Boolean = !failed && painting == null &&
            (!ready || outdated || over.size >= limits.mostOverPicture || (rested && over.isNotEmpty()))

        fun showsWhatIsGoneIn(area: RectPt): Boolean = gone.any { it.bounds.intersects(area) }

        fun note(change: Change) {
            painting?.note(change)
            if (!ready && !failed) return
            failed = false
            val area = region.reach
            for (stroke in change.removed) {
                if (over.remove(stroke) || (!whole && !stroke.bounds.intersects(area))) continue
                outdated = true
                gone += stroke
            }
            for (stroke in change.added) {
                if (!whole && !stroke.bounds.intersects(area)) continue
                // Back again before the picture was painted without it: over it, it would be there twice.
                if (!gone.remove(stroke)) over += stroke
                if (stroke !in change.onTop) outdated = true
            }
        }
    }

    private inner class Level(val scale: Float) {
        val cells = HashMap<Long, Cell>()

        fun cellsIn(area: RectPt, margin: Int = 0): List<Cell> {
            val size = limits.tilePixels
            fun at(points: Float) = floor(points.toDouble() * scale / size).toInt()
            val found = ArrayList<Cell>()
            for (row in at(area.top) - margin..at(area.bottom) + margin) {
                for (column in at(area.left) - margin..at(area.right) + margin) {
                    found += cells.getOrPut((row.toLong() shl 32) or (column.toLong() and 0xFFFFFFFFL)) {
                        Cell(InkRegion(scale, column * size, row * size, size, size))
                    }
                }
            }
            return found
        }
    }

    private inner class Page {
        var given: List<LoadedStroke>? = null
        var without: Set<ObjectId> = emptySet()
        var strokes: List<LoadedStroke> = emptyList()
        var shown: Level? = null
        /** Being painted, to take the place of [shown] once all of it that is on the screen is there. */
        var next: Level? = null
        val overview = Cell(InkRegion(1f, 0, 0, 0, 0), whole = true)
        var rested = false
        var restJob: Job? = null
        /** It was last shown less sharp than it is, and stays so until what is sharp is there. */
        var isSoft = false

        fun cells(): Sequence<Cell> = sequenceOf(overview) + shown?.cells?.values.orEmpty() + next?.cells?.values.orEmpty()
    }

    private class Need<P : Any>(val page: InkTiles<P>.Page, val cell: InkTiles<P>.Cell, val matters: Boolean)

    // Everything below under the lock, which is never held while something is painted.
    private val pages = HashMap<ObjectId, Page>()
    private val needs = ArrayDeque<Need<P>>()
    private var frames = 0L
    private var working = false
    private var scale = 0f
    private var settled = false
    private var settleJob: Job? = null

    /** What the pictures held take, for the measurements. */
    val bytes: Long get() = lock.withNoteLock { bytesHeld() }

    /**
     * What to draw for each page of [views]; a page that is not in it is drawn from its strokes.
     * Those left out of a view are left out here as well.
     */
    fun frame(views: List<View>): Map<ObjectId, List<InkPart<P>>> = lock.withNoteLock {
        frames += 1
        needs.clear()
        val counts = views.map { view -> countUpTo(maxOf(limits.dense, limits.direct + 1), view) }
        val onScreen = counts.sum()
        val crowded = onScreen >= limits.dense
        // Kept up with on the way to a crowd as well: arriving there, the zoom has long come to rest.
        if (crowded || views.any { it.strokes.size >= limits.dense }) settle(views.first().scale)

        var left = limits.direct
        val plans = HashMap<ObjectId, List<InkPart<P>>>()
        views.forEachIndexed { index, view ->
            val inPictures = crowded && counts[index] >= limits.few
            val worthPreparing = view.strokes.size >= maxOf(limits.dense, limits.smooth)
            val page = if (inPictures || worthPreparing) pages.getOrPut(view.page) { Page() } else pages[view.page] ?: return@forEachIndexed
            follow(page, view)
            page.overview.usedAt = frames
            if (inPictures) {
                // A frame that takes its time is not seen while nothing moves; ink that blurs for a moment is.
                val canWait = onScreen <= limits.smooth || (settled && !page.isSoft && onScreen <= limits.direct)
                planFor(page, view, left, canWait)?.let { (parts, drawn) ->
                    plans[view.page] = parts
                    left -= drawn
                }
            } else {
                page.isSoft = false
            }
            if (page.overview.needsPainting(page.rested)) needs += Need(page, page.overview, matters = inPictures)
        }
        if (crowded) prepareRound(views)
        makeRoom()
        startWork()
        plans
    }

    /** Lets every picture go, when the memory is needed for something else. */
    fun clear(): Unit = lock.withNoteLock {
        for (page in pages.values) {
            page.restJob?.cancel()
            page.cells().forEach { it.dropped = true }
        }
        pages.clear()
        needs.clear()
    }

    private fun countUpTo(most: Int, view: View): Int {
        var count = 0
        for (stroke in view.strokes) {
            if (stroke.bounds.intersects(view.visible) && ++count >= most) break
        }
        return count
    }

    private fun settle(now: Float) {
        if (now == scale) return
        val isFirst = scale == 0f
        scale = now
        // Just opened: nobody is zooming.
        settled = isFirst
        if (isFirst) return
        settleJob?.cancel()
        settleJob = scope.launch {
            delay(limits.settleMillis)
            lock.withNoteLock { settled = true }
            onReady()
        }
    }

    // ------------------------------------------------------------------ changes

    /** Takes in what has changed about the strokes since [page] was last drawn. */
    private fun follow(page: Page, view: View) {
        if (page.given === view.strokes && page.without == view.without) return
        val before = page.strokes
        val after = if (view.without.isEmpty()) view.strokes else view.strokes.filter { it.id !in view.without }
        val isFirst = page.given == null
        page.given = view.strokes
        page.without = view.without
        page.strokes = after
        if (isFirst) return
        val change = changeBetween(before, after) ?: return
        page.cells().forEach { it.note(change) }

        page.rested = false
        page.restJob?.cancel()
        page.restJob = scope.launch {
            delay(limits.restMillis)
            lock.withNoteLock { page.rested = true }
            onReady()
        }
    }

    private fun changeBetween(before: List<LoadedStroke>, after: List<LoadedStroke>): Change? {
        var start = 0
        while (start < before.size && start < after.size && before[start] === after[start]) start += 1
        var same = 0
        while (same < before.size - start && same < after.size - start && before[before.size - 1 - same] === after[after.size - 1 - same]) same += 1
        val old = before.subList(start, before.size - same)
        val new = after.subList(start, after.size - same)
        if (old.isEmpty() && new.isEmpty()) return null
        val olds = old.toHashSet()
        val news = new.toHashSet()
        // The ones in both, but in another order: they lie over each other in another way now.
        val reordered = old.filter { it in news } != new.filter { it in olds }
        val removed = if (reordered) old else old.filter { it !in news }
        val added = if (reordered) new else new.filter { it !in olds }
        // Drawn after everything that was there, so that drawing them over the picture is right.
        val onTop = if (same > 0) emptySet() else new.takeLastWhile { reordered || it !in olds }.toHashSet()
        return Change(removed.toList(), added.toList(), onTop)
    }

    // ------------------------------------------------------------------ what to draw

    /**
     * The parts, and how many strokes among them are drawn in place of a picture. Null for all of them,
     * which is also the answer where [canWait] and there is nothing sharp to show.
     */
    private fun planFor(page: Page, view: View, left: Int, canWait: Boolean): Pair<List<InkPart<P>>, Int>? {
        val level = levelFor(page, view)
        page.isSoft = false
        if (level?.scale != view.scale) {
            if (canWait) return null
            page.isSoft = level != null || page.overview.picture != null
        }
        val parts = ArrayList<InkPart<P>>()
        if (level == null) {
            if (page.overview.picture == null) return null
            return fromOverview(page, view, left)
        }

        val exact = level.scale == view.scale
        val open = ArrayList<Cell>()
        for (cell in level.cellsIn(view.visible)) {
            cell.usedAt = frames
            if (exact && cell.needsPainting(page.rested)) needs += Need(page, cell, matters = true)
            when {
                cell.isCurrent || (cell.ready && !exact && cell.gone.isEmpty()) -> show(cell, null, parts)
                !exact && page.overview.picture != null && !page.overview.showsWhatIsGoneIn(cell.region.reach) -> show(page.overview, cell.region, parts)
                else -> open += cell
            }
        }

        var drawn = 0
        for (cell in open) {
            val area = cell.region.reach
            val inside = page.strokes.filter { it.bounds.intersects(area) }
            when {
                drawn + inside.size <= left -> Unit
                cell.ready -> { show(cell, null, parts); continue }
                page.overview.picture != null -> { show(page.overview, cell.region, parts); continue }
                parts.isEmpty() -> return null
            }
            drawn += inside.size
            if (inside.isNotEmpty()) parts += InkPart.Strokes(inside, cell.region)
        }
        return parts to drawn
    }

    /** From the picture of the whole page, but for where it still has what is gone, if that may be drawn. */
    private fun fromOverview(page: Page, view: View, left: Int): Pair<List<InkPart<P>>, Int> {
        val parts = ArrayList<InkPart<P>>()
        if (page.overview.gone.isEmpty()) {
            show(page.overview, null, parts)
            return parts to 0
        }
        var drawn = 0
        for (cell in Level(view.scale).cellsIn(view.visible)) {
            val area = cell.region.reach
            val inside = if (page.overview.showsWhatIsGoneIn(area)) page.strokes.filter { it.bounds.intersects(area) } else null
            if (inside == null || drawn + inside.size > left) {
                show(page.overview, cell.region, parts)
            } else {
                drawn += inside.size
                if (inside.isNotEmpty()) parts += InkPart.Strokes(inside, cell.region)
            }
        }
        return parts to drawn
    }

    private fun levelFor(page: Page, view: View): Level? {
        if (settled && page.shown?.scale != view.scale) {
            val next = page.next?.takeIf { it.scale == view.scale } ?: Level(view.scale).also { replaceNext(page, it) }
            val cells = next.cellsIn(view.visible)
            if (cells.all { it.ready || it.failed }) {
                page.shown?.cells?.values?.forEach { it.dropped = true }
                page.shown = next
                page.next = null
            } else {
                for (cell in cells) {
                    cell.usedAt = frames
                    if (!cell.ready && cell.needsPainting(page.rested)) needs += Need(page, cell, matters = true)
                }
            }
        }
        // Zoomed far out, a level would need very many of its pictures for a screen.
        return page.shown?.takeIf { view.scale >= it.scale * SMALLEST_SHOWN }
    }

    private fun replaceNext(page: Page, next: Level) {
        page.next?.cells?.values?.forEach { it.dropped = true }
        page.next = next
    }

    private fun show(cell: Cell, clip: InkRegion?, into: MutableList<InkPart<P>>) {
        cell.picture?.let { into += InkPart.Picture(it, cell.region, clip) }
        if (cell.over.isEmpty()) return
        // What was written beyond the picture of a whole page since is drawn as well.
        val within = clip ?: cell.region.takeUnless { cell.whole }
        val area = within?.reach
        val strokes = if (area == null) cell.over.toList() else cell.over.filter { it.bounds.intersects(area) }
        if (strokes.isNotEmpty()) into += InkPart.Strokes(strokes, within)
    }

    /** What a small pan would bring in is painted before it is needed, if there is room. */
    private fun prepareRound(views: List<View>) {
        if (needs.any { it.matters }) return
        for (view in views) {
            val page = pages[view.page] ?: continue
            val level = page.shown?.takeIf { it.scale == view.scale } ?: continue
            val missing = level.cellsIn(view.visible, margin = 1).filter { it.needsPainting(page.rested) }
            val tile = limits.tilePixels.toLong() * limits.tilePixels * 4
            if (bytesHeld() + missing.size * tile > limits.bytes) return
            missing.mapTo(needs) { Need(page, it.apply { usedAt = frames }, matters = false) }
        }
    }

    // ------------------------------------------------------------------ memory

    private fun bytesHeld(): Long = pages.values.sumOf { page -> page.cells().sumOf { it.bytes } }

    private fun makeRoom() {
        var held = bytesHeld()
        if (held <= limits.bytes) return
        val oldestFirst = pages.values.flatMap { it.cells() }.filter { it.usedAt < frames && it.bytes > 0 }.sortedBy { it.usedAt }
        for (cell in oldestFirst) {
            if (held <= limits.bytes) break
            held -= cell.bytes
            cell.picture = null
            cell.ready = false
            cell.outdated = false
            cell.over.clear()
            cell.gone.clear()
        }
    }

    // ------------------------------------------------------------------ painting

    private fun startWork() {
        if (working || needs.isEmpty()) return
        working = true
        scope.launch {
            while (true) {
                val need = lock.withNoteLock { takeNeed().also { working = it != null } } ?: break
                val (strokes, region) = lock.withNoteLock { begin(need) }
                val inside = if (need.cell.whole) strokes else region.reach.let { area -> strokes.filter { it.bounds.intersects(area) } }
                val picture = if (inside.isEmpty()) null else runCatching { paint(inside, region) }.getOrNull()
                val tell = lock.withNoteLock { finish(need, region, picture, failed = picture == null && inside.isNotEmpty()) }
                if (tell) onReady()
            }
        }
    }

    private fun takeNeed(): Need<P>? {
        while (true) {
            val need = needs.removeFirstOrNull() ?: return null
            if (!need.cell.dropped && need.cell.painting == null) return need
        }
    }

    private fun begin(need: Need<P>): Pair<List<LoadedStroke>, InkRegion> {
        val strokes = need.page.strokes
        val region = if (need.cell.whole) overviewOf(strokes) else need.cell.region
        need.cell.painting = Cell(region, need.cell.whole).apply { ready = true }
        return strokes to region
    }

    /** Puts the picture in its place, and says whether it is worth drawing the screen again for it. */
    private fun finish(need: Need<P>, region: InkRegion, picture: P?, failed: Boolean): Boolean {
        val cell = need.cell
        val since = cell.painting ?: return false
        cell.painting = null
        if (cell.dropped) return false
        cell.failed = failed
        if (failed) return need.matters
        cell.region = region
        cell.picture = picture
        cell.ready = true
        cell.over = since.over
        cell.outdated = since.outdated
        cell.gone = since.gone
        // The next level is shown when all of it is there, and not before.
        val waitsForMore = need.page.next?.cells?.values?.contains(cell) == true && needs.any { it.matters && it.page === need.page }
        return need.matters && !waitsForMore
    }

    private fun overviewOf(strokes: List<LoadedStroke>): InkRegion {
        val bounds = strokes.fold(null as RectPt?) { all, stroke -> all?.union(stroke.bounds) ?: stroke.bounds }
            ?: return InkRegion(1f, 0, 0, 1, 1)
        val side = max(1f, max(bounds.width, bounds.height))
        val scale = side.roundToInt().coerceIn(limits.smallestOverview, limits.largestOverview) / side
        val left = floor(bounds.left * scale).toInt()
        val top = floor(bounds.top * scale).toInt()
        return InkRegion(scale, left, top, ceil(bounds.right * scale).toInt() - left, ceil(bounds.bottom * scale).toInt() - top)
    }

    private companion object {
        /** Pictures are shown at down to this much of their size; below it the picture of the whole page is. */
        const val SMALLEST_SHOWN = 0.4f
    }
}
