package com.example.noteapp.core.library

import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * What was removed for good here and has yet to be removed elsewhere.
 *
 * Deletion is the one thing sync must never guess. A note that is missing may have been deleted, or
 * the folder it is in may be unreadable for a moment, or the index may have been lost - and only the
 * first of those should reach the other devices. So it is written down when it is done, by the code
 * that does it, and nothing is ever concluded from an absence.
 */
class PurgeLog(private val fileSystem: FileSystem, private val path: Path) {
    data class Purged(val notes: Set<NoteId>, val folders: Set<FolderId>)

    fun note(id: NoteId) = add("+n ${id.value}")

    fun folder(id: FolderId) = add("+f ${id.value}")

    fun read(): Purged {
        val notes = mutableSetOf<NoteId>()
        val folders = mutableSetOf<FolderId>()
        for (line in runCatching { fileSystem.read(path) { readUtf8() }.lines() }.getOrElse { emptyList() }) {
            val id = line.drop(3)
            when (line.take(3)) {
                "+n " -> notes += NoteId(id)
                "-n " -> notes -= NoteId(id)
                "+f " -> folders += FolderId(id)
                "-f " -> folders -= FolderId(id)
            }
        }
        return Purged(notes, folders)
    }

    /**
     * Notes that [passedOn] has been passed on.
     *
     * Added to the end, like everything here, rather than taken out: something may be deleted while
     * this is going on, and rewriting the file would lose it.
     */
    fun done(passedOn: Purged) {
        val lines = passedOn.notes.map { "-n ${it.value}" } + passedOn.folders.map { "-f ${it.value}" }
        if (lines.isNotEmpty()) add(lines.joinToString("\n"))
    }

    /** Not being able to write this must not stop a deletion: then the note stays elsewhere. */
    private fun add(line: String) {
        runCatching {
            path.parent?.let { fileSystem.createDirectories(it) }
            fileSystem.appendingSink(path).buffer().use { it.writeUtf8(line + "\n") }
        }
    }
}
