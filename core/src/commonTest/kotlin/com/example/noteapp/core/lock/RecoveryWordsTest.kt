package com.example.noteapp.core.lock

import com.example.noteapp.core.lock.RecoveryWords.Language
import com.example.noteapp.core.lock.RecoveryWords.Reading
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8

class RecoveryWordsTest {
    /** The published examples of BIP-39 that are 128 bits long. */
    private val published = mapOf(
        "00000000000000000000000000000000" to "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
        "7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f" to "legal winner thank year wave sausage worth useful legal winner thank yellow",
        "80808080808080808080808080808080" to "letter advice cage absurd amount doctor acoustic avoid letter advice cage above",
        "ffffffffffffffffffffffffffffffff" to "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo wrong",
        "9e885d952ad362caeb4efe34a8e91bd2" to "ozone drill grab fiber curtain grace pudding thank cruise elder eight picnic",
        "c0ba5a8e914111210f2bd131f3d5e08d" to "scheme spot photo card baby mountain device kick cradle pact join borrow",
        "23db8160a31d3e0dca3688ed941adbf3" to "cat swing flag economy stadium alone churn speed unique patch report train",
        "f30f8c1da665478f49b001d94c5fc452" to "vessel ladder alter error federal sibling chat ability sun glass valve picture",
    )

    private fun entropyOf(text: String) = assertIs<Reading.Good>(RecoveryWords.read(text)).entropy

    @Test
    fun thePublishedExamplesComeOutAsPublished() {
        for ((entropy, words) in published) {
            assertEquals(words, RecoveryWords.of(entropy.decodeHex().toByteArray(), Language.ENGLISH).joinToString(" "))
            assertContentEquals(entropy.decodeHex().toByteArray(), entropyOf(words))
        }
    }

    @Test
    fun aCzechCodeIsTheSameNumberInCzechWords() {
        val words = "pokoj jogurt malovat kroupa holub malvice rachot uznat hnout kasa karamel potupa"
        assertEquals(words, RecoveryWords.of("9e885d952ad362caeb4efe34a8e91bd2".decodeHex().toByteArray(), Language.CZECH).joinToString(" "))
        assertContentEquals("9e885d952ad362caeb4efe34a8e91bd2".decodeHex().toByteArray(), entropyOf(words))
    }

    @Test
    fun theListsAreThePublishedOnes() {
        fun digest(language: Language) = language.words.joinToString("") { "$it\n" }.encodeUtf8().sha256().hex()
        assertEquals("2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda", digest(Language.ENGLISH))
        assertEquals("7e80e161c3e93d9554c2efb78d4e3cebf8fc727e9c52e03b83b94406bdcc95fc", digest(Language.CZECH))
        assertTrue(Language.ENGLISH.words.toSet().intersect(Language.CZECH.words.toSet()).isEmpty())
    }

    @Test
    fun anyCodeReadsBackInBothLanguages() {
        val random = Random(7)
        repeat(300) {
            val entropy = random.nextBytes(16)
            for (language in Language.entries) assertContentEquals(entropy, entropyOf(RecoveryWords.of(entropy, language).joinToString(" ")))
        }
    }

    @Test
    fun aCodeIsReadHoweverItWasTyped() {
        val words = published.getValue("23db8160a31d3e0dca3688ed941adbf3").split(" ")
        val expected = "23db8160a31d3e0dca3688ed941adbf3".decodeHex().toByteArray()
        assertContentEquals(expected, entropyOf(words.withIndex().joinToString("\n") { (index, word) -> "${index + 1}. $word" }))
        assertContentEquals(expected, entropyOf("  " + words.joinToString(",  ") { it.replaceFirstChar(Char::uppercase) } + "\n"))
    }

    @Test
    fun aMistakeIsNamed() {
        val words = published.getValue("23db8160a31d3e0dca3688ed941adbf3").split(" ")
        assertEquals(Reading.WrongCount(11), RecoveryWords.read(words.drop(1).joinToString(" ")))
        assertEquals(Reading.WrongCount(0), RecoveryWords.read(""))
        assertEquals(Reading.UnknownWord("flagg"), RecoveryWords.read(words.joinToString(" ").replace("flag", "flagg")))
        val swapped = words.toMutableList().apply { add(0, removeAt(1)) }
        assertEquals(Reading.DoesNotAddUp, RecoveryWords.read(swapped.joinToString(" ")))
    }

    @Test
    fun czechIsForCzech() {
        assertEquals(Language.CZECH, Language.of("cs"))
        assertEquals(Language.CZECH, Language.of("cs-CZ"))
        assertEquals(Language.ENGLISH, Language.of("en"))
        assertEquals(Language.ENGLISH, Language.of("de"))
    }
}
