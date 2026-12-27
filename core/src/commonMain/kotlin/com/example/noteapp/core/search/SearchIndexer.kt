package com.example.noteapp.core.search

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.NoteEntry

/**
 * Keeps a [SearchIndex] in step with the notes: loads what each note stored, and rebuilds what is
 * missing or older than the note.
 *
 * The expensive part - reading a note's text out of its document - is [read], supplied by the
 * caller, because it needs the note opened. Everything else is here and testable: which notes are
 * stale, what is written where, and that one unreadable note never stops the rest.
 */
class SearchIndexer(
    private val store: NoteStore,
    val index: SearchIndex,
    /** What a note without a title is called, so that it can be found by that. */
    private val untitled: () -> String = { "Untitled note" },
    /** The searchable text of a note: typed text, boxes, tables, recognised handwriting. */
    private val read: suspend (NoteId) -> NoteText,
) {
    /**
     * What a note says, and how its handwriting was read for it: [reading] is the
     * language and method, or empty when the handwriting was *not* read, for whatever reason.
     */
    class NoteText(val text: String, val reading: String = "")

    /**
     * Puts every note's stored text into the index and returns the notes whose text is missing or
     * older than the note, which [rebuild] should be asked about.
     *
     * [reading] is how handwriting can be read right now, or empty when it cannot. Text stored
     * without it is stale too, however new: a note last indexed before its language was on the
     * device has handwriting nobody has looked at, and nothing about the note itself will ever
     * say so.
     */
    fun load(notes: List<NoteEntry>, reading: String = ""): List<NoteEntry> {
        // Notes that left the library are the caller's to drop with [remove]; a load only adds.
        val stale = ArrayList<NoteEntry>()
        for (note in notes) {
            if (store.locks.isLocked(note.id)) { applyLocked(note); continue }
            val stored = runCatching { store.readSearchText(note.id) }.getOrNull()
            if (stored == null || stored.stampMillis < note.modifiedAtMillis || (reading.isNotEmpty() && stored.reading != reading)) {
                // Still searchable by title and by whatever text it had, while it waits.
                index.put(note.id.value, note.displayTitle(untitled()), stored?.text.orEmpty())
                stale += note
            } else {
                index.put(note.id.value, note.displayTitle(untitled()), stored.text)
            }
        }
        return stale
    }

    /**
     * Reads [note]'s text and stores it, without touching the index - the slow half, safe to run
     * where the index is not. Null when the note could not be read, which leaves what was there.
     */
    suspend fun fetch(note: NoteEntry, reader: suspend (NoteId) -> NoteText = read): String? {
        val read = try {
            reader(note.id)
        } catch (stopped: kotlinx.coroutines.CancellationException) {
            throw stopped
        } catch (error: Exception) {
            return null
        }
        runCatching { store.writeSearchText(note.id, note.modifiedAtMillis, read.text, read.reading) }
        return read.text
    }

    /** Puts text from [fetch] into the index: the quick half, for the caller to run under its lock. */
    fun apply(note: NoteEntry, text: String) = index.put(note.id.value, note.displayTitle(untitled()), text)

    /** All that can be found of a locked note is its title, whether or not it could be read right now. */
    fun applyLocked(note: NoteEntry) = apply(note, "")

    /** Reads [note]'s text, stores it, and indexes it. A failure leaves what was there. */
    suspend fun rebuild(note: NoteEntry): Boolean {
        if (store.locks.isLocked(note.id)) { applyLocked(note); return true }
        val text = fetch(note) ?: return false
        apply(note, text)
        return true
    }

    fun remove(noteId: NoteId) = index.remove(noteId.value)
}
