package com.example.noteapp.core.common

import kotlin.test.Test
import kotlin.test.assertEquals

class WordsTest {
    private fun words(text: String) = text.piecesOf { it.isLetterOrNumber() }

    @Test
    fun wordsAreWhatIsBetweenEverythingElse() {
        assertEquals(listOf("one", "two2", "žluťoučký", "数学"), words("one, two2 -- žluťoučký\n数学."))
        assertEquals(listOf("one"), words("one"))
        assertEquals(emptyList(), words(""))
        assertEquals(emptyList(), words(" .;"))
    }

    @Test
    fun numbersOfEveryKindAndRareLettersBelongToWords() {
        assertEquals(listOf("x²", "½", "Ⅳ", "𝑥y"), words("x² ½ Ⅳ 𝑥y"))
        assertEquals(listOf("a", "b"), "a1b²".piecesOf { it.isLetter() })
    }
}
