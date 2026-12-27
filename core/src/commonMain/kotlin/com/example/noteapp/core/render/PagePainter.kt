package com.example.noteapp.core.render

import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ResolvedBackgroundColors
import com.example.noteapp.core.doc.marginOffsetPoints
import com.example.noteapp.core.doc.spacingPoints
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Where a page sits on the target, and how much of it is worth drawing.
 *
 * Milestone 2 could do without this: a page filled its own surface, so page pixel (0, 0) was
 * target pixel (0, 0). Milestone 3 draws several pages into one zoomable canvas, where a page's
 * origin is somewhere off the top-left of the screen and only a slice of it is visible - and where
 * ruling has to stay phased to the *page* rather than to the screen, or the lines would crawl as
 * the canvas scrolls.
 *
 * [clipPx] is what makes an infinite note affordable. Without it, a canvas grown to fifty
 * thousand points would ask for every ruled line in the note on every frame.
 */
data class PageFrame(
    /** Pixels per point. */
    val scale: Float,
    /** Target-pixel position of page-local (0, 0). The phase origin for ruling. */
    val originXPx: Float,
    val originYPx: Float,
    /** The paper's extent in pixels. */
    val widthPx: Float,
    val heightPx: Float,
    /** The region of the target to draw into, in target pixels. */
    val clipPx: RectPt,
    /** How far the paper reaches to the left of page-local zero, and above it. */
    val beforeXPx: Float = 0f,
    val beforeYPx: Float = 0f,
    /** The sheet's own width from page-local zero, where the paper was widened past it. */
    val sheetWidthPx: Float? = null,
) {
    val leftPx: Float get() = originXPx - beforeXPx
    val topPx: Float get() = originYPx - beforeYPx
    val rightPx: Float get() = leftPx + widthPx
    val bottomPx: Float get() = topPx + heightPx

    /** The paper itself, in target pixels. */
    val paperPx: RectPt get() = RectPt(leftPx, topPx, rightPx, bottomPx)

    /** Paper intersected with the clip: the pixels actually worth touching. */
    val drawablePx: RectPt
        get() = RectPt(
            left = max(leftPx, clipPx.left),
            top = max(topPx, clipPx.top),
            right = minOf(rightPx, clipPx.right),
            bottom = minOf(bottomPx, clipPx.bottom),
        )

    val hasAnythingToDraw: Boolean
        get() = drawablePx.width > 0f && drawablePx.height > 0f

    companion object {
        /** A page that fills the whole target, which is how a thumbnail or a preview draws. */
        fun wholePage(scale: Float, widthPx: Float, heightPx: Float): PageFrame = PageFrame(
            scale = scale,
            originXPx = 0f,
            originYPx = 0f,
            widthPx = widthPx,
            heightPx = heightPx,
            clipPx = RectPt(0f, 0f, widthPx, heightPx),
        )
    }
}

/** The whole paper of a page this size, the space at its sides included, from the target's corner. */
fun PageSize.wholePaperFrame(scale: Float): PageFrame {
    val before = spaceLeftPoints * scale
    return PageFrame.wholePage(scale, paper.width * scale, heightPoints * scale)
        .copy(originXPx = before, beforeXPx = before, sheetWidthPx = widthPoints * scale)
}

/**
 * Draws paper and ruling.
 *
 * Generated from the [BackgroundSpec] every time, never stored as an image. That is what keeps a
 * hairline crisp at 2000% zoom, lets a PDF export emit real vector lines instead of a resampled
 * bitmap, and makes dark-mode inversion a rendering decision rather than a second stored copy of
 * the page.
 *
 * Shared rather than written per platform, because this is the one piece of rendering where two
 * implementations would visibly disagree: ruling that is a pixel out between the low-latency
 * surface and a page thumbnail is exactly the sort of difference a user notices and cannot explain.
 */
object PagePainter {

    /**
     * Below two pixels the ruling stops being information and becomes noise - and drawing it would
     * mean thousands of lines for one page.
     */
    const val MIN_VISIBLE_SPACING_PX: Float = 2f

    private const val CORNELL_CUE_FRACTION = 0.28f
    private const val CORNELL_SUMMARY_FRACTION = 0.2f
    private const val STAFF_LINES = 5
    private const val STAFF_GAP_MULTIPLIER = 4f

    /**
     * Paper and ruling for a page placed on a canvas.
     *
     * The paper is filled with [PaintTarget.fillRect] rather than [PaintTarget.fillBackground]
     * because several pages now share one target, and filling the whole target per page would make
     * each page erase its neighbours.
     */
    fun paint(
        target: PaintTarget,
        background: BackgroundSpec,
        colors: ResolvedBackgroundColors,
        frame: PageFrame,
    ) {
        if (!frame.hasAnythingToDraw) return
        val paper = frame.drawablePx
        target.fillRect(paper.left, paper.top, paper.right, paper.bottom, colors.paper)
        paintRuling(target, background, colors, frame)
    }

