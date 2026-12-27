package com.example.noteapp.core.export

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.isChainHead
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.RichParagraph

/**
 * The typed content of a page in the order a person reads it, shared by every exporter that turns
 * a page into *words* (plain text and Word) rather than into a picture.
 *
 * The page's flowing body comes first - it is the note's main text - and then whatever floats on
 * it (text boxes, sticky notes, tables), top to bottom and left to right by where it sits. Draw
 * order is not reading order: it is the order things were last brought forward.
 */
object ReadingOrder {

    sealed interface Block {
        val source: ObjectId

        /** Where it sits on the page, for ordering; null for the flowing body. */
        val bounds: RectPt?

        /** Flowing text, a text box or a sticky note. */
        data class Text(
            override val source: ObjectId,
            val paragraphs: List<RichParagraph>,
            override val bounds: RectPt?,
        ) : Block {
            val isFlowing: Boolean get() = bounds == null
        }

        data class Table(override val source: ObjectId, override val bounds: RectPt?) : Block
    }

    fun blocksOn(state: DocumentState, page: ObjectId): List<Block> {
        val body = mutableListOf<Block>()
        val floating = mutableListOf<Block>()
        for (child in state.children(page)) {
            when (state.typeOf(child)) {
                // A continuation frame shows its head's words again; only the head is read.
                ObjectTypes.TEXT_BLOCK -> if (state.isChainHead(child)) {
                    body += Block.Text(child, state.richParagraphsOf(child), bounds = null)
                }
                ObjectTypes.TEXT_BOX ->
                    floating += Block.Text(child, state.richParagraphsOf(child), state.transformOfObject(child).bounds)
                ObjectTypes.TABLE -> floating += Block.Table(child, state.transformOfObject(child).bounds)
            }
        }
        return body + floating.sortedWith(
            compareBy({ it.bounds?.top ?: 0f }, { it.bounds?.left ?: 0f }),
        )
    }
}
