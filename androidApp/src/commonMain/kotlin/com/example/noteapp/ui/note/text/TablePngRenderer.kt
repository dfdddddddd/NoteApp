package com.example.noteapp.ui.note.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.toBitmap
import com.example.noteapp.ui.note.ink.InkPathCache
import com.example.noteapp.ui.note.ink.HighlightGround
import com.example.noteapp.ui.note.ink.HighlightMix
import com.example.noteapp.ui.note.ink.drawInkLayer
import kotlin.math.roundToInt

/**
 * A table as a PNG: its borders, its typed text and the handwriting over it.
 *
 * ## Why this draws through the canvas's own painters
 *
 * It calls [drawTableForExport] and `drawInkLayer`, which are what the editor draws with. A
 * separate renderer for export is the classic way for a picture to stop matching the thing it is a
 * picture of - the first time a border width or a brush changes, one of the two is updated and the
 * other is not. Same code, same table.
 *
 * ## Layers, in the canvas's own order
 *
 * Paper, then the table with its typed text, then the ink. Ink goes *over* the text, as it does on
 * screen: annotating your own typing is the point of having both, and ink drawn beneath would be
 * hidden by the glyphs.
 *
 * ## Which strokes count as "in" the table
 *
 * Those whose bounds touch it, drawn as far as the picture goes. A stroke that merely passes
 * through a corner is cut at the picture's edge, which is the same thing the page does at its own
 * edge. A stroke nowhere near the table is not pulled in, however close it is to the margin.
 *
 * ## Why it renders at a multiple of the document's own size
 *
 * A table is stored in points (1/72 inch). Rendered one pixel per point it is a thumbnail on a
 * modern screen, so it is drawn at [DEFAULT_SCALE] - which is also roughly a sensible print
 * resolution - and the text is laid out at the document's size and scaled up, so every line
 * breaks exactly where it breaks in the note.
 */
object TablePngRenderer {

    /** Three points to the pixel: about 216 dpi, which is sharp on a phone and prints cleanly. */
    const val DEFAULT_SCALE: Float = 3f

    const val MIME_TYPE: String = "image/png"

    /** The margin left around the table, in points, so its border is not flush to the edge. */
    const val MARGIN_POINTS: Float = 8f

    /**
     * A cap on either side of the bitmap, in pixels.
     *
     * A table can be made 4 000 points across and a thousand rows long, which at three pixels to
     * the point is an allocation large enough to take the app down. Past this the scale is reduced
     * rather than the export refused: a large table exported a little softer is a better answer
     * than an error message.
     */
    const val MAX_PIXELS: Int = 4_096

    /** The strokes in [strokes] that touch [table], in the order they should be drawn. */
    fun inkOver(table: PlacedTable, strokes: List<LoadedStroke>): List<LoadedStroke> =
        strokes.filter { it.bounds.intersects(table.bounds) }

    /**
     * The table, its text and the ink over it, on paper of the colour [background].
     *
     * [strokes] is the page's strokes; only those touching the table are drawn.
     */
    fun encode(
        table: PlacedTable,
        metrics: FontGlyphMetrics,
        strokes: List<LoadedStroke> = emptyList(),
        background: ArgbColor? = ArgbColor.WHITE,
        scale: Float = DEFAULT_SCALE,
    ): ByteArray = render(
        table = table,
        metrics = metrics,
        strokes = inkOver(table, strokes),
        background = background,
        drawTable = true,
        marginPoints = MARGIN_POINTS,
        scale = scale,
    )

    /**
     * Only the ink over the table, on a transparent background and exactly the table's size.
     *
     * What a spreadsheet carries: its cells already hold the borders and the text, so a picture
     * that repeated them would double everything. Exactly the table's size and no margin, so the
     * picture's corner sits on the first cell's corner. Null when there is no ink to carry.
     */
    fun inkOnly(
        table: PlacedTable,
        strokes: List<LoadedStroke>,
        scale: Float = DEFAULT_SCALE,
    ): ByteArray? {
        val over = inkOver(table, strokes)
        if (over.isEmpty()) return null
        return render(
            table = table,
            metrics = null,
            strokes = over,
            background = null,
            drawTable = false,
            marginPoints = 0f,
            scale = scale,
        )
    }

    private fun render(
        table: PlacedTable,
        metrics: FontGlyphMetrics?,
        strokes: List<LoadedStroke>,
        background: ArgbColor?,
        drawTable: Boolean,
        marginPoints: Float,
        scale: Float,
    ): ByteArray {
        val widthPoints = table.bounds.width + marginPoints * 2f
        val heightPoints = table.bounds.height + marginPoints * 2f
        val safeScale = scale.coerceAtMost(
            minOf(MAX_PIXELS / widthPoints, MAX_PIXELS / heightPoints),
        ).coerceAtLeast(0.1f)
        val width = (widthPoints * safeScale).roundToInt().coerceAtLeast(1)
        val height = (heightPoints * safeScale).roundToInt().coerceAtLeast(1)

        val image = ImageBitmap(width, height)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(image),
            Size(width.toFloat(), height.toFloat()),
        ) {
            // The paper, when there is one. A transparent PNG of black text is invisible in half
            // the places a picture gets pasted, so a picture of the whole table has paper; the
            // ink-only picture a spreadsheet carries must not, or it would hide the cells.
            if (background != null) drawRect(color = Color(background.packed))

            if (drawTable && metrics != null) {
                scale(safeScale, safeScale, pivot = Offset.Zero) {
                    translate(
                        left = marginPoints - table.bounds.left,
                        top = marginPoints - table.bounds.top,
                    ) {
                        drawTableForExport(table, metrics)
                    }
                }
            }

            if (strokes.isNotEmpty()) {
                // The ink layer applies its own scale and offset, so it is handed the real
                // viewport rather than being drawn inside the transform above - its level-of-detail
                // and band widths depend on the true scale.
                drawInkLayer(
                    strokes = strokes,
                    session = null,
                    cache = InkPathCache(),
                    viewport = Viewport(
                        scale = safeScale,
                        offsetXPx = (marginPoints - table.bounds.left) * safeScale,
                        offsetYPx = (marginPoints - table.bounds.top) * safeScale,
                    ),
                    visiblePage = table.bounds.inflate(marginPoints),
                    // Full detail: a picture is looked at closely, unlike a note scrolled past.
                    simplifyDistantInk = false,
                    ground = HighlightGround(HighlightMix.on(background ?: ArgbColor.WHITE, mayBeNothing = true)),
                )
            }
        }

        return image.toBitmap().encoded(PictureFormat.PNG)
    }
}
