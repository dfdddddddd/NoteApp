package com.example.noteapp.core.export

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ScrollAxis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportPlannerTest {

    private val a4 = PageSize.of(PaperFormat.A4)

    private fun descriptor(i: Int, size: PageSize = a4) =
        PageDescriptor(ObjectId("p$i"), size, BackgroundSpec.BLANK)

    private fun paged(count: Int, size: PageSize = a4) =
        CanvasLayout.of(CanvasMode.PAGED, (0 until count).map { descriptor(it, size) })

    private fun endless(content: RectPt?, axis: ScrollAxis = ScrollAxis.VERTICAL) =
        CanvasLayout.of(
            CanvasMode.INFINITE_SCROLL,
            listOf(descriptor(0)),
            scrollAxis = axis,
            contentBounds = content,
        )

    // ---- paged -------------------------------------------------------------------------------

    @Test
    fun `a paged note exports one sheet per page at the page's own size`() {
        val sheets = ExportPlanner.plan(paged(3))
        assertEquals(3, sheets.size)
        assertEquals(listOf(0, 1, 2), sheets.map { it.pageIndex })
        sheets.forEach {
            assertEquals(a4.widthPoints, it.widthPoints)
            assertEquals(a4.heightPoints, it.heightPoints)
            assertEquals(1f, it.scale)
            assertEquals(1, it.partCount)
        }
    }

    @Test
    fun `only the chosen pages are exported and a mixed-size note keeps each size`() {
        val layout = CanvasLayout.of(
            CanvasMode.PAGED,
            listOf(descriptor(0), descriptor(1, PageSize.of(PaperFormat.A5)), descriptor(2)),
        )
        val sheets = ExportPlanner.plan(layout, PageSelection.Only(listOf(1, 2)))
        assertEquals(listOf(1, 2), sheets.map { it.pageIndex })
        assertEquals(PageSize.of(PaperFormat.A5).widthPoints, sheets[0].widthPoints)
        assertEquals(a4.widthPoints, sheets[1].widthPoints)
    }

    @Test
    fun `choosing pages that do not exist exports nothing rather than failing`() {
        assertTrue(ExportPlanner.plan(paged(2), PageSelection.Only(listOf(7))).isEmpty())
    }

    // ---- endless scroll ----------------------------------------------------------------------

    @Test
    fun `an endless note is cut where the writing ends plus a margin`() {
        val content = RectPt(10f, 10f, 300f, 2_000f)
        val sheet = ExportPlanner.plan(endless(content), contentBounds = content).single()
        assertEquals(2_000f + ExportPlanner.END_MARGIN_POINTS, sheet.source.bottom)
        assertEquals(0f, sheet.source.top)
        assertEquals(a4.widthPoints, sheet.widthPoints)
    }

    @Test
    fun `an endless note with a little writing is still page-shaped not a sliver`() {
        val sheet = ExportPlanner.plan(endless(null), contentBounds = RectPt(0f, 0f, 50f, 40f)).single()
        assertEquals(a4.widthPoints * 1.4142f, sheet.heightPoints, 0.5f)
    }

    @Test
    fun `an empty endless note exports one page-shaped sheet`() {
        val sheet = ExportPlanner.plan(endless(null)).single()
        assertEquals(a4.widthPoints * 1.4142f, sheet.heightPoints, 0.5f)
    }

    @Test
    fun `the cut never runs past the length the note actually has`() {
        val layout = endless(null)
        val full = layout.pages.single().size!!.heightPoints
        val sheet = ExportPlanner.plan(layout, contentBounds = RectPt(0f, 0f, 10f, full + 5_000f)).single()
        assertEquals(full, sheet.source.bottom)
    }

    @Test
    fun `a very long endless note is split into equal sheets that tile it exactly`() {
        // The editor builds the layout from the same bounds, so the paper has grown to fit them.
        val content = RectPt(0f, 0f, 10f, 30_000f)
        val sheets = ExportPlanner.plan(endless(content), contentBounds = content)
        // 30 036 pt needs three sheets of at most 14 400.
        assertEquals(3, sheets.size)
        sheets.forEach { assertTrue(it.heightPoints <= ExportPlanner.MAX_SHEET_POINTS) }
        assertEquals(listOf(0, 1, 2), sheets.map { it.part })
        sheets.forEach { assertEquals(3, it.partCount) }
        assertEquals(0f, sheets.first().source.top)
        for (i in 1 until sheets.size) assertEquals(sheets[i - 1].source.bottom, sheets[i].source.top)
        assertEquals(30_036f, sheets.last().source.bottom, 0.01f)
    }

    @Test
    fun `a sideways endless note is cut along the other axis`() {
        val content = RectPt(0f, 0f, 3_000f, 200f)
        val layout = endless(content, ScrollAxis.HORIZONTAL)
        val sheet = ExportPlanner.plan(layout, contentBounds = content).single()
        assertEquals(3_000f + ExportPlanner.END_MARGIN_POINTS, sheet.source.right)
        assertEquals(0f, sheet.source.left)
        // The width across the scroll is the paper's, whatever the page size would say.
        assertEquals(layout.pages.single().size!!.heightPoints, sheet.heightPoints)
    }

    // ---- infinite canvas ---------------------------------------------------------------------

    private fun canvas(content: RectPt?) = CanvasLayout.of(
        CanvasMode.INFINITE_CANVAS,
        listOf(descriptor(0)),
        contentBounds = content,
    )

    @Test
    fun `a canvas exports a rectangle around what is on it`() {
        val sheet = ExportPlanner.plan(canvas(null), contentBounds = RectPt(-500f, 100f, 800f, 700f)).single()
        val m = ExportPlanner.END_MARGIN_POINTS
        assertEquals(RectPt(-500f - m, 100f - m, 800f + m, 700f + m), sheet.source)
        assertEquals(1f, sheet.scale)
    }

    @Test
    fun `an empty canvas exports one page-sized area`() {
        val sheet = ExportPlanner.plan(canvas(null)).single()
        assertEquals(a4.widthPoints + 2 * ExportPlanner.END_MARGIN_POINTS, sheet.widthPoints)
    }

    @Test
    fun `a canvas too big for a page is scaled down with its proportions kept`() {
        val sheet = ExportPlanner.plan(canvas(null), contentBounds = RectPt(0f, 0f, 40_000f, 20_000f)).single()
        assertEquals(ExportPlanner.MAX_SHEET_POINTS, sheet.widthPoints, 0.01f)
        assertEquals(
            (20_000f + 72f) / (40_000f + 72f),
            sheet.heightPoints / sheet.widthPoints,
            0.0001f,
        )
        assertTrue(sheet.scale < 1f)
    }

    @Test
    fun `a canvas just over the limit is already scaled and one just under is not`() {
        val over = ExportPlanner.plan(canvas(null), contentBounds = RectPt(0f, 0f, 14_400f - 72f + 10f, 100f)).single()
        assertTrue(over.scale < 1f)
        assertEquals(ExportPlanner.MAX_SHEET_POINTS, over.widthPoints, 0.01f)
        val under = ExportPlanner.plan(canvas(null), contentBounds = RectPt(0f, 0f, 14_400f - 72f - 10f, 100f)).single()
        assertEquals(1f, under.scale)
    }

    @Test
    fun `a layout with no pages plans nothing`() {
        val none = CanvasLayout.of(CanvasMode.INFINITE_CANVAS, emptyList())
        assertTrue(ExportPlanner.plan(none).isEmpty())
        assertTrue(ExportPlanner.plan(CanvasLayout.of(CanvasMode.INFINITE_SCROLL, emptyList())).isEmpty())
    }

    // ---- picture size ------------------------------------------------------------------------

    private fun sheetOf(w: Float, h: Float, scale: Float = 1f) =
        ExportSheet(ObjectId("p"), 0, 0, 1, RectPt(0f, 0f, w, h), scale)

    @Test
    fun `pixels follow dpi over seventy-two`() {
        val size = ExportResolution.pixelSize(sheetOf(595f, 842f), dpi = 144)
        assertEquals(1190, size.width)
        assertEquals(1684, size.height)
        assertEquals(false, size.reduced)
    }

    @Test
    fun `a picture too large in area is reduced with its proportions kept and says so`() {
        val size = ExportResolution.pixelSize(sheetOf(595f, 14_000f), dpi = 300, maxPixels = 16_000_000L)
        assertTrue(size.reduced)
        assertTrue(size.width.toLong() * size.height <= 16_000_000L)
        assertEquals(595f / 14_000f, size.width.toFloat() / size.height, 0.002f)
    }

    @Test
    fun `no side exceeds what the graphics stack accepts`() {
        val size = ExportResolution.pixelSize(sheetOf(100f, 14_000f), dpi = 300, maxPixels = Long.MAX_VALUE)
        assertTrue(size.height <= ExportResolution.MAX_SIDE_PIXELS)
        assertTrue(size.reduced)
    }

    @Test
    fun `a scaled sheet is measured at its scaled size`() {
        val size = ExportResolution.pixelSize(sheetOf(1_000f, 1_000f, scale = 0.5f), dpi = 72)
        assertEquals(500, size.width)
    }
}
