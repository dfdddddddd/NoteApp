package com.example.noteapp.core.canvas

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.defaultPageSize
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.doc.setPageSize
import com.example.noteapp.core.doc.setSideSpaceOfEveryPage
import com.example.noteapp.core.export.ExportPlanner
import com.example.noteapp.core.render.PageFrame
import com.example.noteapp.core.render.PagePainter
import com.example.noteapp.core.render.RecordingPaintTarget
import com.example.noteapp.core.render.wholePaperFrame
import com.example.noteapp.core.template.PageTemplate
import com.example.noteapp.core.template.applyTemplate
import com.example.noteapp.core.testDocument
import kotlinx.serialization.decodeFromString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Paper added at the sides of a page: only the paper grows, and nothing that is on it moves. */
class SideSpaceTest {

    private val sheet = pdfPageSize(600f, 800f)
    private val wide = sheet.copy(spaceLeftPoints = 100f, spaceRightPoints = 200f)

    private fun layout(vararg sizes: PageSize, navigation: PageNavigation = PageNavigation.CONTINUOUS_VERTICAL) = CanvasLayout.of(
        CanvasMode.PAGED,
        sizes.mapIndexed { i, size -> PageDescriptor(ObjectId("page$i"), size, BackgroundSpec.BLANK) },
        navigation,
    )

    @Test
    fun onlyThePaperGrowsAndThePagesStayUnderEachOther() {
        val before = layout(sheet, sheet)
        val after = layout(sheet, wide)
        assertEquals(before.pages.map { it.originX to it.originY }, after.pages.map { it.originX to it.originY })
        val page = after.pages[1]
        assertEquals(RectPt(-100f, page.originY, 800f, page.originY + 800f), page.rect)
        assertEquals(page.rect, after.inkClip(page))
        assertEquals(RectPt(-100f, 0f, 800f, page.rect.bottom), after.bounds)
        // A pen beside the PDF writes on its page, to the left of its zero.
        val hit = after.pageForInput(-60f, page.originY + 50f)!!
        assertEquals(page.id, hit.id)
        assertEquals(-60f, hit.toPageX(-60f))
    }

    @Test
    fun pagesSideBySideMakeRoomForIt() {
        val pages = layout(wide, wide, navigation = PageNavigation.CONTINUOUS_HORIZONTAL).pages
        assertEquals(0f, pages[0].rect.left)
        assertEquals(100f, pages[0].originX)
        assertEquals(pages[0].rect.right + CanvasLayout.PAGE_GAP_POINTS, pages[1].rect.left)
    }

    @Test
    fun anExportHasTheWholePaper() =
        assertEquals(RectPt(-100f, 0f, 800f, 800f), ExportPlanner.plan(layout(wide)).single().source)

    private fun ruled(pattern: BackgroundPattern, frame: PageFrame): RecordingPaintTarget {
        val background = BackgroundSpec(pattern = pattern, spacingMm = 5f, marginLine = pattern == BackgroundPattern.LINED)
        return RecordingPaintTarget().also { PagePainter.paint(it, background, background.resolveColors(darkTheme = false), frame) }
    }

    @Test
    fun theRulingStaysUnderTheWritingAndGoesOnIntoTheNewSpace() {
        val plain = ruled(BackgroundPattern.GRID, sheet.wholePaperFrame(1f)).verticalLines.map { it.x1 }
        val widened = ruled(BackgroundPattern.GRID, wide.wholePaperFrame(1f)).verticalLines.map { it.x1 - 100f }
        assertTrue(plain.all { x -> widened.any { kotlin.math.abs(it - x) < 0.01f } }, "the grid moved")
        assertTrue(widened.first() < -80f && widened.first() > -100f && widened.last() > 780f && widened.last() < 800f, "$widened")
        // The margin line and the cue column are the sheet's and not the paper's.
        for (pattern in listOf(BackgroundPattern.LINED, BackgroundPattern.CORNELL)) {
            val x = ruled(pattern, sheet.wholePaperFrame(1f)).verticalLines.single().x1
            assertEquals(x + 100f, ruled(pattern, wide.wholePaperFrame(1f)).verticalLines.single().x1, 0.01f, "$pattern")
        }
    }

    @Test
    fun aSizeKeepsItInTheFileAndOneFromBeforeHasNone() {
        assertEquals(wide, NoteJson.decodeFromString<PageSize>(NoteJson.encodeToString(PageSize.serializer(), wide)))
        assertEquals(sheet, NoteJson.decodeFromString<PageSize>("""{"widthPoints":600.0,"heightPoints":800.0}"""))
        assertEquals(wide.paper.width, 900f)
    }

    @Test
    fun everyPageCanHaveItAndKeepsItsOwnSize() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "Physics")
        val first = document.state.pages().first()
        val second = document.addPage(pageSize = PageSize.of(PaperFormat.A5))
        document.setPageSize(first, wide)
        document.setSideSpaceOfEveryPage(document.state.pageSize(first))
        assertEquals(PageSize.of(PaperFormat.A5).withSideSpaceOf(wide), document.state.pageSize(second))
        assertEquals(wide, document.state.pageSize(first))
        assertEquals(PageSize.DEFAULT.withSideSpaceOf(wide), document.state.defaultPageSize)
        assertEquals(200f, document.state.pageSize(document.addPage()).spaceRightPoints)
        // It is one step back.
        document.undo()
        document.undo()
        assertEquals(PageSize.of(PaperFormat.A5), document.state.pageSize(second))
    }

    @Test
    fun aTemplateDoesNotTakeAwaySpaceThatMayBeWrittenOn() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "Physics")
        val page = document.state.pages().first()
        document.setPageSize(page, wide)
        document.applyTemplate(page, PageTemplate(id = "mine", name = "A5", pageSize = PageSize.of(PaperFormat.A5)))
        assertEquals(PageSize.of(PaperFormat.A5).withSideSpaceOf(wide), document.state.pageSize(page))
    }
}
