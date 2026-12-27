package com.example.noteapp.core.template

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StickyColors
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.background
import com.example.noteapp.core.doc.pageCount
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.setPageBackground
import com.example.noteapp.core.doc.setPageSize
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.textBoxesOn
import com.example.noteapp.core.doc.textFrameOf
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRole
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import okio.use

class TemplatesTest {
    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(4))
    private val noteId = NoteId("note000000000001")

    private inline fun <T> withNote(block: (NoteStore.OpenNote) -> T): T =
        store.create(noteId, ACTOR_A, "n").use(block)

    // ------------------------------------------------------------------ the built-ins

    @Test
    fun theBuiltInsHaveUniqueIdsAndNames() {
        val all = BuiltInTemplates.ALL
        assertEquals(all.size, all.map { it.id }.toSet().size, "duplicate ids")
        assertEquals(all.size, all.map { it.name }.toSet().size, "duplicate names")
        assertTrue(all.all { it.isBuiltIn }, "an id without the built-in prefix")
        assertTrue(all.all { it.name.isNotBlank() && it.description.isNotBlank() })
    }

    /** A box off the page is invisible to the person who just chose the template. */
    @Test
    fun everyStarterBoxIsInsideItsPage() {
        for (template in BuiltInTemplates.ALL) {
            val page = template.pageSize ?: continue
            for (text in template.texts) {
                val b = text.bounds
                assertTrue(
                    b.left >= 0f && b.top >= 0f && b.right <= page.widthPoints && b.bottom <= page.heightPoints,
                    "${template.name}: $b is off a ${page.widthPoints}x${page.heightPoints} page",
                )
            }
        }
    }

    @Test
    fun aTemplateWithStarterTextSetsItsOwnPaperSoThePositionsHold() {
        for (template in BuiltInTemplates.ALL) {
            if (template.texts.isNotEmpty()) {
                assertNotEquals(null, template.pageSize, "${template.name} has text but no paper size")
            }
        }
    }

    @Test
    fun starterBoxesDoNotOverlapEachOther() {
        for (template in BuiltInTemplates.ALL) {
            val boxes = template.texts.map { it.bounds }
            for (i in boxes.indices) for (j in i + 1 until boxes.size) {
                assertFalse(boxes[i].intersects(boxes[j]), "${template.name}: box $i overlaps box $j")
            }
        }
    }

    @Test
    fun theBuiltInBackgroundsCoverTheNamedPatterns() {
        val patterns = BuiltInTemplates.ALL.map { it.background.pattern }.toSet()
        assertTrue(
            patterns.containsAll(
                setOf(
                    BackgroundPattern.BLANK, BackgroundPattern.LINED, BackgroundPattern.GRID, BackgroundPattern.DOTTED,
                    BackgroundPattern.GRAPH, BackgroundPattern.CORNELL, BackgroundPattern.MUSIC_STAFF,
                ),
            ),
        )
    }

    @Test
    fun everyBuiltInSurvivesJson() {
        for (template in BuiltInTemplates.ALL) {
            assertEquals(template, NoteJson.decodeFromString<PageTemplate>(NoteJson.encodeToString(template)))
        }
    }

    @Test
    fun theChecklistHasTickBoxesAndThePlannerHasADayEach() {
        val checklist = BuiltInTemplates.CHECKLIST.texts.last().paragraphs
        assertTrue(checklist.size >= 10 && checklist.all { it.style.listKind == ListKind.CHECKBOX })
        assertEquals(9, BuiltInTemplates.WEEKLY_PLANNER.texts.size, "a title and seven days and notes")
    }

    // ------------------------------------------------------------------ applying

    @Test
    fun addingAPageFromATemplateGivesItsPaperSizeAndText() {
        withNote { note ->
            val page = note.document.addPageFromTemplate(BuiltInTemplates.MEETING_NOTES)

            assertEquals(BuiltInTemplates.MEETING_NOTES.pageSize, note.state.pageSize(page))
            assertEquals(BuiltInTemplates.MEETING_NOTES.background, note.state.background(page))
            val boxes = note.state.textBoxesOn(page)
            assertEquals(BuiltInTemplates.MEETING_NOTES.texts.size, boxes.size)
            val first = note.state.richParagraphsOf(boxes.first()).first()
            assertEquals("Meeting", first.text)
            assertEquals(StyleRole.TITLE, first.style.role)
        }
    }

    @Test
    fun aTemplateWithNoSizeTakesTheFallback() {
        withNote { note ->
            val a5 = PageSize.of(PaperFormat.A5)
            val page = note.document.addPageFromTemplate(BuiltInTemplates.GRID, fallbackSize = a5)
            assertEquals(a5, note.state.pageSize(page))
        }
    }

    @Test
    fun theWholeNewPageIsOneUndoStep() {
        withNote { note ->
            note.document.addPageFromTemplate(BuiltInTemplates.WEEKLY_PLANNER)
            assertEquals(2, note.state.pageCount())

            note.document.undo()

            assertEquals(1, note.state.pageCount(), "undo should remove the page with all its boxes")
        }
    }

    @Test
    fun checkboxItemsArriveAsCheckboxParagraphs() {
        withNote { note ->
            val page = note.document.addPageFromTemplate(BuiltInTemplates.CHECKLIST)
            val list = note.state.textBoxesOn(page).last()
            assertTrue(note.state.richParagraphsOf(list).all { it.style.listKind == ListKind.CHECKBOX })
        }
    }

    /** Re-papering a page must never throw away what is already written on it. */
    @Test
    fun applyingToAPageKeepsEverythingOnIt() {
        withNote { note ->
            val page = note.state.pages().single()
            val data = note.writeStrokeData(StrokePoints(floatArrayOf(1f, 2f), floatArrayOf(1f, 3f), startTimeMillis = 1L))
            note.document.addStroke(page, data, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            val mine = note.document.addTextBox(page, RectPt(300f, 600f, 400f, 640f), initial = RichParagraph.of("mine"))

            note.document.applyTemplate(page, BuiltInTemplates.CORNELL)

            assertEquals(BackgroundPattern.CORNELL, note.state.background(page).pattern)
            assertEquals(1, note.state.strokesOn(page).size, "the stroke was lost")
            assertTrue(mine in note.state.textBoxesOn(page), "the text box was lost")
        }
    }

    @Test
    fun applyingATemplateWithTextAddsItBesideWhatIsThere() {
        withNote { note ->
            val page = note.state.pages().single()
            note.document.addTextBox(page, RectPt(300f, 600f, 400f, 640f))

            note.document.applyTemplate(page, BuiltInTemplates.MEETING_NOTES)

            assertEquals(1 + BuiltInTemplates.MEETING_NOTES.texts.size, note.state.textBoxesOn(page).size)
            assertEquals(BuiltInTemplates.MEETING_NOTES.pageSize, note.state.pageSize(page))
        }
    }

    @Test
    fun applyingIsOneUndoStepThatRestoresThePaper() {
        withNote { note ->
            val page = note.state.pages().single()
            val before = note.state.background(page)

            note.document.applyTemplate(page, BuiltInTemplates.MEETING_NOTES)
            note.document.undo()

            assertEquals(before, note.state.background(page))
            assertTrue(note.state.textBoxesOn(page).isEmpty(), "the starter text survived an undo")
        }
    }

    // ------------------------------------------------------------------ capturing

    @Test
    fun capturingAPageKeepsItsPaperSizeAndText() {
        withNote { note ->
            val page = note.state.pages().single()
            note.document.setPageBackground(page, BackgroundSpec.GRID_5MM)
            note.document.setPageSize(page, PageSize.of(PaperFormat.A5))
            note.document.addTextBox(page, RectPt(40f, 50f, 240f, 90f), initial = RichParagraph.of("Name"))

            val captured = PageTemplate.capture(note.state, page, "user:x", "  My form  ")

            assertEquals("My form", captured.name, "the name should be trimmed")
            assertEquals(BackgroundSpec.GRID_5MM, captured.background)
            assertEquals(PageSize.of(PaperFormat.A5), captured.pageSize)
            assertEquals("Name", captured.texts.single().paragraphs.single().text)
            assertEquals(RectPt(40f, 50f, 240f, 90f), captured.texts.single().bounds)
        }
    }

    /** A template carries layout, never the person's work. */
    @Test
    fun capturingLeavesOutInk() {
        withNote { note ->
            val page = note.state.pages().single()
            val data = note.writeStrokeData(StrokePoints(floatArrayOf(1f, 2f), floatArrayOf(1f, 3f), startTimeMillis = 1L))
            note.document.addStroke(page, data, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

            val captured = PageTemplate.capture(note.state, page, "user:x", "t")

            assertTrue(captured.texts.isEmpty())
        }
    }

    @Test
    fun aStickyNoteIsCapturedWithItsColour() {
        withNote { note ->
            val page = note.state.pages().single()
            note.document.addStickyNote(page, 20f, 20f, StickyColors.PINK)

            val captured = PageTemplate.capture(note.state, page, "user:x", "t")

            assertEquals(StickyColors.PINK, captured.texts.single().fill)
        }
    }

    @Test
    fun aCapturedTemplateAppliedElsewhereReproducesThePage() {
        withNote { note ->
            val source = note.state.pages().single()
            note.document.setPageBackground(source, BackgroundSpec.DOTTED_5MM)
            note.document.addStickyNote(source, 20f, 20f, StickyColors.GREEN)
            note.document.addTextBox(source, RectPt(200f, 300f, 360f, 340f), initial = RichParagraph.of("Label"))
            val captured = PageTemplate.capture(note.state, source, "user:x", "t")

            val copy = note.document.addPageFromTemplate(captured)

            assertEquals(BackgroundSpec.DOTTED_5MM, note.state.background(copy))
            val boxes = note.state.textBoxesOn(copy)
            assertEquals(2, boxes.size)
            assertEquals(
                setOf(StickyColors.GREEN, null),
                boxes.map { note.state.textFrameOf(it).fill }.toSet(),
            )
            assertEquals(
                setOf(20f to 20f, 200f to 300f),
                boxes.map { note.state.transformOfObject(it).let { t -> t.x to t.y } }.toSet(),
            )
        }
    }
}
