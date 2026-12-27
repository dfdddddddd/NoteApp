package com.example.noteapp.core.platform

import com.example.noteapp.core.common.NoteLock
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.toByteString
import platform.Foundation.NSData

/** What Apple's own parts make has to be what Java's make: the same notes are opened by both. The values are Java's. */
class ApplePartsTest {
    private object NoBoxes : SealedBoxes {
        override fun seal(key: NSData, nonce: NSData, about: NSData, plain: NSData): NSData? = null
        override fun open(key: NSData, nonce: NSData, about: NSData, sealed: NSData): NSData? = null
    }

    private val crypto = AppleCrypto(NoBoxes)
    private val key = ByteArray(32) { it.toByte() }

    @Test
    fun keysAreTheSameAsJavas() {
        assertEquals("9dd78fa36b26c332831fb2809d0ebb4398009accfaebbe45763a0459a214486f", crypto.hmacSha256(key, "data".encodeToByteArray()).toByteString().hex())
        assertEquals("d38b42096d80f45f826b44a9d5607de72496a415d3f4a1a8c88e3bb9da8dc1cb", crypto.hmacSha256(key, ByteArray(0)).toByteString().hex())
        assertEquals("b6c876213d695432a3148ed89c0ad1fe9414921af66bd5dff53bcb43b641f0c1", crypto.stretch("žluťoučký kůň", key, 1_000).toByteString().hex())
        // A letter with its mark apart from it, and one that is two in one.
        assertEquals("éfi", crypto.normalise("e\u0301\uFB01"))
    }

    @Test
    fun randomNumbersAreNotTheSameTwice() {
        assertEquals(0, crypto.randomBytes(0).size)
        assertTrue(!crypto.randomBytes(32).contentEquals(crypto.randomBytes(32)))
    }

    @Test
    fun bytesGetToAppleAndBack() {
        for (bytes in listOf(ByteArray(0), ByteArray(1_000) { (it * 7).toByte() })) assertContentEquals(bytes, bytes.toData().toBytes())
    }

    @Test
    fun whatIsPressedTogetherComesApart() {
        val text = "Sinus a kosinus. ".repeat(500).encodeToByteArray()
        val pressed = AppleDeflate.deflate(text)!!
        assertTrue(pressed.size < text.size / 10)
        assertContentEquals(text, AppleDeflate.inflate(pressed, text.size))
        assertNull(AppleDeflate.deflate(ByteArray(0)))
        val noise = ByteArray(5_000).also { kotlin.random.Random(1).nextBytes(it) }
        assertContentEquals(noise, AppleDeflate.inflate(AppleDeflate.deflate(noise)!!, noise.size))
        // Java's, of "aaaaaaaaaa".
        assertEquals("aaaaaaaaaa", AppleDeflate.inflate("4b4c840100".decodeHex().toByteArray(), 10).decodeToString())
        assertFails { AppleDeflate.inflate(ByteArray(20) { -1 }, 100) }
    }

    @Test
    fun whoHasTheLockMayTakeItAgain() {
        val lock: NoteLock = AppleNoteLock()
        lock.lock(); lock.lock(); lock.unlock(); lock.unlock()
        assertTrue(AppleClock.nowMillis() > 1_700_000_000_000)
    }
}
