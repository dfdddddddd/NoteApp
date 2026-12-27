package com.example.noteapp.core.lock

/** The key does not fit what it was tried on, or what it was tried on has been changed. */
class WrongKeyException(message: String = "wrong key") : RuntimeException(message)

/**
 * The cryptography a platform has to supply. Nothing here is written by us: every platform has
 * AES-GCM, HMAC and PBKDF2 of its own.
 */
interface Crypto {
    /** From the system's generator for secrets, never from `kotlin.random`. */
    fun randomBytes(count: Int): ByteArray

    /** AES-256-GCM: [plain] encrypted, followed by a 16 byte tag that also covers [about]. */
    fun seal(key: ByteArray, nonce: ByteArray, about: ByteArray, plain: ByteArray): ByteArray

    /** The reverse of [seal]. [WrongKeyException] when anything at all is not as it was. */
    fun open(key: ByteArray, nonce: ByteArray, about: ByteArray, sealed: ByteArray): ByteArray

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray

    /** PBKDF2-HMAC-SHA256, 32 bytes. [password] is ASCII: see [Vaults], which makes it so. */
    fun stretch(password: String, salt: ByteArray, rounds: Int): ByteArray

    /** One form for text that can be typed in several: `é` as one character or as two (NFKC). */
    fun normalise(text: String): String
}

/** For a platform that supplies none: nothing can be locked there. */
object NoCrypto : Crypto {
    private fun missing(): Nothing = throw UnsupportedOperationException("no cryptography on this platform")
    override fun randomBytes(count: Int): ByteArray = missing()
    override fun seal(key: ByteArray, nonce: ByteArray, about: ByteArray, plain: ByteArray): ByteArray = missing()
    override fun open(key: ByteArray, nonce: ByteArray, about: ByteArray, sealed: ByteArray): ByteArray = missing()
    override fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray = missing()
    override fun stretch(password: String, salt: ByteArray, rounds: Int): ByteArray = missing()
    override fun normalise(text: String): String = missing()
}

/** A nonce and what was sealed with it, as one array. */
internal fun Crypto.sealWithNonce(key: ByteArray, about: ByteArray, plain: ByteArray): ByteArray {
    val nonce = randomBytes(NONCE_BYTES)
    return nonce + seal(key, nonce, about, plain)
}

internal fun Crypto.openWithNonce(key: ByteArray, about: ByteArray, sealed: ByteArray): ByteArray {
    if (sealed.size < NONCE_BYTES + TAG_BYTES) throw WrongKeyException("too short to be sealed")
    return open(key, sealed.copyOfRange(0, NONCE_BYTES), about, sealed.copyOfRange(NONCE_BYTES, sealed.size))
}

const val KEY_BYTES: Int = 32
internal const val NONCE_BYTES = 12
internal const val TAG_BYTES = 16
