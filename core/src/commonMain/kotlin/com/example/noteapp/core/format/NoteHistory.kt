package com.example.noteapp.core.format

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.stats.TimeStats
import kotlin.random.Random
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The earlier versions of notes: keeping them, looking at them, going back to them.
 *
 * On this device only. A version names the note's own stroke and picture files instead of copying
 * them, and [NoteStore.OpenNote.collectGarbage] asks before it deletes one.
 */
class NoteHistory(
    private val store: NoteStore,
    private val sessions: NoteSessions,
    private val clock: Clock,
    private val actor: () -> ActorId,
    private val zone: TimeStats.ZoneOffset,
    private val random: Random = Random.Default,
) {
    /** One at a time: two holders leaving a note together must not keep the same version twice. */
    private val mutex = Mutex()

    /** Newest first. */
    suspend fun versions(id: NoteId): List<NoteVersion> = mutex.withLock { if (store.exists(id)) store.versionsOf(id).list() else emptyList() }

    /**
     * Keeps the note as it is now, unless the last version is already that. With a [name], the
     * version - the new one or that last one - is given it, and stays for good.
     *
     * @return the version that says how the note is now, or null for a note with nothing in it.
     */
    suspend fun keep(id: NoteId, name: String? = null): NoteVersion? = mutex.withLock {
        if (!store.exists(id)) return null
        val newest = store.versionsOf(id).list().firstOrNull()
        // A closed note that was not edited since need not be opened to find that out.
        if (newest != null && name == null && id !in sessions.openNoteIds() && store.readManifest(id).modifiedAtMillis == newest.editedAtMillis) {
            return newest
        }
        holding(id) { note ->
            if (newest != null && name == null && note.modifiedAtMillis == newest.editedAtMillis) newest else keep(note, name)
        }
    }

    /** Goes by what is in the note, not by when: changes from another device can be older than the last ones here. */
    private fun keep(note: NoteStore.OpenNote, name: String? = null): NoteVersion? {
        val files = store.versionsOf(note.noteId)
        val earlier = files.list()
        val newest = earlier.firstOrNull()
        val (content, manifest) = note.withDocumentLock { VersionContent.of(note.state) to note.manifest() }
        if (content.isEmpty && name == null && newest == null) return null
        val encoded = content.encode()
        val digest = VersionFiles.digestOf(encoded)
        if (newest?.digest == digest) {
            if (name == null) return newest
            files.rename(newest.id, name)
            return newest.copy(name = name)
        }
        // Never before the last one, even if the clock was set back: the list is in this order.
        val now = maxOf(clock.nowMillis(), (newest?.keptAtMillis ?: 0L) + 1)
        val kept = NoteVersion(
            id = VersionFiles.newId(now, random), editedAtMillis = manifest.modifiedAtMillis, keptAtMillis = now,
            title = manifest.title, pageCount = manifest.pageCount, strokeCount = manifest.strokeCount,
            digest = digest, name = name?.trim()?.ifEmpty { null },
        )
        files.write(kept, encoded)
        VersionThinning.toDrop(listOf(kept) + earlier, now, zone).forEach { files.delete(it.id) }
        return kept
    }

    /** Keeps every note that is open, for when the app may not get to it later. */
    suspend fun keepOpenNotes() {
        for (id in sessions.openNoteIds()) runCatching { keep(id) }
    }

    /** Null or blank takes the name away again. */
    suspend fun rename(id: NoteId, version: String, name: String?) = mutex.withLock { store.versionsOf(id).rename(version, name) }

    suspend fun delete(id: NoteId, version: String) = mutex.withLock { store.versionsOf(id).delete(version) }

    /** Opens a version to look at. Nothing done to it is kept; close it all the same. */
    suspend fun open(id: NoteId, version: String): NoteStore.OpenNote = mutex.withLock {
        store.openVersion(id, store.versionsOf(id).content(version), actor())
    }

    /**
     * Makes the note what it was in [version], as one change like any other: it can be undone, and
     * it goes to other devices. How the note was just before is kept first.
     */
    suspend fun restore(id: NoteId, version: String): Unit = mutex.withLock {
        val content = store.versionsOf(id).content(version)
        holding(id) { note ->
            keep(note)
            note.document.edit(LABEL) { content.restoreInto(this) }
        }
    }

    /** Makes a note of its own out of [version], called [title]. */
    suspend fun copy(id: NoteId, version: String, title: String): NoteId = mutex.withLock {
        val content = store.versionsOf(id).content(version)
        val copy = Ids.note(random)
        // Holding the note keeps its files from being deleted while they are copied.
        holding(id) { store.createFrom(copy, id, content, title, actor()) }
        copy
    }

    private suspend fun <T> holding(id: NoteId, block: (NoteStore.OpenNote) -> T): T = withContext(NonCancellable) { sessions.withNote(id, block) }

    private companion object {
        /** An undo label, as [NoteDocument.edit] takes them. */
        const val LABEL = "Restore version"
    }
}
