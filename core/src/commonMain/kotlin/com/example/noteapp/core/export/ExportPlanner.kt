package com.example.noteapp.core.export

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ScrollAxis
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * One sheet of an export: a rectangle of a page, and the size it comes out at.
 *
 * A paged note's page is one sheet. An endless note and an infinite canvas have no sheet of their
 * own, so the planner cuts one to fit what is written - and a very long one into several. Working
 * in page coordinates, in points, keeps every exporter (PDF, picture, and later a printer) asking
 * the same question: *draw this rectangle, at this scale*.
 */
data class ExportSheet(
    val pageId: ObjectId,
    /** Zero-based index of the note page this sheet comes from. */
    val pageIndex: Int,
    /** Zero-based position among the sheets cut from the same page. */
    val part: Int,
    val partCount: Int,
    /** What to draw, in the page's own coordinates. */
    val source: RectPt,
    /** Output size over [source] size; below 1 only when a sheet had to be shrunk to fit. */
    val scale: Float = 1f,
) {
    val widthPoints: Float get() = source.width * scale
    val heightPoints: Float get() = source.height * scale
}

/** Which pages to export. */
sealed interface PageSelection {
    data object All : PageSelection

    /** Zero-based indices of the pages wanted. */
    data class Only(val indices: List<Int>) : PageSelection
}

/**
 * Turns a note's layout into the sheets an export draws.
 *
 * Pure: it is given the layout and where the content is, and returns geometry. That is why the
 * rules for trimming an endless note and splitting a long one can be checked without a device.
 */
object ExportPlanner {

    /** The longest side a PDF page may have: 14 400 units, 200 inches, the limit Acrobat enforces. */
    const val MAX_SHEET_POINTS: Float = 14_400f

    /** Space kept past the last thing written when an endless note or a canvas is trimmed. */
    const val END_MARGIN_POINTS: Float = 36f

    private val EMPTY_CANVAS = PageSize.of(com.example.noteapp.core.doc.PaperFormat.A4)

    /**
     * @param contentBounds the extent of everything on the page - ink, text, pictures, PDF pages -
     *   in page coordinates, or null when it is empty. Supplied by the caller for the same reason
     *   [CanvasLayout.of] takes it: the editor already knows, and this stays free of platform
     *   text layout.
     */
    fun plan(
        layout: CanvasLayout,
        selection: PageSelection = PageSelection.All,
        contentBounds: RectPt? = null,
    ): List<ExportSheet> = when (layout.mode) {
        CanvasMode.PAGED -> paged(layout, selection)
        CanvasMode.INFINITE_SCROLL -> endless(layout, contentBounds)
        CanvasMode.INFINITE_CANVAS -> canvas(layout, contentBounds)
    }

    private fun paged(layout: CanvasLayout, selection: PageSelection): List<ExportSheet> {
        val wanted = when (selection) {
            PageSelection.All -> layout.pages.indices.toSet()
            is PageSelection.Only -> selection.indices.toSet()
        }
        return layout.pages.filter { it.index in wanted }.mapNotNull { page ->
            val size = page.size ?: return@mapNotNull null
            fit(
                ExportSheet(
                    page.id, page.index, 0, 1,
                    size.paper,
                ),
            )
        }
    }

    private fun endless(layout: CanvasLayout, contentBounds: RectPt?): List<ExportSheet> {
        val page = layout.pages.firstOrNull() ?: return emptyList()
        val size = page.size ?: return emptyList()
        val vertical = layout.scrollAxis == ScrollAxis.VERTICAL
        val across = if (vertical) size.widthPoints else size.heightPoints
        val fullLength = if (vertical) size.heightPoints else size.widthPoints

        val contentEnd = contentBounds?.let { if (vertical) it.bottom else it.right }
        // An empty note exports as one ordinary-looking page rather than as a sliver.
        val shortest = minOf(fullLength, across * A4_RATIO)
        val length = if (contentEnd == null) {
            shortest
        } else {
            (contentEnd + END_MARGIN_POINTS).coerceIn(shortest, fullLength)
        }

        val parts = max(1, ceil(length / MAX_SHEET_POINTS).toInt())
        val each = length / parts
        return (0 until parts).map { part ->
            val from = each * part
            val to = if (part == parts - 1) length else each * (part + 1)
            val source = if (vertical) RectPt(0f, from, across, to) else RectPt(from, 0f, to, across)
            ExportSheet(page.id, page.index, part, parts, source)
        }
    }

    private fun canvas(layout: CanvasLayout, contentBounds: RectPt?): List<ExportSheet> {
        val page = layout.pages.firstOrNull() ?: return emptyList()
        val area = (contentBounds ?: RectPt(0f, 0f, EMPTY_CANVAS.widthPoints, EMPTY_CANVAS.heightPoints))
            .inflate(END_MARGIN_POINTS)
        return listOf(fit(ExportSheet(page.id, page.index, 0, 1, area)))
    }

    /** Shrinks a sheet that would exceed [MAX_SHEET_POINTS] on a side, keeping its proportions. */
    private fun fit(sheet: ExportSheet): ExportSheet {
        val longest = max(sheet.source.width, sheet.source.height)
        return if (longest <= MAX_SHEET_POINTS) sheet else sheet.copy(scale = MAX_SHEET_POINTS / longest)
    }

    private const val A4_RATIO = 1.4142f
}

/** How many pixels a picture of a sheet has, and whether it had to be fewer than asked for. */
data class PixelSize(val width: Int, val height: Int, val reduced: Boolean)

object ExportResolution {

    /** 16 million pixels: 64 MB as an Android bitmap, which a tablet can hold while it encodes. */
    const val DEFAULT_MAX_PIXELS: Long = 16_000_000L

    /** No side beyond this: past it a bitmap is refused by the graphics stack regardless of memory. */
    const val MAX_SIDE_PIXELS: Int = 16_384

    /** Dots per inch choices the export sheet offers. */
    val CHOICES: List<Int> = listOf(72, 150, 220, 300)
    const val DEFAULT_DPI: Int = 150

    /**
     * The pixel size of [sheet] at [dpi], reduced - proportions kept - to fit the limits.
     *
     * Reducing is reported, never hidden: the person asked for 300 dpi of a very long note and
     * should be told they got less.
     */
    fun pixelSize(
        sheet: ExportSheet,
        dpi: Int,
        maxPixels: Long = DEFAULT_MAX_PIXELS,
    ): PixelSize {
        require(dpi > 0) { "dpi must be positive" }
        val wanted = dpi / 72f
        val width = sheet.widthPoints * wanted
        val height = sheet.heightPoints * wanted
        var factor = 1f
        val area = width.toDouble() * height
        if (area > maxPixels) factor = minOf(factor, sqrt(maxPixels / area).toFloat())
        val longest = max(width, height)
        if (longest * factor > MAX_SIDE_PIXELS) factor = MAX_SIDE_PIXELS / longest
        return PixelSize(
            width = max(1, (width * factor).toInt()),
            height = max(1, (height * factor).toInt()),
            reduced = factor < 1f,
        )
    }
}
