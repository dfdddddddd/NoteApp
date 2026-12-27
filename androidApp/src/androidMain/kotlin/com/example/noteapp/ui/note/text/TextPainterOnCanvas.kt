package com.example.noteapp.ui.note.text

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.text.LineSegment
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ResolvedCharacterStyle
import com.example.noteapp.core.text.TextLayout
import com.example.noteapp.core.text.TextRange

/**
 * The same, on a bare `android.graphics.Canvas`, for the low-latency surface.
 *
 * Duplicated deliberately and kept short: the two surfaces have incompatible canvas types, and the
 * shared part - which line goes where - is already shared, in the layout.
 */
fun AndroidCanvas.drawTextFrame(
    layout: TextLayout,
    metrics: FontGlyphMetrics,
    originX: Float,
    originY: Float,
    visible: RectPt? = null,
    selection: TextRange? = null,
    selectionColor: ArgbColor? = null,
    caret: RectPt? = null,
    caretColor: ArgbColor? = null,
    fillPaint: AndroidPaint,
) {
    if (layout.isEmpty) return

    if (selection != null && selectionColor != null && !selection.isEmpty) {
        fillPaint.color = selectionColor.packed
        fillPaint.style = AndroidPaint.Style.FILL
        for (rect in layout.selectionRects(selection)) {
            if (visible != null && !rect.intersects(visible)) continue
            drawRect(
                originX + rect.left,
                originY + rect.top,
                originX + rect.right,
                originY + rect.bottom,
                fillPaint,
            )
        }
    }

    for (line in layout.lines) {
        if (visible != null && line.marker == null && !line.bounds.intersects(visible)) continue
        val text = layout.paragraphs.getOrNull(line.paragraphIndex)?.text ?: continue
        val baseline = originY + line.baselinePoints

        line.marker?.let { marker ->
            if (marker.kind != ListKind.CHECKBOX) {
                val paint = metrics.paintFor(marker.style.metrics)
                paint.color = marker.style.color.packed
                drawText(marker.text, originX + marker.xPoints, baseline, paint)
            } else {
                fillPaint.color = marker.style.color.packed
                fillPaint.style = AndroidPaint.Style.STROKE
                fillPaint.strokeWidth =
                    (marker.widthPoints * CHECKBOX_STROKE_RATIO).coerceAtLeast(MIN_DECORATION_POINTS)
                val x = originX + marker.xPoints
                val top = baseline - marker.widthPoints * CHECKBOX_RISE_RATIO
                drawRect(x, top, x + marker.widthPoints, top + marker.widthPoints, fillPaint)
                fillPaint.style = AndroidPaint.Style.FILL
            }
        }

        for (segment in line.segments) {
            if (segment.to <= segment.from) continue
            val paint = metrics.paintFor(segment.style.metrics)
            paint.color = segment.style.color.packed
            drawText(
                text,
                segment.from,
                segment.to,
                originX + segment.xPoints,
                baseline + segment.style.baselineOffsetPoints,
                paint,
            )
            drawSegmentDecorations(segment, originX, baseline, metrics, fillPaint)
        }
    }

    if (caret != null && caretColor != null) {
        fillPaint.color = caretColor.packed
        fillPaint.style = AndroidPaint.Style.FILL
        drawRect(
            originX + caret.left,
            originY + caret.top,
            originX + caret.left + caret.width.coerceAtLeast(TextLayout.CARET_WIDTH_POINTS),
            originY + caret.bottom,
            fillPaint,
        )
    }
}

private fun AndroidCanvas.drawSegmentDecorations(
    segment: LineSegment,
    originX: Float,
    baseline: Float,
    metrics: FontGlyphMetrics,
    paint: AndroidPaint,
) {
    val style: ResolvedCharacterStyle = segment.style
    if (!style.underline && !style.strikethrough) return
    val lineMetrics = metrics.lineMetrics(style.metrics)
    paint.color = style.color.packed
    paint.style = AndroidPaint.Style.FILL
    val thickness = (style.sizePoints * DECORATION_THICKNESS_RATIO)
        .coerceAtLeast(MIN_DECORATION_POINTS)
    val x = originX + segment.xPoints
    val y = baseline + style.baselineOffsetPoints
    if (style.underline) {
        val offset = y + lineMetrics.descent * UNDERLINE_DESCENT_RATIO
        drawRect(x, offset, x + segment.widthPoints, offset + thickness, paint)
    }
    if (style.strikethrough) {
        val offset = y - lineMetrics.ascent * STRIKETHROUGH_ASCENT_RATIO
        drawRect(x, offset, x + segment.widthPoints, offset + thickness, paint)
    }
}
