package com.example.noteapp.core.common

/**
 * Wall-clock time in milliseconds since the Unix epoch.
 *
 * Injected rather than read from a platform API so that the whole shared core stays free of
 * `expect`/`actual` declarations and so tests can run with a deterministic clock. Time values
 * recorded in documents are *informational* (created/modified stamps, stroke timestamps); the
 * document model never relies on wall-clock time for ordering - that is the Lamport clock's job.
 */
fun interface Clock {
    fun nowMillis(): Long
}
