package com.example.noteapp.core.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GraphemeBreakerTest {

    @Test
    fun anAsciiCharacterIsOneCluster() {
        assertEquals(1, GraphemeBreaker.next("abc", 0))
        assertEquals(3, GraphemeBreaker.count("abc"))
    }

    @Test
    fun aSurrogatePairIsOneKeypress() {
        // U+1F600, two code units. One right arrow must cross both, or the caret lands between
        // the halves of a character and the string breaks when it is next cut there.
        val text = "a😀b"
        assertEquals(3, GraphemeBreaker.next(text, 1))
        assertEquals(1, GraphemeBreaker.previous(text, 3))
        assertEquals(3, GraphemeBreaker.count(text))
    }

    @Test
    fun aCombiningAccentStaysWithItsLetter() {
        val text = "éf"
        assertEquals(2, GraphemeBreaker.next(text, 0))
        assertEquals(0, GraphemeBreaker.previous(text, 2))
        assertEquals(2, GraphemeBreaker.count(text))
    }

    @Test
    fun crlfIsOneCluster() {
        assertEquals(2, GraphemeBreaker.next("\r\n", 0))
    }

    @Test
    fun aFlagIsOneCluster() {
        // Two regional indicators, four code units.
        val flag = "🇩🇪"
        assertEquals(4, GraphemeBreaker.next(flag, 0))
        assertEquals(1, GraphemeBreaker.count(flag))
    }

    @Test
    fun aJoinedEmojiSequenceIsOneCluster() {
        // Man + ZWJ + computer.
        val joined = "👨‍💻"
        assertEquals(1, GraphemeBreaker.count(joined))
        assertEquals(joined.length, GraphemeBreaker.next(joined, 0))
    }

    @Test
    fun theCaretNeverRestsInsideACluster() {
        val text = "a😀b"
        assertTrue(GraphemeBreaker.isBoundary(text, 1))
        assertFalse(GraphemeBreaker.isBoundary(text, 2))
        assertEquals(1, GraphemeBreaker.alignToClusterStart(text, 2))
    }

    @Test
    fun walkingForwardAndBackAgainReturnsWhereItStarted() {
        val text = "aé🇩🇪z"
        var cursor = 0
        val visited = mutableListOf(0)
        while (cursor < text.length) {
            cursor = GraphemeBreaker.next(text, cursor)
            visited += cursor
        }
        for (index in visited.size - 1 downTo 1) {
            assertEquals(visited[index - 1], GraphemeBreaker.previous(text, visited[index]))
        }
    }
}

class LineBreakerTest {

    @Test
    fun aLineMayBreakAfterASpaceButNotBefore() {
        val text = "one two"
        assertTrue(LineBreaker.canBreakBefore(text, 4))
        assertFalse(LineBreaker.canBreakBefore(text, 3))
    }

    @Test
    fun aRunOfSpacesIsOneOpportunity() {
        val text = "one   two"
        assertEquals(6, LineBreaker.nextOpportunity(text, 0))
        assertFalse(LineBreaker.canBreakBefore(text, 4))
        assertFalse(LineBreaker.canBreakBefore(text, 5))
    }

    @Test
    fun indexZeroIsNeverAnOpportunity() {
        // The layout engine depends on this: a line must hold at least one character or a
        // paragraph narrower than its first glyph loops forever.
        assertFalse(LineBreaker.canBreakBefore("abc", 0))
    }

    @Test
    fun aWordMayBreakAfterAHyphen() {
        assertTrue(LineBreaker.canBreakBefore("e-mail", 2))
    }

    @Test
    fun aNegativeNumberDoesNotBreakAfterItsSign() {
        assertFalse(LineBreaker.canBreakBefore("-5", 1))
    }

    @Test
    fun aNonBreakingSpaceForbidsABreak() {
        assertFalse(LineBreaker.canBreakBefore("Mr Smith", 3))
    }

    @Test
    fun closingPunctuationIsNeverStrandedAtTheStartOfALine() {
        assertFalse(LineBreaker.canBreakBefore("word.", 4))
        assertFalse(LineBreaker.canBreakBefore("(a)", 2))
    }

