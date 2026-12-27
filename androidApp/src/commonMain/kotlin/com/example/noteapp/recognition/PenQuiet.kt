package com.example.noteapp.recognition

import com.example.noteapp.platform.nanoTime
import kotlin.concurrent.Volatile
import kotlinx.coroutines.delay

/**
 * Lets background work wait until the pen has been put down.
 *
 * Reading handwriting keeps a processor busy, and nothing it finds is worth a line that lags behind
 * the pen. Writing calls [touched]; whoever is about to do something slow calls [await] first.
 */
class PenQuiet(private val nowMillis: () -> Long = { nanoTime() / 1_000_000 }) {
    @Volatile private var lastTouched: Long? = null

    fun touched() { lastTouched = nowMillis() }

    /** Returns once nothing has been written for [quietMillis], at once if nothing lately has. */
    suspend fun await(quietMillis: Long) {
        while (true) {
            val left = quietMillis - (nowMillis() - (lastTouched ?: return))
            if (left <= 0) return
            delay(left)
        }
    }
}
