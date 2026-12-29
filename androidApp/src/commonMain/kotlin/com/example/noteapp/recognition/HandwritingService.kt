package com.example.noteapp.recognition

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.brushOf
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.transformOf
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.loadStroke
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.NoteMaths
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.recognition.EquationReader
import com.example.noteapp.core.recognition.HandwritingIndexer
import com.example.noteapp.core.recognition.HandwritingRecognizer
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.recognition.ReadWriting
import com.example.noteapp.core.recognition.WritingToText
import com.example.noteapp.core.recognition.forRecognition

/**
 * Reads a note's handwriting and remembers the reading.
 *
 * In the background when [automatic], or when somebody asks. With the language's model not on the
 * device, or in the background when only asking counts, it reads nothing new and hands back what
 * was read before - so old handwriting stays searchable - and says so in [Reading.method].
 *
 * ## Never in the way of the pen
 *
 * The note may be open and being written in. Nothing here holds the document for longer than it
 * takes to list one page or to load a handful of strokes, a page that has not changed is not
 * loaded at all, and the reading itself - the slow part - holds nothing.
 */
class HandwritingService(
    private val store: NoteStore,
    private val recognizer: HandwritingRecognizer,
    private val automatic: () -> Boolean,
    private val language: () -> String,
    /** Reads what may be an equation, or null where that is not done. */
    private val maths: (suspend (List<InkStroke>, List<SignCorrection>) -> MathReading?)? = null,
) {
    class Reading(
        /** What is known about the note's handwriting, or null if nothing is. */
        val recognition: NoteRecognition?,
        /** How it was read, as [methodNow] would say it, or empty when it is not up to date. */
        val method: String,
        /** Lines the recogniser failed on - a fault, not a scribble it could make nothing of. */
        val failed: Int = 0,
    )

    /** How handwriting is read in the background right now, or empty when it is not. */
    suspend fun methodNow(): String {
        if (!automatic()) return ""
        val tag = language()
        return if (recognizer.isReady(tag)) methodFor(tag) else ""
    }

    /**
     * @param cache the ink of a note that is on screen: what it has in memory is used, not loaded
     * @param asked read even when handwriting is only read on request
     * @param beforeEach see [HandwritingIndexer.update]
     */
    suspend fun update(
        note: NoteStore.OpenNote,
        cache: PageInkCache? = null,
        asked: Boolean = false,
        beforeEach: suspend () -> Unit = {},
    ): Reading {
        val previous = runCatching { store.readRecognition(note.noteId) }.getOrNull()
        val tag = language()
        if (!(asked || automatic()) || !recognizer.isReady(tag)) return Reading(previous, "")

        val pages = note.withDocumentLock { note.state.pages() }.map { pageOf(note, it, cache) }
        val outcome = HandwritingIndexer.update(pages, previous, recognizer, tag, beforeEach, { soFar -> runCatching { store.writeRecognition(note.noteId, soFar) } }, equationsOf(note.noteId))
        if (outcome.recognition != previous) {
            runCatching { store.writeRecognition(note.noteId, outcome.recognition) }
        }
        return Reading(outcome.recognition, if (outcome.failed == 0) methodFor(tag) else "", outcome.failed)
    }

    /** Reads [ink] to be typed. The language's model has to be here already. Null when nothing can be made of it. */
    suspend fun readForTyping(ink: List<InkStroke>): ReadWriting? = WritingToText.read(ink, recognizer, language())

    private fun equationsOf(id: NoteId): EquationReader? = maths?.let { read ->
        val corrected = runCatching { store.readMaths(id) }.getOrNull() ?: NoteMaths()
        object : EquationReader {
            override val stamp = corrected.corrections.toString()
            override fun stampOf(strokeIds: List<String>) = corrected.about(strokeIds).toString()
            override suspend fun read(ink: List<InkStroke>) = read(ink, corrected.about(ink.map { it.id }))
        }
    }

    private fun pageOf(note: NoteStore.OpenNote, page: ObjectId, cache: PageInkCache?): HandwritingIndexer.PageInk =
        note.withDocumentLock {
            val state = note.state
            val ids = state.strokesOn(page)
            val stamp = HandwritingIndexer.pageStampOf(
                ids.map { "${it.value} ${state.strokeDataIdOf(it)} ${state.transformOf(it)} ${state.brushOf(it).run { drawsBeneathInk || isTape }}" },
            )
            HandwritingIndexer.PageInk(page.value, stamp) { strokesOf(note, page, ids, cache) }
        }

    private fun strokesOf(note: NoteStore.OpenNote, page: ObjectId, ids: List<ObjectId>, cache: PageInkCache?): HandwritingIndexer.PageInk.Ink {
        val loaded = if (cache != null && cache.holds(note, page)) {
            cache.strokesInDrawOrder(page)
        } else {
            // A few at a time, so that a stroke being finished meanwhile waits for a few files to
            // be read and not for a thousand.
            ids.chunked(STROKES_AT_ONCE).flatMap { some ->
                note.withDocumentLock { some.mapNotNull { runCatching { note.loadStroke(it) }.getOrNull() } }
            }
        }
        return HandwritingIndexer.PageInk.Ink(loaded.forRecognition(), isWhole = loaded.size >= ids.size)
    }

    private fun methodFor(tag: String) = "$tag/${HandwritingIndexer.METHOD}" + if (maths == null) "" else "/${HandwritingIndexer.MATHS_METHOD}"

    private companion object {
        const val STROKES_AT_ONCE = 16
    }
}
