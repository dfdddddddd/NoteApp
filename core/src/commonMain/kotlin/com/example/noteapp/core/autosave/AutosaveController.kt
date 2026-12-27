package com.example.noteapp.core.autosave

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.format.NoteStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * When to fold the journal into a snapshot.
 *
 * Both limits exist because the two failure modes differ. A long drawing session hits
 * [transactionThreshold] - thousands of strokes make the journal long and the next open slow. A
 * note left open all afternoon with one edit in it hits [maxJournalAgeMillis], which is the spec's
 * ten-minute cadence and also the point at which version history (milestone 12) wants a boundary.
 */
data class AutosavePolicy(
    val transactionThreshold: Int = 200,
    val maxJournalAgeMillis: Long = 10 * 60 * 1000,
    val pollIntervalMillis: Long = 5_000,
) {
    init {
        require(transactionThreshold > 0) { "transactionThreshold must be positive" }
        require(pollIntervalMillis > 0) { "pollIntervalMillis must be positive" }
    }
}

/**
 * Keeps a note's on-disk snapshot reasonably fresh.
 *
 * ## This is not the thing that saves your work
 *
 * Every transaction is already durable the moment it is committed: [NoteStore.OpenNote]'s sink
 * appends it to the journal and flushes. There is no unsaved state to lose and no save button to
 * forget. What this controller does is *compaction* - rewriting the snapshot so the journal stays
 * short and the next open stays within the two-second budget.
 *
 * ## Polling, not callbacks
 *
 * It samples [NoteStore.OpenNote.transactionsSinceSnapshot] on a timer rather than hooking the
 * commit path. Snapshotting a large document means serialising every object, which must never
 * happen inline with a pen stroke; and a callback invoked from the writer would make it tempting
 * to do exactly that. A five-second poll is free, and the worst case of being late is a slightly
 * longer journal.
 */
class AutosaveController(
    private val note: NoteStore.OpenNote,
    private val clock: Clock,
    private val policy: AutosavePolicy = AutosavePolicy(),
) {
    private var lastSnapshotAtMillis: Long = clock.nowMillis()

    var snapshotsTaken: Int = 0
        private set

    /** True when either limit has been passed. */
    fun isDue(): Boolean {
        if (note.transactionsSinceSnapshot == 0) return false
        if (note.transactionsSinceSnapshot >= policy.transactionThreshold) return true
        return clock.nowMillis() - lastSnapshotAtMillis >= policy.maxJournalAgeMillis
    }

    /** Snapshots if due. Safe to call as often as you like. */
    fun snapshotIfDue(): Boolean {
        if (!isDue()) return false
        snapshotNow()
        return true
    }

    fun snapshotNow() {
        note.snapshotAside()
        // Not in one locked unit with the snapshot: it may have to look through the note's history,
        // and the pen must not wait for that. It locks what it needs to.
        note.collectGarbage()
        lastSnapshotAtMillis = clock.nowMillis()
        snapshotsTaken += 1
    }

    /**
     * Runs the compaction loop until [scope] is cancelled.
     *
     * The final snapshot runs in [NonCancellable]: cancellation usually means the user closed the
     * note or the app is going away, which is precisely when the work should be folded in rather
     * than abandoned.
     */
    fun start(scope: CoroutineScope): Job = scope.launch {
        launch {
            for (written in note.inkToSettle) {
                // Several at once, when they come quickly. What fails is tried again with the next one, or with a snapshot.
                delay(SETTLE_AFTER_MILLIS)
                runCatching { note.settleInk() }
            }
        }
        try {
            while (isActive) {
                delay(policy.pollIntervalMillis)
                // A snapshot that fails - no space left, say - costs nothing yet: the edits are in
                // the journal, and the next poll tries again. Letting it out of here would end
                // autosave for this note, and take the app down with it.
                runCatching { snapshotIfDue() }
            }
        } finally {
            withContext(NonCancellable) {
                if (note.transactionsSinceSnapshot > 0) runCatching { snapshotNow() }
            }
        }
    }

    private companion object {
        const val SETTLE_AFTER_MILLIS = 500L
    }
}
