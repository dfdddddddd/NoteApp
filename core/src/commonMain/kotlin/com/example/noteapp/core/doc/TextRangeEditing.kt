package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TextPosition
import com.example.noteapp.core.text.TextRange

/**
 * Edits that span a range rather than a single paragraph.
 *
 * Each is one transaction, which is the point of their existing at all: typing over a selection has
 * to be one undo step, not a delete followed by an insert, and a selection spanning three
 * paragraphs out of five hundred has to write three objects rather than five hundred.
 *
 * Every function returns where the caret ends up. The caller cannot work that out afterwards -
 * once a multi-paragraph delete has joined two paragraphs, the offsets it would need are gone.
 */

/**
 * Removes everything in [range] and returns where the caret lands.
 *
 * A range inside one paragraph rewrites that paragraph. A range across several rewrites the first,
 * tombstones the ones wholly inside, and appends the tail of the last - so the cost is the number
 * of paragraphs the selection actually touches.
 */
fun NoteDocument.deleteTextRange(
    container: ObjectId,
    range: TextRange,
    label: String = "Delete",
    coalesceKey: String? = null,
): TextPosition = edit(label, coalesceKey) {
    val ids = state.paragraphIdsOf(container)
    if (ids.isEmpty() || range.isEmpty) return@edit range.start
    val paragraphs = ids.map { state.richParagraph(it) }
    val from = range.start.coercedInto(paragraphs)
    val to = range.end.coercedInto(paragraphs)

    if (from.paragraph == to.paragraph) {
        val updated = paragraphs[from.paragraph].delete(from.offset, to.offset)
        writeParagraph(ids[from.paragraph], updated)
        return@edit from
    }

    // The first paragraph's formatting wins the join, as it does in every word processor:
    // selecting from the middle of a heading into the body and deleting leaves a heading.
    val head = paragraphs[from.paragraph].substring(0, from.offset)
    val tail = paragraphs[to.paragraph]
        .substring(to.offset, paragraphs[to.paragraph].length)
    writeParagraph(ids[from.paragraph], head.append(tail))
    for (index in from.paragraph + 1..to.paragraph) delete(ids[index])
    from
}

/**
 * Inserts [text] at [at], splitting paragraphs at any newline it contains.
 *
 * Newlines in inserted text are real paragraph breaks rather than characters, because a paragraph
 * is an object here: storing a newline inside one would give it two lines that no paragraph style
 * could address separately and that a DOCX export could not represent.
 */
fun NoteDocument.insertText(
    container: ObjectId,
    at: TextPosition,
    text: String,
    style: CharacterStyle? = null,
    label: String = "Type",
    coalesceKey: String? = null,
): TextPosition = edit(label, coalesceKey) {
    if (text.isEmpty()) return@edit at
    insertInto(container, at, text, style)
}

/**
 * Replaces [range] with [text] in one transaction.
 *
 * What typing over a selection does, what an IME commit does, and - with a newline - what pressing
 * Return with text selected does. Doing any of them as a delete followed by an insert would be two
 * undo steps, so typing over a selection would need two presses of undo to get back.
 */
fun NoteDocument.replaceTextRange(
    container: ObjectId,
    range: TextRange,
    text: String,
    style: CharacterStyle? = null,
    label: String = "Type",
    coalesceKey: String? = null,
): TextPosition = edit(label, coalesceKey) {
    val ids = state.paragraphIdsOf(container)
    if (ids.isEmpty()) return@edit range.start
    val paragraphs = ids.map { state.richParagraph(it) }
    val from = range.start.coercedInto(paragraphs)
    val to = range.end.coercedInto(paragraphs)

    // The style to continue with is read before the deletion removes the run it came from.
    val inherited = style ?: paragraphs[from.paragraph].continuedStyleAt(from.offset)

    if (from != to) {
        if (from.paragraph == to.paragraph) {
            writeParagraph(
                ids[from.paragraph],
                paragraphs[from.paragraph].delete(from.offset, to.offset),
            )
        } else {
            val head = paragraphs[from.paragraph].substring(0, from.offset)
            val tail = paragraphs[to.paragraph]
                .substring(to.offset, paragraphs[to.paragraph].length)
            writeParagraph(ids[from.paragraph], head.append(tail))
            for (index in from.paragraph + 1..to.paragraph) delete(ids[index])
        }
    }
    if (text.isEmpty()) return@edit from
    insertInto(container, from, text, inherited)
}

