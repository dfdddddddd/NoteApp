package com.example.noteapp.ui.note.pdf

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.MAX_PDF_IMPORT_PAGES
import com.example.noteapp.core.doc.pageCount
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.placedPdfsOn
import com.example.noteapp.core.format.NoteStore
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class PdfImporterTest {
    private val clock = object : Clock { override fun nowMillis() = 1_700_000_000_000 }
    private val store = NoteStore(
        FakeFileSystem().apply { allowDeletingOpenFiles = true },
        "/library".toPath(), clock, random = kotlin.random.Random(2),
    )
    private val note = store.create(NoteId("note000000000001"), ActorId("actorAAAAAAA"), "n")
    private val pdf = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF".encodeToByteArray()

    private fun importer(sizes: List<Pair<Float, Float>>) = PdfImporter(note, inspect = { sizes })
    private fun failing(error: Throwable) = PdfImporter(note, inspect = { throw error })

    @Test
    fun aPdfBecomesOnePageEachOfThePdfsSize() {
        val result = importer(listOf(595f to 842f, 842f to 595f)).import(pdf)

        assertEquals(PdfImportResult.Imported(2), result)
        val added = note.state.pages().drop(1)
        assertEquals(2, added.size)
        assertEquals(595f to 842f, added[0].let { note.state.pageSize(it).widthPoints to note.state.pageSize(it).heightPoints })
        assertEquals(842f to 595f, added[1].let { note.state.pageSize(it).widthPoints to note.state.pageSize(it).heightPoints })
        assertEquals(1, note.state.pdfPageOf(added[1])!!.index)
        assertTrue(note.assetExists(note.state.pdfPageOf(added[0])!!.asset))
    }

    @Test
    fun somethingThatIsNotAPdfIsRefusedWithoutBeingStored() {
        val result = importer(listOf(100f to 100f)).prepare("hello".encodeToByteArray())

        assertEquals(PdfImportResult.NotAPdf, result)
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun aPdfThatStartsAFewBytesLateIsStillRecognised() {
        assertTrue(PdfImporter.looksLikePdf("\n\n\u0000\u0000%PDF-1.4 ...".encodeToByteArray()))
        assertTrue(!PdfImporter.looksLikePdf("PK\u0003\u0004 a zip".encodeToByteArray()))
    }

    @Test
    fun aPasswordProtectedPdfSaysSoAndLeavesTheNoteAlone() {
        val result = failing(SecurityException("password required")).import(pdf)

        assertEquals(PdfImportResult.PasswordProtected, result)
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun aDamagedPdfLeavesTheNoteAloneAndItsStoredFileIsCollected() {
        val result = failing(java.io.IOException("not a valid PDF")).import(pdf)

        assertEquals(PdfImportResult.Unreadable, result)
        assertEquals(1, note.state.pageCount())
        assertEquals(1, note.collectGarbage(), "the unreferenced file should be reclaimed")
    }

    @Test
    fun aPdfWithNoPagesOrAZeroSizedPageIsUnreadable() {
        assertEquals(PdfImportResult.Unreadable, importer(emptyList()).import(pdf))
        assertEquals(PdfImportResult.Unreadable, importer(listOf(100f to 0f)).import(pdf))
        assertEquals(PdfImportResult.Unreadable, importer(listOf(Float.NaN to 100f)).import(pdf))
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun aPageTheSizeOfABuildingIsRefused() {
        assertEquals(PdfImportResult.Unreadable, importer(listOf(1_000_000f to 1_000_000f)).import(pdf))
    }

    @Test
    fun tooManyPagesIsRefusedWithTheirCount() {
        val result = importer(List(MAX_PDF_IMPORT_PAGES + 5) { 595f to 842f }).import(pdf)

        assertEquals(PdfImportResult.TooManyPages(MAX_PDF_IMPORT_PAGES + 5), result)
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun aFileOverTheSizeCapIsRefusedBeforeItIsStored() {
        val small = PdfImporter(note, maxBytes = 10, inspect = { listOf(100f to 100f) })

        assertEquals(PdfImportResult.TooLarge, small.prepare(pdf))
        assertEquals(0, note.collectGarbage(), "an oversized file was written to the note")
        assertEquals(1, note.state.pageCount())
    }

    @Test
    fun prepareDoesNotTouchTheDocumentAndCommitDoes() {
        val importer = importer(listOf(595f to 842f))

        val ready = assertIs<PdfImportResult.Ready>(importer.prepare(pdf))
        assertEquals(1, note.state.pageCount(), "prepare edited the document, off the thread that owns it")

        importer.commit(ready)
        assertEquals(2, note.state.pageCount())
    }

    @Test
    fun eachOutcomeHasWordsForThePerson() {
        val results = listOf(
            PdfImportResult.Imported(1), PdfImportResult.Imported(7), PdfImportResult.NotAPdf,
            PdfImportResult.PasswordProtected, PdfImportResult.Unreadable,
            PdfImportResult.TooManyPages(5000), PdfImportResult.TooLarge,
        )
        for (r in results) assertTrue(r.message().isNotBlank(), "no message for $r")
        assertEquals("Imported 1 page.", PdfImportResult.Imported(1).message())
        assertEquals("Imported 7 pages.", PdfImportResult.Imported(7).message())
        assertTrue(PdfImportResult.PasswordProtected.message().contains("password"))
    }

    @Test
    fun aNoteWithOnePageGetsThePdfPlacedOnItWhereItIsTold() {
        val importer = importer(listOf(595f to 842f, 842f to 595f))
        val ready = assertIs<PdfImportResult.Ready>(importer.prepare(pdf))
        val page = note.state.pages().single()

        val result = importer.commitPlaced(ready, page) { sizes ->
            sizes.mapIndexed { i, (w, h) -> com.example.noteapp.core.doc.Transform(10f, i * 1000f, w, h) }
        }

        assertEquals(PdfImportResult.Imported(2), result)
        assertEquals(1, note.state.pageCount(), "no pages were to be added")
        val placed = note.state.placedPdfsOn(page)
        assertEquals(listOf(0, 1), placed.map { it.ref.index })
        assertEquals(842f, placed[1].transform.width)
    }
}
