package com.example.noteapp.core.format

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.withNoteLock
import okio.FileSystem
import okio.IOException
import okio.Path

/**
 * Strokes that are not in their note's folder yet: they are in one of this app's own first, and are taken over a moment later.
 *
 * On Android a folder the user can see is written to by way of another program. That takes 13 ms a stroke and up to 57, every time the
 * pen is lifted, against half a millisecond here. So a stroke is safe here before anything names it, as it always was in the note's folder,
 * and [settle] puts it where it belongs. What the app was killed over is still here the next time, and is taken over then.
 *
 * What is in here comes before what is in the note's folder, where the same stroke may be written halfway.
 */
internal class NewInk(
    private val files: FileSystem,
    private val folder: Path,
    /** Held for a moment, to look at [names]. The pen waits for it. */
    private val guard: NoteLock,
    /** Held for as long as it takes. The pen never waits for it. */
    private val moving: NoteLock,
) {
    private val names = HashMap<NoteId, LinkedHashSet<String>>()

    private fun of(note: NoteId): LinkedHashSet<String> = names.getOrPut(note) {
        files.listOrNull(folder / note.value).orEmpty().mapTo(LinkedHashSet()) { it.name.removeSuffix(NoteStore.STROKE_EXTENSION) }
    }

    private fun path(note: NoteId, stroke: String) = folder / note.value / "$stroke${NoteStore.STROKE_EXTENSION}"

    /** False when it could not be stored, and has to go to the note's folder at once. */
    fun write(note: NoteId, stroke: String, bytes: ByteArray): Boolean {
        val path = path(note, stroke)
        try {
            try {
                files.write(path) { write(bytes) }
            } catch (_: IOException) {
                files.createDirectories(path.parent!!)
                files.write(path) { write(bytes) }
            }
        } catch (_: IOException) {
            runCatching { files.delete(path, mustExist = false) }
            return false
        }
        guard.withNoteLock { of(note) += stroke }
        return true
    }

    fun read(note: NoteId, stroke: String): ByteArray? {
        if (stroke !in guard.withNoteLock { of(note) }) return null
        // Taken over at this moment, and in the note's folder by now.
        return try { files.read(path(note, stroke)) { readByteArray() } } catch (_: IOException) { null }
    }

    fun has(note: NoteId, stroke: String): Boolean = guard.withNoteLock { stroke in of(note) }
    fun isEmpty(note: NoteId): Boolean = guard.withNoteLock { of(note).isEmpty() }

    /** Those with something in here, also from before the app was started. */
    fun notes(): List<NoteId> = files.listOrNull(folder).orEmpty().map { NoteId(it.name) }

    /** Hands over all there is of [note]. When [store] fails, that stroke and the ones after it stay. */
    fun settle(note: NoteId, store: (stroke: String, bytes: ByteArray) -> Unit) {
        if (isEmpty(note)) return
        moving.withNoteLock {
            for (stroke in guard.withNoteLock { of(note).toList() }) {
                val path = path(note, stroke)
                if (files.exists(path)) {
                    store(stroke, files.read(path) { readByteArray() })
                    files.delete(path)
                }
                guard.withNoteLock { of(note) -= stroke }
            }
        }
    }

    /** The note is deleted, or replaced by another. */
    fun forget(note: NoteId): Unit = moving.withNoteLock {
        guard.withNoteLock { names[note] = LinkedHashSet() }
        runCatching { files.deleteRecursively(folder / note.value) }
    }
}
