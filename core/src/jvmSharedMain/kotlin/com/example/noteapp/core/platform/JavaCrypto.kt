package com.example.noteapp.core.platform

import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.lock.WrongKeyException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** [Crypto] by whatever provider Android or the JVM puts first, which is the fast one on both. */
object JavaCrypto : Crypto {
    private val random = SecureRandom()

    override fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    override fun seal(key: ByteArray, nonce: ByteArray, about: ByteArray, plain: ByteArray): ByteArray =
        cipher(Cipher.ENCRYPT_MODE, key, nonce, about).doFinal(plain)

    override fun open(key: ByteArray, nonce: ByteArray, about: ByteArray, sealed: ByteArray): ByteArray = try {
        cipher(Cipher.DECRYPT_MODE, key, nonce, about).doFinal(sealed)
    } catch (failure: GeneralSecurityException) {
        throw WrongKeyException()
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, about: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(about)
        }

    override fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    override fun stretch(password: String, salt: ByteArray, rounds: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, rounds, 256)).encoded

    override fun normalise(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
}
