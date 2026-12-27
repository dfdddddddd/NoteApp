package com.example.noteapp.ui.assistant

import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.canvasOn
import com.example.noteapp.graphics.drawCircle
import com.example.noteapp.graphics.drawColor
import com.example.noteapp.graphics.drawLine
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.finished
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.recycle
import kotlin.math.max
import kotlin.math.min

/** Only these strokes, black on white, as large as is good to read. Null when there is no room for it, or nothing to draw. */
object InkPicture {
    private const val LONGEST = 1400f
    private const val MOST_SCALE = 3f
    private const val MARGIN = 24f

    fun of(ink: List<InkStroke>): ByteArray? {
        val strokes = ink.filter { it.x.isNotEmpty() }
        if (strokes.isEmpty()) return null
        val left = strokes.minOf { it.x.min() }
        val top = strokes.minOf { it.y.min() }
        val (width, height) = strokes.maxOf { it.x.max() } - left to strokes.maxOf { it.y.max() } - top
        val scale = min(MOST_SCALE, LONGEST / max(max(width, height), 1f))
        val bitmap = newBitmap((width * scale + 2 * MARGIN).toInt() + 1, (height * scale + 2 * MARGIN).toInt() + 1) ?: return null
        val canvas = canvasOn(bitmap)
        canvas.drawColor(-1)
        val pen = max(1.6f * scale, 2f)
        val paint = paintOf(stroke = true, round = true).apply { strokeWidth = pen }
        val dot = paintOf()
        for (stroke in strokes) {
            fun x(i: Int) = (stroke.x[i] - left) * scale + MARGIN
            fun y(i: Int) = (stroke.y[i] - top) * scale + MARGIN
            if (stroke.x.size == 1) canvas.drawCircle(x(0), y(0), pen * 0.8f, dot)
            for (i in 1 until stroke.x.size) canvas.drawLine(x(i - 1), y(i - 1), x(i), y(i), paint)
        }
        val done = bitmap.finished()
        return try { done.encoded(PictureFormat.PNG) } finally { done.recycle() }
    }
}
