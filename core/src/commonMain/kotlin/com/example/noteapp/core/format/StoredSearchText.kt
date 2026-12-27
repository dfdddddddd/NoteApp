package com.example.noteapp.core.format

/**
 * A note's searchable text as stored in `index/search.txt`.
 *
 * @param stampMillis the note's modification time when it was stored: older than the note is stale
 * @param reading how the handwriting in it was read - language and method - or empty when it had
 *   not been, which is also what a file from before this was recorded says
 */
data class StoredSearchText(val stampMillis: Long, val text: String, val reading: String = "")
