package com.example.noteapp.lock

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

/** What the keys of locked notes are closed and opened with: the system's own, once it has read a fingerprint. */
expect class KeyCipher

/** The keys of locked notes, kept on this device so that a fingerprint opens them. */
interface FingerprintLock {
    val isOn: StateFlow<Boolean>
    fun toClose(): KeyCipher

    /** Keeps [keys]. [cipher] is from [toClose], and the fingerprint has been read. */
    fun close(cipher: KeyCipher, keys: Map<String, ByteArray>)

    /** Null, and turned off, when the key is no longer any good: the fingerprints of the device have changed. */
    fun toOpen(): KeyCipher?

    /** What [close] was given. [cipher] is from [toOpen], and the fingerprint has been read. */
    fun open(cipher: KeyCipher): Map<String, ByteArray>
    fun turnOff()
}

/** The system's window that reads a fingerprint. */
interface FingerprintReader {
    enum class Readiness { READY, NONE_ADDED, NOT_POSSIBLE }

    fun readiness(): Readiness

    /** Null when [cipher] may be used now, otherwise what went wrong: empty when the person only said no. */
    suspend fun read(cipher: KeyCipher, title: String): String?
}

/** Null where there is nothing to read one with. */
@Composable
expect fun rememberFingerprintReader(): FingerprintReader?
