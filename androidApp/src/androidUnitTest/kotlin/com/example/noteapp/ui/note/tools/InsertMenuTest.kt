package com.example.noteapp.ui.note.tools

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InsertMenuTest {
    @Test
    fun everythingThatCanBePutInANoteIsOffered() {
        val entries = insertMenuEntries(canPaste = false, paged = true)
        for (action in InsertAction.entries - InsertAction.PASTE - InsertAction.PASTE_INK) {
            assertTrue(action in entries, "$action is missing")
        }
    }

    @Test
    fun pasteAppearsOnlyWithSomethingToPasteAndThenLeads() {
        assertFalse(InsertAction.PASTE in insertMenuEntries(canPaste = false, paged = true))
        assertEquals(InsertAction.PASTE, insertMenuEntries(canPaste = true, paged = true).first())
    }

    @Test
    fun copiedDrawingsArePastedByAnEntryOfTheirOwn() {
        assertFalse(InsertAction.PASTE_INK in insertMenuEntries(canPaste = true, paged = true))
        val entries = insertMenuEntries(canPaste = false, paged = true, canPasteInk = true)
        assertEquals(InsertAction.PASTE_INK, entries.first())
        assertFalse(InsertAction.PASTE in entries)
    }

    /** An endless note or infinite canvas has one page: "add a page from a template" has nowhere to go. */
    @Test
    fun aTemplatePageIsOfferedOnlyInPagedNotes() {
        assertTrue(InsertAction.PAGE_FROM_TEMPLATE in insertMenuEntries(canPaste = false, paged = true))
        assertFalse(InsertAction.PAGE_FROM_TEMPLATE in insertMenuEntries(canPaste = false, paged = false))
    }

    @Test
    fun pdfAndPicturesAreOfferedInEveryMode() {
        val infinite = insertMenuEntries(canPaste = false, paged = false)
        assertTrue(InsertAction.PDF in infinite && InsertAction.IMAGE in infinite)
    }

    @Test
    fun noEntryAppearsTwice() {
        val entries = insertMenuEntries(canPaste = true, paged = true)
        assertEquals(entries.size, entries.toSet().size)
    }

    /** The menu heads each group once, so a group has to be all in one place. */
    @Test
    fun whatIsMadeHereComesBeforeWhatIsBroughtIn() {
        val groups = insertMenuEntries(canPaste = true, paged = true).map { it.group }
        assertEquals(groups.distinct(), groups.fold(emptyList<InsertGroup?>()) { seen, g -> if (seen.isNotEmpty() && seen.last() == g) seen else seen + g })
        assertEquals(listOf(null, InsertGroup.WRITE, InsertGroup.BRING_IN), groups.distinct())
    }
}
