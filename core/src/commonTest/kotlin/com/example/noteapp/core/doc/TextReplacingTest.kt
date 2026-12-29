package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.search.FindInNote
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TableSpec
import kotlin.test.Test
import kotlin.test.assertEquals

/** Words written over by the search inside a note. */
class TextReplacingTest {
    private val document = testDocument().first.also { it.initialiseNewNote("Note") }
    private val page = document.state.firstPage()!!
    private val bold = CharacterStyle(bold = true)

    private fun box(vararg paragraphs: RichParagraph): List<ObjectId> {
        val box = document.addTextBox(page, RectPt(0f, 0f, 200f, 50f), initial = paragraphs.first(), more = paragraphs.drop(1))
        return document.state.paragraphIdsOf(box)
    }

    private fun placesOf(find: FindInNote, paragraphs: List<ObjectId>) =
        paragraphs.flatMap { id -> find.placesIn(document.state.richParagraph(id).text).map { TextPlace(id, it.first, it.last + 1) } }

    private fun textOf(id: ObjectId) = document.state.richParagraph(id).text

    @Test
    fun everyPlaceIsReplacedAndOneUndoTakesAllOfItBack() {
        val ids = box(RichParagraph.of("a law, a Law and a lawn"), RichParagraph.of("no change"), RichParagraph.of("law"))
        val find = FindInNote("law")
        assertEquals(Replaced(count = 4, locked = 0), document.replaceText(placesOf(find, ids), find, "theorem"))
        assertEquals(listOf("a theorem, a theorem and a theoremn", "no change", "theorem"), ids.map(::textOf))
        document.undo()
        assertEquals(listOf("a law, a Law and a lawn", "no change", "law"), ids.map(::textOf))
    }

    @Test
    fun theLookOfWhatWasReplacedAndOfWhatIsRoundItStays() {
        val (id) = box(RichParagraph("the law here", listOf(StyleRun(4, 7, bold), StyleRun(8, 12, CharacterStyle(italic = true)))))
        val find = FindInNote("law")
        document.replaceText(placesOf(find, listOf(id)), find, "rule of")
        val after = document.state.richParagraph(id)
        assertEquals("the rule of here", after.text)
        assertEquals(listOf(StyleRun(4, 11, bold), StyleRun(12, 16, CharacterStyle(italic = true))), after.runs)
    }

    @Test
    fun aWordAfterABoldOneDoesNotTurnBold() {
        val (id) = box(RichParagraph("boldlaw", listOf(StyleRun(0, 4, bold))))
        val find = FindInNote("law")
        document.replaceText(placesOf(find, listOf(id)), find, "rule")
        assertEquals(listOf(StyleRun(0, 4, bold)), document.state.richParagraph(id).runs)
    }

    @Test
    fun wordsCanBeReplacedWithNothing() {
        val (id) = box(RichParagraph.of("law law"))
        val find = FindInNote("law")
        document.replaceText(placesOf(find, listOf(id)), find, "")
        assertEquals(" ", textOf(id))
    }

    @Test
    fun whatIsLockedIsLeftAloneAndCounted() {
        val (open) = box(RichParagraph.of("law"))
        val (shut) = box(RichParagraph.of("law, law"))
        document.setObjectLocked(document.state.parentOf(shut)!!, true)
        val table = document.addTable(page, RectPt(0f, 0f, 100f, 50f), TableSpec.of(1, 1, 100f))
        val cell = document.state.paragraphIdsOf(document.state.cellIdsOf(table).single()).single()
        document.setParagraph(cell, RichParagraph.of("law"))
        document.setObjectLocked(table, true)

        val find = FindInNote("law")
        assertEquals(Replaced(count = 1, locked = 3), document.replaceText(placesOf(find, listOf(open, shut, cell)), find, "rule"))
        assertEquals(listOf("rule", "law, law", "law"), listOf(open, shut, cell).map(::textOf))
    }

    @Test
    fun anAccentStoredAsASignOfItsOwnGoesWithItsLetter() {
        val (id) = box(RichParagraph.of("to je mic\u030C a"))
        val find = FindInNote("mic")
        document.replaceText(placesOf(find, listOf(id)), find, "ball")
        assertEquals("to je ball a", textOf(id))
    }

    @Test
    fun aPlainWordBetweenBoldOnesStaysPlain() {
        val (id) = box(RichParagraph("AlawB", listOf(StyleRun(0, 1, bold), StyleRun(4, 5, bold))))
        val find = FindInNote("law")
        document.replaceText(placesOf(find, listOf(id)), find, "rule")
        assertEquals(RichParagraph("AruleB", listOf(StyleRun(0, 1, bold), StyleRun(5, 6, bold))), document.state.richParagraph(id))
    }

    /** The places were looked up a moment ago, and the note may have been written in since. */
    @Test
    fun aPlaceWhereTheWordsAreNoLongerIsLeftAlone() {
        val (changed, gone) = box(RichParagraph.of("the law"), RichParagraph.of("law"))
        val find = FindInNote("law")
        val places = placesOf(find, listOf(changed, gone))
        document.setParagraph(changed, RichParagraph.of("all the law"))
        document.deleteParagraphs(listOf(gone))
        assertEquals(Replaced(0, 0), document.replaceText(places, find, "rule"))
        assertEquals("all the law", textOf(changed))
    }

    @Test
    fun aPlaceInADeletedBoxIsLeftAlone() {
        val (id) = box(RichParagraph.of("law"))
        val find = FindInNote("law")
        val places = placesOf(find, listOf(id))
        document.deleteTextObject(document.state.parentOf(id)!!)
        assertEquals(Replaced(0, 0), document.replaceText(places, find, "rule"))
    }
}