/**
 * Replaces [range] with whole paragraphs, in one transaction.
 *
 * Pasting over a selection. One transaction for the same reason as [replaceTextRange].
 */
fun NoteDocument.replaceRangeWithParagraphs(
    container: ObjectId,
    range: TextRange,
    content: List<RichParagraph>,
    label: String = "Paste",
): TextPosition = edit(label) {
    val ids = state.paragraphIdsOf(container)
    if (ids.isEmpty()) return@edit range.start
    val paragraphs = ids.map { state.richParagraph(it) }
    val from = range.start.coercedInto(paragraphs)
    val to = range.end.coercedInto(paragraphs)

    if (from != to) {
        if (from.paragraph == to.paragraph) {
            writeParagraph(
                ids[from.paragraph],
                paragraphs[from.paragraph].delete(from.offset, to.offset),
            )
        } else {
            val head = paragraphs[from.paragraph].substring(0, from.offset)
            val tail = paragraphs[to.paragraph]
                .substring(to.offset, paragraphs[to.paragraph].length)
            writeParagraph(ids[from.paragraph], head.append(tail))
            for (index in from.paragraph + 1..to.paragraph) delete(ids[index])
        }
    }
    if (content.isEmpty()) return@edit from
    insertParagraphsInto(container, from, content)
}

/**
 * Inserts whole paragraphs at [at]. What a multi-paragraph paste does.
 *
 * The first pasted paragraph merges into the one the caret is in and the last keeps whatever
 * followed the caret, so pasting into the middle of a sentence does not leave the second half
 * stranded in a paragraph of its own.
 */
fun NoteDocument.insertParagraphs(
    container: ObjectId,
    at: TextPosition,
    content: List<RichParagraph>,
    label: String = "Paste",
): TextPosition = edit(label) {
    if (content.isEmpty()) return@edit at
    insertParagraphsInto(container, at, content)
}

/**
 * Inserts [text] at [at] inside an open transaction, splitting at newlines.
 *
 * The shared primitive behind every insertion. It exists so that a replace is one transaction
 * rather than two: the delete and the insert have to be in the same editor block, and the newline
 * handling must not be duplicated between them.
 */
private fun NoteDocument.Editor.insertInto(
    container: ObjectId,
    at: TextPosition,
    text: String,
    style: CharacterStyle?,
): TextPosition {
    val ids = state.paragraphIdsOf(container)
    if (ids.isEmpty()) return at
    val paragraphIndex = at.paragraph.coerceIn(0, ids.lastIndex)
    val id = ids[paragraphIndex]
    val existing = state.richParagraph(id)
    val offset = at.offset.coerceIn(0, existing.length)

    val lines = text.split('\n')
    if (lines.size == 1) {
        writeParagraph(id, existing.insert(offset, text, style))
        return TextPosition(paragraphIndex, offset + text.length)
    }

    val (head, tail) = existing.splitAt(offset)
    writeParagraph(id, head.insert(head.length, lines.first(), style))
    var previous = id
    var landed = TextPosition(paragraphIndex, head.length + lines.first().length)

    for ((index, line) in lines.withIndex()) {
        if (index == 0) continue
        val isLast = index == lines.lastIndex
        // The final line joins what the split left over, so the caret lands between them and the
        // second half of an interrupted sentence is not stranded in a paragraph of its own.
        val content = if (isLast) tail.insert(0, line, style) else RichParagraph(
            text = line,
            style = existing.style,
        )
        previous = createParagraph(container, content, after = previous)
        landed = TextPosition(paragraphIndex + index, line.length)
    }
    return landed
}

