package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

class PlacedPdfTest {
    private val a4 = 595f to 842f
    private val slide = 960f to 540f

    // ------------------------------------------------------------------ an endless note

    @Test
    fun anEndlessNoteGetsThePagesBelowItsContentFittedToThePaper() {
        val placed = PdfPlacement.forEndlessScroll(listOf(a4, a4), paperWidth = 595f, contentBottom = 400f)

        val width = 595f - 72f
        assertEquals(36f to 424f, placed[0].x to placed[0].y)
        assertEquals(width, placed[0].width, 0.01f)
        assertEquals(width * 842f / 595f, placed[0].height, 0.01f)
        assertEquals(placed[0].y + placed[0].height + PdfPlacement.GAP_POINTS, placed[1].y, 0.01f, "the pages should stack")
    }

    @Test
    fun anEmptyEndlessNoteStartsAtTheTopMargin() {
        assertEquals(36f, PdfPlacement.forEndlessScroll(listOf(a4), 595f, contentBottom = null).single().y)
    }

    /** A slide in a portrait note keeps its own shape rather than being stretched to A4. */
    @Test
    fun eachPageKeepsItsOwnProportions() {
        val placed = PdfPlacement.forEndlessScroll(listOf(slide, a4), paperWidth = 595f, contentBottom = null)
        assertEquals(960f / 540f, placed[0].width / placed[0].height, 0.01f)
        assertEquals(595f / 842f, placed[1].width / placed[1].height, 0.01f)
        assertEquals(placed[0].width, placed[1].width, "both fit the paper width")
    }

    // ------------------------------------------------------------------ an infinite canvas

    @Test
    fun anInfiniteCanvasGetsThePagesWhereThePersonIsLookingAtTheirOwnSize() {
        val view = RectPt(1000f, -500f, 2200f, 300f)

        val placed = PdfPlacement.forInfiniteCanvas(listOf(a4, a4), visible = view, content = RectPt(0f, 0f, 100f, 100f))

        assertEquals(Transform(1036f, -464f, 595f, 842f), placed[0])
        assertEquals(-464f + 842f + PdfPlacement.GAP_POINTS, placed[1].y)
    }

    @Test
    fun withNoViewTheyGoAtTheLeftOfTheContentBelowAllOfIt() {
        val placed = PdfPlacement.forInfiniteCanvas(listOf(a4), visible = null, content = RectPt(-300f, 50f, 900f, 1200f))
        assertEquals(-300f to 1200f + PdfPlacement.GAP_POINTS, placed.single().x to placed.single().y)
    }

    @Test
    fun withNothingAtAllTheyGoAtTheOrigin() {
        assertEquals(0f to 0f, PdfPlacement.forInfiniteCanvas(listOf(a4), null, null).single().let { it.x to it.y })
    }

    // ------------------------------------------------------------------ on the canvas, not the screen

    /** The canvas round what is on it, as the editor lays it out. */
    private fun paperOf(others: RectPt?, pdfs: RectPt? = null): RectPt = CanvasLayout.of(
        mode = CanvasMode.INFINITE_CANVAS,
        pages = listOf(PageDescriptor(ObjectId("page0"), PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK)),
        written = listOfNotNull(others, pdfs).reduceOrNull(RectPt::union),
        pdfPages = pdfs, besidesPdf = others,
    ).bounds

    private fun boundsOf(placed: List<Transform>) = placed.map { it.bounds }.reduce(RectPt::union)

    private val ink = RectPt(0f, 0f, 400f, 300f)
    private val margin = CanvasLayout.PDF_CORNER_MARGIN_POINTS

    /** What was reported: zoomed out, the PDF went to the corner of the screen, far outside the canvas. */
    @Test
    fun zoomedOutThePdfGoesInTheCornerOfTheCanvasNotOfTheScreen() {
        val paper = paperOf(ink)
        for (view in listOf(paper.inflate(3000f), paper.inflate(10f), paper.inflate(-150f))) {
            val placed = PdfPlacement.forInfiniteCanvas(listOf(a4, a4), view, ink, paper, others = listOf(ink))
            assertEquals(paper.left + margin to paper.top + margin, placed[0].x to placed[0].y)
        }
    }

    /** The corner it was put in is still the corner once the canvas has grown round it. */
    @Test
    fun theCanvasGrowsToHoldThePdfAndKeepsItInItsCorner() {
        val before = paperOf(ink)
        val pages = List(12) { a4 }
        val pdf = boundsOf(PdfPlacement.forInfiniteCanvas(pages, before.inflate(500f), ink, before, others = listOf(ink)))
        val after = paperOf(ink, pdf)

        assertEquals(before.left to before.top, after.left to after.top)
        assertEquals(pdf.bottom + CanvasLayout.CANVAS_MARGIN_POINTS, after.bottom, "twelve pages are longer than the canvas was")
        assertTrue(after.right >= pdf.right)
    }

    @Test
    fun zoomedInThePdfGoesWhereThePersonIsLooking() {
        val paper = paperOf(ink)
        val view = RectPt(100f, 200f, 700f, 600f)
        val placed = PdfPlacement.forInfiniteCanvas(listOf(a4), view, ink, paper, others = listOf(ink)).single()
        assertEquals(100f + margin to 200f + margin, placed.x to placed.y)
    }

    @Test
    fun lookingPastTheEdgeOfTheCanvasThePdfStillStartsOnIt() {
        val paper = paperOf(ink)
        val view = RectPt(paper.right + 500f, 0f, paper.right + 1200f, 500f)
        val placed = PdfPlacement.forInfiniteCanvas(listOf(a4), view, ink, paper).single()
        assertEquals(paper.right, placed.x)
    }

