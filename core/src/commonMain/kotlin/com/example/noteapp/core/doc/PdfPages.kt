package com.example.noteapp.core.doc

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.longOrNull

/**
 * An imported PDF, as pages of the note.
 *
 * ## The PDF is never modified
 *
 * Importing stores the PDF once as an asset and gives each of its pages a note page of the same
 * size, with a `pdfPage` object that says *which page of which file* to show beneath everything
 * else. Annotations - ink, text, pictures - are ordinary objects on the page. So the source stays
 * byte-for-byte what it was, a page can be cleared of annotations without touching it, and the
 * annotated result is produced by exporting (milestone 7), which draws the PDF page and the
 * annotations together.
 *
 * Sizes are in points because a PDF's user unit is 1/72 inch, which is exactly what a point is
 * here: an A4 PDF page arrives as an A4 page with no conversion.
 */
data class PdfPageRef(
    /** The asset file holding the whole PDF. */
    val asset: String,
    /** Which of its pages this is, from 0. */
    val index: Int,
)

/** The most pages one import will create. A bigger document is a library, not a note. */
const val MAX_PDF_IMPORT_PAGES: Int = 1000

/** The PDF page shown on [page], or null for an ordinary page. */
fun DocumentState.pdfPageOf(page: ObjectId): PdfPageRef? {
    // Only a marker without a placement is the page's background; a placed one is an object on it.
    val marker = children(page, ObjectTypes.PDF_PAGE).firstOrNull { !isPlacedPdf(it) }
        ?: return null
    val asset = assetNameOf(marker) ?: return null
    val index = field(marker, Fields.PDF_PAGE_INDEX).longOrNull()?.toInt() ?: return null
    return PdfPageRef(asset, index)
}

/**
 * Appends one note page per PDF page, as a single undo step.
 *
 * The file must already have been written with `OpenNote.writeAsset`: the operation is durable
 * the moment it returns, and a durable reference to a file that is not there is a blank page.
 *
 * @param pageSizes the size of each PDF page, in points, in order.
 */
fun NoteDocument.addPdfPages(asset: String, pageSizes: List<PageSize>): List<ObjectId> {
    require(pageSizes.isNotEmpty()) { "a PDF with no pages cannot be imported" }
    require(pageSizes.size <= MAX_PDF_IMPORT_PAGES) {
        "${pageSizes.size} pages is more than one import can take ($MAX_PDF_IMPORT_PAGES)"
    }
    return edit("Import PDF") {
        pageSizes.mapIndexed { index, size -> pdfPage(asset, index, size) }
    }
}

/**
 * Makes a new note the PDF [asset]: its one empty page becomes the first of the PDF, and the others follow.
 * As [addPdfPages], which leaves what is in a note where it is, in every other way.
 */
fun NoteDocument.becomePdf(asset: String, pageSizes: List<PageSize>) {
    require(pageSizes.size in 1..MAX_PDF_IMPORT_PAGES) { "${pageSizes.size} pages cannot be imported" }
    edit("Import PDF") {
        val first = state.pages().single()
        setSpec(first, Fields.PAGE_SIZE, pageSizes[0])
        showPdf(first, asset, 0)
        for (index in 1..pageSizes.lastIndex) pdfPage(asset, index, pageSizes[index])
    }
}

/** A new page of the note that shows page [index] of [asset]. */
internal fun NoteDocument.Editor.pdfPage(asset: String, index: Int, size: PageSize): ObjectId {
    val page = create(type = ObjectTypes.PAGE, parent = DocumentState.ROOT)
    setSpec(page, Fields.PAGE_SIZE, size)
    showPdf(page, asset, index)
    return page
}

private fun NoteDocument.Editor.showPdf(page: ObjectId, asset: String, index: Int) {
    val marker = create(type = ObjectTypes.PDF_PAGE, parent = page)
    setText(marker, Fields.ASSET, asset)
    setLong(marker, Fields.PDF_PAGE_INDEX, index.toLong())
}

/** Page [index] of [asset] as a thing on [page]. */
internal fun NoteDocument.Editor.placedPdfPage(page: ObjectId, asset: String, index: Int, placement: Transform): ObjectId {
    val marker = create(type = ObjectTypes.PDF_PAGE, parent = page)
    setText(marker, Fields.ASSET, asset)
    setLong(marker, Fields.PDF_PAGE_INDEX, index.toLong())
    setSpec(marker, Fields.TRANSFORM, placement)
    return marker
}

