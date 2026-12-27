package com.example.noteapp.core.canvas

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ScrollAxis
import com.example.noteapp.core.doc.Units
import kotlin.math.abs

/**
 * One page, placed in canvas space.
 *
 * [originX]/[originY] and [rect] are deliberately separate, and the distinction is the whole
 * reason this type exists rather than a bare rectangle.
 *
 * * **The origin is the page's coordinate system.** A stroke stores page-local points, so its
 *   canvas position is origin + local. The origin never moves once a page is placed, which is what
 *   lets an infinite note grow without every stroke on it appearing to shift.
 * * **The rect is the paper.** On an infinite canvas it grows outward in all four directions as
 *   content appears, so it can extend to negative coordinates while the origin stays at (0, 0).
 *   It is also the phase origin for ruling: a grid is drawn relative to the origin, not to the
 *   rect, or the squares would slide every time the note grew.
 */
data class PlacedPage(
    val id: ObjectId,
    val index: Int,
    /** The page's fixed size, or null for the unbounded infinite canvas. */
    val size: PageSize?,
    val originX: Float,
    val originY: Float,
    val rect: RectPt,
    val background: BackgroundSpec,
) {
    val isUnbounded: Boolean get() = size == null

    fun toPageX(canvasX: Float): Float = canvasX - originX

    fun toPageY(canvasY: Float): Float = canvasY - originY

    fun toCanvasX(pageX: Float): Float = pageX + originX

    fun toCanvasY(pageY: Float): Float = pageY + originY

    fun toCanvasRect(pageRect: RectPt): RectPt = RectPt(
        left = pageRect.left + originX,
        top = pageRect.top + originY,
        right = pageRect.right + originX,
        bottom = pageRect.bottom + originY,
    )

    /** Squared distance from a canvas point to this page's paper. Zero when inside it. */
    fun distanceSquaredTo(canvasX: Float, canvasY: Float): Float {
        val dx = when {
            canvasX < rect.left -> rect.left - canvasX
            canvasX > rect.right -> canvasX - rect.right
            else -> 0f
        }
        val dy = when {
            canvasY < rect.top -> rect.top - canvasY
            canvasY > rect.bottom -> canvasY - rect.bottom
            else -> 0f
        }
        return dx * dx + dy * dy
    }
}

/**
 * Where everything in a note sits, for one canvas mode.
 *
 * ## Why one layout rather than a scrolling list of pages
 *
 * Milestone 2 drew pages as a list, each fitted to the width. That cannot carry zoom - a list item
 * has no transform to zoom - and an infinite canvas has no list to be a row of. So all three modes
 * resolve to the same thing: pages placed in a single continuous coordinate space, with one
 * [com.example.noteapp.core.ink.Viewport] mapping that space to the screen. Paged mode becomes the
 * special case where the pages happen to be bounded and stacked.
 *
 * ## Pure, and therefore testable
 *
 * Nothing here reads the document or the screen. The caller passes the pages it resolved and the
 * extent of the ink, and gets back geometry - which means the placement rules, the growth rule for
 * infinite notes and the hit-testing can all be checked without a device.
 */
