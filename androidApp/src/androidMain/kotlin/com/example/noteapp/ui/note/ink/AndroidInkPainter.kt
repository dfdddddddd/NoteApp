package com.example.noteapp.ui.note.ink

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.ink.LevelOfDetail
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.graphics.LiftedTapePaint
import com.example.noteapp.graphics.PencilPaint

/** The paints for ink on an `android.graphics` canvas. Of one thread, as any [Paint] is. */
internal class InkPaints {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val hairline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pencil = PencilPaint()
    val tape = LiftedTapePaint()

    /**
     * Fills one band.
     *
     * The brush's own opacity, the colour's alpha and the band's pressure-driven opacity all
     * multiply together, exactly as in the Compose renderer - so a stroke looks the same whichever
     * surface drew it.
     */
    fun fill(canvas: Canvas, band: AndroidInkBand, brush: BrushSpec, scale: Float, mix: HighlightMix? = null) {
        val colour = brush.color
        val alpha = ((colour.alpha / 255f) * brush.opacity * band.alpha)
            .coerceIn(0f, 1f)
            .let { (it * 255f).toInt() }
        band.grain?.let { return pencil.fill(canvas, band.path, colour.packed, alpha, it) }
        val width = band.strokeWidthPoints
        if (mix != null) {
            val paint = if (width == null) fill else hairline.apply { strokeWidth = maxOf(width, 1f / scale) }
            mixed(paint, mix, brush, brush.opacity * band.alpha) { canvas.drawPath(band.path, paint) }
            return
        }
        if (width == null) {
            fill.color = colour.packed
            fill.alpha = alpha
            canvas.drawPath(band.path, fill)
            return
        }
        // Held to at least one device pixel, so a hairline never rounds away to nothing.
        hairline.color = colour.packed
        hairline.alpha = alpha
        hairline.strokeWidth = maxOf(width, 1f / scale)
        canvas.drawPath(band.path, hairline)
    }

    /** Runs [draw] with [paint] set for a highlighter that is mixed with what is there. See [HighlightMix]. */
    inline fun mixed(paint: Paint, mix: HighlightMix, brush: BrushSpec, alpha: Float, draw: () -> Unit) {
        paint.color = mix.colour(brush, alpha).packed
        paint.blendMode = when (mix.blend) {
            androidx.compose.ui.graphics.BlendMode.Screen -> BlendMode.SCREEN
            androidx.compose.ui.graphics.BlendMode.Modulate -> BlendMode.MODULATE
            else -> BlendMode.MULTIPLY
        }
        draw()
        paint.blendMode = null
    }
}

/**
 * Draws finished strokes on an `android.graphics` canvas that is in page points: for the
 * low-latency surface, and for the pictures of ink both surfaces draw a crowded page from.
 *
 * Of one thread, with the paths it keeps.
 */
internal class AndroidInkPainter(
    val paths: AndroidInkPathCache = AndroidInkPathCache(),
    val paints: InkPaints = InkPaints(),
) {
    /**
     * Draws one finished stroke at whatever level of detail its size on screen justifies.
     *
     * The decision is shared with the Compose renderer ([LevelOfDetail]), so the two surfaces
     * degrade identically - the same property that lets them be swapped without the drawing
     * changing.
     */
    fun draw(canvas: Canvas, stroke: LoadedStroke, scale: Float, simplify: Boolean, lifted: Boolean = false, mix: HighlightMix? = null) {
        if (lifted) {
            val band = paths.bandsFor(stroke).firstOrNull() ?: return
            return paints.tape.draw(canvas, band.path, band.inside, stroke.brush.color.packed)
        }
        val chosen = if (simplify) LevelOfDetail.detailFor(stroke, scale) else LevelOfDetail.Detail.FULL
        when (val detail = chosen) {
            LevelOfDetail.Detail.SKIP -> return

            LevelOfDetail.Detail.DOT -> {
                val (x, y) = LevelOfDetail.dotCentre(stroke.bounds)
                val radius = (LevelOfDetail.DOT_EXTENT_PX / 2f) / scale
                if (mix != null) return paints.mixed(paints.fill, mix, stroke.brush, stroke.brush.opacity) { canvas.drawCircle(x, y, radius, paints.fill) }
                paints.fill.color = stroke.brush.color.packed
                paints.fill.alpha =
                    (stroke.brush.opacity.coerceIn(0f, 1f) * (stroke.brush.color.alpha / 255f) * 255f).toInt()
                canvas.drawCircle(x, y, radius, paints.fill)
            }

            else -> for (band in paths.bandsFor(stroke, detail, scale)) {
                paints.fill(canvas, band, stroke.brush, scale, mix)
            }
        }
    }
}

internal actual fun strokePainter(): (Canvas, LoadedStroke, Float, Boolean) -> Unit {
    val painter = AndroidInkPainter()
    return { canvas, stroke, scale, simplify -> painter.draw(canvas, stroke, scale, simplify) }
}
