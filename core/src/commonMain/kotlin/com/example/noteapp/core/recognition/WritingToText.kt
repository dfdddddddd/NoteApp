package com.example.noteapp.core.recognition

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTextBoxIn
import com.example.noteapp.core.doc.groupOf
import com.example.noteapp.core.doc.isLocked
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun

/**
 * Handwriting that was read to be typed text.
 *
 * Only the strokes that were read are in it. A drawing among the words, or a line the recogniser made nothing of, is not,
 * and so stays on the page as it is.
 */
class ReadWriting(val text: String, val strokes: List<ObjectId>, val bounds: RectPt, val lineHeight: Float, /** Strokes that were not read. */ val left: Int)

object WritingToText {
    /** Reads [ink], line by line. Null when none of it can be read; a line that fails is left out, not everything. */
    suspend fun read(ink: List<InkStroke>, recognizer: HandwritingRecognizer, language: String): ReadWriting? {
        val lines = StrokeGrouper.group(ink).mapNotNull { group ->
            val read = try {
                recognizer.recognise(group, language)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                null
            }
            read?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { RecognisedBlock(group.strokeIds, group.bounds, it, language = language, stamp = "") }
        }
        if (lines.isEmpty()) return null
        val heights = lines.map { it.bounds.height }.sorted()
        return ReadWriting(
            text = NoteRecognition(pages = mapOf("" to lines)).text(),
            strokes = lines.flatMap { it.strokeIds }.map(::ObjectId),
            bounds = lines.map { it.bounds }.reduce(RectPt::union),
            lineHeight = heights[heights.size / 2],
            left = ink.size - lines.sumOf { it.strokeIds.size },
        )
    }

    /** Letters about as large as the writing: its height is from the top of an l to the bottom of a g, which is more than their size. */
    fun sizeFor(lineHeight: Float): Float = kotlin.math.round((lineHeight * 0.75f).coerceIn(10f, 48f))
}

/**
 * Puts [text] on [page] as a text box, as large as what was [read], and takes the strokes away unless they are [kept]; then
 * it goes below them. One step to undo. [pageWidth] is how far it may reach.
 */
fun NoteDocument.typeWriting(page: ObjectId, read: ReadWriting, text: String, kept: Boolean, pageWidth: Float? = null): ObjectId? {
    val lines = text.trim().lines()
    if (lines.all { it.isBlank() }) return null
    val style = CharacterStyle(sizePoints = WritingToText.sizeFor(read.lineHeight))
    // Typed letters can be wider than written ones, and a box that is too narrow breaks every line in two.
    val wanted = (read.bounds.width * 1.3f).coerceAtLeast(LEAST_WIDTH)
    val left = if (pageWidth == null) read.bounds.left else read.bounds.left.coerceIn(0f, (pageWidth - LEAST_WIDTH).coerceAtLeast(0f))
    val width = if (pageWidth == null) wanted else wanted.coerceAtMost(pageWidth - left)
    val top = if (kept) read.bounds.bottom + read.lineHeight / 2f else read.bounds.top
    val strokes = read.strokes.filter { state.typeOf(it) == ObjectTypes.STROKE && !state.isDeleted(it) && !state.isLocked(it) && state.parentOf(it) == page }
    val group = strokes.mapNotNull(state::groupOf).distinct().singleOrNull()
    return edit("Turn into text") {
        val paragraphs = lines.map { RichParagraph(it, if (it.isEmpty()) emptyList() else listOf(StyleRun(0, it.length, style))) }
        val box = addTextBoxIn(page, RectPt(left, top, left + width, top + read.bounds.height), paragraphs)
        if (group != null) set(box, Fields.GROUP, FieldValue.Ref(group))
        if (!kept) strokes.forEach { delete(it) }
        box
    }
}

private const val LEAST_WIDTH = 120f
