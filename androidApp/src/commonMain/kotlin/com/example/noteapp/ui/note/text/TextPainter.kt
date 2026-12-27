package com.example.noteapp.ui.note.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.text.LaidOutLine
import com.example.noteapp.core.text.LineMarker
import com.example.noteapp.core.text.LineSegment
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ResolvedCharacterStyle
import com.example.noteapp.core.text.TextLayout
import com.example.noteapp.core.text.TextRange
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.GlyphPaint
import com.example.noteapp.graphics.drawText
import com.example.noteapp.graphics.ink

/**
 * Draws a laid-out text frame.
 *
 * ## Everything here is positioning, nothing is layout
 *
 * The layout has already decided where every line, segment and marker goes, in points. This walks
 * that result and calls `drawText` once per segment. That split is what makes the hard part - where
 * the lines break - testable without a device, and it is why this file has no arithmetic in it
 * beyond adding an origin.
 *
 * ## One `drawText` per style span, not per glyph
 *
 * A segment is a maximal run of one resolved style, so a paragraph of plain text is one call.
 * Drawing per glyph at measured positions would be slower and would also lose the renderer's own
 * subpixel positioning, which is visible as uneven spacing in a body of text.
 *
 * ## Why Compose draws through the native canvas
 *
 * Compose's own text API wants its own layout. Going to `nativeCanvas` with the same `Paint` the
 * measurer used is what guarantees that what was measured is what is drawn - the two renderers and
 * the metrics all agree because they are the same `Paint` object.
 */
fun DrawScope.drawTextFrame(
    layout: TextLayout,
    metrics: FontGlyphMetrics,
    /** Where the frame's text area begins, in the current canvas transform's coordinates. */
    originX: Float,
    originY: Float,
    /** The visible region in frame coordinates, for culling. */
    visible: RectPt? = null,
    selection: TextRange? = null,
    selectionColor: ArgbColor? = null,
    caret: RectPt? = null,
    caretColor: ArgbColor? = null,
    composing: TextRange? = null,
) {
    if (layout.isEmpty) return

    // Selection goes under the glyphs; a highlight drawn over them would grey the text.
    if (selection != null && selectionColor != null && !selection.isEmpty) {
        for (rect in layout.selectionRects(selection)) {
            if (visible != null && !rect.intersects(visible)) continue
            drawRect(
                color = Color(selectionColor.packed),
                topLeft = Offset(originX + rect.left, originY + rect.top),
                size = Size(rect.width, rect.height),
            )
        }
    }

    val canvas = drawContext.canvas.nativeCanvas
    for (line in layout.lines) {
        if (visible != null && !line.bounds.intersects(visible)) {
            // A line's own bounds exclude the marker, which hangs to its left, so a list item at
            // the edge of the visible region must not be culled on the line alone.
            if (line.marker == null) continue
        }
        drawLineOfText(canvas, line, metrics, originX, originY, layout)
    }

    if (composing != null && !composing.isEmpty) {
        // The IME's underline: what the keyboard has not committed yet.
        val color = caretColor ?: ArgbColor.BLACK
        for (rect in layout.selectionRects(composing)) {
            drawLine(
                color = Color(color.packed),
                start = Offset(originX + rect.left, originY + rect.bottom - COMPOSING_INSET_POINTS),
                end = Offset(originX + rect.right, originY + rect.bottom - COMPOSING_INSET_POINTS),
                strokeWidth = COMPOSING_UNDERLINE_POINTS,
            )
        }
    }

    if (caret != null && caretColor != null) {
        drawRect(
            color = Color(caretColor.packed),
            topLeft = Offset(originX + caret.left, originY + caret.top),
            size = Size(caret.width.coerceAtLeast(TextLayout.CARET_WIDTH_POINTS), caret.height),
        )
    }
}

private fun DrawScope.drawLineOfText(
    canvas: Canvas,
    line: LaidOutLine,
    metrics: FontGlyphMetrics,
    originX: Float,
    originY: Float,
    layout: TextLayout,
) {
    val text = layout.paragraphs.getOrNull(line.paragraphIndex)?.text ?: return
    val baseline = originY + line.baselinePoints

    line.marker?.let { marker ->
        drawMarker(canvas, marker, metrics, originX, baseline, line)
    }

    for (segment in line.segments) {
        if (segment.to <= segment.from) continue
        val paint = metrics.paintFor(segment.style.metrics)
        paint.ink = segment.style.color.packed
        val x = originX + segment.xPoints
        val y = baseline + segment.style.baselineOffsetPoints

        segment.style.highlight?.let { highlight ->
            val lineMetrics = metrics.lineMetrics(segment.style.metrics)
            drawRect(
                color = Color(highlight.packed),
                topLeft = Offset(x, y - lineMetrics.ascent),
                size = Size(segment.widthPoints, lineMetrics.ascent + lineMetrics.descent),
            )
        }

        if (line.justifySpacePoints != 0f) {
            drawJustified(canvas, text, segment, paint, x, y, line)
        } else {
            canvas.drawText(text, segment.from, segment.to, x, y, paint)
        }

        drawDecorations(segment, x, y, metrics)
    }
}

