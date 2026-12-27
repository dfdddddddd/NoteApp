package com.example.noteapp.core.format

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AssetNamesTest {

    /** The published SHA-256 test vector for "abc", so the hash is the real one, not just stable. */
    @Test
    fun theNameIsTheSha256OfTheBytes() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.png",
            AssetNames.nameFor("abc".encodeToByteArray(), "png"),
        )
    }

    @Test
    fun differentBytesGetDifferentNames() {
        assertNotEquals(
            AssetNames.nameFor(byteArrayOf(1), "png"),
            AssetNames.nameFor(byteArrayOf(2), "png"),
        )
    }

    @Test
    fun theExtensionIsLowerCasedAndLosesItsDot() {
        assertEquals("pdf", AssetNames.cleanExtension(".PDF"))
    }

    @Test
    fun anExtensionThatCouldNameAPathIsRefused() {
        for (bad in listOf("", "p/ng", "..", "png.exe", "a b", "toolongextension", "pn\u0000g")) {
            assertFailsWith<IllegalArgumentException>("'$bad' was accepted") {
                AssetNames.cleanExtension(bad)
            }
        }
    }

    @Test
    fun aGeneratedNameIsValid() {
        assertTrue(AssetNames.isValid(AssetNames.nameFor(byteArrayOf(9), "jpg")))
    }

    /** Names come out of imported packages, so these are the ones that must never pass. */
    @Test
    fun aNameThatIsNotAHashAndAnExtensionIsInvalid() {
        val hash = "a".repeat(64)
        val bad = listOf(
            "", "..", "../strokes/x.stroke", "/etc/passwd", "x.png",
            "$hash", "$hash.", "$hash.p/g", "$hash/../x.png", "${hash}0.png",
            "A".repeat(64) + ".png", "g".repeat(64) + ".png", "$hash.PNG", "$hash.png.part",
        )
        for (name in bad) assertFalse(AssetNames.isValid(name), "'$name' was accepted")
    }
}
