package com.example.noteapp.core.library

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJsonPretty
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.withNoteLock
import com.example.noteapp.core.doc.ArgbColor
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okio.FileSystem
import okio.IOException
import okio.Path

/**
 * What the index alone knows - the folders, which note is in which, favourites, the trash - written
 * down beside the notes.
 *
 * The index is a database in storage private to one install. The notes outlive that: they stay when the
 * app is removed, and an app signed with another key finds them. Without this file it would find them
 * all in one heap, with the ones thrown away among them.
 *
 * The file names the index that wrote it. The one that did has nothing to learn from it: the index is
 * the truth and the file its copy. Any other - made anew after a reinstall, or an app's that was not
 * used for a while - takes it in before it writes its own.
 */
class LibraryShelf(
    private val fileSystem: FileSystem,
    private val path: Path,
    private val repository: LibraryRepository,
    private val lock: NoteLock = NoOpNoteLock,
    private val random: Random = Random.Default,
    /** Whether a note's files are there. */
    private val isThere: (NoteId) -> Boolean = { true },
) {
    @Serializable
    private data class Content(val writer: String = "", val folders: List<Folder> = emptyList(), val notes: Map<String, Note> = emptyMap())

    @Serializable
    private data class Folder(
        val id: String, val name: String, val parent: String? = null, val color: String? = null, val order: String = "",
        val created: Long = 0, val modified: Long = 0, val trashed: Long? = null,
    )

    @Serializable
    private data class Note(
        val folder: String? = null, val favourite: Boolean = false, val cover: String? = null, val opened: Long? = null, val trashed: Long? = null,
        val watch: Boolean = false,
    )

    private var isTakenIn = false
    private var written: Content? = null

    /** Call once at start, when every note there is is in the index, and before [save]. */
    fun takeIn(): Unit = lock.withNoteLock {
        if (isTakenIn) return
        val there = try {
            if (fileSystem.exists(path)) NoteJsonPretty.decodeFromString(Content.serializer(), fileSystem.read(path) { readUtf8() }) else null
        } catch (_: SerializationException) {
            damaged()
        } catch (_: IllegalArgumentException) {
            damaged()
        } catch (_: IOException) {
            // It may be readable the next time. Nothing is written over it until then.
            return
        }
        if (there != null && there.writer != repository.shelfMark) repository.atOnce { learn(there) }
        written = there
        isTakenIn = true
    }

    /** Kept for a person to look at. */
    private fun damaged(): Content? {
        runCatching { fileSystem.atomicMove(path, path.parent!! / "${path.name}.damaged") }
        return null
    }

    private fun learn(there: Content) {
        for (row in there.folders) {
            val here = repository.folder(FolderId(row.id))
            if (here == null || here.modifiedAtMillis <= row.modified) repository.upsertFolder(row.entry())
        }
        // Removed for good with the other app.
        for (row in repository.everyNote()) if (row.id.value !in there.notes && !isThere(row.id)) repository.dropNote(row.id)
        for ((id, said) in there.notes) {
            val here = repository.note(NoteId(id)) ?: continue
            repository.upsertNote(
                here.copy(
                    folderId = said.folder?.let(::FolderId),
                    favourite = said.favourite,
                    onWatch = said.watch,
                    coverColor = said.cover?.let(::colorOf),
                    openedAtMillis = listOfNotNull(said.opened, here.openedAtMillis).maxOrNull(),
                    // The trash is emptied after a time, so what was worked on since is not in it.
                    trashedAtMillis = said.trashed?.takeIf { it >= here.modifiedAtMillis },
                ),
            )
        }
    }

    /** Writes the file when something in it is different. Never throws: the next change tries again. */
    fun save(): Unit = lock.withNoteLock {
        if (!isTakenIn) return
        runCatching {
            val mark = repository.shelfMark ?: Base62.random(MARK_LENGTH, random).also { repository.shelfMark = it }
            val now = Content(
                mark,
                repository.everyFolder().sortedBy { it.id.value }.map { it.row() },
                repository.everyNote().sortedBy { it.id.value }.associate { it.id.value to it.row() },
            )
            if (now == written) return
            path.parent?.let(fileSystem::createDirectories)
            val temporary = path.parent!! / "${path.name}.tmp"
            fileSystem.write(temporary) { writeUtf8(NoteJsonPretty.encodeToString(Content.serializer(), now)) }
            fileSystem.atomicMove(temporary, path)
            written = now
        }
    }

    private fun Folder.entry() = FolderEntry(FolderId(id), name, parent?.let(::FolderId), color?.let(::colorOf), order, created, modified, trashed)
    private fun FolderEntry.row() = Folder(id.value, name, parentId?.value, color?.toHex(), orderKey, createdAtMillis, modifiedAtMillis, trashedAtMillis)
    private fun NoteEntry.row() = Note(folderId?.value, favourite, coverColor?.toHex(), openedAtMillis, trashedAtMillis, onWatch)
    private fun colorOf(hex: String): ArgbColor? = runCatching { ArgbColor.parse(hex) }.getOrNull()

    companion object {
        const val FILE_NAME: String = "library.json"
        private const val MARK_LENGTH = 16
    }
}