/** A page size for a PDF page of [widthPoints] x [heightPoints]: landscape when it is wider. */
fun pdfPageSize(widthPoints: Float, heightPoints: Float): PageSize = PageSize(
    widthPoints = widthPoints,
    heightPoints = heightPoints,
    orientation = if (widthPoints > heightPoints) Orientation.LANDSCAPE else Orientation.PORTRAIT,
)


/** A PDF page placed on a page as an object of its own - what an endless note or a canvas holds. */
data class PlacedPdf(
    val id: ObjectId,
    val ref: PdfPageRef,
    val transform: Transform,
    val locked: Boolean,
)

/** The placed PDF pages on [page], bottom first. */
fun DocumentState.placedPdfsOn(page: ObjectId): List<PlacedPdf> =
    children(page, ObjectTypes.PDF_PAGE).mapNotNull { placedPdf(it) }

fun DocumentState.placedPdf(id: ObjectId): PlacedPdf? {
    if (!isPlacedPdf(id)) return null
    val asset = assetNameOf(id) ?: return null
    val index = field(id, Fields.PDF_PAGE_INDEX).longOrNull()?.toInt() ?: return null
    return PlacedPdf(id, PdfPageRef(asset, index), transformOfObject(id), isLocked(id))
}

/**
 * Places PDF pages as objects on [page], one per entry of [placements], in order - for a note whose
 * one page cannot be split into more: an endless scroll or an infinite canvas. One undo step.
 */
fun NoteDocument.addPlacedPdfPages(page: ObjectId, asset: String, placements: List<Transform>): List<ObjectId> {
    require(placements.isNotEmpty()) { "a PDF with no pages cannot be imported" }
    require(placements.size <= MAX_PDF_IMPORT_PAGES) {
        "${placements.size} pages is more than one import can take ($MAX_PDF_IMPORT_PAGES)"
    }
    return edit("Import PDF") {
        placements.mapIndexed { index, placement -> placedPdfPage(page, asset, index, placement) }
    }
}

/**
 * Where the pages of an imported PDF go in a note with only one page.
 *
 * Each PDF page keeps its own proportions, so an A4 page stays an A4 shape and a slide stays a
 * slide; only its size is chosen.
 */
object PdfPlacement {
    /** Space between one placed PDF page and the next, and between them and what is above. */
    const val GAP_POINTS: Float = 24f

    /**
     * An endless note: below everything already written or drawn, as wide as the paper allows.
     *
     * @param contentBottom the lowest point of anything on the page, or null for an empty page.
     */
    fun forEndlessScroll(
        pageSizes: List<Pair<Float, Float>>,
        paperWidth: Float,
        contentBottom: Float?,
        margin: Float = 36f,
    ): List<Transform> {
        val width = (paperWidth - margin * 2f).coerceAtLeast(MIN_WIDTH)
        val top = (contentBottom?.plus(GAP_POINTS)) ?: margin
        return stack(pageSizes, margin, top, width)
    }

    /**
     * An endless note that scrolls sideways: to the right of everything on it, as tall as the
     * paper allows, side by side.
     */
    fun forSidewaysScroll(
        pageSizes: List<Pair<Float, Float>>,
        paperHeight: Float,
        contentRight: Float?,
        margin: Float = 36f,
    ): List<Transform> {
        val height = (paperHeight - margin * 2f).coerceAtLeast(MIN_WIDTH)
        var x = (contentRight?.plus(GAP_POINTS)) ?: margin
        return pageSizes.map { (w, h) ->
            val width = height * (w / h)
            Transform(x, margin, width, height).also { x += width + GAP_POINTS }
        }
    }

    /** On sheets of [paper]: as wide as it allows, and as many below each other as fit whole. One list for each sheet. */
    fun forPaper(pageSizes: List<Pair<Float, Float>>, paper: PageSize, margin: Float = 36f): List<List<Transform>> {
        val width = (paper.widthPoints - margin * 2f).coerceAtLeast(MIN_WIDTH)
        val height = (paper.heightPoints - margin * 2f).coerceAtLeast(MIN_WIDTH)
        val sheets = ArrayList<MutableList<Transform>>()
        var y = 0f
        for ((w, h) in pageSizes) {
            val scale = minOf(width / w, height / h)
            if (sheets.isEmpty() || y + h * scale > margin + height + 0.01f) {
                sheets += ArrayList<Transform>()
                y = margin
            }
            sheets.last() += Transform((paper.widthPoints - w * scale) / 2, y, w * scale, h * scale)
            y += h * scale + GAP_POINTS
        }
        return sheets
    }

