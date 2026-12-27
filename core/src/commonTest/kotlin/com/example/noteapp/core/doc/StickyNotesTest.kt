package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.text.FrameSizing
import com.example.noteapp.core.text.TextFrameSpec
import com.example.noteapp.core.common.NoteJson
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

class StickyNotesTest {
    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(3))
    private val noteId = NoteId("note000000000001")

    private inline fun <T> withNote(block: (NoteStore.OpenNote, com.example.noteapp.core.common.ObjectId) -> T): T =
        store.create(noteId, ACTOR_A, "n").use { block(it, it.state.pages().single()) }

    @Test
    fun aStickyNoteIsAFilledTextBoxAtTheRequestedPlace() {
        withNote { note, page ->
            val sticky = note.document.addStickyNote(page, 50f, 60f, StickyColors.PINK)

            assertEquals(ObjectTypes.TEXT_BOX, note.state.typeOf(sticky), "it should be a text box")
            assertEquals(StickyColors.PINK, note.state.stickyColorOf(sticky))
            assertEquals(
                RectPt(50f, 60f, 50f + STICKY_SIZE_POINTS, 60f + STICKY_SIZE_POINTS),
                note.state.transformOfObject(sticky).bounds,
            )
        }
    }

    @Test
    fun anOrdinaryTextBoxIsNotAStickyNote() {
        withNote { note, page ->
            val box = note.document.addTextBox(page, RectPt(0f, 0f, 100f, 40f))
            assertNull(note.state.stickyColorOf(box))
        }
    }

    @Test
    fun aStickyNoteGrowsSoNothingTypedIsHidden() {
        assertEquals(FrameSizing.GROW_HEIGHT, TextFrameSpec.sticky(StickyColors.YELLOW).sizing)
    }

    @Test
    fun recolouringChangesOnlyTheColourAndCanBeUndone() {
        withNote { note, page ->
            val sticky = note.document.addStickyNote(page, 0f, 0f)
            val before = note.state.textFrameOf(sticky)

            note.document.setStickyColor(sticky, StickyColors.BLUE)

            assertEquals(StickyColors.BLUE, note.state.stickyColorOf(sticky))
            assertEquals(before.copy(fill = StickyColors.BLUE), note.state.textFrameOf(sticky))
            note.document.undo()
            assertEquals(StickyColors.YELLOW, note.state.stickyColorOf(sticky))
        }
    }

    @Test
    fun aLockedStickyNoteKeepsItsColour() {
        withNote { note, page ->
            val sticky = note.document.addStickyNote(page, 0f, 0f)
            note.document.setObjectLocked(sticky, true)

            note.document.setStickyColor(sticky, StickyColors.GREEN)

            assertEquals(StickyColors.YELLOW, note.state.stickyColorOf(sticky))
        }
    }

    @Test
    fun recolouringAPlainTextBoxDoesNotTurnItIntoAStickyNote() {
        withNote { note, page ->
            val box = note.document.addTextBox(page, RectPt(0f, 0f, 100f, 40f))
            note.document.setStickyColor(box, StickyColors.GREEN)
            assertNull(note.state.stickyColorOf(box))
        }
    }

    @Test
    fun theTextOfAStickyNoteIsEditedLikeABox() {
        withNote { note, page ->
            val sticky = note.document.addStickyNote(page, 0f, 0f)
            val paragraph = note.state.paragraphIdsOf(sticky).single()
            note.document.setParagraph(paragraph, com.example.noteapp.core.text.RichParagraph.of("Buy milk"))
            assertEquals("Buy milk", note.state.richParagraphsOf(sticky).single().text)
        }
    }

    @Test
    fun aFrameWrittenBeforeFillExistedReadsBackWithNone() {
        val old = """{"insetLeftPoints":10.0,"sizing":"GROW_HEIGHT"}"""
        val spec = NoteJson.decodeFromString<TextFrameSpec>(old)
        assertNull(spec.fill)
    }

    @Test
    fun aFillSurvivesTheRoundTripThroughJson() {
        val spec = TextFrameSpec.sticky(StickyColors.LAVENDER)
        assertEquals(spec, NoteJson.decodeFromString<TextFrameSpec>(NoteJson.encodeToString(spec)))
    }

    @Test
    fun thePaletteHasDistinctColours() {
        assertEquals(StickyColors.ALL.size, StickyColors.ALL.toSet().size)
        assertTrue(StickyColors.ALL.all { relativeLuminance(it) > 0.6f }, "dark ink must stay readable")
        assertNotEquals(StickyColors.YELLOW, StickyColors.PINK)
    }
}
