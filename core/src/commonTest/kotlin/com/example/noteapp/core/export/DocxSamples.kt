package com.example.noteapp.core.export

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.mergeTableCells
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setCellStyle
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.doc.setTableSpec
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.BaselineShift
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.CellStyle
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ListMarkerStyle
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.TextFrameSpec

/** A note with one of everything the Word exporter has to carry, shared by its tests and its samples. */
internal object DocxSamples {

    class Sample(val document: NoteDocument, val layout: CanvasLayout)

    fun layoutOf(document: NoteDocument, mode: CanvasMode = CanvasMode.PAGED): CanvasLayout =
        CanvasLayout.of(
            mode,
            document.state.pages().map { PageDescriptor(it, document.state.pageSize(it), BackgroundSpec.BLANK) },
        )

    private fun NoteDocument.write(block: ObjectId, vararg paragraphs: RichParagraph) {
        val first = state.paragraphIdsOf(block).first()
        setParagraph(first, paragraphs.first())
        paragraphs.drop(1).fold(first) { after, p -> addParagraph(block, p, after) }
    }

    private fun list(kind: ListKind, text: String, level: Int = 0, marker: ListMarkerStyle = ListMarkerStyle.AUTO, restart: Int? = null, checked: Boolean = false) =
        RichParagraph.of(
            text,
            ParagraphStyle(listKind = kind, listLevel = level, listMarker = marker, listRestartAt = restart, checked = checked),
        )

    fun kitchenSink(): Sample {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Kitchen sink")
        val page = document.state.firstPage()!!
        val body = document.addTextBlock(page)

        val styled = RichParagraph(
            text = "Bold italic underline red marked sup & sub <tag> \"quote\"",
            runs = listOf(
                StyleRun(0, 4, CharacterStyle(bold = true)),
                StyleRun(5, 11, CharacterStyle(italic = true)),
                StyleRun(12, 21, CharacterStyle(underline = true)),
                StyleRun(22, 25, CharacterStyle(color = ArgbColor.of(0xFF, 0xCC, 0x00, 0x00))),
                StyleRun(26, 32, CharacterStyle(highlight = ArgbColor.of(0xFF, 0xFF, 0xEB, 0x3B))),
                StyleRun(33, 36, CharacterStyle(baseline = BaselineShift.SUPERSCRIPT)),
            ),
        )
        val linked = RichParagraph(
            text = "web link and a file link and mail",
            runs = listOf(
                StyleRun(0, 8, CharacterStyle(linkHref = "https://example.com/a?b=1&c=2")),
                StyleRun(15, 24, CharacterStyle(linkHref = "file:///etc/passwd")),
                StyleRun(29, 33, CharacterStyle(linkHref = "mailto:me@example.com")),
            ),
        )
        document.write(
            body,
            RichParagraph.of("Title of the note", ParagraphStyle(role = StyleRole.TITLE)),
            RichParagraph.of("A heading", ParagraphStyle(role = StyleRole.HEADING_1)),
            RichParagraph.of("A smaller heading", ParagraphStyle(role = StyleRole.HEADING_2)),
            RichParagraph(
                text = "Heading with plain words",
                runs = listOf(StyleRun(13, 18, CharacterStyle(bold = false))),
                style = ParagraphStyle(role = StyleRole.HEADING_3),
            ),
            styled,
            linked,
            RichParagraph.of("Příliš žluťoučký kůň úpěl ďábelské ódy — 数学 ✓"),
            RichParagraph.of("Centred", ParagraphStyle(align = TextAlign.CENTER)),
            RichParagraph.of("Right aligned", ParagraphStyle(align = TextAlign.END)),
            RichParagraph.of("Justified text that goes on for long enough to need more than a single line when set on a page.", ParagraphStyle(align = TextAlign.JUSTIFY)),
            RichParagraph.of("A quotation", ParagraphStyle(role = StyleRole.QUOTE)),
            RichParagraph.of("val x = 1", ParagraphStyle(role = StyleRole.CODE)),
            list(ListKind.NUMBERED, "first"),
            list(ListKind.NUMBERED, "second"),
            list(ListKind.NUMBERED, "nested a", level = 1),
            list(ListKind.NUMBERED, "nested b", level = 1),
            list(ListKind.NUMBERED, "third"),
            RichParagraph.of("prose interrupts"),
            list(ListKind.NUMBERED, "again one"),
            list(ListKind.BULLET, "bullet"),
            list(ListKind.BULLET, "inner bullet", level = 1),
            list(ListKind.NUMBERED, "roman", marker = ListMarkerStyle.LOWER_ROMAN),
            list(ListKind.CHECKBOX, "to do"),
            list(ListKind.CHECKBOX, "done", checked = true),
        )

        val table = document.addTable(page, RectPt(0f, 400f, 360f, 480f), TableSpec.of(rows = 3, columns = 3, widthPoints = 360f))
        fun type(row: Int, column: Int, text: String) =
            document.setParagraph(document.state.paragraphIdsOf(document.state.cellAt(table, row, column)!!).first(), RichParagraph.of(text))
        type(0, 0, "Wide header"); type(1, 0, "Tall"); type(1, 1, "B & B"); type(2, 2, "end")
        document.mergeTableCells(table, CellPosition(0, 0), CellPosition(0, 1))
        document.mergeTableCells(table, CellPosition(1, 0), CellPosition(2, 0))
        document.setCellStyle(listOf(document.state.cellAt(table, 1, 1)!!), CellStyle(fill = ArgbColor.of(0xFF, 0xDD, 0xEE, 0xFF)))
        document.setTableSpec(table, document.state.tableSpecOf(table).copy(headerRow = true))

        document.addTextBox(
            page,
            RectPt(300f, 600f, 500f, 700f),
            frame = TextFrameSpec.sticky(ArgbColor.of(0xFF, 0xFF, 0xF1, 0x76)),
            initial = RichParagraph.of("A sticky note"),
        )

        val second = document.addPage(after = page)
        document.write(document.addTextBlock(second), RichParagraph.of("Second page"))

        return Sample(document, layoutOf(document))
    }
}
