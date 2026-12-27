package com.example.noteapp.core.export

import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.ListCounter
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.RichParagraph

/** The text of a note, and how many blocks of it there were - so an empty result can be explained. */
data class PlainTextExport(val text: String, val blockCount: Int) {
    /** True when the note holds no typed text: handwriting is not converted (that is recognition). */
    val isEmpty: Boolean get() = blockCount == 0
}

/**
 * A note's typed text as a plain UTF-8 file.
 *
 * Only what was typed: handwriting is ink, and turning it into text is recognition, which is a
 * later milestone. Lists keep their markers, numbered lists are numbered as on screen
 * ([ListCounter] is the screen's own counting), and a table becomes tab-separated rows, which is
 * what pastes into a spreadsheet.
 */
object PlainTextExporter {

    fun export(
        state: DocumentState,
        title: String,
        selection: PageSelection = PageSelection.All,
        includeTitle: Boolean = true,
    ): PlainTextExport {
        val pageIds = state.pages()
        val wanted = when (selection) {
            PageSelection.All -> pageIds.indices.toSet()
            is PageSelection.Only -> selection.indices.toSet()
        }

        val blocks = mutableListOf<String>()
        for ((index, page) in pageIds.withIndex()) {
            if (index !in wanted) continue
            for (block in ReadingOrder.blocksOn(state, page)) {
                val text = when (block) {
                    is ReadingOrder.Block.Text -> textOf(block.paragraphs)
                    is ReadingOrder.Block.Table -> tableOf(state, block)
                }
                if (text.isNotBlank()) blocks += text
            }
        }

        val body = blocks.joinToString("\n\n")
        val text = if (includeTitle && title.isNotBlank() && blocks.isNotEmpty()) {
            "${title.trim()}\n\n$body"
        } else {
            body
        }
        return PlainTextExport(if (text.isEmpty()) text else text + "\n", blocks.size)
    }

    private fun textOf(paragraphs: List<RichParagraph>): String {
        val counter = ListCounter()
        val lines = paragraphs.map { paragraph ->
            val item = counter.next(paragraph.style)
            if (item == null) {
                paragraph.text
            } else {
                val marker = when {
                    item.kind == ListKind.CHECKBOX -> if (item.checked) "[x]" else "[ ]"
                    else -> item.text
                }
                "  ".repeat(item.level) + marker + " " + paragraph.text
            }
        }
        return lines.joinToString("\n").trimEnd('\n')
    }

    private fun tableOf(state: DocumentState, block: ReadingOrder.Block.Table): String =
        TableGrid.of(state, block.source).joinToString("\n") { row ->
            row.joinToString("\t") { cell -> cell.replace('\t', ' ').replace(Regex("\\s*\\n\\s*"), " ") }
        }.trimEnd()
}
