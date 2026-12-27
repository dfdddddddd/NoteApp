package com.example.noteapp.core.export

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.TableSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlainTextExporterTest {

    private fun note(): Pair<NoteDocument, ObjectId> {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("My note")
        return document to document.state.firstPage()!!
    }

    private fun NoteDocument.body(page: ObjectId, vararg paragraphs: RichParagraph): ObjectId {
        val block = addTextBlock(page)
        val first = state.paragraphIdsOf(block).first()
        setParagraph(first, paragraphs.first())
        paragraphs.drop(1).fold(first) { after, p -> addParagraph(block, p, after) }
        return block
    }

    private fun export(document: NoteDocument, selection: PageSelection = PageSelection.All, title: Boolean = true) =
        PlainTextExporter.export(document.state, "My note", selection, title)

    private fun list(kind: ListKind, text: String, level: Int = 0, checked: Boolean = false) =
        RichParagraph.of(text, ParagraphStyle(listKind = kind, listLevel = level, checked = checked))

    @Test
    fun `the title then the body paragraphs`() {
        val (document, page) = note()
        document.body(page, RichParagraph.of("One"), RichParagraph.of("Two"))

        assertEquals("My note\n\nOne\nTwo\n", export(document).text)
    }

    @Test
    fun `the title can be left out`() {
        val (document, page) = note()
        document.body(page, RichParagraph.of("One"))
        assertEquals("One\n", export(document, title = false).text)
    }

    @Test
    fun `a note with no typed text is empty and says so - no lone title`() {
        val (document, _) = note()
        val result = export(document)
        assertTrue(result.isEmpty)
        assertEquals("", result.text)
    }

    @Test
    fun `numbered lists are numbered as the screen numbers them and restart after prose`() {
        val (document, page) = note()
        document.body(
            page,
            list(ListKind.NUMBERED, "a"),
            list(ListKind.NUMBERED, "b"),
            RichParagraph.of("prose"),
            list(ListKind.NUMBERED, "c"),
        )
        assertEquals("1. a\n2. b\nprose\n1. c", export(document, title = false).text.trim())
    }

    @Test
    fun `nested lists indent and bullets and checkboxes keep a marker`() {
        val (document, page) = note()
        document.body(
            page,
            list(ListKind.BULLET, "top"),
            list(ListKind.BULLET, "inner", level = 1),
            list(ListKind.CHECKBOX, "todo"),
            list(ListKind.CHECKBOX, "done", checked = true),
        )
        assertEquals(
            "• top\n  ◦ inner\n[ ] todo\n[x] done",
            export(document, title = false).text.trim(),
        )
    }

    @Test
    fun `headings are plain text`() {
        val (document, page) = note()
        document.body(page, RichParagraph.of("Heading", ParagraphStyle(role = StyleRole.HEADING_1)))
        assertEquals("Heading\n", export(document, title = false).text)
    }

    @Test
    fun `a table becomes tab separated rows with cell line breaks flattened`() {
        val (document, page) = note()
        val table = document.addTable(page, RectPt(0f, 100f, 300f, 160f), TableSpec.of(rows = 2, columns = 2))
        fun type(r: Int, c: Int, t: String) =
            document.setParagraph(document.state.paragraphIdsOf(document.state.cellAt(table, r, c)!!).first(), RichParagraph.of(t))
        type(0, 0, "Name"); type(0, 1, "Qty"); type(1, 0, "Pen\tcil")
        document.addParagraph(document.state.cellAt(table, 1, 1)!!, RichParagraph.of("x"))
        type(1, 1, "12")

        assertEquals("Name\tQty\nPen cil\t12 x", export(document, title = false).text.trim())
    }

    @Test
    fun `floating boxes follow the body top to bottom then left to right`() {
        val (document, page) = note()
        document.body(page, RichParagraph.of("body"))
        fun box(top: Float, left: Float, text: String) =
            document.addTextBox(page, RectPt(left, top, left + 50f, top + 20f), initial = RichParagraph.of(text))
        box(300f, 10f, "low")
        box(100f, 200f, "high right")
        box(100f, 10f, "high left")

        assertEquals("body\n\nhigh left\n\nhigh right\n\nlow", export(document, title = false).text.trim())
    }

    @Test
    fun `a page selection exports only those pages`() {
        val (document, first) = note()
        document.body(first, RichParagraph.of("page one"))
        val second = document.addPage(after = first)
        document.body(second, RichParagraph.of("page two"))
        val third = document.addPage(after = second)
        document.body(third, RichParagraph.of("page three"))
        assertEquals(3, document.state.pages().size)

        val text = export(document, PageSelection.Only(listOf(1)), title = false).text
        assertEquals("page two\n", text)
        assertFalse("one" in text)
    }

    @Test
    fun `pages are separated by a blank line and read in page order`() {
        val (document, first) = note()
        document.body(first, RichParagraph.of("A"))
        document.body(document.addPage(after = first), RichParagraph.of("B"))
        assertEquals("A\n\nB\n", export(document, title = false).text)
    }

    @Test
    fun `an empty paragraph block adds nothing`() {
        val (document, page) = note()
        document.body(page, RichParagraph.of(""))
        assertTrue(export(document).isEmpty)
    }

    @Test
    fun `non latin text survives untouched`() {
        val (document, page) = note()
        document.body(page, RichParagraph.of("Příliš žluťoučký kůň — 数学"))
        assertTrue("Příliš žluťoučký kůň — 数学" in export(document, title = false).text)
    }
}
