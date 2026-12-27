package com.example.noteapp.core.lock

import com.example.noteapp.core.common.Base62
import kotlinx.serialization.Serializable
import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

/**
 * One key for locked notes, and the two ways to get at it. Holds nothing secret: without the
 * password or the code it is of no use, so it travels with every note it locks.
 */
@Serializable
data class VaultInfo(
    val id: String,
    /** Goes up with each change of the password or the code. The highest is the one that counts. */
    val revision: Int,
    val changedAtMillis: Long,
    val salt: String,
    val rounds: Int,
    /** The key, sealed with what [salt] and [rounds] make of the password. */
    val byPassword: String,
    /** The key, sealed with the recovery code. */
    val byCode: String,
) : Comparable<VaultInfo> {
    override fun compareTo(other: VaultInfo): Int =
        compareValuesBy(this, other, { it.revision }, { it.changedAtMillis }, { it.byPassword }, { it.byCode })

    val isValid: Boolean
        get() = id.length in 1..64 && id.all { it in Base62.DIGITS } && rounds in 1..MOST_ROUNDS

    companion object {
        /** These come out of files from anywhere, and a phone would work on a billion for an hour. */
        const val MOST_ROUNDS: Int = 10_000_000
    }
}

/** A vault opened: what it says of itself, and its key. */
class OpenVault(val info: VaultInfo, val key: ByteArray)

/** Makes vaults, opens them, and changes what opens them. Slow on purpose: not for the main thread. */
class Vaults(private val crypto: Crypto, private val rounds: Int = ROUNDS) {
    /** A new vault, and the words that open it, which are kept nowhere. */
    class Made(val vault: OpenVault, val words: List<String>)

    fun create(password: String, language: RecoveryWords.Language, nowMillis: Long): Made {
        val key = crypto.randomBytes(KEY_BYTES)
        val id = crypto.randomBytes(ID_LENGTH).map { Base62.DIGITS[(it.toInt() and 0xFF) % Base62.DIGITS.length] }.joinToString("")
        val entropy = newEntropy()
        val info = wrap(id, key, password, codeWrap(id, key, entropy), revision = 1, nowMillis)
        return Made(OpenVault(info, key), RecoveryWords.of(entropy, language))
    }

    /** Null when it is not the password. */
    fun open(info: VaultInfo, password: String): OpenVault? {
        if (!info.isValid) return null
        val salt = info.salt.decodeBase64() ?: return null
        return unwrap(info, info.byPassword, crypto.stretch(ascii(password), salt.toByteArray(), info.rounds), PASSWORD)
    }

    /** Null when it is a recovery code of something else. */
    fun openWithCode(info: VaultInfo, entropy: ByteArray): OpenVault? = unwrap(info, info.byCode, codeKey(entropy), CODE)

    fun withPassword(vault: OpenVault, password: String, nowMillis: Long): VaultInfo =
        wrap(vault.info.id, vault.key, password, vault.info.byCode, vault.info.revision + 1, nowMillis)

    fun newEntropy(): ByteArray = crypto.randomBytes(RecoveryWords.ENTROPY_BYTES)

    /** Another code. The one before it opens the vault no longer. */
    fun withCode(vault: OpenVault, entropy: ByteArray, nowMillis: Long): VaultInfo = vault.info.copy(
        revision = vault.info.revision + 1, changedAtMillis = nowMillis, byCode = codeWrap(vault.info.id, vault.key, entropy),
    )

    private fun wrap(id: String, key: ByteArray, password: String, byCode: String, revision: Int, nowMillis: Long): VaultInfo {
        val salt = crypto.randomBytes(SALT_BYTES)
        val stretched = crypto.stretch(ascii(password), salt, rounds)
        return VaultInfo(
            id = id, revision = revision, changedAtMillis = nowMillis, salt = salt.toByteString().base64(), rounds = rounds,
            byPassword = crypto.sealWithNonce(stretched, about(id, PASSWORD), key).toByteString().base64(), byCode = byCode,
        )
    }

    private fun codeWrap(id: String, key: ByteArray, entropy: ByteArray): String =
        crypto.sealWithNonce(codeKey(entropy), about(id, CODE), key).toByteString().base64()

    private fun unwrap(info: VaultInfo, wrapped: String, with: ByteArray, how: String): OpenVault? {
        val sealed: ByteString = wrapped.decodeBase64() ?: return null
        return try {
            OpenVault(info, crypto.openWithNonce(with, about(info.id, how), sealed.toByteArray())).takeIf { it.key.size == KEY_BYTES }
        } catch (_: WrongKeyException) {
            null
        }
    }

    /** 128 random bits are beyond guessing as they are; this only makes 256 of them. */
    private fun codeKey(entropy: ByteArray): ByteArray = crypto.hmacSha256("NoteApp recovery code".encodeToByteArray(), entropy)

    /**
     * The password as plain letters, whatever was typed. Platforms disagree about how `č` goes into
     * PBKDF2, and a password that opens a note on the tablet has to open it on the phone.
     */
    private fun ascii(password: String): String = crypto.normalise(password).encodeUtf8().sha256().base64()

    private fun about(id: String, how: String) = "NoteApp vault $id by $how".encodeToByteArray()

    companion object {
        /** What OWASP recommends for PBKDF2-HMAC-SHA256: about a second on a phone. */
        const val ROUNDS: Int = 600_000
        private const val ID_LENGTH = 12
        private const val SALT_BYTES = 16
        private const val PASSWORD = "password"
        private const val CODE = "code"
    }
}
