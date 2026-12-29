package com.example.noteapp.core.live

import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.lock.openWithNonce
import com.example.noteapp.core.lock.sealWithNonce

/** What a secret is made into: the name the server knows a meeting by, and the key it is not told. */
class MeetingKey private constructor(val room: String, private val key: ByteArray) {
    private val about = room.encodeToByteArray()

    fun seal(crypto: Crypto, plain: ByteArray): ByteArray = crypto.sealWithNonce(key, about, plain)

    /** Null when it was not sealed by somebody who has the secret. */
    fun open(crypto: Crypto, sealed: ByteArray): ByteArray? = try {
        crypto.openWithNonce(key, about, sealed)
    } catch (_: RuntimeException) {
        null
    }

    companion object {
        const val ROOM_LENGTH: Int = 32
        const val SECRET_LENGTH: Int = 26
        /** 32 of them, without those that look like others, so that every one is as likely as another. */
        const val LETTERS: String = "abcdefghijkmnpqrstuvwxyz23456789"

        fun of(secret: String, crypto: Crypto): MeetingKey = of(secret.encodeToByteArray(), crypto)
        fun of(secret: ByteArray, crypto: Crypto): MeetingKey =
            MeetingKey(crypto.hmacSha256(secret, "room".encodeToByteArray()).toHex().take(ROOM_LENGTH), crypto.hmacSha256(secret, "key".encodeToByteArray()))

        fun newSecret(crypto: Crypto, length: Int = SECRET_LENGTH): String = crypto.randomBytes(length).joinToString("") { LETTERS[it.toInt() and 31].toString() }
    }
}
