package com.example.noteapp.core.lock

import kotlinx.serialization.Serializable
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

/** What one note is sealed with: a vault, and a number that makes this note's key its own. */
@Serializable
data class NoteLockKey(val vault: VaultInfo, val salt: String) {
    /** Says which key a file was sealed with, without saying anything about the key. */
    val keyId: ByteArray get() = idOf(salt)
    val keyName: String get() = nameOf(salt)

    internal companion object {
        fun bytesOf(salt: String): ByteArray = salt.decodeBase64()?.toByteArray() ?: ByteArray(0)
        fun idOf(salt: String): ByteArray = bytesOf(salt).toByteString().sha256().toByteArray().copyOf(SealedFile.KEY_ID_BYTES)
        fun nameOf(salt: String): String = idOf(salt).toByteString().hex()
    }
}

@Serializable
enum class LockState {
    /** Locked. Some files may not have been sealed yet. */
    SEALING,

    /** Locked, and every file is sealed. */
    SEALED,

    /** The lock was taken off, but some files may still be sealed, so the key is still needed. */
    OPENING,

    /**
     * There was a lock and somebody here took it off. Kept, because a note that merely has no lock
     * may be one that has not heard of it yet: see `LibrarySync`.
     */
    REMOVED,
}

/** `lock.json` in a note's folder. Readable by anyone, and of no use to them. */
@Serializable
data class LockFile(
    val state: LockState,
    /** The first is the one in force, while the note is locked. The others are of earlier locks. */
    val keys: List<NoteLockKey> = emptyList(),
) {
    val current: NoteLockKey? get() = keys.firstOrNull()

    /** Whether what is written now is to be sealed. */
    val inForce: Boolean get() = state == LockState.SEALING || state == LockState.SEALED

    /** Whether the note can be opened without a key. */
    val needsKey: Boolean get() = state != LockState.REMOVED

    companion object {
        const val FILE_NAME: String = "lock.json"

        /** Stands for one that cannot be read. Locked, since what it said is not known, and opened by nothing. */
        val UNREADABLE = LockFile(LockState.SEALED)
    }
}