data class CanvasLayout(
    val mode: CanvasMode,
    val navigation: PageNavigation,
    val scrollAxis: ScrollAxis,
    val pages: List<PlacedPage>,
    /** The whole addressable canvas: pages, gaps and growth room. Used to clamp panning. */
    val bounds: RectPt,
    /** Extent of the ink, or null when the note is empty. */
    val contentBounds: RectPt?,
    val gapPoints: Float,
    /**
     * Extent of *everything written or placed* - ink, typed text, boxes, tables, pictures, PDF
     * pages - or the ink's when nothing else is known. This is what the paper of an endless note
     * grows to hold, and what "is there anything in view?" is asked of, so that looking at typed
     * text is not "looking at nothing". Derived from the ink alone, the paper stopped short of an
     * imported PDF and left most of its pages hanging outside it.
     */
    val written: RectPt? = contentBounds,
) {
    val pageCount: Int get() = pages.size

    val isEmpty: Boolean get() = contentBounds == null

    /** True when panning should be free in every direction rather than held to the paper. */
    val isUnbounded: Boolean get() = mode == CanvasMode.INFINITE_CANVAS

    /** Whether pages are laid out along x rather than y. */
    val isHorizontal: Boolean get() = when (mode) {
        CanvasMode.PAGED -> navigation != PageNavigation.CONTINUOUS_VERTICAL
        CanvasMode.INFINITE_SCROLL -> scrollAxis == ScrollAxis.HORIZONTAL
        CanvasMode.INFINITE_CANVAS -> false
    }

    fun page(id: ObjectId): PlacedPage? = pages.firstOrNull { it.id == id }

    fun pageAt(index: Int): PlacedPage? = pages.getOrNull(index)

    /** The page whose paper contains this canvas point, if any. */
    fun pageContaining(canvasX: Float, canvasY: Float): PlacedPage? =
        pages.firstOrNull { it.rect.contains(canvasX, canvasY) }

    /**
     * The page a pointer at this canvas point should write on.
     *
     * Not the same question as "which page is under the finger". A stroke that runs off the edge
     * of the paper, or starts in the gap between two pages, has to belong somewhere, and silently
     * dropping it would look like the app ignoring the pen. So a point outside every page falls to
     * the nearest one within [tolerancePoints], and only beyond that is nothing returned.
     */
    fun pageForInput(
        canvasX: Float,
        canvasY: Float,
        tolerancePoints: Float = gapPoints,
    ): PlacedPage? {
        pageContaining(canvasX, canvasY)?.let { return it }
        if (pages.isEmpty()) return null
        var best: PlacedPage? = null
        var bestDistance = Float.MAX_VALUE
        for (page in pages) {
            val distance = page.distanceSquaredTo(canvasX, canvasY)
            if (distance < bestDistance) {
                bestDistance = distance
                best = page
            }
        }
        return if (bestDistance <= tolerancePoints * tolerancePoints) best else null
    }

    /** Pages whose paper intersects the visible rectangle, in document order. */
    fun visiblePages(visible: RectPt): List<PlacedPage> =
        pages.filter { it.rect.intersects(visible) }

    /**
     * The rectangle a page's ink and text are held inside, or null when nothing is held.
     *
     * A stroke that starts on the paper and carries off it is kept in full - the samples the
     * hardware reported are what gets stored, and trimming them would be losing data to make
     * drawing simpler. What is clipped is the *drawing*, so the paper reads as paper: the mark
     * stops at the edge of the sheet rather than running across the gap and over the next page.
     * Widen the paper later and the rest of the stroke is still there.
     *
     * The three modes clip differently, and the differences are not cosmetic:
     *
     * * **Paged** clips to the sheet. There is a physical edge and ink does not cross it.
     * * **Infinite scroll** clips three of its four edges. The two across the scroll axis are
     *   fixed and really are edges. Of the two along it, only the *far* one is open: the paper
     *   grows away from its origin and never behind it, so a vertical note has an edge at the top
     *   and no end at the bottom, and a horizontal one has an edge at the left and no end at the
     *   right. The far edge has to be open because the layout extends the paper past the lowest
     *   stroke only once that stroke has been committed - clipping there would cut the line off
     *   under the pen and then let it reappear, which looks like a fault. The near edge has no
     *   such excuse, and leaving it open was a bug: ink above the top of a downward scroll, or
     *   left of the start of a sideways one, sat in space that never becomes paper.
     * * **Infinite canvas** clips nothing. It grows in every direction, so there is no edge.
     */
    fun inkClip(page: PlacedPage): RectPt? = when (mode) {
        CanvasMode.INFINITE_CANVAS -> null
        CanvasMode.PAGED -> page.rect
        CanvasMode.INFINITE_SCROLL -> if (isHorizontal) {
            RectPt(page.rect.left, page.rect.top, OPEN_EDGE_POINTS, page.rect.bottom)
        } else {
            RectPt(page.rect.left, page.rect.top, page.rect.right, OPEN_EDGE_POINTS)
        }
    }

    /**
     * The page the viewport is "on", for the page counter and for one-page-at-a-time navigation.
     *
     * Whichever page covers most of the viewport's centre line, which matches what a reader would
     * say they are looking at even when two pages are partly visible.
     */
    fun pageNearestTo(visible: RectPt): PlacedPage? {
        if (pages.isEmpty()) return null
        val centreX = (visible.left + visible.right) / 2f
        val centreY = (visible.top + visible.bottom) / 2f
        return pages.minByOrNull { page ->
            val pageCentreX = (page.rect.left + page.rect.right) / 2f
            val pageCentreY = (page.rect.top + page.rect.bottom) / 2f
            if (isHorizontal) abs(pageCentreX - centreX) else abs(pageCentreY - centreY)
        }
    }

    /** Where something dragged is put down: on [page], [dx] and [dy] further than it was dragged. */
    data class Landing(val page: ObjectId, val dx: Float, val dy: Float)

    /**
     * Where something from page [from] belongs once it is let go of at [bounds], in that page's points.
     * Null when that is where it is.
     *
     * A page draws nothing outside its own paper, so what hangs over onto another page, or lies beside
     * all of them, would be out of sight and out of reach. It goes to the page that has the most of it,
     * and slides onto that page as far as it takes to be wholly there. What only hangs over an outer
     * edge stays where it was put, like a stroke that runs off the paper.
     */
    fun landing(from: ObjectId, bounds: RectPt): Landing? {
        if (mode != CanvasMode.PAGED) return null
        val home = page(from) ?: return null
        val dropped = home.toCanvasRect(bounds)
        val touched = pages.filter { it.rect.intersects(dropped) }
        if (touched.singleOrNull() == home) return null
        val target = touched.maxByOrNull { page -> page.rect.intersection(dropped)?.let { it.width * it.height } ?: 0f }
            ?: pages.minBy { it.distanceSquaredTo((dropped.left + dropped.right) / 2f, (dropped.top + dropped.bottom) / 2f) }
        val slideX = slide(dropped.left, dropped.right, target.rect.left, target.rect.right)
        val slideY = slide(dropped.top, dropped.bottom, target.rect.top, target.rect.bottom)
        return Landing(target.id, slideX + home.originX - target.originX, slideY + home.originY - target.originY)
    }

    /** How far [start]..[end] has to go to be inside [low]..[high]. One that is too long only has to reach it. */
    private fun slide(start: Float, end: Float, low: Float, high: Float): Float = when {
        end - start > high - low -> if (start < high && end > low) 0f else low - start
        start < low -> low - start
        end > high -> high - end
        else -> 0f
    }

    companion object {
        /** Space between pages, about 8 mm: enough to read as separate sheets. */
        const val PAGE_GAP_POINTS: Float = 24f

        /**
         * How far past the last ink an infinite note stays writable.
         *
         * Exactly one A4 page, so there is always a full sheet of room below what has been written
         * - the point of an infinite note is never meeting an edge - while the scrollable extent
         * still reflects roughly how much has been written rather than being endless. Derived from
         * the paper rather than written as 842 so it cannot drift a tenth of a point away from the
         * page height it is meant to match.
         */
        val GROWTH_POINTS: Float = Units.mmToPoints(297.0)

        /** Room around the ink on an infinite canvas, in every direction. */
        const val CANVAS_MARGIN_POINTS: Float = 1_024f

        /**
         * Room above and to the left of a PDF page on an infinite canvas: next to none, so that a
         * page put in the canvas's corner is in its corner afterwards too. Below and to the right it
         * has [CANVAS_MARGIN_POINTS] like anything else, to write in.
         */
        const val PDF_CORNER_MARGIN_POINTS: Float = 36f

        /**
         * How many page lengths of paper an infinite-scroll note starts with.
         *
         * One was the obvious choice and the wrong one: a note that opens exactly one sheet long
         * is indistinguishable from a paged note, and the first thing it does when you reach the
         * bottom is grow, which feels like the app changing its mind. Three lengths is enough
         * that scrolling is the obvious thing to do and that there is room below the writing from
         * the start, while still saying something about how much has been written.
         */
        const val INITIAL_SCROLL_LENGTHS: Int = 3

        /**
         * Stands in for "no edge this way" in a clip rectangle. See [inkClip].
         *
         * A finite number rather than an infinity, because it is handed to a graphics clip: about
         * 350 metres of paper, which no note reaches, and which no arithmetic on the way to the
         * screen can turn into a NaN.
         */
        const val OPEN_EDGE_POINTS: Float = 1_000_000f

        /**
         * Builds the layout for a note.
         *
         * @param contentBounds extent of the ink, or null if there is none. Supplied by the caller
         *   rather than read from the document: the editor already tracks it as strokes commit,
         *   and recomputing it here would mean walking every stroke on every layout pass.
         */
        fun of(
            mode: CanvasMode,
            pages: List<PageDescriptor>,
            navigation: PageNavigation = PageNavigation.CONTINUOUS_VERTICAL,
            scrollAxis: ScrollAxis = ScrollAxis.VERTICAL,
            scrollWidthPoints: Float = PageSize.DEFAULT.widthPoints,
            contentBounds: RectPt? = null,
            gapPoints: Float = PAGE_GAP_POINTS,
            /** Ink and everything else written; see [CanvasLayout.written]. Defaults to the ink. */
            written: RectPt? = null,
            /** The placed PDF pages among [written], and the rest of it. Only an infinite canvas tells them apart. */
            pdfPages: RectPt? = null,
            besidesPdf: RectPt? = if (pdfPages == null) written else null,
        ): CanvasLayout = when (mode) {
            CanvasMode.PAGED -> paged(pages, navigation, gapPoints, contentBounds)
            CanvasMode.INFINITE_SCROLL ->
                infiniteScroll(pages, scrollAxis, scrollWidthPoints, contentBounds, gapPoints, written ?: contentBounds)
            CanvasMode.INFINITE_CANVAS -> infiniteCanvas(pages, contentBounds, gapPoints, besidesPdf ?: contentBounds, pdfPages)
        }.let { if (written == null) it else it.copy(written = written) }

        private fun paged(
            descriptors: List<PageDescriptor>,
            navigation: PageNavigation,
            gapPoints: Float,
            contentBounds: RectPt?,
        ): CanvasLayout {
            val horizontal = navigation != PageNavigation.CONTINUOUS_VERTICAL
            // Pages of different sizes are centred on the widest (or tallest) one, so a note that
            // mixes A4 and A5 reads as a stack of sheets rather than a ragged left edge.
            val crossExtent = descriptors.maxOfOrNull {
                if (horizontal) it.size.heightPoints else it.size.widthPoints
            } ?: 0f

            var cursor = 0f
            val placed = descriptors.mapIndexed { index, descriptor ->
                val width = descriptor.size.widthPoints
                val height = descriptor.size.heightPoints
                // Space at the sides reaches out from the sheet without moving it, so pages with and
                // without it stay under each other.
                val paper = descriptor.size.paper
                val originX = if (horizontal) cursor - paper.left else (crossExtent - width) / 2f
                val originY = if (horizontal) (crossExtent - height) / 2f else cursor
                cursor += (if (horizontal) paper.width else height) + gapPoints
                PlacedPage(
                    id = descriptor.id,
                    index = index,
                    size = descriptor.size,
                    originX = originX,
                    originY = originY,
                    rect = RectPt(originX + paper.left, originY, originX + paper.right, originY + height),
                    background = descriptor.background,
                )
            }
            return CanvasLayout(
                mode = CanvasMode.PAGED,
                navigation = navigation,
                scrollAxis = ScrollAxis.VERTICAL,
                pages = placed,
                bounds = placed.boundsOrEmpty(),
                contentBounds = contentBounds,
                gapPoints = gapPoints,
            )
        }

        private fun infiniteScroll(
            descriptors: List<PageDescriptor>,
            axis: ScrollAxis,
            scrollWidthPoints: Float,
            contentBounds: RectPt?,
            gapPoints: Float,
            written: RectPt?,
        ): CanvasLayout {
            // One page, fixed across the axis and grown along it. The spec's "fixed width,
            // unlimited length in ONE direction".
            val descriptor = descriptors.firstOrNull()
            val across = scrollWidthPoints.coerceAtLeast(1f)
            val onePageLength = descriptor?.size?.let {
                if (axis == ScrollAxis.VERTICAL) it.heightPoints else it.widthPoints
            } ?: PageSize.DEFAULT.heightPoints
            val minimumLength = onePageLength * INITIAL_SCROLL_LENGTHS

            val writtenEnd = written?.let {
                if (axis == ScrollAxis.VERTICAL) it.bottom else it.right
            } ?: 0f
            val length = maxOf(minimumLength, writtenEnd + GROWTH_POINTS)

            val width = if (axis == ScrollAxis.VERTICAL) across else length
            val height = if (axis == ScrollAxis.VERTICAL) length else across
            val placed = descriptor?.let {
                listOf(
                    PlacedPage(
                        id = it.id,
                        index = 0,
                        size = PageSize(
                            widthPoints = width,
                            heightPoints = height,
                            format = null,
                            orientation = it.size.orientation,
                        ),
                        originX = 0f,
                        originY = 0f,
                        rect = RectPt(0f, 0f, width, height),
                        background = it.background,
                    ),
                )
            }.orEmpty()

            return CanvasLayout(
                mode = CanvasMode.INFINITE_SCROLL,
                navigation = PageNavigation.CONTINUOUS_VERTICAL,
                scrollAxis = axis,
                pages = placed,
                bounds = placed.boundsOrEmpty(),
                contentBounds = contentBounds,
                gapPoints = gapPoints,
            )
        }

        private fun infiniteCanvas(
            descriptors: List<PageDescriptor>,
            contentBounds: RectPt?,
            gapPoints: Float,
            besidesPdf: RectPt?,
            pdfPages: RectPt?,
        ): CanvasLayout {
            val descriptor = descriptors.firstOrNull()
            // The paper extends a margin beyond what is on it in every direction, and around the
            // origin when there is nothing, so there is always somewhere to write next. The origin
            // stays at (0, 0) however the paper grows - see PlacedPage.
            val around = (besidesPdf ?: RectPt(0f, 0f, 0f, 0f)).inflate(CANVAS_MARGIN_POINTS)
            val rect = pdfPages?.let {
                around.union(
                    RectPt(
                        it.left - PDF_CORNER_MARGIN_POINTS, it.top - PDF_CORNER_MARGIN_POINTS,
                        it.right + CANVAS_MARGIN_POINTS, it.bottom + CANVAS_MARGIN_POINTS,
                    ),
                )
            } ?: around
            val placed = descriptor?.let {
                listOf(
                    PlacedPage(
                        id = it.id,
                        index = 0,
                        size = null,
                        originX = 0f,
                        originY = 0f,
                        rect = rect,
                        background = it.background,
                    ),
                )
            }.orEmpty()

            return CanvasLayout(
                mode = CanvasMode.INFINITE_CANVAS,
                navigation = PageNavigation.CONTINUOUS_VERTICAL,
                scrollAxis = ScrollAxis.VERTICAL,
                pages = placed,
                bounds = rect,
                contentBounds = contentBounds,
                gapPoints = gapPoints,
            )
        }

        private fun List<PlacedPage>.boundsOrEmpty(): RectPt =
            if (isEmpty()) RectPt(0f, 0f, 0f, 0f)
            else map { it.rect }.reduce { a, b -> a.union(b) }
    }
}

/** A page as the document describes it, before it is placed. */
data class PageDescriptor(
    val id: ObjectId,
    val size: PageSize,
    val background: BackgroundSpec,
)
