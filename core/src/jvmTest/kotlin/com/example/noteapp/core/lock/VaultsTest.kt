package com.example.noteapp.core.lock

import com.example.noteapp.core.lock.RecoveryWords.Language
import com.example.noteapp.core.lock.RecoveryWords.Reading
import com.example.noteapp.core.platform.JavaCrypto
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.toByteString

class VaultsTest {
    private val vaults = Vaults(JavaCrypto, rounds = 10)

    private fun entropy(words: List<String>) = assertIs<Reading.Good>(RecoveryWords.read(words.joinToString(" "))).entropy

    @Test
    fun stretchingIsThePublishedOne() {
        // RFC 7914, section 11, the first 32 bytes of each.
        fun stretched(password: String, salt: String, rounds: Int) =
            JavaCrypto.stretch(password, salt.encodeToByteArray(), rounds).toByteString().hex()
        assertEquals("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc", stretched("passwd", "salt", 1))
        assertEquals("4ddcd8f60b98be21830cee5ef22701f9641a4418d04c0414aeff08876b34ab56", stretched("Password", "NaCl", 80000))
    }

    @Test
    fun encryptionIsThePublishedOne() {
        // The AES-GCM examples of McGrew and Viega, test cases 14 and 16.
        val none = ByteArray(0)
        assertEquals(
            "cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919",
            JavaCrypto.seal(ByteArray(32), ByteArray(12), none, ByteArray(16)).toByteString().hex(),
        )
        val sealed = JavaCrypto.seal(
            "feffe9928665731c6d6a8f9467308308feffe9928665731c6d6a8f9467308308".decodeHex().toByteArray(),
            "cafebabefacedbaddecaf888".decodeHex().toByteArray(),
            "feedfacedeadbeeffeedfacedeadbeefabaddad2".decodeHex().toByteArray(),
            ("d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2e4c303d8a318a721c3c0c95956809532fcf0e2449a6b525" +
                "b16aedf5aa0de657ba637b39").decodeHex().toByteArray(),
        )
        assertEquals("76fc6ece0f4e1768cddf8853bb2d551b", sealed.toByteString(sealed.size - 16, 16).hex())
    }

    @Test
    fun thePasswordAndTheCodeOpenTheSameKey() {
        val made = vaults.create("tužka 12", Language.CZECH, 5)
        val byPassword = assertNotNull(vaults.open(made.vault.info, "tužka 12"))
        val byCode = assertNotNull(vaults.openWithCode(made.vault.info, entropy(made.words)))
        assertContentEquals(made.vault.key, byPassword.key)
        assertContentEquals(made.vault.key, byCode.key)
        assertNull(vaults.open(made.vault.info, "tužka 13"))
        assertNull(vaults.openWithCode(made.vault.info, ByteArray(16)))
    }

    @Test
    fun aPasswordTypedWithSeparateAccentsIsTheSamePassword() {
        val made = vaults.create("tu\u017Eka", Language.ENGLISH, 5)
        assertNotNull(vaults.open(made.vault.info, "tuz\u030Cka"))
    }

    @Test
    fun aChangedPasswordKeepsTheKeyAndTheCode() {
        val made = vaults.create("one", Language.ENGLISH, 5)
        val changed = vaults.withPassword(made.vault, "two", 6)
        assertContentEquals(made.vault.key, assertNotNull(vaults.open(changed, "two")).key)
        assertNull(vaults.open(changed, "one"))
        assertNotNull(vaults.openWithCode(changed, entropy(made.words)))
        assertEquals(changed, maxOf(changed, made.vault.info))
    }

    @Test
    fun aNewCodeReplacesTheOldOneAndNotThePassword() {
        val made = vaults.create("one", Language.ENGLISH, 5)
        val code = vaults.newEntropy()
        val changed = vaults.withCode(made.vault, code, 6)
        assertContentEquals(made.vault.key, assertNotNull(vaults.openWithCode(changed, code)).key)
        assertNull(vaults.openWithCode(changed, entropy(made.words)))
        assertNotNull(vaults.open(changed, "one"))
    }

    @Test
    fun nothingIsMadeTwice() {
        val first = vaults.create("same", Language.ENGLISH, 5)
        val second = vaults.create("same", Language.ENGLISH, 5)
        assertNotEquals(first.words, second.words)
        assertNotEquals(first.vault.info.id, second.vault.info.id)
        assertFalse(first.vault.key.contentEquals(second.vault.key))
    }

    @Test
    fun oneVaultsWrappingIsNoGoodInAnother() {
        val first = vaults.create("same", Language.ENGLISH, 5).vault.info
        assertNull(vaults.open(first.copy(id = "another"), "same"))
    }

    @Test
    fun aFileThatAsksForABillionRoundsIsRefused() {
        val info = vaults.create("one", Language.ENGLISH, 5).vault.info
        assertNull(vaults.open(info.copy(rounds = 1_000_000_000), "one"))
        assertNull(vaults.open(info.copy(rounds = 0), "one"))
    }

    @Test
    fun aChangedByteIsNoticed() {
        val key = ByteArray(32) { it.toByte() }
        val sealed = JavaCrypto.sealWithNonce(key, byteArrayOf(1), "text".encodeToByteArray())
        assertContentEquals("text".encodeToByteArray(), JavaCrypto.openWithNonce(key, byteArrayOf(1), sealed))
        for (at in sealed.indices) {
            val changed = sealed.copyOf().also { it[at] = (it[at] + 1).toByte() }
            assertFailsWith<WrongKeyException> { JavaCrypto.openWithNonce(key, byteArrayOf(1), changed) }
        }
        assertFailsWith<WrongKeyException> { JavaCrypto.openWithNonce(key, byteArrayOf(2), sealed) }
    }
}