/** [insertParagraphs] inside an open transaction. See [insertInto]. */
private fun NoteDocument.Editor.insertParagraphsInto(
    container: ObjectId,
    at: TextPosition,
    content: List<RichParagraph>,
): TextPosition {
    val ids = state.paragraphIdsOf(container)
    if (ids.isEmpty() || content.isEmpty()) return at
    val index = at.paragraph.coerceIn(0, ids.lastIndex)
    val id = ids[index]
    val existing = state.richParagraph(id)
    val offset = at.offset.coerceIn(0, existing.length)
    val (head, tail) = existing.splitAt(offset)

    if (content.size == 1) {
        writeParagraph(id, head.append(content.first()).append(tail))
        return TextPosition(index, head.length + content.first().length)
    }

    writeParagraph(id, head.append(content.first()))
    var previous = id
    for (paragraph in content.subList(1, content.size - 1)) {
        previous = createParagraph(container, paragraph, after = previous)
    }
    val last = content.last()
    createParagraph(container, last.append(tail), after = previous)
    return TextPosition(index + content.size - 1, last.length)
}

/** The paragraphs covered by [range], as standalone content. What copy produces. */
fun DocumentState.textIn(container: ObjectId, range: TextRange): List<RichParagraph> {
    if (range.isEmpty) return emptyList()
    val paragraphs = richParagraphsOf(container)
    if (paragraphs.isEmpty()) return emptyList()
    val from = range.start.coercedInto(paragraphs)
    val to = range.end.coercedInto(paragraphs)
    if (from.paragraph == to.paragraph) {
        return listOf(paragraphs[from.paragraph].substring(from.offset, to.offset))
    }
    val result = mutableListOf<RichParagraph>()
    result += paragraphs[from.paragraph]
        .substring(from.offset, paragraphs[from.paragraph].length)
    for (index in from.paragraph + 1 until to.paragraph) result += paragraphs[index]
    result += paragraphs[to.paragraph].substring(0, to.offset)
    return result
}

/**
 * Rewrites character styles across [range].
 *
 * One transaction covering every paragraph the range touches, so making a sentence bold is one
 * undo step however many paragraphs it spans.
 */
fun NoteDocument.restyleTextRange(
    container: ObjectId,
    range: TextRange,
    label: String = "Format",
    transform: (CharacterStyle) -> CharacterStyle,
) = edit(label) {
    val ids = state.paragraphIdsOf(container)
    if (ids.isEmpty() || range.isEmpty) return@edit
    val paragraphs = ids.map { state.richParagraph(it) }
    val from = range.start.coercedInto(paragraphs)
    val to = range.end.coercedInto(paragraphs)
    for (index in from.paragraph..to.paragraph) {
        val paragraph = paragraphs.getOrNull(index) ?: continue
        val lower = if (index == from.paragraph) from.offset else 0
        val upper = if (index == to.paragraph) to.offset else paragraph.length
        if (upper <= lower) continue
        writeParagraph(ids[index], paragraph.restyle(lower, upper, transform))
    }
}

/**
 * Rewrites paragraph styles across [range].
 *
 * A transform rather than a value, so that "indent" and "make these bullets" are expressible
 * without the caller having to read each paragraph's current style first - which would also be
 * wrong, since a range may cover paragraphs at different indents.
 */
fun NoteDocument.restyleParagraphsIn(
    container: ObjectId,
    range: TextRange,
    label: String = "Format paragraph",
    transform: (ParagraphStyle) -> ParagraphStyle,
) = edit(label) {
    val ids = state.paragraphIdsOf(container)
    if (ids.isEmpty()) return@edit
    val paragraphs = ids.map { state.richParagraph(it) }
    val from = range.start.coercedInto(paragraphs)
    val to = range.end.coercedInto(paragraphs)
    for (index in from.paragraph..to.paragraph) {
        val paragraph = paragraphs.getOrNull(index) ?: continue
        val updated = transform(paragraph.style)
        if (updated != paragraph.style) {
            writeParagraph(ids[index], paragraph.copy(style = updated))
        }
    }
}
