package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

class PdfPagesTest {
    private val fileSystem = newFakeFileSystem()
    private val store = NoteStore(fileSystem, TEST_LIBRARY_ROOT, FakeClock(), random = Random(11))
    private val noteId = NoteId("note000000000001")
    private val pdf = "%PDF-1.7 pretend".encodeToByteArray()
    private val a4 = pdfPageSize(595f, 842f)
    private val wide = pdfPageSize(842f, 595f)

    private inline fun <T> withNote(block: (NoteStore.OpenNote) -> T): T =
        store.create(noteId, ACTOR_A, "n").use(block)

    @Test
    fun everyPdfPageBecomesAPageOfItsOwnSizeInOrder() {
        withNote { note ->
            val asset = note.writeAsset(pdf, "pdf")
            val added = note.document.addPdfPages(asset, listOf(a4, wide, a4))

            assertEquals(4, note.state.pageCount(), "the note's own first page plus three")
            assertEquals(added, note.state.pages().drop(1))
            assertEquals(listOf(a4, wide, a4), added.map { note.state.pageSize(it) })
            added.forEachIndexed { i, page -> assertEquals(PdfPageRef(asset, i), note.state.pdfPageOf(page)) }
        }
    }

    @Test
    fun aWidePageIsLandscapeAndATallOneIsPortrait() {
        assertEquals(Orientation.LANDSCAPE, wide.orientation)
        assertEquals(Orientation.PORTRAIT, a4.orientation)
    }

    @Test
    fun anOrdinaryPageHasNoPdf() {
        withNote { note -> assertNull(note.state.pdfPageOf(note.state.pages().first())) }
    }

    @Test
    fun theWholeImportIsOneUndoStep() {
        withNote { note ->
            note.document.addPdfPages(note.writeAsset(pdf, "pdf"), listOf(a4, a4, a4, a4, a4))

            note.document.undo()

            assertEquals(1, note.state.pageCount(), "one undo should remove all five pages")
        }
    }

    @Test
    fun theFileIsKeptWhileAnyPageNamesItEvenAfterTheyAreDeleted() {
        withNote { note ->
            val asset = note.writeAsset(pdf, "pdf")
            val pages = note.document.addPdfPages(asset, listOf(a4, a4))
            pages.forEach { note.document.deletePage(it) }

            note.collectGarbage()

            assertTrue(note.assetExists(asset), "the PDF was collected and undo could not bring it back")
        }
    }

    /** Clearing is how annotations come off; it must never take the document with it. */
    @Test
    fun clearingAPageRemovesTheAnnotationsAndKeepsThePdf() {
        withNote { note ->
            val asset = note.writeAsset(pdf, "pdf")
            val page = note.document.addPdfPages(asset, listOf(a4)).single()
            val data = note.writeStrokeData(
                com.example.noteapp.core.format.StrokePoints(
                    x = floatArrayOf(10f, 20f, 30f),
                    y = floatArrayOf(10f, 20f, 15f),
                    startTimeMillis = 1_700_000_000_000,
                ),
            )
            note.document.addStroke(page, data, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            note.document.addTextBox(page, RectPt(10f, 10f, 100f, 40f))
            note.document.addStickyNote(page, 50f, 50f)

            note.document.clearPage(page)

            assertEquals(PdfPageRef(asset, 0), note.state.pdfPageOf(page), "the PDF page was cleared")
            assertTrue(note.state.strokesOn(page).isEmpty())
            assertTrue(note.state.textBoxesOn(page).isEmpty())
        }
    }

    @Test
    fun clearingAnOrdinaryPageStillClearsEverything() {
        withNote { note ->
            val page = note.state.pages().single()
            note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))
            note.document.clearPage(page)
            assertTrue(note.state.contentOf(page).isEmpty())
        }
    }

    @Test
    fun aDuplicatedPdfPageStillShowsThePdf() {
        withNote { note ->
            val asset = note.writeAsset(pdf, "pdf")
            val page = note.document.addPdfPages(asset, listOf(a4)).single()

            val copy = note.document.duplicatePage(page)

            assertEquals(PdfPageRef(asset, 0), note.state.pdfPageOf(copy))
            assertEquals(a4, note.state.pageSize(copy))
        }
    }

    @Test
    fun anImportSurvivesPackingAndOpeningElsewhere() {
        var asset = ""
        withNote { note ->
            asset = note.writeAsset(pdf, "pdf")
            note.document.addPdfPages(asset, listOf(a4, wide))
        }
        val packed = "/exports/pdf.inknote".toPath()
        store.pack(noteId, packed)
        val restored = NoteId("note000000000002")
        store.unpack(packed, asNoteId = restored)

        store.open(restored, ACTOR_B).use { note ->
            val pages = note.state.pages()
            assertEquals(PdfPageRef(asset, 1), note.state.pdfPageOf(pages.last()))
            assertEquals(wide, note.state.pageSize(pages.last()))
            assertContentEquals(pdf, note.readAsset(asset), "the PDF did not travel with the note")
        }
    }

    @Test
    fun anEmptyPdfCannotBeImported() {
        withNote { note ->
            assertFailsWith<IllegalArgumentException> { note.document.addPdfPages("a".repeat(64) + ".pdf", emptyList()) }
        }
    }

    @Test
    fun aHugeImportIsRefusedBeforeAnythingIsWritten() {
        withNote { note ->
            val before = note.state.pageCount()
            assertFailsWith<IllegalArgumentException> {
                note.document.addPdfPages("a".repeat(64) + ".pdf", List(MAX_PDF_IMPORT_PAGES + 1) { a4 })
            }
            assertEquals(before, note.state.pageCount())
        }
    }

    @Test
    fun aMarkerWithNoIndexOrAssetIsNotAPdfPage() {
        withNote { note ->
            val page = note.state.pages().single()
            note.document.edit("junk") { create(type = ObjectTypes.PDF_PAGE, parent = page) }
            assertNull(note.state.pdfPageOf(page))
        }
    }
}
