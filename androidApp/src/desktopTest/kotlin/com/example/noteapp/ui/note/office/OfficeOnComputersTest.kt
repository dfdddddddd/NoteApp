package com.example.noteapp.ui.note.office

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.background
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.placedPdfsOn
import com.example.noteapp.core.export.XlsxWriter
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.readRow
import com.example.noteapp.core.text.TextLayoutEngine
import com.example.noteapp.graphics.toBitmap
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.ui.note.text.FontGlyphMetrics
import com.example.noteapp.ui.note.text.TextFrameCache
import com.example.noteapp.ui.note.text.drawTableForExport
import com.example.noteapp.platform.asFile
import com.example.noteapp.ui.note.pdf.openPdf
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** The whole way, through a PDF that is really written and really read again. */
class OfficeOnComputersTest {
    private val folder: File = Files.createTempDirectory("office").toFile()
    private val note = NoteStore(FileSystem.SYSTEM, folder.toOkioPath(), Clock { 1_700_000_000_000 }).create(NoteId("note000000000001"), ActorId("actorAAAAAAA"), "n")
    private val importer = OfficeImporter(note, JavaDeflate)
    private val a4 = ImportRoom.Pages(PageSize.DEFAULT)

    /** With the variable NOTEAPP_SHOW set to a folder, what was drawn is put there to be looked at. */
    private fun show(name: String, from: Int = 1) {
        val into = System.getenv("NOTEAPP_SHOW")?.let(::File) ?: return
        for (page in note.state.pages().drop(from)) {
            val ref = note.state.pdfPageOf(page) ?: continue
            openPdf(note.assetPath(ref.asset).asFile()).use { pdf ->
                val (w, h) = pdf.size(ref.index)
                pdf.render(ref.index, (w * 2).toInt(), (h * 2).toInt())?.let { File(into, "$name-${ref.index}.png").writeBytes(it.encoded(PictureFormat.PNG)) }
            }
        }
    }

    /** The tables of the note as the note shows them. */
    private fun showTables(name: String) {
        val into = System.getenv("NOTEAPP_SHOW")?.let(::File) ?: return
        val metrics = FontGlyphMetrics()
        val frames = TextFrameCache(TextLayoutEngine(metrics))
        val pages = note.state.pages()
        frames.sync(note.document, CanvasLayout.of(mode = CanvasMode.PAGED, pages = pages.map { PageDescriptor(it, note.state.pageSize(it), note.state.background(it)) }))
        for ((index, page) in pages.withIndex()) for (table in frames.tablesOn(page)) {
            val size = note.state.pageSize(page)
            val image = ImageBitmap((size.widthPoints * 2).toInt(), (size.heightPoints * 2).toInt())
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(image.width.toFloat(), image.height.toFloat())) {
                drawRect(Color.White)
                scale(2f, Offset.Zero) { drawTableForExport(table, metrics) }
            }
            File(into, "$name-table-$index.png").writeBytes(image.toBitmap().encoded(PictureFormat.PNG))
        }
    }

    @Test
    fun aSheetThatIsTooLongIsDrawnOnPagesThatCanBeRead() {
        val done = importer.commit(assertIs<OfficeImportResult.Ready>(importer.prepareSheets(XlsxWriter.write(List(400) { r -> List(4) { c -> "row $r, $c" } }), a4)))
        val refs = note.state.pages().drop(1).map { assertNotNull(note.state.pdfPageOf(it)) }
        assertEquals(done.pages, refs.size)
        openPdf(note.assetPath(refs[0].asset).asFile()).use { pdf ->
            assertEquals(done.pages, pdf.pageCount)
            val last = assertNotNull(pdf.render(done.pages - 1, 595, 842))
            val row = IntArray(last.widthPx)
            assertTrue((30..80).any { y -> last.readRow(y, row); row.any { it and 0xFF < 100 } }, "nothing is written on the last page")
        }
        show("long")
    }

    /** A presentation with a chart on its second slide: three bars in the blue of its theme, over each other's names. */
    @Test
    fun aChartIsDrawnBothAsAPageAndAsAPicture() {
        val file = File("../iosApp/Tour/files/garden.pptx").readBytes()
        for (asPictures in listOf(false, true)) {
            val before = note.state.pages().size
            val done = importer.commit(assertIs<OfficeImportResult.Ready>(importer.prepareSlides(file, a4, asPictures)))
            assertEquals(false, done.leftOut)
            val page = note.state.pages().drop(before).last()
            val ref = if (asPictures) note.state.placedPdfsOn(page).last().ref else assertNotNull(note.state.pdfPageOf(page))
            assertEquals(1, ref.index)
            openPdf(note.assetPath(ref.asset).asFile()).use { pdf ->
                val shown = assertNotNull(pdf.render(ref.index, 720, 540))
                val row = IntArray(shown.widthPx)
                fun blue(y: Int): Int { shown.readRow(y, row); return row.count { (it and 0xFF) - (it shr 16 and 0xFF) > 60 } }
                // Low down there are three bars, high up only the tallest.
                val low = blue(440)
                val high = blue(220)
                assertTrue(high > 20 && low > high * 5 / 2, "bars of $high and $low pixels")
            }
        }
    }

    /** Files given by NOTEAPP_OFFICE, a folder, to try with real ones: `NOTEAPP_OFFICE=~/files NOTEAPP_SHOW=/tmp/out`. */
    @Test
    fun filesOfOnesOwn() {
        for (file in System.getenv("NOTEAPP_OFFICE")?.let(::File)?.listFiles().orEmpty().filter { it.extension == "xlsx" }) {
            val result = importer.prepareSheets(file.readBytes(), a4)
            println("${file.name}: ${(result as? OfficeImportResult.Ready)?.let(importer::commit) ?: result}")
            showTables(file.nameWithoutExtension)
        }
    }

    /** The same for `.pptx`: each file's slides, as pages. */
    @Test
    fun slidesOfOnesOwn() {
        for (file in System.getenv("NOTEAPP_OFFICE")?.let(::File)?.listFiles().orEmpty().filter { it.extension == "pptx" }) {
            val before = note.state.pages().size
            val result = importer.prepareSlides(file.readBytes(), a4)
            println("${file.name}: ${(result as? OfficeImportResult.Ready)?.let(importer::commit) ?: result}")
            show(file.nameWithoutExtension, before)
        }
    }
}
