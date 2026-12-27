package com.example.noteapp.core.lock

import okio.ByteString.Companion.toByteString
import okio.FileHandle
import okio.IOException
import okio.Sink

/** Seals and opens files of one note that are kept somewhere else than in its folder: in the cloud. */
class NoteSeal internal constructor(val vaultId: String, val salt: String, private val key: ByteArray, private val crypto: Crypto) {
    /** [NoteLockKey.keyName] of what it seals with. */
    val name: String = NoteLockKey.nameOf(salt)

    fun sink(into: Sink): Sink =
        SealingSink(into, crypto, key, SealedFile.newHeader(crypto, SealedFile.Kind.WHOLE, NoteLockKey.idOf(salt)))

    /** Closes [handle] when it is not one of this note's sealed files. */
    fun open(handle: FileHandle): FileHandle = try {
        SealedHandle(handle, crypto, key, SealedFile.headerOf(handle) ?: throw IOException("not a sealed file"))
    } catch (failure: Throwable) {
        handle.close()
        throw failure
    }

    /**
     * What an asset is called where it is kept. Its own name is a fingerprint of what is in it, by
     * which somebody with the same file would recognise it.
     */
    fun nameOf(asset: String): String =
        crypto.hmacSha256(key, "asset $asset".encodeToByteArray()).toByteString().hex() + LOCKED

    companion object {
        /** What [nameOf] ends with. */
        const val LOCKED: String = ".locked"
    }
}
