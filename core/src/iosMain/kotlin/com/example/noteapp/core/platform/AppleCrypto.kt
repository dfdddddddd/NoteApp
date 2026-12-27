@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalObjCName::class)

package com.example.noteapp.core.platform

import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.lock.WrongKeyException
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CCKeyDerivationPBKDF
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.kCCHmacAlgSHA256
import platform.CoreCrypto.kCCPBKDF2
import platform.CoreCrypto.kCCPRFHmacAlgSHA256
import platform.CoreCrypto.kCCSuccess
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.precomposedStringWithCompatibilityMapping
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.posix.memcpy

/**
 * AES-GCM, which Apple offers to Swift only (CryptoKit). So this is written in Swift, in the project under
 * `iosApp`, and handed over when the app starts.
 */
@ObjCName("SealedBoxes", exact = true)
interface SealedBoxes {
    /** What is encrypted, and after it the 16 bytes of the tag. Null when it cannot be done. */
    fun seal(key: NSData, nonce: NSData, about: NSData, plain: NSData): NSData?

    /** Null when the key is another, or anything has been changed. */
    fun open(key: NSData, nonce: NSData, about: NSData, sealed: NSData): NSData?
}

/** [Crypto] by the system: CryptoKit for the notes, CommonCrypto for the keys. */
class AppleCrypto(private val boxes: SealedBoxes) : Crypto {
    override fun randomBytes(count: Int): ByteArray {
        val bytes = ByteArray(count)
        if (count > 0) check(SecRandomCopyBytes(kSecRandomDefault, count.toULong(), bytes.refTo(0)) == errSecSuccess) { "no random numbers" }
        return bytes
    }

    override fun seal(key: ByteArray, nonce: ByteArray, about: ByteArray, plain: ByteArray): ByteArray =
        checkNotNull(boxes.seal(key.toData(), nonce.toData(), about.toData(), plain.toData())) { "could not be encrypted" }.toBytes()

    override fun open(key: ByteArray, nonce: ByteArray, about: ByteArray, sealed: ByteArray): ByteArray =
        (boxes.open(key.toData(), nonce.toData(), about.toData(), sealed.toData()) ?: throw WrongKeyException()).toBytes()

    override fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArray(CC_SHA256_DIGEST_LENGTH)
        CCHmac(kCCHmacAlgSHA256, key.start(), key.size.toULong(), data.start(), data.size.toULong(), out.refTo(0))
        return out
    }

    override fun stretch(password: String, salt: ByteArray, rounds: Int): ByteArray {
        val out = ByteArray(KEY_BYTES)
        val done = CCKeyDerivationPBKDF(
            kCCPBKDF2, password, password.encodeToByteArray().size.toULong(), salt.asUByteArray().refTo(0), salt.size.toULong(),
            kCCPRFHmacAlgSHA256, rounds.toUInt(), out.asUByteArray().refTo(0), out.size.toULong(),
        )
        check(done == kCCSuccess) { "no key from the password: $done" }
        return out
    }

    @Suppress("CAST_NEVER_SUCCEEDS")
    override fun normalise(text: String): String = (text as NSString).precomposedStringWithCompatibilityMapping

    /** There is no address of the first of no bytes. */
    private fun ByteArray.start() = if (isEmpty()) null else refTo(0)

    private companion object {
        const val KEY_BYTES = 32
    }
}

fun ByteArray.toData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

fun NSData.toBytes(): ByteArray = ByteArray(length.toInt()).also { out -> if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) } }
