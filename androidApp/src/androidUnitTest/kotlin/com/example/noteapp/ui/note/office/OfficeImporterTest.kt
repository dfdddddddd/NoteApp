package com.example.noteapp.ui.note.office

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.cellIdsOf
import com.example.noteapp.core.doc.pageCount
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.placedPdfsOn
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.doc.tablesOn
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.export.XlsxWriter
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.office.NoTable
import com.example.noteapp.core.office.OfficeProblem
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.export.PdfPagesWriter
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.pdf.PdfImporter
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class OfficeImporterTest {
    private val store = NoteStore(FakeFileSystem().apply { allowDeletingOpenFiles = true }, "/library".toPath(), Clock { 1_700_000_000_000 }, random = kotlin.random.Random(2))
    private val note = store.create(NoteId("note000000000001"), ActorId("actorAAAAAAA"), "n")
    private val drawn = ArrayList<Bitmap>()
    private val a4 = ImportRoom.Pages(PageSize.DEFAULT)

    private val writer = object : PdfPagesWriter {
        override fun page(widthPoints: Int, heightPoints: Int, draw: (androidx.compose.ui.graphics.Canvas) -> Unit) {
            val image = androidx.compose.ui.graphics.ImageBitmap(widthPoints, heightPoints)
            draw(androidx.compose.ui.graphics.Canvas(image))
            drawn += image.asAndroidBitmap()
        }
        override fun finish(): ByteArray = "%PDF-made".encodeToByteArray()
    }
    private val importer = OfficeImporter(note, JavaDeflate, newPdf = { writer }, pdf = PdfImporter(note, inspect = { drawn.map { it.width.toFloat() to it.height.toFloat() } }))

    private fun sheet(rows: Int, columns: Int, text: (Int, Int) -> String = { r, c -> "$r.$c" }) = XlsxWriter.write(List(rows) { r -> List(columns) { c -> text(r, c) } }, "Data")
    private fun ready(bytes: ByteArray, room: ImportRoom = a4) = assertIs<OfficeImportResult.Ready>(importer.prepareSheets(bytes, room))
    private fun textAt(table: com.example.noteapp.core.common.ObjectId, row: Int, column: Int) = note.state.richParagraphsOf(note.state.cellAt(table, row, column)!!).joinToString("\n") { it.text }

    @Test
    fun aSheetBecomesATableOnAPageOfItsOwnThatCanBeTypedInto() {
        val done = importer.commit(ready(sheet(3, 2)))

        assertEquals(OfficeImportResult.Done(tables = 1, pages = 0), done)
        assertEquals(2, note.state.pageCount())
        val page = note.state.pages().last()
        assertEquals(PageSize.DEFAULT.widthPoints, note.state.pageSize(page).widthPoints)
        val table = note.state.tablesOn(page).single()
        assertEquals(3 to 2, note.state.tableSpecOf(table).let { it.rowCount to it.columnCount })
        assertEquals(6, note.state.cellIdsOf(table).size)
        assertEquals("2.1", textAt(table, 2, 1))
        assertTrue(drawn.isEmpty())
        // One undo takes all of it away again.
        note.document.undo()
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun aWideSheetTurnsThePaperAndALargerOneGetsALargerPage() {
        fun pageOf(rows: Int, columns: Int): PageSize {
            importer.commit(ready(sheet(rows, columns)))
            return note.state.pageSize(note.state.pages().last())
        }
        assertEquals(PageSize.DEFAULT.heightPoints, pageOf(3, 14).widthPoints)
        val large = pageOf(60, 10)
        assertTrue(large.heightPoints > PageSize.DEFAULT.heightPoints, "$large")
        val table = note.state.tablesOn(note.state.pages().last()).single()
        assertTrue(note.state.transformOfObject(table).bounds.bottom <= large.heightPoints)
    }

    @Test
    fun aSheetWithTooManyCellsComesAsPagesAndSaysWhy() {
        val done = importer.commit(ready(sheet(200, 6)))

        assertEquals(listOf("Data" to NoTable.TooManyCells(1200)), done.noTables)
        assertEquals(0, done.tables)
        assertEquals(drawn.size, done.pages)
        assertTrue(done.pages in 3..8, "${done.pages} pages")
        val pages = note.state.pages().drop(1)
        assertEquals((0 until done.pages).toList(), pages.map { note.state.pdfPageOf(it)!!.index })
        assertTrue(note.assetExists(note.state.pdfPageOf(pages[0])!!.asset))
        // Something is written on every page, and in the margin nothing.
        for (page in drawn) {
            assertTrue((0 until page.height).any { y -> (40 until 80).any { x -> page.getPixel(x, y).let { Color.alpha(it) > 128 && Color.red(it) < 90 } } })
            assertTrue((0 until page.height).all { page.getPixel(20, it) == 0 })
        }
    }

    @Test
    fun aSheetThatIsTooTallForAnyPageComesAsPages() {
        assertEquals(listOf("Data" to NoTable.TooLargeForAPage), ready(sheet(300, 1)).done.noTables)
    }

    @Test
    fun onAnEndlessPageATableGoesBelowWhatIsThereAndIsMadeToFit() {
        val room = ImportRoom.Scroll(400f, sideways = false)
        importer.commitOnScroll(ready(sheet(4, 9), room), note.state.pages().single(), room, RectPt(0f, 0f, 100f, 300f))

        assertEquals(1, note.state.pageCount())
        val place = note.state.transformOfObject(note.state.tablesOn(note.state.pages().single()).single())
        assertEquals(324f, place.y)
        assertTrue(place.width <= 400f - 72f + 0.1f, "${place.width}")
        // Too narrow even at half its size.
        assertEquals(NoTable.TooSmallToRead, ready(sheet(4, 20), room).done.noTables.single().second)
    }

    @Test
    fun whatIsDrawnForAnEndlessPageLiesOneBelowTheOther() {
        val room = ImportRoom.Scroll(595f, sideways = false)
        val page = note.state.pages().single()
        importer.commitOnScroll(ready(sheet(200, 6), room), page, room, null)

        val placed = note.state.placedPdfsOn(page)
        assertEquals(drawn.size, placed.size)
        assertTrue(placed.zipWithNext().all { (a, b) -> b.transform.y >= a.transform.y + a.transform.height })
    }

    @Test
    fun onACanvasItGoesWhereThePlacesAre() {
        val page = note.state.pages().single()
        importer.commitOnCanvas(ready(sheet(2, 2), ImportRoom.Canvas), page) { sizes -> sizes.map { (w, h) -> Transform(700f, 80f, w, h) } }
        assertEquals(700f to 80f, note.state.transformOfObject(note.state.tablesOn(page).single()).let { it.x to it.y })
    }

    @Test
    fun whatCannotBeReadLeavesTheNoteAsItWas() {
        assertEquals(OfficeImportResult.Refused(OfficeProblem.NOT_THIS_KIND), importer.prepareSheets("%PDF-1.7".encodeToByteArray(), a4))
        assertEquals(OfficeImportResult.Empty, importer.prepareSheets(sheet(2, 2) { _, _ -> "" }, a4))
        assertEquals(1, note.state.pageCount())
        assertEquals(0, note.collectGarbage())
    }

    @Test
    fun theEditorImportsInEveryKindOfNote() {
        val library = LibraryFixture()
        val editor = library.editor(library.note(1, "Numbers"))
        fun waitFor(condition: () -> Boolean) {
            val until = System.currentTimeMillis() + 20_000
            while (!condition()) { check(System.currentTimeMillis() < until) { "waited too long" }; library.idle(); Thread.sleep(5) }
        }
        fun bringIn(): OfficeImportResult {
            var result: OfficeImportResult? = null
            MainScope().launch { result = editor.importSheets(sheet(3, 3)) }
            waitFor { result != null }
            return result!!
        }
        waitFor { editor.state.value.pages.isNotEmpty() }
        assertEquals(OfficeImportResult.Done(1, 0), bringIn())
        assertEquals(2, editor.state.value.pages.size)
        for (mode in listOf(CanvasMode.INFINITE_SCROLL, CanvasMode.INFINITE_CANVAS)) {
            editor.setCanvasMode(mode)
            assertEquals(OfficeImportResult.Done(1, 0), bringIn(), "$mode")
        }
    }

    /** This happens on the thread that draws. Generous: this is a shared computer. */
    @Test
    fun theLargestTableIsPutInQuickly() {
        val ready = ready(sheet(100, 10))
        val before = System.nanoTime()
        importer.commit(ready)
        val put = (System.nanoTime() - before) / 1_000_000
        assertTrue(put < 3_000, "$put ms")
    }

    private fun slides(count: Int): ByteArray {
        val office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        fun relations(all: List<Triple<String, String, String>>) = "<Relationships>" + all.joinToString("") { (id, type, target) -> """<Relationship Id="$id" Type="$office/$type" Target="$target"/>""" } + "</Relationships>"
        val red = """<p:sp><p:spPr><a:xfrm><a:off x="1270000" y="1270000"/><a:ext cx="1270000" cy="1270000"/></a:xfrm><a:solidFill><a:srgbClr val="FF0000"/></a:solidFill></p:spPr></p:sp>"""
        return java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                fun put(name: String, text: String) { zip.putNextEntry(java.util.zip.ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
                put("_rels/.rels", relations(listOf(Triple("r", "officeDocument", "ppt/presentation.xml"))))
                put("ppt/presentation.xml", """<p:presentation xmlns:r="$office"><p:sldIdLst>${List(count) { """<p:sldId r:id="s$it"/>""" }.joinToString("")}</p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/></p:presentation>""")
                put("ppt/_rels/presentation.xml.rels", relations(List(count) { Triple("s$it", "slide", "slides/$it.xml") }))
                for (i in 0 until count) put("ppt/slides/$i.xml", "<p:sld><p:cSld><p:spTree>$red</p:spTree></p:cSld></p:sld>")
            }
        }.toByteArray()
    }

    @Test
    fun slidesComeAsPagesOfTheirOwnSize() {
        val done = importer.commit(assertIs<OfficeImportResult.Ready>(importer.prepareSlides(slides(3), a4)))

        assertEquals(OfficeImportResult.Done(tables = 0, pages = 3, slides = true), done)
        val pages = note.state.pages().drop(1)
        assertEquals(listOf(0, 1, 2), pages.map { note.state.pdfPageOf(it)!!.index })
        assertEquals(960f to 540f, note.state.pageSize(pages[0]).let { it.widthPoints to it.heightPoints })
        assertEquals(Color.RED, drawn[2].getPixel(150, 150))
        assertEquals(Color.WHITE, drawn[2].getPixel(50, 50))
        note.document.undo()
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun slidesAsPicturesLieSeveralToAnOrdinaryPageAndCanBeMoved() {
        importer.commit(assertIs<OfficeImportResult.Ready>(importer.prepareSlides(slides(4), a4, asPictures = true)))

        val pages = note.state.pages().drop(1)
        val placed = pages.map { note.state.placedPdfsOn(it) }
        assertEquals(listOf(2, 2), placed.map { it.size })
        assertEquals(listOf(0, 1, 2, 3), placed.flatten().map { it.ref.index })
        for ((page, things) in pages.zip(placed)) {
            val paper = note.state.pageSize(page)
            assertEquals(PageSize.DEFAULT.widthPoints, paper.widthPoints)
            for (thing in things) {
                assertEquals(960f / 540f, thing.transform.width / thing.transform.height, 0.01f)
                assertTrue(!thing.locked && thing.transform.bounds.bottom <= paper.heightPoints - 35.9f)
            }
            assertTrue(things[0].transform.bounds.bottom < things[1].transform.y)
        }
        note.document.undo()
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun aChartIsDrawnBothAsAPageAndAsAPicture() {
        val file = java.io.File("../iosApp/Tour/files/garden.pptx").readBytes()
        for (asPictures in listOf(false, true)) {
            drawn.clear()
            val done = importer.commit(assertIs<OfficeImportResult.Ready>(importer.prepareSlides(file, a4, asPictures)))
            assertEquals(false, done.leftOut)
            val page = note.state.pages().last()
            assertEquals(1, if (asPictures) note.state.placedPdfsOn(page).last().ref.index else note.state.pdfPageOf(page)!!.index)
            fun blue(y: Int) = (0 until drawn[1].width).count { x -> drawn[1].getPixel(x, y).let { Color.blue(it) - Color.red(it) > 60 } }
            // Low down there are three bars, high up only the tallest.
            assertTrue(blue(220) > 20 && blue(440) > blue(220) * 5 / 2, "bars of ${blue(220)} and ${blue(440)} pixels")
        }
    }

    @Test
    fun aFileOfTheOtherKindSaysWhichWasAskedFor() {
        val before = note.state.pageCount()
        val refused = importer.prepareSlides(sheet(2, 2), a4)
        assertEquals(OfficeImportResult.Refused(OfficeProblem.NOT_THIS_KIND), refused)
        assertTrue("PowerPoint" in refused.message(ofSlides = true))
        assertTrue("Excel" in importer.prepareSheets(slides(1), a4).message())
        assertEquals(OfficeImportResult.Empty, importer.prepareSlides(slides(0), a4))
        assertEquals(before, note.state.pageCount())
    }
}
