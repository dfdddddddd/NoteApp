package com.example.noteapp.export

import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Laying marks over the original pages of a PDF, checked on real PDFs: the original's text must
 * still be text afterwards, which is the whole reason this is not a picture of the page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class PdfOriginalMergerTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val directory = File("build/export-samples").apply { mkdirs() }

    @Before
    fun fontsForTheTestFiles() = PDFBoxResourceLoader.init(context)

    private fun source(): File {
        val file = File(directory, "original.pdf")
        PDDocument().use { doc ->
            fun page(box: PDRectangle, label: String, configure: PDPage.() -> Unit = {}) {
                val page = PDPage(box).apply(configure)
                doc.addPage(page)
                PDPageContentStream(doc, page).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 24f)
                    it.newLineAtOffset(box.lowerLeftX + 50f, box.lowerLeftY + box.height - 100f)
                    it.showText(label)
                    it.endText()
                }
            }
            page(PDRectangle.A4, "ORIGINAL ONE")
            page(PDRectangle.A4, "ORIGINAL TWO ROTATED") { rotation = 90 }
            page(PDRectangle(100f, 100f, 300f, 400f), "ORIGINAL THREE") { cropBox = PDRectangle(120f, 120f, 200f, 300f) }
            doc.save(file)
        }
        return file
    }

    /** A marks document: one page per note page, a red box and a word, as the app would draw them. */
    private fun marks(sizes: List<Pair<Float, Float>>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        PDDocument().use { doc ->
            for ((i, size) in sizes.withIndex()) {
                val page = PDPage(PDRectangle(size.first, size.second))
                doc.addPage(page)
                PDPageContentStream(doc, page).use {
                    it.setNonStrokingColor(200, 0, 0)
                    it.addRect(30f, size.second - 160f, size.first - 60f, 40f)
                    it.stroke()
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA_BOLD, 18f)
                    it.newLineAtOffset(40f, size.second - 150f)
                    it.showText("MARK ${i + 1}")
                    it.endText()
                }
            }
            doc.save(out)
        }
        return out.toByteArray()
    }

    @Test
    fun theOriginalStaysTextWithTheMarksOverIt() {
        val original = source()
        val output = File(directory, "merged.pdf")
        PdfOriginalMerger.merge(
            context,
            marks(listOf(595f to 842f, 842f to 595f, 200f to 180f, 300f to 300f)),
            mapOf(0 to OriginalPage(original, 0), 1 to OriginalPage(original, 1), 2 to OriginalPage(original, 2)),
            output,
        )
        assertTrue(output.length() > 1_000)
        PDDocument.load(output).use { merged ->
            assertEquals(4, merged.numberOfPages)
            // Page sizes: the originals' visible sizes, then the unmapped marks page as it was.
            assertEquals(595.28f, merged.getPage(0).mediaBox.width, 0.1f)
            assertEquals(842f, merged.getPage(1).mediaBox.width, 0.5f, "a rotated page is as wide as it is seen")
            assertEquals(200f, merged.getPage(2).mediaBox.width, 0.5f, "a cropped page is its crop")
            assertEquals(300f, merged.getPage(3).mediaBox.width, 0.1f)
        }
    }

    @Test
    fun aWidenedPageKeepsTheOriginalsSizeAndHasTheSpaceBesideIt() {
        val original = source()
        val output = File(directory, "merged-wide.pdf")
        PdfOriginalMerger.merge(
            context, marks(listOf(1190f to 842f)),
            mapOf(0 to OriginalPage(original, 0, spaceLeft = 0.25f, spaceRight = 0.75f)), output,
        )
        PDDocument.load(output).use { merged ->
            assertEquals(2 * 595.28f, merged.getPage(0).mediaBox.width, 0.2f)
            assertEquals(841.89f, merged.getPage(0).mediaBox.height, 0.2f)
            var at = -1f
            object : com.tom_roush.pdfbox.text.PDFTextStripper() {
                override fun writeString(text: String, positions: List<com.tom_roush.pdfbox.text.TextPosition>) {
                    if ("ORIGINAL ONE" in text) at = positions[text.indexOf("ORIGINAL ONE")].xDirAdj
                }
            }.getText(merged)
            assertEquals(595.28f / 4 + 50f, at, 0.5f, "the original is not beside the space on its left")
        }
    }

    @Test
    fun aPageNotInTheMapIsTheMarksPageAlone() {
        val output = File(directory, "marks-only.pdf")
        PdfOriginalMerger.merge(context, marks(listOf(300f to 300f)), emptyMap(), output)
        PDDocument.load(output).use { assertEquals(1, it.numberOfPages) }
    }

    @Test
    fun anOriginalPageThatIsNotThereLeavesTheMarksPage() {
        val original = source()
        val output = File(directory, "missing-page.pdf")
        PdfOriginalMerger.merge(context, marks(listOf(300f to 300f)), mapOf(0 to OriginalPage(original, 99)), output)
        PDDocument.load(output).use { assertEquals(300f, it.getPage(0).mediaBox.width, 0.1f) }
    }

    @Test
    fun aMissingFileFailsLoudlySoTheCallerCanFallBack() {
        val output = File(directory, "never.pdf")
        val failed = runCatching {
            PdfOriginalMerger.merge(context, marks(listOf(300f to 300f)), mapOf(0 to OriginalPage(File("/nonexistent.pdf"), 0)), output)
        }.isFailure
        assertTrue(failed)
    }

    // ---- the geometry, which the rendered pages above were checked against -----------------

    private fun geometry(box: PDRectangle, crop: PDRectangle? = null, turn: Int = 0): PdfOriginalMerger.Geometry {
        val page = PDPage(box)
        crop?.let { page.cropBox = it }
        page.rotation = turn
        return PdfOriginalMerger.geometryOf(page)
    }

    /** Where the form-space point (x, y), measured from the crop box's lower left, is seen. */
    private fun PdfOriginalMerger.Geometry.seen(x: Float, y: Float): Pair<Float, Float> {
        val m = turnMatrix()
        return (m.getValue(0, 0) * x + m.getValue(1, 0) * y + m.getValue(2, 0)) to
            (m.getValue(0, 1) * x + m.getValue(1, 1) * y + m.getValue(2, 1))
    }

    @Test
    fun anUnturnedPageIsTheCropBoxAsItIs() {
        val g = geometry(PDRectangle(0f, 0f, 300f, 400f))
        assertEquals(300f to 400f, g.visibleWidth to g.visibleHeight)
        assertEquals(10f to 20f, g.seen(10f, 20f))
    }

    @Test
    fun aQuarterTurnTakesTheLeftEdgeToTheTopAndSwapsTheSize() {
        val g = geometry(PDRectangle(0f, 0f, 300f, 400f), turn = 90)
        assertEquals(400f to 300f, g.visibleWidth to g.visibleHeight)
        // Lower left of the page goes to the upper left of the turned one, upper left to upper right.
        assertEquals(0f to 300f, g.seen(0f, 0f))
        assertEquals(400f to 300f, g.seen(0f, 400f))
        assertEquals(0f to 0f, g.seen(300f, 0f))
    }

    @Test
    fun aHalfTurnAndThreeQuartersAreTheOtherTwoRotations() {
        val half = geometry(PDRectangle(0f, 0f, 300f, 400f), turn = 180)
        assertEquals(300f to 400f, half.visibleWidth to half.visibleHeight)
        assertEquals(300f to 400f, half.seen(0f, 0f))
        val three = geometry(PDRectangle(0f, 0f, 300f, 400f), turn = 270)
        assertEquals(400f to 300f, three.visibleWidth to three.visibleHeight)
        assertEquals(400f to 0f, three.seen(0f, 0f))
        assertEquals(0f to 300f, three.seen(300f, 400f))
    }

    @Test
    fun aTurnOutsideTheUsualRangeIsFoldedIn() {
        assertEquals(400f, geometry(PDRectangle(0f, 0f, 300f, 400f), turn = 450).visibleWidth)
        assertEquals(400f, geometry(PDRectangle(0f, 0f, 300f, 400f), turn = -90).visibleWidth)
    }

    @Test
    fun aTurnThatIsNotAQuarterIsTreatedAsNone() {
        // A malformed file; better upright than a page drawn at a skew.
        assertEquals(300f, geometry(PDRectangle(0f, 0f, 300f, 400f), turn = 45).visibleWidth)
    }

    @Test
    fun theCropBoxIsMeasuredFromTheMediaBoxBecauseThatIsWhereTheImportedFormStarts() {
        val g = geometry(PDRectangle(100f, 100f, 300f, 400f), crop = PDRectangle(120f, 130f, 200f, 300f))
        assertEquals(20f, g.cropOffsetX)
        assertEquals(30f, g.cropOffsetY)
        assertEquals(200f to 300f, g.visibleWidth to g.visibleHeight)
    }
}
