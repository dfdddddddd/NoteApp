package com.example.noteapp.graphics

import android.graphics.BlendMode
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path
import android.graphics.RectF

/**
 * A cover tape that is lifted: its border and nothing else, so that what it covers can be read and
 * the tape can still be found. Shared by both renderers.
 *
 * The outline of a stroke is many pieces laid over each other, and stroking it would draw the edge of
 * every one. So the tape is filled whole, and its inside is taken out again, in a layer of its own.
 */
actual class LiftedTapePaint actual constructor() {
    private val fill = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
    private val clear = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT }
    private val bounds = RectF()

    fun draw(canvas: AndroidCanvas, path: Path, inside: Path?, colour: Int) {
        path.computeBounds(bounds, true)
        bounds.inset(-1f, -1f)
        val layer = canvas.saveLayer(bounds, null)
        fill.color = colour
        canvas.drawPath(path, fill)
        if (inside != null) canvas.drawPath(inside, clear)
        canvas.restoreToCount(layer)
    }
}
