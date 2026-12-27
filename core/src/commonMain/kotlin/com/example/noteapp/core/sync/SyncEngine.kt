package com.example.noteapp.core.sync

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileSystem

/** One thing that went wrong in a run; [note] is null when it is not about one note. */
data class SyncTrouble(val note: NoteId?, val cause: Exception)

data class SyncReport(
    val fetched: Set<NoteId>,
    val sent: Set<NoteId>,
    /** Pictures, PDFs and recordings left for a better connection, or still on another device. */
    val waitingFiles: Int,
    val troubles: List<SyncTrouble>,
    /** Locked notes that were left alone because the password has not been given. */
    val locked: Set<NoteId> = emptySet(),
) {
    /** What ended the run early, if anything did. */
    val stoppedBy: SyncProblem? get() = troubles.firstNotNullOfOrNull { (it.cause as? SyncProblem)?.takeIf(SyncProblem::stopsEverything) }
}

/**
 * One run of sync: everything new comes here, everything new here goes there.
 *
 * What there is to do is read off the notes and the storage each time, never queued, so there is no
 * queue to lose. One note that cannot be synced does not keep the others from it.
 */
class SyncEngine(
    private val store: NoteStore,
    private val storage: SyncStorage,
    private val memory: SyncMemory,
    private val notes: NoteSync,
    private val library: LibrarySync,
    private val fileSystem: FileSystem,
    private val clock: Clock,
    /** After a note has been dealt with, whichever way it went. */
    private val onNote: (NoteId, NoteOutcome?, Exception?) -> Unit = { _, _, _ -> },
) {
    private val oneAtATime = Mutex()

    /**
     * With [only], no other note's contents are sent or fetched. The list of folders and notes always
     * is: a note that arrived without its folder would be filed anew by whoever got it. What is new
     * about the other notes is remembered, and is still to be done by the next whole run.
     */
    suspend fun run(allowance: NetworkAllowance, only: NoteId? = null): SyncReport = oneAtATime.withLock {
        val fetched = mutableSetOf<NoteId>()
        val sent = mutableSetOf<NoteId>()
        val troubles = mutableListOf<SyncTrouble>()
        val locked = mutableSetOf<NoteId>()
        var waiting = 0

        /** Whether to go on. */
        suspend fun attempt(note: NoteId?, block: suspend () -> Unit): Boolean = try {
            block()
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            troubles += SyncTrouble(note, failure)
            if (note != null) onNote(note, null, failure)
            (failure as? SyncProblem)?.stopsEverything != true
        }

        attempt(null) { memory.take(storage.changes(memory.content.cursor)) }
        // Without knowing what is there, there is nothing to compare with.
        val goOn = troubles.isEmpty() && attempt(null) { library.run(allowance) }
        if (goOn) {
            for (id in outOfStep().filter { only == null || it == only }) {
                val next = attempt(id) {
                    val outcome = notes.run(id, allowance)
                    if (outcome.fetched) { fetched += id; library.arrived(id) }
                    if (outcome.sent) sent += id
                    waiting += outcome.waiting
                    if (outcome.locked) { locked += id; onNote(id, outcome, null); return@attempt }
                    // As of what was sent, not as of now: it may have been written in since.
                    memory.update {
                        it.copy(
                            sentAsOf = it.sentAsOf + (id.value to outcome.asOfMillis),
                            inStep = if (outcome.waiting == 0) it.inStep + (id.value to outcome.asOfMillis) else it.inStep - id.value,
                            lockedAs = if (outcome.lockedAs.isEmpty()) it.lockedAs - id.value else it.lockedAs + (id.value to outcome.lockedAs),
                        )
                    }
                    onNote(id, outcome, null)
                }
                if (!next) break
            }
        }
        if (troubles.isEmpty() && only == null) memory.update { it.copy(lastRunMillis = clock.nowMillis()) }
        SyncReport(fetched, sent, waiting, troubles, locked)
    }

    /** Notes with something to send or to fetch, those here first: what was just written goes first. */
    private fun outOfStep(): List<NoteId> {
        val here = store.listNoteIds()
        val changed = here.filter { id -> hasJournal(id) || memory.content.inStep[id.value] == null || memory.content.inStep[id.value] != editedAt(id) || !isLockedAsSent(id) }
            .sortedByDescending { editedAt(it) ?: 0L }
        val known = here.toSet()
        val elsewhere = memory.content.files.keys.mapNotNull { SegmentName.parse(it)?.note }.distinct().filter { it !in known }
        return (changed + elsewhere).filterNot(library::isGone)
    }

    /** One that was locked since, or unlocked, is to be sent anew though nobody has written in it. */
    private fun isLockedAsSent(id: NoteId) = memory.content.lockedAs[id.value].orEmpty() == store.locks.lockedAs(id)

    private fun hasJournal(id: NoteId) = fileSystem.exists(store.noteDirectory(id) / NoteStore.JOURNAL_FILE)

    private fun editedAt(id: NoteId): Long? = runCatching { store.readManifest(id).modifiedAtMillis }.getOrNull()
}