/**
 * Draws a justified segment piece by piece between its spaces.
 *
 * A justified line cannot be one `drawText` call, because the widened spaces are not in the string.
 * Splitting at the spaces rather than per glyph keeps the number of calls to the number of words,
 * and keeps the renderer's subpixel positioning within each word.
 */
private fun drawJustified(
    canvas: Canvas,
    text: String,
    segment: LineSegment,
    paint: GlyphPaint,
    startX: Float,
    y: Float,
    line: LaidOutLine,
) {
    var x = startX
    var pieceStart = segment.from
    var index = segment.from
    while (index < segment.to) {
        if (text[index] == ' ') {
            if (index > pieceStart) {
                canvas.drawText(text, pieceStart, index, x, y, paint)
                x += widthOf(line, pieceStart, index)
            }
            x += widthOf(line, index, index + 1) + line.justifySpacePoints
            pieceStart = index + 1
        }
        index += 1
    }
    if (pieceStart < segment.to) {
        canvas.drawText(text, pieceStart, segment.to, x, y, paint)
    }
}

private fun widthOf(line: LaidOutLine, from: Int, to: Int): Float {
    var total = 0f
    for (index in from until to) {
        val offset = index - line.from
        if (offset in line.advances.indices) total += line.advances[offset]
    }
    return total
}

/** Underline and strikethrough, drawn rather than set on the paint. */
private fun DrawScope.drawDecorations(
    segment: LineSegment,
    x: Float,
    y: Float,
    metrics: FontGlyphMetrics,
) {
    val style = segment.style
    if (!style.underline && !style.strikethrough) return
    val lineMetrics = metrics.lineMetrics(style.metrics)
    val thickness = (style.sizePoints * DECORATION_THICKNESS_RATIO)
        .coerceAtLeast(MIN_DECORATION_POINTS)
    val color = Color(style.color.packed)
    if (style.underline) {
        // Below the baseline by a fraction of the descent, which keeps it clear of descenders at
        // every size without needing the font's own underline position.
        val offset = y + lineMetrics.descent * UNDERLINE_DESCENT_RATIO
        drawLine(
            color = color,
            start = Offset(x, offset),
            end = Offset(x + segment.widthPoints, offset),
            strokeWidth = thickness,
        )
    }
    if (style.strikethrough) {
        val offset = y - lineMetrics.ascent * STRIKETHROUGH_ASCENT_RATIO
        drawLine(
            color = color,
            start = Offset(x, offset),
            end = Offset(x + segment.widthPoints, offset),
            strokeWidth = thickness,
        )
    }
}

/**
 * A bullet, a number, or a checkbox.
 *
 * The checkbox is drawn rather than set as a character, because the glyphs for one are missing from
 * many faces and a missing glyph shows as a box - which is indistinguishable from an unchecked
 * checkbox and so is the worst possible failure here.
 */
private fun DrawScope.drawMarker(
    canvas: Canvas,
    marker: LineMarker,
    metrics: FontGlyphMetrics,
    originX: Float,
    baseline: Float,
    line: LaidOutLine,
) {
    val x = originX + marker.xPoints
    if (marker.kind != ListKind.CHECKBOX) {
        val paint = metrics.paintFor(marker.style.metrics)
        paint.ink = marker.style.color.packed
        canvas.drawText(marker.text, x, baseline, paint)
        return
    }

    val size = marker.widthPoints
    val top = baseline - size * CHECKBOX_RISE_RATIO
    val stroke = (size * CHECKBOX_STROKE_RATIO).coerceAtLeast(MIN_DECORATION_POINTS)
    val color = Color(marker.style.color.packed)
    drawRect(
        color = color,
        topLeft = Offset(x, top),
        size = Size(size, size),
        style = Stroke(width = stroke),
    )
    if (!marker.checked) return
    // A tick, as two strokes, rather than a glyph. See the note above.
    val inset = size * CHECKBOX_TICK_INSET
    drawLine(
        color = color,
        start = Offset(x + inset, top + size * 0.55f),
        end = Offset(x + size * 0.45f, top + size - inset),
        strokeWidth = stroke * 1.4f,
    )
    drawLine(
        color = color,
        start = Offset(x + size * 0.45f, top + size - inset),
        end = Offset(x + size - inset, top + inset),
        strokeWidth = stroke * 1.4f,
    )
}

internal const val DECORATION_THICKNESS_RATIO = 0.055f
internal const val MIN_DECORATION_POINTS = 0.6f
internal const val UNDERLINE_DESCENT_RATIO = 0.55f
internal const val STRIKETHROUGH_ASCENT_RATIO = 0.3f
internal const val CHECKBOX_RISE_RATIO = 0.85f
internal const val CHECKBOX_STROKE_RATIO = 0.1f
internal const val CHECKBOX_TICK_INSET = 0.2f
internal const val COMPOSING_UNDERLINE_POINTS = 1f
internal const val COMPOSING_INSET_POINTS = 1f
