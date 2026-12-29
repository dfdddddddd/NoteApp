package com.example.noteapp.core.search

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.recognition.RecognisedBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FindInNoteTest {

    private fun line(text: String, vararg others: String) =
        RecognisedBlock(listOf("s"), RectPt(0f, 0f, 100f, 20f), text, others.toList(), "en", "stamp")

    @Test
    fun accentsAndCaseDoNotMatterAndThePlaceIsInTheTextAsTyped() {
        assertEquals(listOf(4..8, 12..16), FindInNote("cesky").placesIn("Můj ČESKÝ a český text"))
        // One letter that folds to two is still one letter of the text.
        assertEquals(listOf(0..5), FindInNote("strasse").placesIn("Straße 5"))
        assertEquals(listOf(7..7), FindInNote("5").placesIn("Straße 5"))
    }

    @Test
    fun askedToBeExactAccentsAndCaseMatter() {
        assertEquals(listOf(4..6), FindInNote("cas", exact = true).placesIn("čas cas Cas"))
        assertEquals(listOf(0..2), FindInNote(" čas ", exact = true).placesIn("čas cas Cas"))
        assertEquals(1, FindInNote("Cas", exact = true).placesIn(line("cas Cas")).size)
        assertTrue(FindInNote("Cas", exact = true).placesIn(line("cos", "cas")).isEmpty())
    }

    @Test
    fun wordsHaveToFollowEachOther() {
        val law = FindInNote("  Second   LAW ")
        assertEquals(1, law.placesIn("the second law, not the second or a law").size)
        assertTrue(FindInNote("   ").isEmpty)
        assertTrue(FindInNote("   ").placesIn("a b").isEmpty())
    }

    @Test
    fun placesDoNotOverlap() = assertEquals(listOf(0..1, 2..3), FindInNote("aa").placesIn("aaaaa"))

    @Test
    fun handwritingIsMarkedByWholeWords() {
        // "the second law": "econ" is in the word from 4 to 10 of 14 letters.
        val place = FindInNote("econ").placesIn(line("the second law")).single()
        assertEquals(4f / 14f, place.start, 0.001f)
        assertEquals(10f / 14f, place.endInclusive, 0.001f)
        // Twice in one word is one mark.
        assertEquals(1, FindInNote("an").placesIn(line("banana")).size)
    }

    @Test
    fun anotherLikelyReadingIsTheWholeLine() {
        assertEquals(listOf(0f..1f), FindInNote("newton").placesIn(line("Hewton said", "Newton said")))
        assertEquals(listOf(0f..1f), FindInNote("hi").placesIn(line("H i")))
        assertTrue(FindInNote("kepler").placesIn(line("Hewton said", "Newton said")).isEmpty())
    }
}
