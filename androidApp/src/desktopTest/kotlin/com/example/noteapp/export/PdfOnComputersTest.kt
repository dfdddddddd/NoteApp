package com.example.noteapp.export

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.readRow
import com.example.noteapp.graphics.toBufferedImage
import com.example.noteapp.graphics.toPicture
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.ui.note.pdf.openPdf
import com.example.noteapp.ui.note.pdf.pdfTextSource
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts

class PdfOnComputersTest {
    private val folder: File = Files.createTempDirectory("pdf").toFile()

    private fun square(canvas: Canvas, left: Float, top: Float) = canvas.drawRect(Rect(left, top, left + 20f, top + 20f), Paint().apply { color = Color.Red })

    private fun Bitmap.at(x: Int, y: Int): Int = IntArray(widthPx).also { readRow(y, it) }[x]
    private fun isRed(colour: Int) = (colour shr 16 and 0xFF) > 200 && (colour shr 8 and 0xFF) < 60

    /** A book of one page, 200 by 100 points, turned as [rotation] says, with a word on it. */
    private fun book(rotation: Int = 0) = File(folder, "book$rotation.pdf").also { file ->
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(200f, 100f)).apply { this.rotation = rotation }
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.beginText(); it.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 12f)
                it.newLineAtOffset(20f, 70f); it.showText("Hello physics"); it.endText()
            }
            document.save(file)
        }
    }

    @Test
    fun whatIsDrawnOnAPageIsSeenWhenItIsOpened() {
        val writer = pdfPagesWriter()
        writer.page(200, 100) { square(it, 10f, 60f) }
        writer.page(100, 300) { square(it, 70f, 10f) }
        val file = File(folder, "made.pdf").apply { writeBytes(writer.finish()) }
        openPdf(file).use { pdf ->
            assertEquals(2, pdf.pageCount)
            assertEquals(listOf(200f to 100f, 100f to 300f), (0..1).map(pdf::size))
            val first = assertNotNull(pdf.render(0, 400, 200))
            assertTrue(isRed(first.at(40, 140)))
            assertEquals(-1, first.at(100, 140), "paper is white")
            assertTrue(isRed(assertNotNull(pdf.render(1, 100, 300)).at(80, 20)))
            assertNull(pdf.render(2, 10, 10))
        }
    }

    @Test
    fun theWordsOfAPageAreFoundWhereTheyAre() {
        val file = book()
        pdfTextSource { file }.use { source ->
            val line = source.linesOf(PdfPageRef("a", 0)).single()
            assertEquals("Hello physics", line.text.trim())
            assertTrue(abs(line.left[0] - 0.1f) < 0.02f && line.right[4] < 0.3f)
            assertTrue(line.top in 0.1f..0.3f && line.bottom in 0.28f..0.4f, "${line.top} ${line.bottom}")
            assertEquals(emptyList(), source.linesOf(PdfPageRef("a", 5)))
        }
    }

    /** Writing on a PDF and exporting it: the marks lie where they were drawn, and its words are still words. */
    @Test
    fun marksLieOnTheOriginal() {
        for (rotation in listOf(0, 90, 270)) {
            val book = book(rotation)
            val (width, height) = openPdf(book).use { it.size(0) }
            assertEquals(if (rotation == 0) 200f to 100f else 100f to 200f, width to height)
            val writer = pdfPagesWriter()
            writer.page(width.toInt(), height.toInt()) { square(it, 5f, height - 30f) }
            val out = File(folder, "out$rotation.pdf")
            PdfOriginalMerger.merge(writer.finish(), mapOf(0 to OriginalPage(book, 0)), out)
            openPdf(out).use { pdf ->
                assertEquals(width to height, pdf.size(0), "turned by $rotation")
                assertTrue(isRed(assertNotNull(pdf.render(0, width.toInt(), height.toInt())).at(15, height.toInt() - 20)), "turned by $rotation")
            }
            pdfTextSource { out }.use { assertTrue("Hello" in it.linesOf(PdfPageRef("a", 0)).joinToString { line -> line.text }, "turned by $rotation") }
        }
    }

    @Test
    fun aPictureOfJavaKeepsItsColours() {
        val image = BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB)
        val colours = listOf(0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0x80102030, 0xFFFFFFFF, 0xFF000000).map { it.toInt() }
        for ((i, colour) in colours.withIndex()) image.setRGB(i % 3, i / 3, colour)
        val back = image.toPicture().toBufferedImage()
        assertEquals(colours, (0 until 6).map { back.getRGB(it % 3, it / 3) })
    }
}
