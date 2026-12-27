package com.example.noteapp.ui.note.audio

import androidx.compose.ui.graphics.Path
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.AudioColors
import com.example.noteapp.core.doc.AudioTrack
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.Face
import com.example.noteapp.graphics.color
import com.example.noteapp.graphics.drawCircle
import com.example.noteapp.graphics.drawLine
import com.example.noteapp.graphics.drawRect
import com.example.noteapp.graphics.drawRoundRect
import com.example.noteapp.graphics.drawShape
import com.example.noteapp.graphics.drawText
import com.example.noteapp.graphics.glyphPaint
import com.example.noteapp.graphics.ink
import com.example.noteapp.graphics.lineShape
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.size
import com.example.noteapp.graphics.strokeWidth
import com.example.noteapp.graphics.widthOf

/**
 * The recordings on a page, drawn where they sit among the pictures and notes.
 *
 * Part of the canvas rather than a control lying over it, which is what lets one be put behind a
 * picture, written across, resized and zoomed like anything else on the page. What the canvas
 * draws is the recording at rest; the one that is playing is drawn again on top by
 * [RecordingButtons], so that a moving playhead does not repaint the page ten times a second.
 */
class RecordingLayer(private val recordingsOf: (ObjectId) -> List<AudioTrack>) {
    private val painter = RecordingPainter()

    fun recordingsOn(page: ObjectId): List<AudioTrack> = recordingsOf(page)

    fun drawOne(canvas: Canvas, recording: AudioTrack, visible: RectPt) {
        val bounds = recording.placement?.transform?.bounds ?: return
        if (!bounds.intersects(visible)) return
        painter.draw(canvas, bounds, recording, playing = false, positionMillis = 0L)
    }
}

/** Where the parts of a recording are inside its [bounds]. Shared by drawing and by touch. */
object RecordingLayout {
    /** The round play button, at the left end. */
    fun button(bounds: RectPt): RectPt {
        val size = minOf(bounds.height, bounds.width)
        val top = bounds.top + (bounds.height - size) / 2f
        return RectPt(bounds.left, top, bounds.left + size, top + size)
    }
}

/**
 * Draws one recording: a rounded shape in its colour with a play button, a line the playhead
 * moves along, and its length. Everything is a share of its size, so it can be any size.
 */
class RecordingPainter {
    private val fill = paintOf()
    private val edge = paintOf(EDGE, stroke = true)
    private val line = paintOf(stroke = true, round = true)
    private val text = glyphPaint(Face.DEFAULT, bold = false, italic = false, size = 1f).apply { ink = INK }

    fun draw(canvas: Canvas, bounds: RectPt, recording: AudioTrack, playing: Boolean, positionMillis: Long) {
        val height = bounds.height
        val radius = minOf(bounds.width, height) / 2f
        fill.color = (recording.color ?: AudioColors.DEFAULT).packed
        canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, fill)
        edge.strokeWidth = height * 0.03f
        canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, edge)

        val button = RecordingLayout.button(bounds)
        drawButton(canvas, button, playing)

        // What is left of the button holds the length, then the line in whatever room remains.
        val label = if (positionMillis > 0L || playing) {
            "${formatAudioTime(positionMillis)} / ${formatAudioTime(recording.durationMillis)}"
        } else {
            formatAudioTime(recording.durationMillis)
        }
        text.size = height * 0.34f
        val right = bounds.right - height * 0.35f
        val room = right - button.right
        val labelWidth = text.widthOf(label)
        if (labelWidth > room) {
            if (room <= 0f) return
            text.size *= room / labelWidth
        }
        val middle = (bounds.top + bounds.bottom) / 2f
        val (ascent, descent) = text.lineShape()
        canvas.drawText(label, right - minOf(labelWidth, room), middle + (ascent - descent) / 2f, text)

        val from = button.right + height * 0.05f
        val to = right - minOf(labelWidth, room) - height * 0.25f
        if (to - from < height * 0.4f) return
        line.strokeWidth = height * 0.08f
        line.color = FAINT
        canvas.drawLine(from, middle, to, middle, line)
        if (recording.durationMillis > 0L && positionMillis > 0L) {
            val share = (positionMillis.toFloat() / recording.durationMillis).coerceIn(0f, 1f)
            line.color = INK
            canvas.drawLine(from, middle, from + (to - from) * share, middle, line)
        }
    }

    private fun drawButton(canvas: Canvas, button: RectPt, playing: Boolean) {
        val size = button.width
        val cx = (button.left + button.right) / 2f
        val cy = (button.top + button.bottom) / 2f
        fill.color = INK
        canvas.drawCircle(cx, cy, size * 0.36f, fill)
        fill.color = SYMBOL
        if (playing) {
            val half = size * 0.13f
            canvas.drawRect(cx - half, cy - half, cx - half * 0.3f, cy + half, fill)
            canvas.drawRect(cx + half * 0.3f, cy - half, cx + half, cy + half, fill)
        } else {
            val r = size * 0.17f
            val symbol = Path()
            // Set a little to the right: a triangle centred by its box looks off to the left.
            symbol.moveTo(cx - r * 0.6f, cy - r)
            symbol.lineTo(cx + r, cy)
            symbol.lineTo(cx - r * 0.6f, cy + r)
            symbol.close()
            canvas.drawShape(symbol, fill)
        }
    }

    private companion object {
        // Fixed, like a sticky note's: every colour a recording can be is a light one.
        const val INK: Int = 0xFF263238.toInt()
        const val FAINT: Int = 0x40263238
        const val EDGE: Int = 0x33263238
        const val SYMBOL: Int = 0xFFFFFFFF.toInt()
    }
}