    /**
     * Whole-target convenience: a page that fills the surface, as in milestone 2.
     *
     * Kept because thumbnails, previews and the single-page surfaces genuinely have nothing to
     * place, and because it is the form the ruling tests are written against.
     */
    fun paint(
        target: PaintTarget,
        background: BackgroundSpec,
        colors: ResolvedBackgroundColors,
        scale: Float,
        widthPx: Float,
        heightPx: Float,
    ) {
        target.fillBackground(colors.paper)
        paintRuling(target, background, colors, PageFrame.wholePage(scale, widthPx, heightPx))
    }

    fun paintRuling(
        target: PaintTarget,
        background: BackgroundSpec,
        colors: ResolvedBackgroundColors,
        scale: Float,
        widthPx: Float,
        heightPx: Float,
    ) = paintRuling(
        target,
        background,
        colors,
        PageFrame.wholePage(scale, widthPx, heightPx),
    )

    fun paintRuling(
        target: PaintTarget,
        background: BackgroundSpec,
        colors: ResolvedBackgroundColors,
        frame: PageFrame,
    ) {
        val spacing = background.spacingPoints() * frame.scale
        if (spacing < MIN_VISIBLE_SPACING_PX) return
        if (!frame.hasAnythingToDraw) return

        val line = colors.line
        val width = max(0.6f, background.lineWidthPoints * frame.scale)
        val dotRadius = max(0.6f, background.lineWidthPoints * frame.scale * 1.2f)
        val left = frame.drawablePx.left
        val right = frame.drawablePx.right

        when (background.pattern) {
            BackgroundPattern.BLANK -> Unit

            BackgroundPattern.LINED -> forEachRow(frame, spacing) { y ->
                target.drawLine(left, y, right, y, width, line)
            }

            BackgroundPattern.DOTTED -> {
                val rows = rowsIn(frame, spacing)
                val columns = columnsIn(frame, spacing)
                target.fillDots(
                    frame.originXPx + columns.first * spacing, frame.originYPx + rows.first * spacing,
                    spacing, spacing, columns.count(), rows.count(), dotRadius, line,
                )
            }

            BackgroundPattern.GRID -> {
                forEachRow(frame, spacing) { y ->
                    target.drawLine(left, y, right, y, width, line)
                }
                forEachColumn(frame, spacing) { x ->
                    target.drawLine(x, frame.drawablePx.top, x, frame.drawablePx.bottom, width, line)
                }
            }

            BackgroundPattern.GRAPH -> {
                val major = background.majorEvery.coerceAtLeast(2)
                // Heaviness is keyed off the line's index from the page origin, not off a counter
                // that starts wherever the clip does - otherwise which lines are major would change
                // as the canvas scrolls.
                forEachRowIndexed(frame, spacing) { index, y ->
                    val heavy = index % major == 0
                    target.drawLine(left, y, right, y, if (heavy) width * 2f else width, line)
                }
                forEachColumnIndexed(frame, spacing) { index, x ->
                    val heavy = index % major == 0
                    target.drawLine(
                        x,
                        frame.drawablePx.top,
                        x,
                        frame.drawablePx.bottom,
                        if (heavy) width * 2f else width,
                        line,
                    )
                }
            }

            BackgroundPattern.CORNELL -> {
                // A narrow cue column on the left, a summary band at the foot, ordinary ruling in
                // the note area between them. Fractions are of the whole page, not of the clip.
                val cueX = frame.sheetWidthPx?.let { frame.originXPx + it * CORNELL_CUE_FRACTION }
                    ?: (frame.leftPx + frame.widthPx * CORNELL_CUE_FRACTION)
                val summaryY =
                    frame.topPx + frame.heightPx * (1f - CORNELL_SUMMARY_FRACTION)
                forEachRow(frame, spacing) { y ->
                    if (y < summaryY) target.drawLine(max(cueX, left), y, right, y, width, line)
                }
                if (cueX in left..right) {
                    target.drawLine(cueX, frame.topPx, cueX, summaryY, width * 2f, line)
                }
                target.drawLine(left, summaryY, right, summaryY, width * 2f, line)
            }

            BackgroundPattern.ISOMETRIC_DOTS -> {
                // Triangular lattice: rows at sqrt(3)/2 of the spacing, every other row offset by
                // half, which is what makes 30/60-degree construction lines land on dots.
                val rowHeight = spacing * sqrt(3f) / 2f
                if (rowHeight < MIN_VISIBLE_SPACING_PX) return
                val rows = rowsIn(frame, rowHeight)
                for (odd in 0..1) {
                    val first = if (rows.first.mod(2) == odd) rows.first else rows.first + 1
                    if (first > rows.last) continue
                    val phase = odd * spacing / 2f
                    val columns = columnsIn(frame, spacing, phase)
                    target.fillDots(
                        frame.originXPx + phase + columns.first * spacing, frame.originYPx + first * rowHeight,
                        spacing, 2 * rowHeight, columns.count(), (rows.last - first) / 2 + 1, dotRadius, line,
                    )
                }
            }

            BackgroundPattern.MUSIC_STAFF -> {
                // Five-line staves separated by a rest of four spacings, so a system reads as a
                // group rather than as evenly ruled lines.
                val systemHeight = spacing * (STAFF_LINES - 1) + spacing * STAFF_GAP_MULTIPLIER
                if (systemHeight < 8f) return
                val firstTop = frame.topPx + spacing
                val staffDepth = spacing * (STAFF_LINES - 1)
                // Which systems can possibly reach the clip, rather than walking from the top of
                // the page to the bottom. Every other pattern here already does this; this one
                // did not, and on a long infinite note it asked for every system in the document
                // on every frame to draw the four that are on screen.
                val firstSystem =
                    max(0f, floor((frame.drawablePx.top - staffDepth - firstTop) / systemHeight))
                        .toInt()
                val lastSystem = floor((frame.drawablePx.bottom - firstTop) / systemHeight).toInt()
                for (system in firstSystem..lastSystem) {
                    val top = firstTop + system * systemHeight
                    if (top + staffDepth > frame.bottomPx) break
                    for (index in 0 until STAFF_LINES) {
                        val y = top + index * spacing
                        if (y >= frame.drawablePx.top && y <= frame.drawablePx.bottom) {
                            target.drawLine(left, y, right, y, width, line)
                        }
                    }
                }
            }
        }

        if (background.marginLine) {
            val x = frame.originXPx + background.marginOffsetPoints() * frame.scale
            if (x > frame.leftPx && x < frame.rightPx && x >= left && x <= right) {
                target.drawLine(
                    x,
                    frame.drawablePx.top,
                    x,
                    frame.drawablePx.bottom,
                    width * 1.5f,
                    colors.marginLine,
                )
            }
        }
    }

