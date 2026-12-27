package com.example.noteapp.ui.lock

import androidx.compose.ui.graphics.nativeCanvas
import com.example.noteapp.export.PdfPagesWriter
import com.example.noteapp.export.pdfPagesWriter
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.Face
import com.example.noteapp.graphics.GlyphPaint
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.canvasOn
import com.example.noteapp.graphics.drawColor
import com.example.noteapp.graphics.drawText
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.glyphPaint
import com.example.noteapp.graphics.ink
import com.example.noteapp.graphics.lineShape
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.recycle
import com.example.noteapp.graphics.scale
import com.example.noteapp.graphics.widthOf
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*

/** The recovery code on a sheet of its own, to be printed or put away. */
object RecoverySheet {
    // An A5 page in points: it is one short thing, and prints on half a sheet.
    const val WIDTH = 420
    const val HEIGHT = 595
    private const val MARGIN = 40f
    private const val PICTURE_SCALE = 3
    private const val BLACK = 0xFF000000.toInt()
    private const val DARK_GREY = 0xFF444444.toInt()
    private const val GREY = 0xFF888888.toInt()

    fun pdf(words: List<String>, writer: PdfPagesWriter = pdfPagesWriter()): ByteArray {
        writer.page(WIDTH, HEIGHT) { draw(words, it.nativeCanvas) }
        return writer.finish()
    }

    fun picture(words: List<String>): Bitmap {
        val bitmap = checkNotNull(newBitmap(WIDTH * PICTURE_SCALE, HEIGHT * PICTURE_SCALE)) { "no memory for the picture" }
        val canvas = canvasOn(bitmap)
        canvas.scale(PICTURE_SCALE.toFloat(), PICTURE_SCALE.toFloat())
        draw(words, canvas)
        return bitmap
    }

    fun pictureFile(words: List<String>): ByteArray {
        val bitmap = picture(words)
        try { return bitmap.encoded(PictureFormat.PNG) } finally { bitmap.recycle() }
    }

    private fun draw(words: List<String>, canvas: Canvas) {
        canvas.drawColor(0xFFFFFFFF.toInt())
        fun paint(size: Float, colour: Int = BLACK, bold: Boolean = false) = glyphPaint(Face.DEFAULT, bold, italic = false, size).apply { ink = colour }
        val width = WIDTH - 2 * MARGIN
        var top = MARGIN
        fun paragraph(text: String, paint: GlyphPaint, gap: Float) {
            val (above, below, between) = paint.lineShape()
            for (line in linesOf(text, paint, width)) {
                canvas.drawText(line, MARGIN, top + above, paint)
                top += above + below + between
            }
            top += gap
        }
        paragraph(appText(Res.string.lock_sheet_title), paint(20f, bold = true), 8f)
        paragraph(appText(Res.string.lock_sheet_about), paint(11f, DARK_GREY), 22f)
        val number = paint(12f, GREY)
        val word = paint(17f, bold = true)
        val rows = (words.size + 1) / 2
        words.forEachIndexed { index, text ->
            val left = MARGIN + if (index < rows) 0f else width / 2
            val line = top + (index % rows) * 34f + 20f
            canvas.drawText("${index + 1}.", left, line, number)
            canvas.drawText(text, left + 26f, line, word)
        }
        top += rows * 34f + 26f
        paragraph(appText(Res.string.lock_sheet_warning), paint(11f, DARK_GREY), 0f)
    }

    /** [text] in lines no wider than [width], broken between words. */
    internal fun linesOf(text: String, paint: GlyphPaint, width: Float): List<String> = text.split('\n').flatMap { part ->
        val lines = mutableListOf<String>()
        var line = ""
        for (word in part.split(' ')) {
            val longer = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && paint.widthOf(longer) > width) { lines += line; line = word } else line = longer
        }
        lines + line
    }
}
