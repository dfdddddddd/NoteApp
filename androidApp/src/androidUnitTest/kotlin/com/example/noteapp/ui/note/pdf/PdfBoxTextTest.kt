package com.example.noteapp.ui.note.pdf

import androidx.test.core.app.ApplicationProvider
import com.example.noteapp.core.doc.PdfPageRef
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.util.Matrix
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class PdfBoxTextTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    /** Three pages: upright, cropped, and one stored lying on its side and shown upright. */
    private fun book(): File {
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("book", ".pdf").also { it.deleteOnExit() }
        PDDocument().use { doc ->
            fun page(box: PDRectangle, matrix: Matrix, text: List<String>, configure: PDPage.() -> Unit = {}) {
                val page = PDPage(box).apply(configure)
                doc.addPage(page)
                PDPageContentStream(doc, page).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 20f)
                    it.setTextMatrix(matrix)
                    for (line in text) { it.showText(line); it.newLineAtOffset(0f, -40f) }
                    it.endText()
                }
            }
            page(PDRectangle(600f, 800f), Matrix.getTranslateInstance(60f, 600f), listOf("The law of gravity", "Second line"))
            page(PDRectangle(100f, 100f, 600f, 800f), Matrix.getTranslateInstance(260f, 500f), listOf("Cropped")) { cropBox = PDRectangle(200f, 200f, 300f, 400f) }
            page(PDRectangle(800f, 600f), Matrix(0f, 1f, -1f, 0f, 200f, 60f), listOf("Turned")) { rotation = 90 }
            doc.save(file)
        }
        return file
    }

    private fun near(expected: Float, actual: Float) = assertEquals(expected, actual, 0.01f)

    @Test
    fun wordsAreWhereTheyAreSeenOnThePage() {
        val file = book()
        PdfBoxText(context) { file }.use { text ->
            val (first, second) = text.linesOf(PdfPageRef("book", 0))
            assertEquals("The law of gravity" to "Second line", first.text.trim() to second.text.trim())
            near(60f / 600f, first.left[0])
            // "The " in 20-point Helvetica is 38.9 points wide.
            near((60f + 38.9f) / 600f, first.left[4])
            assertEquals(first.text.length, first.left.size)
            // It stands on a line 200 points down the page of 800.
            assertTrue(first.top < 0.24f && first.top > 0.22f && first.bottom > 0.25f && first.bottom < 0.27f, "${first.top} ${first.bottom}")
            assertTrue(second.top > first.bottom)

            val cropped = text.linesOf(PdfPageRef("book", 1)).single()
            near(60f / 300f, cropped.left[0])
            assertTrue(cropped.top < 0.25f && cropped.bottom > 0.25f, "${cropped.top} ${cropped.bottom}")
        }
    }

    /** /Rotate 90 turns the page clockwise: what runs up the stored page runs... to the right of the one seen. */
    @Test
    fun aTurnedPageIsReadAsItIsShown() {
        val file = book()
        PdfBoxText(context) { file }.use { text ->
            val line = text.linesOf(PdfPageRef("book", 2)).single()
            assertEquals("Turned", line.text.trim())
            near(60f / 600f, line.left[0])
            assertTrue(line.right.last() > line.left[0])
            assertTrue(line.top < 0.25f && line.bottom > 0.25f, "${line.top} ${line.bottom}")
        }
    }

    @Test
    fun aFileThatCannotBeReadHasNoWords() {
        val junk = File.createTempFile("junk", ".pdf").also { it.deleteOnExit(); it.writeText("not a pdf") }
        val file = book()
        PdfBoxText(context) { if (it == "junk") junk else if (it == "gone") File("/nowhere.pdf") else file }.use { text ->
            assertTrue(text.linesOf(PdfPageRef("junk", 0)).isEmpty())
            assertTrue(text.linesOf(PdfPageRef("gone", 0)).isEmpty())
            assertTrue(text.linesOf(PdfPageRef("book", 7)).isEmpty())
            assertEquals(2, text.linesOf(PdfPageRef("book", 0)).size)
        }
    }
}