    @Test
    fun aSecondPdfGoesBesideTheFirst() {
        var pdfs = emptyList<RectPt>()
        for (round in 1..3) {
            val paper = paperOf(ink, pdfs.reduceOrNull(RectPt::union))
            for (view in listOf(paper.inflate(500f), pdfs.firstOrNull()?.inflate(20f) ?: paper.inflate(500f))) {
                val content = (pdfs + ink).reduce(RectPt::union)
                val placed = PdfPlacement.forInfiniteCanvas(listOf(a4, a4), view, content, paper, pdfs, listOf(ink)).map { it.bounds }
                assertTrue(placed.none { page -> pdfs.any(page::intersects) }, "PDF $round lies on another")
                if (view == paper.inflate(500f)) assertTrue(placed.none(ink::intersects), "PDF $round lies on the writing")
                if (view != paper.inflate(500f) || round == 1) continue
                assertEquals(paper.top + margin, placed[0].top, "in a row with the first")
            }
            pdfs = pdfs + PdfPlacement.forInfiniteCanvas(listOf(a4, a4), paper.inflate(500f), ink, paper, pdfs, listOf(ink)).map { it.bounds }
        }
        assertEquals(3, pdfs.map { it.left }.distinct().size)
    }

    /** Slides are wider than the room beside the writing, so they get a corner of their own. */
    @Test
    fun aPdfTooWideForTheCornerDoesNotCoverTheWriting() {
        val paper = paperOf(ink)
        val tall = List(3) { 1600f to 900f }
        val pdf = boundsOf(PdfPlacement.forInfiniteCanvas(tall, paper.inflate(100f), ink, paper, others = listOf(ink)))
        assertTrue(!pdf.intersects(ink))
        assertEquals(paperOf(ink, pdf).left + margin, pdf.left)
    }

    // ------------------------------------------------------------------ in a document

    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(12))

    @Test
    fun placedPagesAreObjectsOnThePageNotItsBackground() {
        store.create(NoteId("note000000000001"), ACTOR_A, "n", canvasMode = CanvasMode.INFINITE_SCROLL).use { note ->
            val page = note.state.pages().single()
            val asset = note.writeAsset("%PDF-1.7".encodeToByteArray(), "pdf")
            val placements = listOf(Transform(36f, 40f, 523f, 740f), Transform(36f, 804f, 523f, 740f))

            val added = note.document.addPlacedPdfPages(page, asset, placements)

            assertNull(note.state.pdfPageOf(page), "a placed page must not become the whole page's background")
            assertEquals(1, note.state.pageCount(), "an endless note still has one page")
            val placed = note.state.placedPdfsOn(page)
            assertEquals(added, placed.map { it.id })
            assertEquals(listOf(0, 1), placed.map { it.ref.index })
            assertEquals(placements, placed.map { it.transform })
            assertEquals(added, note.state.floatingObjectsOn(page), "they share the stacking order")
        }
    }

    @Test
    fun theWholeImportIsOneUndoAndClearingKeepsIt() {
        store.create(NoteId("note000000000001"), ACTOR_A, "n", canvasMode = CanvasMode.INFINITE_CANVAS).use { note ->
            val page = note.state.pages().single()
            val asset = note.writeAsset("%PDF-1.7".encodeToByteArray(), "pdf")
            note.document.addPlacedPdfPages(page, asset, List(3) { Transform(0f, it * 900f, 595f, 842f) })
            note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))

            note.document.clearPage(page)
            assertEquals(3, note.state.placedPdfsOn(page).size, "clearing took the PDF")
            assertTrue(note.state.textBoxesOn(page).isEmpty())

            note.document.undo() // the clear
            note.document.undo() // the box
            note.document.undo() // the import
            assertTrue(note.state.placedPdfsOn(page).isEmpty(), "one undo should remove the whole import")
        }
    }

    @Test
    fun aPlacedPageMovesAndLocksLikeAnyObject() {
        store.create(NoteId("note000000000001"), ACTOR_A, "n", canvasMode = CanvasMode.INFINITE_CANVAS).use { note ->
            val page = note.state.pages().single()
            val id = note.document.addPlacedPdfPages(page, note.writeAsset("%PDF-1.7".encodeToByteArray(), "pdf"), listOf(Transform(0f, 0f, 595f, 842f))).single()

            note.document.setObjectTransform(id, Transform(100f, 100f, 297f, 421f))
            assertEquals(Transform(100f, 100f, 297f, 421f), note.state.placedPdf(id)!!.transform)

            note.document.setObjectLocked(id, true)
            note.document.setObjectTransform(id, Transform(0f, 0f, 10f, 10f))
            assertEquals(100f, note.state.placedPdf(id)!!.transform.x, "a locked page moved")
        }
    }

    @Test
    fun aSidewaysNoteGetsThePagesToTheRightAtThePapersHeight() {
        val placed = PdfPlacement.forSidewaysScroll(listOf(a4, a4), paperHeight = 842f, contentRight = 1000f)
        val height = 842f - 72f
        assertEquals(1024f, placed[0].x)
        assertEquals(height, placed[0].height, 0.01f)
        assertEquals(595f / 842f, placed[0].width / placed[0].height, 0.01f)
        assertEquals(placed[0].x + placed[0].width + PdfPlacement.GAP_POINTS, placed[1].x, 0.01f)
    }

    @Test
    fun theUnionCoversEverythingAndIsNullForNothing() {
        assertNull(PdfPlacement.union(emptyList()))
        assertEquals(
            RectPt(-5f, 0f, 30f, 90f),
            PdfPlacement.union(listOf(RectPt(0f, 0f, 10f, 10f), RectPt(-5f, 50f, 30f, 90f))),
        )
    }
}
