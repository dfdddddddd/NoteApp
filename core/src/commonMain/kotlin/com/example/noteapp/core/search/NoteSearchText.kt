package com.example.noteapp.core.search

import com.example.noteapp.core.doc.describedImagesOn
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.plainText
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.oplog.DocumentState

/**
 * Everything in a note that a search should be able to find: the text typed into its pages, boxes,
 * sticky notes and tables, what its pictures are described as, then whatever handwriting recognition has read from its ink.
 *
 * One string, parts separated by newlines. Titles are not here - the library has them already and
 * ranks a title match above a body match.
 */
object NoteSearchText {
    /**
     * Stands between what a note says and [NoteRecognition.otherReadings]: found by a search like
     * the rest, but never shown as the words around a match. A control character, so it cannot be
     * in what anybody typed.
     */
    const val OTHER_READINGS: Char = '\u001E'

    fun of(state: DocumentState, recognised: NoteRecognition? = null): String {
        val written = recognised?.text().orEmpty()
        val described = state.pages().flatMap(state::describedImagesOn).map { it.altText }
        val typed = (listOf(state.plainText()).filter(String::isNotEmpty) + described).joinToString("\n")
        val text = when {
            typed.isEmpty() -> written
            written.isEmpty() -> typed
            else -> typed + "\n" + written
        }
        val others = recognised?.let { listOf(it.otherReadings(), it.equations()).filter(String::isNotEmpty).joinToString("\n") }.orEmpty()
        return if (others.isEmpty()) text else text + OTHER_READINGS + others
    }
}
