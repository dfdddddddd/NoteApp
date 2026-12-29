package com.example.noteapp.ui.note.office

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.office.Slide
import com.example.noteapp.core.office.SlideDeck
import com.example.noteapp.core.office.SlideFill
import com.example.noteapp.core.office.SlideLine
import com.example.noteapp.core.office.SlideOutline
import com.example.noteapp.core.office.SlidePicture
import com.example.noteapp.core.office.SlideShape
import com.example.noteapp.core.office.SlideTable
import com.example.noteapp.core.office.SlideText
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.TextConstraints
import com.example.noteapp.core.text.TextLayout
import com.example.noteapp.core.text.TextLayoutEngine
import com.example.noteapp.core.text.VerticalAlign
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.PictureSize
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.drawPicture
import com.example.noteapp.graphics.pictureSize
import com.example.noteapp.ui.note.image.ImageLayer
import com.example.noteapp.ui.note.text.FontGlyphMetrics
import com.example.noteapp.ui.note.text.drawTextFrame
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Draws the slides of a presentation. The letters are set by the same engine as those of a note. */
class SlidePainter(private val deck: SlideDeck, private val metrics: FontGlyphMetrics) {
    private val engine = TextLayoutEngine(metrics)

    /** The last few pictures, for one behind every slide is the same each time. Null for one that cannot be shown. */
    private val pictures = LinkedHashMap<String, Bitmap?>()

    private val sizes = HashMap<String, PictureSize>()

    /** Whether a picture was of a kind this device cannot show, so far. */
    var missedPictures = false
        private set