    /** The smallest rectangle around all of [rects], or null for none. */
    fun union(rects: List<RectPt>): RectPt? = rects.reduceOrNull { a, b ->
        RectPt(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }

    /**
     * An infinite canvas, at the PDF's own size: an A4 page arrives A4-sized, which is what zooming
     * is for.
     *
     * Where the person is looking - but on the [paper], never outside it. With the canvas's own
     * corner in view, or most of the canvas, they are looking at the whole of it rather than at a
     * place on it, and the PDF goes in its top left corner. It used to go in the corner of the
     * *screen*, which with the canvas small in the middle was somewhere out on the desk.
     *
     * Never on top of a PDF that is already there, and in the corner not on top of anything.
     *
     * @param paper the canvas as it is before the PDF; see [CanvasLayout.bounds]. Null only when
     *   nobody is looking, and then the pages go below everything.
     * @param pdfs the PDF pages already placed, and [others] everything else on the canvas.
     */
    fun forInfiniteCanvas(
        pageSizes: List<Pair<Float, Float>>,
        visible: RectPt?,
        content: RectPt?,
        paper: RectPt? = null,
        pdfs: List<RectPt> = emptyList(),
        others: List<RectPt> = emptyList(),
        margin: Float = CanvasLayout.PDF_CORNER_MARGIN_POINTS,
    ): List<Transform> {
        val width = pageSizes.maxOfOrNull { it.first } ?: return emptyList()
        val height = pageSizes.sumOf { it.second.toDouble() }.toFloat() + GAP_POINTS * (pageSizes.size - 1)
        fun column(left: Float, top: Float) = RectPt(left, top, left + width, top + height)

        val at = when {
            visible == null || paper == null -> when {
                visible != null -> column(visible.left + margin, visible.top + margin)
                content != null -> column(content.left, content.bottom + GAP_POINTS)
                else -> column(0f, 0f)
            }

            showsWhole(paper, visible) -> {
                val corner = column(paper.left + margin, paper.top + margin)
                when {
                    pdfs.isNotEmpty() -> beside(corner, pdfs + others)
                    others.none { it.near(corner) } -> corner
                    // Something is written there: the canvas grows a new corner round the PDF.
                    else -> column(others.minOf(RectPt::left) - GAP_POINTS - width, corner.top)
                }
            }

            else -> beside(
                column(
                    (visible.left + margin).coerceIn(paper.left + margin, maxOf(paper.left + margin, paper.right)),
                    (visible.top + margin).coerceIn(paper.top + margin, maxOf(paper.top + margin, paper.bottom)),
                ),
                pdfs,
            )
        }
        return pageSizes.fold(mutableListOf<Transform>() to at.top) { (placed, y), (w, h) ->
            placed += Transform(at.left, y, w, h)
            placed to (y + h + GAP_POINTS)
        }.first
    }

    /** [column], or the first place to its right with none of [things] in it. */
    private fun beside(column: RectPt, things: List<RectPt>): RectPt {
        var place = column
        // Each step goes past at least one of them, so this ends.
        while (true) {
            val left = (things.filter { it.near(place) }.maxOfOrNull(RectPt::right) ?: return place) + GAP_POINTS
            place = RectPt(left, place.top, left + column.width, place.bottom)
        }
    }

    private fun RectPt.near(other: RectPt): Boolean = inflate(GAP_POINTS / 2f).intersects(other)

    /** Whether [visible] is a look at the whole canvas: its corner is in view, or most of it is. */
    private fun showsWhole(paper: RectPt, visible: RectPt): Boolean {
        if (visible.left <= paper.left && visible.top <= paper.top) return true
        val across = minOf(visible.right, paper.right) - maxOf(visible.left, paper.left)
        val down = minOf(visible.bottom, paper.bottom) - maxOf(visible.top, paper.top)
        return across > paper.width * MOST && down > paper.height * MOST
    }

    private fun stack(pageSizes: List<Pair<Float, Float>>, left: Float, top: Float, width: Float): List<Transform> {
        val placed = ArrayList<Transform>(pageSizes.size)
        var y = top
        for ((w, h) in pageSizes) {
            val height = width * (h / w)
            placed += Transform(left, y, width, height)
            y += height + GAP_POINTS
        }
        return placed
    }

    private const val MIN_WIDTH = 72f

    /** This much of the canvas's width and height in view is a look at the whole of it. */
    private const val MOST = 0.7f
}
