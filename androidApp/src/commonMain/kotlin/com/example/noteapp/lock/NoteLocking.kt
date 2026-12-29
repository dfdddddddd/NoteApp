package com.example.noteapp.lock

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.lock.LockState
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.previews.NotePreviews
import com.example.noteapp.search.LibrarySearch
import com.example.noteapp.storage.NoteCopies
import com.example.noteapp.sync.SyncService
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Locked notes in the app: when they lock again, and what else has to know that a note is locked.
 *
 * The password is asked for once and then counts until the app is left. Then every locked note that
 * is open is closed, what was written in it is saved and sent, and the key is dropped.
 */
class NoteLocking(
    private val locks: NoteLocks,
    private val sessions: NoteSessions,
    private val store: NoteStore,
    private val previews: NotePreviews,
    private val search: LibrarySearch,
    private val copies: NoteCopies,
    private val sync: SyncService,
    private val repository: LibraryRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val guard = Guard()
    /** Moves whenever [isLocked] or [canOpen] may answer differently. */
    val changes: StateFlow<Int> = locks.changes

    val hasPassword: Boolean get() = locks.hasPassword

    /** Whether locked notes can be opened without asking. */
    val isUnlocked: Boolean get() = !shutting && locks.isUnlocked

    fun isLocked(id: NoteId): Boolean = locks.isLocked(id)

    fun canOpen(id: NoteId): Boolean = !locks.isLocked(id) || (!shutting && locks.canOpen(id))

    private val _closing = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** Locked notes are locking again: whatever shows one is to let go of it now. */
    val closing: SharedFlow<Unit> = _closing.asSharedFlow()

    @Volatile private var shutting = false
    private var leaving: Job? = null
    private var expectedBackSince: Long? = null

    /** The locked notes that everything else has been told of. */
    private var known = emptySet<NoteId>()
    private var following: Job? = null
    private val settling = Mutex()

    /** Begins to keep the pictures, the search and the copies of notes to what their locks allow. */
    fun start() {
        guard.hold {
            if (following != null) return
            locks.clearOpenedCopies()
            following = scope.launch(ioDispatcher) { locks.changes.collect { follow() } }
        }
    }

    private fun follow() {
        val now = locks.lockedNotes().keys
        val before = known
        known = now
        for (id in now - before) {
            previews.forget(id)
            repository.setOnWatch(id, false)
            told(id)
        }
        (before - now).forEach(::told)
    }

    private fun told(id: NoteId) {
        search.noteLeft(id)
        copies.noteLeft(id)
    }

    // ------------------------------------------------------------- the password

    fun preparePassword(password: String, language: RecoveryWords.Language): NoteLocks.Prepared =
        locks.preparePassword(password, language, clock.nowMillis())

    fun prepareCode(language: RecoveryWords.Language): NoteLocks.Prepared = locks.prepareCode(language)

    fun keep(prepared: NoteLocks.Prepared) {
        locks.keep(prepared, clock.nowMillis())
        lockChanged()
    }

    fun changePassword(password: String) {
        locks.changePassword(password, clock.nowMillis())
        lockChanged()
    }

    private fun lockChanged() {
        // The copy beside a note says which password opens it.
        copies.reconcile()
        sync.request()
    }

    fun unlock(password: String, note: NoteId? = null): Boolean {
        finishLeaving()
        return locks.unlock(password, note).also { if (it) unlocked() }
    }

    fun unlockWithCode(entropy: ByteArray, note: NoteId? = null): Boolean {
        finishLeaving()
        return locks.unlockWithCode(entropy, note).also { if (it) unlocked() }
    }

    fun unlockedKeys(): Map<String, ByteArray> = if (shutting) emptyMap() else locks.unlockedKeys()

    fun unlockWithKeys(keys: Map<String, ByteArray>, note: NoteId? = null): Boolean {
        finishLeaving()
        return locks.unlockWithKeys(keys, note).also { if (it) unlocked() }
    }

    private fun unlocked() {
        // What other devices wrote in locked notes could not be taken in before.
        sync.request()
        scope.launch(ioDispatcher) { finishWhatWasCutShort() }
    }

    private suspend fun finishWhatWasCutShort() {
        for ((id, file) in locks.lockedNotes()) {
            if (file.state == LockState.SEALED || !store.hasContents(id) || !canOpen(id)) continue
            try {
                settling.withLock { sessions.settleLock(id) }
                told(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Tried again the next time. What is written in it from now on is sealed already.
            }
        }
    }

    // ---------------------------------------------------------------- the notes

    /** Locks [id]. The password has to have been given. */
    suspend fun lock(id: NoteId, progress: (done: Int, of: Int) -> Unit = { _, _ -> }) = withContext(ioDispatcher) {
        val key = checkNotNull(locks.newKey()) { "the password has not been given" }
        // Before anything slow, so that no picture of it is left if this is cut short.
        sessions.withNote(id) { it.lockWith(key) }
        previews.forget(id)
        repository.setOnWatch(id, false)
        settle(id, progress)
    }

    suspend fun removeLock(id: NoteId, progress: (done: Int, of: Int) -> Unit = { _, _ -> }) = withContext(ioDispatcher) {
        sessions.withNote(id) { it.removeLock() }
        settle(id, progress)
    }

    private suspend fun settle(id: NoteId, progress: (done: Int, of: Int) -> Unit) {
        settling.withLock { sessions.settleLock(id) { done, of -> progress(done, of); true } }
        told(id)
        sync.request()
    }

    // ------------------------------------------------------------------ leaving

    /** Another app is about to be opened to choose something in, and the person will be back. */
    fun expectBack() {
        guard.hold {
            expectedBackSince = clock.nowMillis()
        }
    }

    /** The app is not on screen any more. */
    fun appLeft() {
        guard.hold {
            val expected = expectedBackSince?.let { clock.nowMillis() - it < SOON_MILLIS } == true
            expectedBackSince = null
            if (expected) {
                leaving?.cancel()
                leaving = scope.launch {
                    delay(CHOOSING_MILLIS)
                    close()
                    sendAndForget()
                }
            } else {
                lockNow()
            }
        }
    }

    fun appReturned() {
        guard.hold {
            expectedBackSince = null
            if (shutting) return finishLeaving()
            leaving?.cancel()
            leaving = null
        }
    }

    /**
     * Drops the key now, if notes are locking and what was written is still being sent. That waits
     * then: left to go on, it would drop a key that has been given since.
     */
    private fun finishLeaving() {
        guard.hold {
            if (!shutting) return
            leaving?.cancel()
            leaving = null
            forget()
        }
    }

    fun lockNow() {
        guard.hold {
            leaving?.cancel()
            // Not left to the coroutine: the app may be back before that has begun.
            close()
            leaving = scope.launch { sendAndForget() }
        }
    }

    private fun close() {
        guard.hold {
            shutting = true
            _closing.tryEmit(Unit)
        }
    }

    private suspend fun sendAndForget() {
        if (!locks.isUnlocked) return forgetFor(currentCoroutineContext().job)
        withTimeoutOrNull(CLOSING_MILLIS) { while (sessions.openNoteIds().any(locks::isLocked)) delay(50) }
        withTimeoutOrNull(SENDING_MILLIS) { sync.request()?.join() }
        forgetFor(currentCoroutineContext().job)
    }

    /** Not when [leaving] was called off a moment ago. */
    private fun forgetFor(leaving: Job) {
        guard.hold {
            if (leaving.isActive) forget()
        }
    }

    private fun forget() {
        guard.hold {
            shutting = false
            if (locks.isUnlocked) locks.forget()
        }
    }

    private companion object {
        /** Opening another app comes this soon after it was asked for, or was not what the app was left for. */
        const val SOON_MILLIS = 5_000L

        /** How long the choosing of a file may take. */
        const val CHOOSING_MILLIS = 2 * 60_000L
        const val CLOSING_MILLIS = 20_000L
        const val SENDING_MILLIS = 60_000L
    }
}
