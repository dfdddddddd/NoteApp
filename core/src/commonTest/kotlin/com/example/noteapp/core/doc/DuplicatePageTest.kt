package com.example.noteapp.core.doc

import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextFrameSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A duplicated page holds everything the original does, including what is nested inside it. */
class DuplicatePageTest {

    private val document = testDocument().first
    private val page = document.edit("new") { create(ObjectTypes.PAGE, com.example.noteapp.core.oplog.DocumentState.ROOT) }
    private val state get() = document.state
    private val box = RectPt(0f, 0f, 200f, 100f)

    private fun write(container: com.example.noteapp.core.common.ObjectId, text: String) {
        val paragraph = state.paragraphIdsOf(container).first()
        document.edit("type") { writeParagraph(paragraph, RichParagraph.of(text)) }
    }

    private fun wordsOn(target: com.example.noteapp.core.common.ObjectId): List<String> =
        state.children(target).flatMap { frame ->
            if (state.typeOf(frame) == ObjectTypes.TABLE) {
                state.cellIdsOf(frame).flatMap { cell -> state.richParagraphsOf(cell).map { it.text } }
            } else {
                state.richParagraphsOf(frame).map { it.text }
            }
        }.filter { it.isNotEmpty() }.sorted()

    @Test
    fun typedTextTextBoxesStickyNotesAndTableCellsAreCopied() {
        write(document.addTextBlock(page, TextFrameSpec.PAGE_BODY), "body")
        write(document.addTextBox(page, box), "box")
        write(document.addStickyNote(page, 10f, 10f), "sticky")
        val table = document.addTable(page, box, TableSpec.of(rows = 2, columns = 2, widthPoints = 200f))
        write(state.cellIdsOf(table).last(), "cell")

        val copy = document.duplicatePage(page)

        assertEquals(listOf("body", "box", "cell", "sticky"), wordsOn(copy))
    }

    @Test
    fun editingTheCopyLeavesTheOriginalAlone() {
        val block = document.addTextBlock(page, TextFrameSpec.PAGE_BODY)
        write(block, "original")
        val copy = document.duplicatePage(page)

        write(state.bodyOf(copy)!!, "changed")

        assertEquals(listOf("original"), wordsOn(page))
        assertEquals(listOf("changed"), wordsOn(copy))
    }

    @Test
    fun aPictureAnchoredToAParagraphFollowsTheCopyOfThatParagraph() {
        val block = document.addTextBlock(page, TextFrameSpec.PAGE_BODY)
        val paragraph = state.paragraphIdsOf(block).first()
        val image = document.addImage(page, "a".repeat(64) + ".png", box)
        document.anchorToText(image, state.transformOfObject(image), paragraph, 0f)

        val copy = document.duplicatePage(page)

        val copiedImage = state.imagesOn(copy).single()
        val anchor = (state.field(copiedImage, Fields.TEXT_ANCHOR) as FieldValue.Ref).value
        assertNotEquals(paragraph, anchor, "the copy is still tied to the original page")
        assertEquals(state.paragraphIdsOf(state.bodyOf(copy)!!).first(), anchor)
    }

    @Test
    fun oneUndoTakesTheWholeCopyAway() {
        write(document.addTextBlock(page, TextFrameSpec.PAGE_BODY), "body")
        val pagesBefore = state.pages()
        val paragraphsBefore = state.totalParagraphCount()

        document.duplicatePage(page)
        assertTrue(document.undo())

        assertEquals(pagesBefore, state.pages())
        assertEquals(paragraphsBefore, state.totalParagraphCount())
    }
}
