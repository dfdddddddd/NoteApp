package com.example.noteapp.core.format

import com.example.noteapp.core.autosave.AutosaveController
import com.example.noteapp.core.autosave.AutosavePolicy
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path

/**
 * Guarantees **one writer per note**, however many parts of the app are looking at it.
 *
 * ## Why this has to exist
 *
 * A [NoteStore.OpenNote] owns an open journal handle and a Lamport clock. Opening the same note
 * twice would give two independent handles appending to one file and two clocks issuing stamps
 * from the same counter — interleaved frames and duplicate operation ids, which is corruption
 * rather than a glitch.
 *
 * That is not a hypothetical. It happens the moment a second part of the UI touches an open note:
 * renaming from the library while the editor has it open, or a user navigating back and
 * immediately forward again so a close and an open overlap. Since milestone 5 it is routine: the
 * same note can be open in two panes at once and must show the same live document in both.
 *
 * ## How
 *
 * Reference counting behind a mutex. The first holder opens the note; later holders get the same
 * instance; the last one to leave closes it. The note's [AutosaveController] is owned here too, so
 * there is exactly one compaction loop per note rather than one per holder racing to rewrite the
 * same snapshot.
 */
class NoteSessions(
    private val store: NoteStore,
    private val clock: Clock,
    private val actorProvider: () -> ActorId,
    private val scope: CoroutineScope,
    private val policyProvider: () -> AutosavePolicy = { AutosavePolicy() },
) {

    private class Entry(
        val note: NoteStore.OpenNote,
        val autosave: AutosaveController,
        val autosaveJob: Job,
        var holders: Int,
    )

    private val mutex = Mutex()
    private val entries = mutableMapOf<NoteId, Entry>()

    /** Notes currently held open. Diagnostics, and what the library checks before deleting one. */
    suspend fun openNoteIds(): Set<NoteId> = mutex.withLock { entries.keys.toSet() }

    /**
     * Opens [noteId], or joins the existing session.
     *
     * Every call must be paired with [release]. Prefer [withNote] where the lifetime is a single
     * operation; [acquire] is for a holder that outlives one call, such as an open editor.
     */
    suspend fun acquire(noteId: NoteId): NoteStore.OpenNote = mutex.withLock {
        entries[noteId]?.let { existing ->
            existing.holders += 1
            return@withLock existing.note
        }
        val note = store.open(noteId, actorProvider())
        val autosave = AutosaveController(note, clock, policyProvider())
        entries[noteId] = Entry(
            note = note,
            autosave = autosave,
            autosaveJob = autosave.start(scope),
            holders = 1,
        )
        note
    }

    /** Releases one hold. The note is snapshotted and closed when the last hold goes. */
    suspend fun release(noteId: NoteId) {
        // Not cancellable: a holder lost while waiting its turn is a note that stays open for as
        // long as the app runs, and can be neither closed nor deleted.
        withContext(NonCancellable) {
            mutex.withLock {
                val entry = entries[noteId] ?: return@withLock
                entry.holders -= 1
                if (entry.holders > 0) return@withLock
                entries.remove(noteId)
                entry.autosaveJob.cancel()
                // close() snapshots. Nothing is at risk if it fails: every committed transaction is
                // already durable in the journal, and the next open replays it.
                runCatching { entry.note.close() }
            }
        }
    }

    /**
     * Runs [block] against the note, joining an existing session if there is one.
     *
     * This is how a second part of the app touches a note safely — renaming from the library
     * reaches the *live* document when the editor has it open, instead of racing a second handle.
     */
    suspend fun <T> withNote(noteId: NoteId, block: (NoteStore.OpenNote) -> T): T {
        val note = acquire(noteId)
        return try {
            block(note)
        } finally {
            release(noteId)
        }
    }

    /**
     * Runs [block] against the note, or against a new and empty one when it has never been here.
     *
     * For changes arriving from another device. A new note that [block] fails on is taken away
     * again rather than left half-arrived.
     */
    suspend fun <T> withArrival(noteId: NoteId, block: (NoteStore.OpenNote) -> T): T {
        mutex.withLock {
            if (entries[noteId] == null && !(store.exists(noteId) && store.hasContents(noteId))) {
                val note = store.createForArrival(noteId, actorProvider())
                return try {
                    block(note).also { note.close() }
                } catch (failure: Throwable) {
                    note.releaseWithoutSnapshot()
                    runCatching { store.deleteNoteDirectory(noteId) }
                    throw failure
                }
            }
        }
        return withNote(noteId, block)
    }

    /**
     * Packs [noteId] to [destination] as a canonical `.inknote`.
     *
     * Snapshots first, so the journal is folded in and the output is byte-deterministic for a
     * given document - which is what export, sync and deduplication rely on. Joins the existing
     * session if the note is open, so exporting a note you are editing captures what is on screen
     * rather than opening a second writer behind your back.
     *
     * @param apart files to leave out, by their place in the note, with their hashes: see [NoteStore.pack].
     */
    suspend fun packNote(noteId: NoteId, destination: Path, apart: Map<String, String> = emptyMap()) {
        mutex.withLock {
            // Without the password there is no opening it, and no need to: closed, it is whole as it is.
            if (entries[noteId] == null && !store.locks.canOpen(noteId)) return store.pack(noteId, destination, apart) { read -> read() }
        }
        withNote(noteId) { note ->
            note.settleLock()
            packHeld(note, destination, apart)
        }
    }

    private fun packHeld(note: NoteStore.OpenNote, destination: Path, apart: Map<String, String>) {
        // Most of it while the note can be written in, as it may be on the screen.
        note.snapshotAside()
        store.pack(note.noteId, destination, apart) { read ->
            // One locked unit: a commit running between the snapshot and the reading would otherwise change files in between.
            note.withDocumentLock {
                if (note.transactionsSinceSnapshot > 0) note.snapshot()
                read()
            }
        }
    }

    /** Finishes what a lock put on or taken off has begun: see [NoteStore.OpenNote.settleLock]. */
    suspend fun settleLock(noteId: NoteId, go: (done: Int, of: Int) -> Boolean = { _, _ -> true }): Boolean =
        withNote(noteId) { it.settleLock(go) }

    /** Snapshots every open note. For app-backgrounded, and before a sync run. */
    suspend fun snapshotAll() = mutex.withLock {
        entries.values.forEach { runCatching { it.autosave.snapshotNow() } }
    }

    /** Releases everything regardless of hold count. For app teardown. */
    suspend fun closeAll() = mutex.withLock {
        entries.values.forEach { entry ->
            entry.autosaveJob.cancel()
            runCatching { entry.note.close() }
        }
        entries.clear()
    }
}
