package com.example.noteapp.core.platform

import com.example.noteapp.core.common.NoteLock
import java.util.concurrent.locks.ReentrantLock

/**
 * [NoteLock] backed by a [ReentrantLock], for the Android and JVM targets.
 *
 * Reentrancy is required by the contract: a locked snapshot reads accessors that lock again, and
 * an edit callback may re-enter a locked read. Uncontended acquisition is a few nanoseconds, so
 * taking it once per frame on the draw path costs nothing measurable; contention only occurs when
 * another thread is actually mutating the same note, which is exactly the case the lock exists
 * for.
 */
class JvmNoteLock : NoteLock {
    private val lock = ReentrantLock()
    override fun lock() = lock.lock()
    override fun unlock() = lock.unlock()
}
