package com.example.noteapp.export

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.MotionEvent
import androidx.compose.ui.graphics.asAndroidBitmap
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addPdfPages
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.PageSelection
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.canvas.TestClock
import com.example.noteapp.ui.note.pdf.PdfPageSource
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What an export decides - which pages, which layers, what is named, what happens when something
 * goes wrong - run against a real note and the screen's own painters. What it cannot run is
 * Android's PDF writer, which is replaced by a fake that records what it was asked to draw.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteExportServiceTest {

    private val red = Color.rgb(200, 40, 40)

    private class Flat(val colour: Int) : PdfPageSource {
        override val pageCount = 1
        override fun size(index: Int) = 595f to 842f
        override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap =
            Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
        override fun close() {}
    }

    /** Records every page it is asked to draw, and draws it into a bitmap so the pixels can be read. */
    private class FakePdf : PdfPagesWriter {
        class Page(val width: Int, val height: Int, val bitmap: Bitmap)
        val pages = mutableListOf<Page>()
        override fun page(widthPoints: Int, heightPoints: Int, draw: (androidx.compose.ui.graphics.Canvas) -> Unit) {
            val image = androidx.compose.ui.graphics.ImageBitmap(widthPoints, heightPoints)
            draw(androidx.compose.ui.graphics.Canvas(image))
            pages += Page(widthPoints, heightPoints, image.asAndroidBitmap())
        }
        override fun finish(): ByteArray = "%PDF-fake ${pages.size}".encodeToByteArray()
    }

    private class Harness(val f: CanvasInputFixture, val service: NoteExportService, val source: ExportSource, val writers: MutableList<FakePdf>, val merges: MutableList<Merge>) {
        class Merge(val marks: ByteArray, val originals: Map<Int, OriginalPage>)
    }

    private fun harness(
        pageCount: Int = 2,
        mergeFails: Boolean = false,
        pdfFile: File? = null,
        configure: CanvasInputFixture.() -> Unit = {},
    ): Harness {
        val f = CanvasInputFixture(pageCount = pageCount, withText = true, openPdf = { Flat(red) })
        f.configure()
        f.rebuildLayout()
        f.syncText()
        val clock = TestClock()
        val sessions = NoteSessions(
            NoteStore(FakeFileSystem(), "/x".toPath(), clock), clock, { ActorId("actorAAAAAAA") },
            CoroutineScope(Dispatchers.Unconfined),
        )
        val staging = java.nio.file.Files.createTempDirectory("export-test").toFile().also { it.deleteOnExit() }
        val exporter = NoteExporter(sessions, FileSystem.SYSTEM, staging.toOkioPath())
        val writers = mutableListOf<FakePdf>()
        val merges = mutableListOf<Harness.Merge>()
        val service = NoteExportService(
            exporter = exporter,
            newPdf = { FakePdf().also { writers += it } },
            merger = OriginalsMerger { marks, originals, output ->
                merges += Harness.Merge(marks, originals)
                if (mergeFails) throw java.io.IOException("cannot read the original")
                output.writeBytes("%PDF-merged".encodeToByteArray())
            },
            settleTimeoutMs = 500,
        )
        val source = ExportSource(
            state = f.note.state,
            title = "Canvas",
            layout = f.layout,
            renderer = PageSheetRenderer({ f.note.state }, f.cache, { f.textController }),
            controller = f.textController,
            ink = f.cache,
            assetFile = { pdfFile },
        )
        return Harness(f, service, source, writers, merges)
    }

    private fun Harness.export(options: ExportOptions) = runBlocking { service.export(source, options) }

    private fun drawStrokeOnFirstPage(f: CanvasInputFixture) {
        f.controller.stylusSeen = true
        val from = f.screenOf(100f, 100f)
        val to = f.screenOf(450f, 400f)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
    }

    private fun assertNear(expected: Int, actual: Int, tolerance: Int = 1) =
        assertTrue(kotlin.math.abs(expected - actual) <= tolerance, "expected about $expected, was $actual")

    private fun decode(file: File): Bitmap = assertNotNull(BitmapFactory.decodeFile(file.path))

    // ---- pictures ------------------------------------------------------------------------

    @Test
    fun aPageIsAPictureAtTheAskedResolutionWithItsInkOnIt() {
        val h = harness()
        drawStrokeOnFirstPage(h.f)
        val outcome = h.export(ExportOptions(ExportFormat.PNG, PageSelection.Only(listOf(0)), dpi = 72))
        val file = outcome.files.single()
        assertEquals("Canvas.png", file.fileName)
        assertEquals("image/png", file.mimeType)
        val bitmap = decode(file.file)
        val a4 = PageSize.of(com.example.noteapp.core.doc.PaperFormat.A4)
        assertNear(a4.widthPoints.toInt(), bitmap.width)
        assertNear(a4.heightPoints.toInt(), bitmap.height)
        assertEquals(Color.WHITE, bitmap.getPixel(5, 5), "the paper")
        var dark = 0
        for (y in 0 until bitmap.height step 2) for (x in 0 until bitmap.width step 2) if (Color.red(bitmap.getPixel(x, y)) < 100) dark++
        assertTrue(dark > 20, "the stroke is not in the picture")
    }

    @Test
    fun aHigherResolutionIsABiggerPictureOfTheSameDrawing() {
        val h = harness(pageCount = 1)
        drawStrokeOnFirstPage(h.f)
        val small = decode(h.export(ExportOptions(ExportFormat.PNG, dpi = 72)).files.single().file)
        val large = decode(h.export(ExportOptions(ExportFormat.PNG, dpi = 144)).files.single().file)
        assertNear(small.width * 2, large.width, 2)
        // The stroke runs from (100, 100) to (450, 400) points: its middle, (275, 250), is dark at
        // either size - at twice the pixels, twice as far along.
        fun darkNear(bitmap: Bitmap, x: Int, y: Int) =
            (-6..6).any { dy -> (-6..6).any { dx -> Color.red(bitmap.getPixel(x + dx, y + dy)) < 100 } }
        assertTrue(darkNear(small, 275, 250), "the stroke is not where it was written at 72 dpi")
        assertTrue(darkNear(large, 550, 500), "the stroke is not where it was written at 144 dpi")
        assertFalse(darkNear(large, 275, 250), "the drawing was not scaled up with the picture")
    }

    @Test
    fun severalPagesAreSeveralNumberedFilesInPageOrder() {
        val h = harness(pageCount = 3)
        val outcome = h.export(ExportOptions(ExportFormat.PNG, dpi = 72))
        assertEquals(listOf("Canvas-1.png", "Canvas-2.png", "Canvas-3.png"), outcome.files.map { it.fileName })
    }

    @Test
    fun chosenPagesOnly() {
        val h = harness(pageCount = 3)
        val outcome = h.export(ExportOptions(ExportFormat.PNG, PageSelection.Only(listOf(1, 2)), dpi = 72))
        assertEquals(listOf("Canvas-2.png", "Canvas-3.png"), outcome.files.map { it.fileName })
    }

    @Test
    fun aPictureWithoutPaperIsTransparentWhereNothingIsDrawn() {
        val h = harness(pageCount = 1)
        drawStrokeOnFirstPage(h.f)
        val bitmap = decode(h.export(ExportOptions(ExportFormat.PNG, includePaper = false, dpi = 72)).files.single().file)
        assertEquals(0, Color.alpha(bitmap.getPixel(5, 5)), "the ground should be transparent")
        var inked = 0
        for (y in 0 until bitmap.height step 2) for (x in 0 until bitmap.width step 2) if (Color.alpha(bitmap.getPixel(x, y)) > 200) inked++
        assertTrue(inked > 20, "the ink should be opaque")
    }

    /**
     * What a viewer that ignores transparency would show: the pixel as stored, which Android's
     * decoder would premultiply away. See [RawPng].
     */
    private fun rawPixel(file: File, x: Int, y: Int): Int = RawPng(file).pixel(x, y)

    @Test
    fun theTransparentPartOfAPictureIsWhiteNotBlackForViewersThatIgnoreTransparency() {
        val h = harness(pageCount = 1)
        drawStrokeOnFirstPage(h.f)
        val file = h.export(ExportOptions(ExportFormat.PNG, includePaper = false, dpi = 72)).files.single().file
        val corner = rawPixel(file, 5, 5)
        assertEquals(0, corner ushr 24, "the ground should still be transparent")
        assertEquals(0xFFFFFF, corner and 0xFFFFFF, "a viewer that drops transparency shows black here")
    }

    @Test
    fun inkKeepsItsOwnColourInATransparentPicture() {
        val h = harness(pageCount = 1)
        drawStrokeOnFirstPage(h.f)
        val file = h.export(ExportOptions(ExportFormat.PNG, includePaper = false, dpi = 72)).files.single().file
        val image = RawPng(file)
        var opaqueInk = 0
        for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
            val p = image.pixel(x, y)
            if ((p ushr 24) > 240) {
                assertTrue((p and 0xFF) < 100, "ink should stay dark, was ${Integer.toHexString(p)}")
                opaqueInk++
            }
        }
        assertTrue(opaqueInk > 20)
    }

    @Test
    fun aJpegIsFlattenedOntoWhiteEvenWithoutPaper() {
        val h = harness(pageCount = 1)
        val file = h.export(ExportOptions(ExportFormat.JPEG, includePaper = false, dpi = 72)).files.single()
        assertEquals("Canvas.jpg", file.fileName)
        assertEquals("image/jpeg", file.mimeType)
        val corner = decode(file.file).getPixel(5, 5)
        assertTrue(Color.red(corner) > 240 && Color.green(corner) > 240 && Color.blue(corner) > 240, "not white: $corner")
    }

    @Test
    fun anAbsurdResolutionIsReducedAndTheWarningSaysSo() {
        val h = harness(pageCount = 1)
        val outcome = h.export(ExportOptions(ExportFormat.PNG, dpi = 4_000))
        assertTrue(outcome.warnings.any { "smaller" in it }, outcome.warnings.toString())
        assertTrue(decode(outcome.files.single().file).width <= 16_384)
    }

    @Test
    fun aPictureOnThePageIsInTheExportNotAPlaceholderForIt() {
        val png = java.io.ByteArrayOutputStream().also {
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(red) }.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val h = harness(pageCount = 1, configure = {
            note.document.addImage(pageIds.first(), note.writeAsset(png, "png"), RectPt(100f, 100f, 300f, 300f))
        })
        val bitmap = decode(h.export(ExportOptions(ExportFormat.PNG, dpi = 72)).files.single().file)
        assertEquals(red, bitmap.getPixel(200, 200), "the picture had not loaded when the page was drawn")
    }

    // ---- text and word -------------------------------------------------------------------

    private fun CanvasInputFixture.typeAWord(text: String) {
        val box = note.document.addTextBox(pageIds.first(), RectPt(40f, 40f, 500f, 200f))
        note.document.setParagraph(note.state.paragraphIdsOf(box).single(), RichParagraph.of(text))
    }

    @Test
    fun typedTextIsAFile() {
        val h = harness(configure = { typeAWord("Hello there") })
        val file = h.export(ExportOptions(ExportFormat.TXT)).files.single()
        assertEquals("Canvas.txt", file.fileName)
        assertEquals("Canvas\n\nHello there\n", file.file.readText())
    }

    @Test
    fun aNoteWithNoTypedTextSaysSoInsteadOfWritingAnEmptyFile() {
        val h = harness()
        val outcome = h.export(ExportOptions(ExportFormat.TXT))
        assertTrue(outcome.files.isEmpty())
        assertTrue("no typed text" in outcome.nothingToExport!!.lowercase())
    }

    @Test
    fun handwritingNextToTextIsMentionedBecauseItIsNotInTheFile() {
        val h = harness(configure = { typeAWord("Hi") })
        drawStrokeOnFirstPage(h.f)
        assertTrue(h.export(ExportOptions(ExportFormat.TXT)).warnings.any { "Handwriting" in it })
    }

    @Test
    fun aWordDocumentIsAZipWithTheInkAsAPicture() {
        val h = harness(configure = { typeAWord("Hello there") })
        drawStrokeOnFirstPage(h.f)
        val file = h.export(ExportOptions(ExportFormat.DOCX)).files.single()
        assertEquals("Canvas.docx", file.fileName)
        val bytes = file.file.readBytes()
        assertEquals('P'.code.toByte() to 'K'.code.toByte(), bytes[0] to bytes[1])
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue("word/document.xml" in text)
        assertTrue("word/media/image1.png" in text, "the drawing should be a picture in the file")
        assertTrue("Hello there" in text)
    }

    /** A long imported PDF does not fit in memory all at once, so it is loaded page by page. */
    @Test
    fun aLongPdfIsExportedAsPicturesWithEveryPageThere() {
        val h = harness(pageCount = 1) {
            val asset = note.writeAsset("%PDF-1.7 x".encodeToByteArray(), "pdf")
            note.document.addPdfPages(asset, List(9) { pdfPageSize(595f, 842f) })
        }
        val outcome = h.export(ExportOptions(ExportFormat.JPEG, dpi = 120))
        assertEquals(emptyList(), outcome.warnings)
        val pictures = outcome.files.drop(1).map { decode(it.file) }
        assertEquals(9, pictures.size)
        for ((i, picture) in pictures.withIndex()) {
            assertNear(200, Color.red(picture.getPixel(400, 600)), 8)
            assertNear(40, Color.green(picture.getPixel(400, 600)), 8)
            assertTrue(picture.width > 900, "page $i")
        }
    }

    // ---- pdf -----------------------------------------------------------------------------

    @Test
    fun aPdfHasOnePagePerNotePageAtItsSize() {
        val h = harness(pageCount = 3)
        val outcome = h.export(ExportOptions(ExportFormat.PDF))
        assertEquals("Canvas.pdf", outcome.files.single().fileName)
        val writer = h.writers.single()
        assertEquals(3, writer.pages.size)
        assertTrue(writer.pages.all { it.width == 595 && it.height == 842 }, writer.pages.map { it.width to it.height }.toString())
        assertEquals("%PDF-fake 3", outcome.files.single().file.readText())
        assertTrue(h.merges.isEmpty(), "no original to merge")
    }

    @Test
    fun aPdfPageHasItsPaperAndItsInk() {
        val h = harness(pageCount = 1)
        drawStrokeOnFirstPage(h.f)
        h.export(ExportOptions(ExportFormat.PDF))
        val page = h.writers.single().pages.single().bitmap
        assertEquals(Color.WHITE, page.getPixel(5, 5))
        var dark = 0
        for (y in 0 until page.height step 2) for (x in 0 until page.width step 2) if (Color.red(page.getPixel(x, y)) < 100) dark++
        assertTrue(dark > 20)
    }

    private fun withPdf(): Pair<File, CanvasInputFixture.() -> Unit> {
        val file = File.createTempFile("original", ".pdf").also { it.deleteOnExit(); it.writeText("%PDF-1.7 x") }
        return file to {
            val asset = note.writeAsset("%PDF-1.7 x".encodeToByteArray(), "pdf")
            note.document.addPdfPages(asset, listOf(pdfPageSize(595f, 842f)))
        }
    }

    /** Has the PDF page been rendered and held, so a draw that wrongly included it would show it? */
    private fun CanvasInputFixture.preloadPdfPage() = runBlocking {
        val ref = note.state.pdfPageOf(pageIds.last())!!
        repeat(100) {
            textController!!.pdf.bitmapFor(ref, 595f, 842f, 2f)
            if (textController!!.pdf.isReadyAt(ref, 595f, 842f, 2f)) return@runBlocking
            kotlinx.coroutines.delay(20)
        }
        error("the PDF page never rendered, so the test would prove nothing")
    }

    @Test
    fun anAnnotatedPdfPageIsMarksOnlyAndIsLaidOverTheOriginal() {
        val (file, add) = withPdf()
        val h = harness(pageCount = 1, pdfFile = file, configure = add)
        h.f.preloadPdfPage()
        drawStrokeOnFirstPage(h.f)
        val outcome = h.export(ExportOptions(ExportFormat.PDF))

        val merge = h.merges.single()
        // Page 1 of the note is the plain one; the PDF page is the second.
        assertEquals(setOf(1), merge.originals.keys)
        assertEquals(file, merge.originals.getValue(1).file)
        assertEquals(0, merge.originals.getValue(1).pageIndex)
        // The marks page is drawn WITHOUT the PDF beneath it: its pixels are not the PDF's red.
        val marks = h.writers.single().pages[1].bitmap
        assertEquals(0, Color.alpha(marks.getPixel(300, 600)), "the original was drawn into the marks, so it would be there twice")
        assertEquals("%PDF-merged", outcome.files.single().file.readText())
        assertTrue(outcome.warnings.isEmpty(), outcome.warnings.toString())
    }

    /** The merger adds the original between the spaces, so there the marks page must stay see-through. */
    @Test
    fun aWidenedPdfPageHasPaperOnlyAtItsSides() {
        val (file, add) = withPdf()
        val h = harness(pageCount = 1, pdfFile = file, configure = add)
        h.f.preloadPdfPage()
        val page = h.f.pageIds.last()
        val layout = CanvasLayout.of(
            CanvasMode.PAGED,
            h.f.pageIds.map { PageDescriptor(it, if (it == page) pdfPageSize(600f, 842f).copy(spaceLeftPoints = 150f, spaceRightPoints = 300f) else pdfPageSize(600f, 842f), BackgroundSpec.BLANK) },
        )
        val source = ExportSource(h.source.state, h.source.title, layout, h.source.renderer, h.source.controller, h.source.ink, h.source.assetFile)
        runBlocking { h.service.export(source, ExportOptions(ExportFormat.PDF)) }
        val original = h.merges.single().originals.getValue(1)
        assertEquals(0.25f to 0.5f, original.spaceLeft to original.spaceRight)
        val marks = h.writers.single().pages[1].bitmap
        assertEquals(1050, marks.width)
        assertEquals(listOf(255, 0, 0, 255), listOf(75, 160, 740, 900).map { Color.alpha(marks.getPixel(it, 600)) })
    }

    @Test
    fun whenTheOriginalCannotBeReusedThePdfIsDrawnAsAPictureAndSaysSo() {
        val (file, add) = withPdf()
        val h = harness(pageCount = 1, pdfFile = file, mergeFails = true, configure = add)
        val outcome = h.export(ExportOptions(ExportFormat.PDF))

        assertEquals(1, h.merges.size)
        assertEquals(2, h.writers.size, "the document is drawn again, this time with the PDF in it")
        val second = h.writers[1].pages[1].bitmap
        assertEquals(red, second.getPixel(300, 600), "the PDF should be drawn as a picture in the fallback")
        assertTrue(outcome.warnings.any { "could not be reused" in it }, outcome.warnings.toString())
        assertEquals("%PDF-fake 2", outcome.files.single().file.readText())
    }

    @Test
    fun aPdfWhoseFileIsGoneFallsBackWithoutTryingToMerge() {
        val (_, add) = withPdf()
        val h = harness(pageCount = 1, pdfFile = null, configure = add)
        val outcome = h.export(ExportOptions(ExportFormat.PDF))
        assertTrue(h.merges.isEmpty())
        assertEquals("%PDF-fake 2", outcome.files.single().file.readText())
    }

    @Test
    fun nothingToExportIsSaidNotFaked() {
        val h = harness(pageCount = 2)
        val outcome = h.export(ExportOptions(ExportFormat.PDF, PageSelection.Only(listOf(9))))
        assertTrue(outcome.files.isEmpty())
        assertNotNull(outcome.nothingToExport)
        assertNull(h.writers.firstOrNull()?.pages?.firstOrNull())
    }
}