    /**
     * Which rows of ruling are inside the clip, counted from the page origin.
     *
     * The index arithmetic is the whole trick: rather than walking from the top of the page to the
     * bottom and testing each line, it computes which multiples of the spacing can possibly fall in
     * the clip. That turns a long infinite-scroll note from "iterate every line in the document"
     * into "iterate the twenty on screen".
     */
    private fun rowsIn(frame: PageFrame, spacing: Float): IntRange =
        stepsIn(frame.drawablePx.top, frame.drawablePx.bottom, frame.originYPx, spacing, frame.topPx, frame.bottomPx)

    /** The same for columns, [phasePx] to the right of where they would be. */
    private fun columnsIn(frame: PageFrame, spacing: Float, phasePx: Float = 0f): IntRange =
        stepsIn(frame.drawablePx.left, frame.drawablePx.right, frame.originXPx + phasePx, spacing, frame.leftPx + phasePx, frame.rightPx)

    /** Between [from] and [to], less what would be on the paper's edge or beyond it. */
    private fun stepsIn(from: Float, to: Float, origin: Float, step: Float, paperStart: Float, paperEnd: Float): IntRange {
        var first = ceil((from - origin) / step).toInt()
        var last = floor((minOf(to, paperEnd) - origin) / step).toInt()
        while (first <= last && origin + first * step <= paperStart) first += 1
        while (last >= first && origin + last * step >= paperEnd) last -= 1
        return first..last
    }

    private inline fun forEachRowIndexed(frame: PageFrame, spacing: Float, draw: (Int, Float) -> Unit) {
        for (index in rowsIn(frame, spacing)) draw(index, frame.originYPx + index * spacing)
    }

    private inline fun forEachRow(frame: PageFrame, spacing: Float, draw: (Float) -> Unit) =
        forEachRowIndexed(frame, spacing) { _, y -> draw(y) }

    private inline fun forEachColumnIndexed(frame: PageFrame, spacing: Float, draw: (Int, Float) -> Unit) {
        for (index in columnsIn(frame, spacing)) draw(index, frame.originXPx + index * spacing)
    }

    private inline fun forEachColumn(frame: PageFrame, spacing: Float, draw: (Float) -> Unit) =
        forEachColumnIndexed(frame, spacing) { _, x -> draw(x) }
}