    fun draw(canvas: Canvas, slide: Slide) {
        val size = Size(deck.widthPoints, deck.heightPoints)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, size) {
            drawRect(Color.White)
            clipRect {
                val whole = RectPt(0f, 0f, size.width, size.height)
                slide.background?.let { fill(it, whole, Path().apply { addRect(Rect(Offset.Zero, size)) }) }
                for (shape in slide.shapes) drawShape(shape)
            }
        }
    }

    private fun DrawScope.drawShape(shape: SlideShape) {
        val box = shape.box
        val middle = Offset((box.left + box.right) / 2, (box.top + box.bottom) / 2)
        withTransform({
            rotate(shape.degrees, middle)
            scale(if (shape.flippedAcross) -1f else 1f, if (shape.flippedDown) -1f else 1f, middle)
            translate(box.left, box.top)
        }) {
            val inside = RectPt(0f, 0f, box.width, box.height)
            for (outline in shape.outline) {
                val path = pathOf(outline)
                if (outline.filled) shape.fill?.let { fill(it, inside, path) }
                if (outline.drawn) shape.line?.let { line(it, outline, path) }
            }
        }
        // Letters are never mirrored, but upside down when the shape is.
        withTransform({ rotate(shape.degrees + if (shape.flippedDown) 180f else 0f, middle) }) {
            shape.text?.let { text(it, box) }
            shape.table?.let { table(it, box) }
        }
    }

    // ------------------------------------------------------------------------ fills and lines

    private fun pathOf(outline: SlideOutline) = Path().apply {
        for (step in outline.steps) when (step) {
            is SlideOutline.Step.Move -> moveTo(step.x, step.y)
            is SlideOutline.Step.Line -> lineTo(step.x, step.y)
            is SlideOutline.Step.Curve -> cubicTo(step.x1, step.y1, step.x2, step.y2, step.x, step.y)
            SlideOutline.Step.Close -> close()
        }
    }

    private fun DrawScope.fill(fill: SlideFill, box: RectPt, path: Path) {
        when (fill) {
            is SlideFill.Solid -> drawPath(path, Color(fill.color.packed))
            is SlideFill.Gradient -> drawPath(path, brushOf(fill, box))
            is SlideFill.Picture -> clipPath(path) { picture(fill.picture, box) }
        }
    }

    private fun brushOf(fill: SlideFill.Gradient, box: RectPt): Brush {
        if (box.width <= 0f || box.height <= 0f) return SolidColor(Color(fill.stops.first().second.packed))
        val stops = fill.stops.map { (at, color) -> at to Color(color.packed) }.toTypedArray()
        val middle = Offset((box.left + box.right) / 2, (box.top + box.bottom) / 2)
        val degrees = fill.degrees ?: return Brush.radialGradient(*stops, center = middle, radius = maxOf(box.width, box.height) / 2)
        val angle = degrees / 180 * PI
        val x = cos(angle).toFloat()
        val y = sin(angle).toFloat()
        val half = (abs(box.width * x) + abs(box.height * y)) / 2
        return Brush.linearGradient(*stops, start = middle - Offset(x * half, y * half), end = middle + Offset(x * half, y * half))
    }

    private fun DrawScope.picture(picture: SlidePicture, box: RectPt) {
        val bitmap = bitmapOf(picture.part) ?: return
        if (picture.opacity < 1f) {
            return drawIntoCanvas {
                it.saveLayer(Rect(box.left, box.top, box.right, box.bottom), Paint().apply { alpha = picture.opacity })
                picture(picture.copy(opacity = 1f), box)
                it.restore()
            }
        }
        picture.tiles?.let { (across, down) -> return tiles(picture.part, bitmap, across, down, box) }
        // The whole picture, so large that what is not cut off fills the box.
        val width = box.width / (1f - picture.left - picture.right).coerceAtLeast(0.01f)
        val height = box.height / (1f - picture.top - picture.bottom).coerceAtLeast(0.01f)
        val left = box.left - width * picture.left
        val top = box.top - height * picture.top
        drawIntoCanvas { it.nativeCanvas.drawPicture(bitmap, left, top, left + width, top + height) }
    }

    private fun DrawScope.tiles(part: String, bitmap: Bitmap, across: Float, down: Float, box: RectPt) {
        val size = sizes.getValue(part)
        // Not so small that there would be thousands of them.
        val width = maxOf(size.width * across * POINTS_A_PIXEL, box.width / MOST_TILES, 1f)
        val height = maxOf(size.height * down * POINTS_A_PIXEL, box.height / MOST_TILES, 1f)
        drawIntoCanvas { canvas ->
            var y = box.top
            while (y < box.bottom) {
                var x = box.left
                while (x < box.right) {
                    canvas.nativeCanvas.drawPicture(bitmap, x, y, x + width, y + height)
                    x += width
                }
                y += height
            }
        }
    }

    private fun bitmapOf(part: String): Bitmap? {
        if (part in pictures) return pictures[part]
        while (pictures.size >= KEPT_PICTURES) pictures.remove(pictures.keys.first())
        val bitmap = deck.picture(part)?.let { bytes ->
            pictureSize(bytes)?.let { size -> sizes[part] = size; decodePicture(bytes, ImageLayer.sampleSizeFor(size.width, size.height, SHARPEST_EDGE)) }
        }
        if (bitmap == null) missedPictures = true
        pictures[part] = bitmap
        return bitmap
    }

    private fun DrawScope.line(line: SlideLine, outline: SlideOutline, path: Path) {
        val color = Color(line.color.packed)
        val dashes = if (line.dashed) PathEffect.dashPathEffect(floatArrayOf(line.widthPoints * 4, line.widthPoints * 3)) else null
        drawPath(path, color, style = Stroke(line.widthPoints, pathEffect = dashes))
        val points = outline.steps.mapNotNull { step ->
            when (step) {
                is SlideOutline.Step.Move -> listOf(Offset(step.x, step.y))
                is SlideOutline.Step.Line -> listOf(Offset(step.x, step.y))
                is SlideOutline.Step.Curve -> listOf(Offset(step.x1, step.y1), Offset(step.x2, step.y2), Offset(step.x, step.y))
                SlideOutline.Step.Close -> null
            }
        }.flatten()
        if (points.size < 2) return
        if (line.arrowAtStart) points.firstOrNull { it != points.first() }?.let { arrow(points.first(), it, line) }
        if (line.arrowAtEnd) points.lastOrNull { it != points.last() }?.let { arrow(points.last(), it, line) }
    }

    /** An arrowhead with its point at [tip], away from [from]. */
    private fun DrawScope.arrow(tip: Offset, from: Offset, line: SlideLine) {
        val angle = atan2(tip.y - from.y, tip.x - from.x)
        val size = maxOf(line.widthPoints * 3, 4f)
        val back = Offset(tip.x - size * cos(angle), tip.y - size * sin(angle))
        val side = Offset(-sin(angle) * size / 2, cos(angle) * size / 2)
        drawPath(
            Path().apply {
                moveTo(tip.x + line.widthPoints / 2 * cos(angle), tip.y + line.widthPoints / 2 * sin(angle))
                (back + side).let { lineTo(it.x, it.y) }
                (back - side).let { lineTo(it.x, it.y) }
                close()
            },
            Color(line.color.packed),
        )
    }

    // ------------------------------------------------------------------------ text

    private fun DrawScope.text(text: SlideText, box: RectPt) {
        if (text.turned == 0f) return upright(text, box)
        val middle = Offset((box.left + box.right) / 2, (box.top + box.bottom) / 2)
        val across = box.height / 2
        val down = box.width / 2
        withTransform({ rotate(text.turned, middle) }) { upright(text, RectPt(middle.x - across, middle.y - down, middle.x + across, middle.y + down)) }
    }

    private fun DrawScope.upright(text: SlideText, box: RectPt) {
        val area = RectPt(box.left + text.left, box.top + text.top, maxOf(box.right - text.right, box.left + text.left), maxOf(box.bottom - text.bottom, box.top + text.top))
        val width = when {
            !text.wraps -> widthOf(text.paragraphs)
            text.inMiddle -> minOf(widthOf(text.paragraphs), area.width)
            else -> area.width
        }
        val layout = fitted(text, width, area.height)
        val x = when {
            text.inMiddle -> (area.left + area.right - width) / 2
            text.wraps -> area.left
            text.paragraphs.first().style.align == TextAlign.CENTER -> (area.left + area.right - width) / 2
            text.paragraphs.first().style.align == TextAlign.END -> area.right - width
            else -> area.left
        }
        val y = when (text.align) {
            VerticalAlign.TOP -> area.top
            VerticalAlign.MIDDLE -> (area.top + area.bottom - layout.heightPoints) / 2
            VerticalAlign.BOTTOM -> area.bottom - layout.heightPoints
        }
        drawTextFrame(layout, metrics, x, y)
    }

    private fun layout(paragraphs: List<RichParagraph>, width: Float): TextLayout = engine.layout(paragraphs, TextConstraints(width))

    /** How wide the longest paragraph is in one line. */
    private fun widthOf(paragraphs: List<RichParagraph>): Float {
        val open = layout(paragraphs.map { it.copy(style = it.style.copy(align = TextAlign.START)) }, ENDLESS)
        return open.lines.maxOfOrNull { it.startXPoints + it.inkWidthPoints }?.plus(1f) ?: 0f
    }

    /** As the file says, or a little smaller when that is all it takes to stay in the box. */
    private fun fitted(text: SlideText, width: Float, height: Float): TextLayout {
        val asIs = layout(text.paragraphs, width)
        if (asIs.heightPoints <= height + 1f) return asIs
        var scale = 1f
        while (scale - STEP >= text.smallest - 0.001f) {
            scale -= STEP
            val smaller = layout(text.paragraphs.map { it.scaled(scale) }, width)
            if (smaller.heightPoints <= height + 1f) return smaller
        }
        // It does not fit in PowerPoint either then, and runs out of its box there too.
        return asIs
    }

    private fun RichParagraph.scaled(by: Float) = copy(
        runs = runs.map { run -> run.copy(style = run.style.copy(sizePoints = run.style.sizePoints?.times(by))) },
        style = style.copy(
            spaceBeforePoints = style.spaceBeforePoints?.times(by), spaceAfterPoints = style.spaceAfterPoints?.times(by),
            character = style.character.copy(sizePoints = style.character.sizePoints?.times(by)),
        ),
    )

    // ------------------------------------------------------------------------ tables

    private fun DrawScope.table(table: SlideTable, box: RectPt) {
        val lefts = edges(table.columnWidths)
        fun widthOf(column: Int, span: Int) = lefts[column + span] - lefts[column]
        // A row is as tall as the file says or as its text needs.
        val heights = table.rowHeights.toFloatArray()
        for (cell in table.cells) {
            val text = cell.text ?: continue
            val needed = layout(text.paragraphs, widthOf(cell.column, cell.columnSpan) - text.left - text.right).heightPoints + text.top + text.bottom
            val there = (cell.row until cell.row + cell.rowSpan).sumOf { heights[it].toDouble() }.toFloat()
            if (needed > there) heights[cell.row + cell.rowSpan - 1] += needed - there
        }
        val tops = edges(heights.toList())
        fun boxOf(cell: com.example.noteapp.core.office.SlideTableCell) =
            RectPt(box.left + lefts[cell.column], box.top + tops[cell.row], box.left + lefts[cell.column + cell.columnSpan], box.top + tops[cell.row + cell.rowSpan])
        for (cell in table.cells) {
            val at = boxOf(cell)
            cell.fill?.let { fill(it, at, Path().apply { addRect(Rect(at.left, at.top, at.right, at.bottom)) }) }
        }
        for (cell in table.cells) {
            val at = boxOf(cell)
            fun edge(line: SlideLine?, x1: Float, y1: Float, x2: Float, y2: Float) {
                if (line != null) drawLine(Color(line.color.packed), Offset(x1, y1), Offset(x2, y2), line.widthPoints)
            }
            edge(cell.lines[0], at.left, at.top, at.left, at.bottom)
            edge(cell.lines[1], at.left, at.top, at.right, at.top)
            edge(cell.lines[2], at.right, at.top, at.right, at.bottom)
            edge(cell.lines[3], at.left, at.bottom, at.right, at.bottom)
            cell.text?.let { text(it, at) }
        }
    }

    private fun edges(sizes: List<Float>): FloatArray = FloatArray(sizes.size + 1).also { for (i in sizes.indices) it[i + 1] = it[i] + sizes[i] }

    private companion object {
        const val KEPT_PICTURES = 3

        /** Enough for a slide the size of a sheet of paper, printed well. */
        const val SHARPEST_EDGE = 2_400

        /** A picture that is not stretched has 96 pixels to an inch. */
        const val POINTS_A_PIXEL = 0.75f
        const val MOST_TILES = 60
        const val STEP = 0.05f
        const val ENDLESS = 20_000f
    }
}
