package com.example.noteapp.ui.note.pdf

import android.content.Context
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.export.PdfOriginalMerger
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File

/**
 * [PdfTextSource] by PdfBox, since Android's own renderer gives a picture of a page and not its words.
 *
 * One file is kept open at a time, through scratch files and not in memory: pages are asked for in the
 * note's order, and a note is seldom made of more than one or two.
 */
class PdfBoxText(private val context: Context, private val fileOf: (String) -> File) : PdfTextSource {
    private var asset: String? = null
    private var document: PDDocument? = null

    override fun linesOf(ref: PdfPageRef): List<PdfTextLine> = runCatching {
        if (asset != ref.asset) {
            close()
            asset = ref.asset
            PDFBoxResourceLoader.init(context.applicationContext)
            document = PDDocument.load(fileOf(ref.asset), MemoryUsageSetting.setupTempFileOnly())
        }
        val opened = document ?: return@runCatching emptyList()
        if (ref.index !in 0 until opened.numberOfPages) return@runCatching emptyList()
        val geometry = PdfOriginalMerger.geometryOf(opened.getPage(ref.index))
        Lines(geometry.visibleWidth, geometry.visibleHeight).apply {
            startPage = ref.index + 1
            endPage = ref.index + 1
            sortByPosition = true
            getText(opened)
        }.found
    }.getOrDefault(emptyList())

    override fun close() {
        runCatching { document?.close() }
        document = null
        asset = null
    }

    private class Lines(private val width: Float, private val height: Float) : PDFTextStripper() {
        val found = ArrayList<PdfTextLine>()
        private val text = StringBuilder()
        private val left = ArrayList<Float>()
        private val right = ArrayList<Float>()
        private var top = Float.MAX_VALUE
        private var bottom = 0f

        override fun writeString(word: String, positions: List<TextPosition>) {
            for (at in positions) {
                val characters = at.unicode ?: continue
                // The font's size and not the glyph's height, or a mark over "one" would be lower than one over "all".
                val size = maxOf(at.fontSizeInPt, at.height)
                top = minOf(top, at.y - size * ABOVE)
                bottom = maxOf(bottom, at.y + size * BELOW)
                for ((i, c) in characters.withIndex()) {
                    text.append(c)
                    left += at.x + at.width * i / characters.length
                    right += at.x + at.width * (i + 1) / characters.length
                }
            }
        }

        override fun writeWordSeparator() {
            if (text.isEmpty()) return
            text.append(' ')
            left += right.last()
            right += right.last()
        }

        override fun writeLineSeparator() = finishLine()

        override fun writePageEnd() = finishLine()

        private fun finishLine() {
            if (text.isNotBlank()) {
                found += PdfTextLine(
                    text.toString(),
                    FloatArray(left.size) { left[it] / width },
                    FloatArray(right.size) { right[it] / width },
                    top / height,
                    bottom / height,
                )
            }
            text.clear()
            left.clear()
            right.clear()
            top = Float.MAX_VALUE
            bottom = 0f
        }
    }

    private companion object {
        /** A line's letters reach about this far over and under the line they stand on, in font sizes. */
        const val ABOVE = 0.8f
        const val BELOW = 0.25f
    }
}

actual fun pdfTextSource(fileOf: (String) -> File): PdfTextSource = PdfBoxText(com.example.noteapp.language.AppText.context, fileOf)