    @Test
    fun nothingBreaksAfterAnOpeningBracket() {
        assertFalse(LineBreaker.canBreakBefore("(a)", 1))
    }

    @Test
    fun aThousandsSeparatorDoesNotBreak() {
        assertFalse(LineBreaker.canBreakBefore("1,000", 2))
        assertFalse(LineBreaker.canBreakBefore("3.14", 2))
    }

    @Test
    fun cjkBreaksBetweenAnyTwoIdeographs() {
        // Japanese and Chinese are set without spaces; wrapping only at punctuation would make a
        // line as long as the sentence.
        assertTrue(LineBreaker.canBreakBefore("日本語", 1))
        assertTrue(LineBreaker.canBreakBefore("日本語", 2))
    }

    @Test
    fun cjkClosingPunctuationStaysOnItsLine() {
        assertFalse(LineBreaker.canBreakBefore("日。", 1))
    }

    @Test
    fun aZeroWidthSpaceIsABreakOpportunity() {
        assertTrue(LineBreaker.canBreakBefore("ab​cd", 3))
    }

    @Test
    fun aCombiningMarkIsNeverSeparatedFromItsLetter() {
        assertFalse(LineBreaker.canBreakBefore("é", 1))
    }

    @Test
    fun steppingBackFindsTheLastOpportunity() {
        val text = "alpha beta gamma"
        assertEquals(11, LineBreaker.lastOpportunityBefore(text, 0, 14))
        assertEquals(6, LineBreaker.lastOpportunityBefore(text, 0, 10))
        assertEquals(-1, LineBreaker.lastOpportunityBefore(text, 0, 4))
    }

    @Test
    fun trailingSpacesAreCountedSoTheyCanHang() {
        assertEquals(2, LineBreaker.trailingSpaceCount("ab  ", 0, 4))
        assertEquals(0, LineBreaker.trailingSpaceCount("ab", 0, 2))
    }
}

class WordBoundaryTest {

    @Test
    fun ctrlRightGoesToTheStartOfTheNextWord() {
        val text = "alpha beta gamma"
        assertEquals(6, WordBoundary.nextWordStart(text, 0))
        assertEquals(11, WordBoundary.nextWordStart(text, 6))
        assertEquals(text.length, WordBoundary.nextWordStart(text, 11))
    }

    @Test
    fun ctrlLeftGoesToTheStartOfThePreviousWord() {
        val text = "alpha beta gamma"
        assertEquals(11, WordBoundary.previousWordStart(text, 16))
        assertEquals(6, WordBoundary.previousWordStart(text, 11))
        assertEquals(0, WordBoundary.previousWordStart(text, 6))
        assertEquals(0, WordBoundary.previousWordStart(text, 0))
    }

    @Test
    fun anApostropheInsideAWordBelongsToIt() {
        val text = "don't stop"
        assertEquals(0, WordBoundary.startOfWord(text, 3))
        assertEquals(5, WordBoundary.endOfWord(text, 0))
    }

    @Test
    fun aHyphenInsideAWordBelongsToIt() {
        assertEquals(6, WordBoundary.endOfWord("e-mail me", 0))
    }

    @Test
    fun atrailingApostropheDoesNotJoinTheNextWord() {
        val text = "ends' next"
        assertEquals(4, WordBoundary.endOfWord(text, 0))
    }

    @Test
    fun aDoubleClickSelectsOneWord() {
        val text = "alpha beta"
        assertEquals(6, WordBoundary.startOfWord(text, 8))
        assertEquals(10, WordBoundary.endOfWord(text, 8))
    }

    @Test
    fun punctuationIsItsOwnWord() {
        val text = "a == b"
        assertEquals(2, WordBoundary.startOfWord(text, 3))
        assertEquals(4, WordBoundary.endOfWord(text, 3))
    }

    @Test
    fun anEmptyStringHasNoWords() {
        assertEquals(0, WordBoundary.startOfWord("", 0))
        assertEquals(0, WordBoundary.endOfWord("", 0))
        assertEquals(0, WordBoundary.nextWordStart("", 0))
    }
}
