package com.example.noteapp.core.common

/**
 * Mutual exclusion for everything that touches one open note.
 *
 * ## Why this exists
 *
 * The document model is deliberately unsynchronised - a lock on the pen path was not to be paid
 * for speculatively - and its contract is *one writer per note*. The Android layer broke that
 * contract in practice: ink and typing commit on the main thread straight from the input
 * handlers, page and selection edits run on an IO dispatcher, and the autosave loop snapshots on
 * another IO thread. Three writers on unsynchronised maps and one journal sink is corruption, not
 * a glitch: a snapshot serialised mid-keystroke, two interleaved journal frames, a stroke
 * appended into a journal file the compactor had just deleted, duplicate Lamport stamps.
 *
 * So the contract is now enforced rather than assumed. Every mutation of a note's state, every
 * journal append, every snapshot and every read that fills a derived cache takes this lock. One
 * note has exactly one lock, created by the store when the note is opened and shared by the
 * document, the journal owner and the ink cache.
 *
 * ## Why an injected interface
 *
 * The shared core has no `expect`/`actual` and no platform dependency - clocks, filesystems and
 * compression are injected, and so is this. The JVM and Android targets supply a reentrant lock
 * (`JvmNoteLock`); the single-threaded test suite runs on [NoOpNoteLock], which is also the
 * default so that a platform that genuinely confines a note to one thread pays nothing.
 *
 * Implementations must be **reentrant**: a locked snapshot reads state whose accessors may lock
 * again, and an edit's change callback may re-enter a locked read.
 */
interface NoteLock {
    fun lock()
    fun unlock()
}

/** Runs [block] holding the lock. The only way the lock should be used. */
inline fun <T> NoteLock.withNoteLock(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}

/**
 * No mutual exclusion at all.
 *
 * For tests and for platforms that really do keep a note on one thread. Production targets with
 * more than one thread must inject a real lock through
 * [com.example.noteapp.core.di.CoreConfig.noteLockFactory].
 */
object NoOpNoteLock : NoteLock {
    override fun lock() = Unit
    override fun unlock() = Unit
}
