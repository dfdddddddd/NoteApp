package com.example.noteapp.core.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextNavigationTest {

    private val engine = TextLayoutEngine(FixedGlyphMetrics())
    private val base = ResolvedCharacterStyle.DEFAULT.copy(sizePoints = 10f)

    private fun paragraphsOf(vararg texts: String) = texts.map {
        RichParagraph(
            text = it,
            style = ParagraphStyle(
                spaceBeforePoints = 0f,
                spaceAfterPoints = 0f,
                lineHeightMultiple = 1f,
            ),
        )
    }

    private fun layoutOf(paragraphs: List<RichParagraph>, width: Float = 60f) =
        engine.layout(paragraphs, TextConstraints(widthPoints = width, base = base))

    @Test
    fun theRightArrowCrossesIntoTheNextParagraph() {
        val paragraphs = paragraphsOf("ab", "cd")
        assertEquals(
            TextPosition(1, 0),
            TextNavigation.right(paragraphs, TextPosition(0, 2)),
        )
    }

    @Test
    fun theLeftArrowCrossesIntoThePreviousParagraphsEnd() {
        val paragraphs = paragraphsOf("ab", "cd")
        assertEquals(
            TextPosition(0, 2),
            TextNavigation.left(paragraphs, TextPosition(1, 0)),
        )
    }

    @Test
    fun theArrowsStopAtTheEndsOfTheDocument() {
        val paragraphs = paragraphsOf("ab")
        assertEquals(TextPosition(0, 0), TextNavigation.left(paragraphs, TextPosition(0, 0)))
        assertEquals(TextPosition(0, 2), TextNavigation.right(paragraphs, TextPosition(0, 2)))
    }

    @Test
    fun theArrowsMoveByClusterNotByCodeUnit() {
        val paragraphs = paragraphsOf("a😀b")
        val afterEmoji = TextNavigation.right(paragraphs, TextPosition(0, 1))
        assertEquals(TextPosition(0, 3), afterEmoji)
        assertEquals(TextPosition(0, 1), TextNavigation.left(paragraphs, afterEmoji))
    }

    @Test
    fun ctrlRightMovesByWordAndThenCrossesTheParagraph() {
        val paragraphs = paragraphsOf("alpha beta", "gamma")
        assertEquals(
            TextPosition(0, 6),
            TextNavigation.wordRight(paragraphs, TextPosition(0, 0)),
        )
        assertEquals(
            TextPosition(0, 10),
            TextNavigation.wordRight(paragraphs, TextPosition(0, 6)),
        )
        assertEquals(
            TextPosition(1, 0),
            TextNavigation.wordRight(paragraphs, TextPosition(0, 10)),
        )
    }

    @Test
    fun ctrlLeftMovesByWordAndThenCrossesTheParagraph() {
        val paragraphs = paragraphsOf("alpha beta", "gamma")
        assertEquals(
            TextPosition(0, 6),
            TextNavigation.wordLeft(paragraphs, TextPosition(0, 10)),
        )
        assertEquals(
            TextPosition(0, 10),
            TextNavigation.wordLeft(paragraphs, TextPosition(1, 0)),
        )
    }

    @Test
    fun homeAndEndWorkOnTheVisualLineNotTheParagraph() {
        // Sixty points holds ten glyphs, so this paragraph is three lines.
        val paragraphs = paragraphsOf("aaaaa bbbbb ccccc")
        val layout = layoutOf(paragraphs)
        assertTrue(layout.lines.size >= 2)
        val onSecondLine = TextPosition(0, layout.lines[1].from + 2)
        assertEquals(
            layout.lines[1].from,
            TextNavigation.lineStart(layout, onSecondLine).offset,
        )
        assertEquals(
            layout.lines[1].to - 1,
            TextNavigation.lineEnd(layout, onSecondLine).offset,
        )
    }

    @Test
    fun endStopsBeforeTheSpaceThatCausedTheWrap() {
        // Otherwise pressing End and typing puts the text after an invisible space, which shows
        // up as the caret being on the next line.
        val paragraphs = paragraphsOf("alpha beta gamma")
        val layout = layoutOf(paragraphs)
        val end = TextNavigation.lineEnd(layout, TextPosition(0, 2))
        assertEquals("alpha beta", paragraphs[0].text.substring(0, end.offset))
    }

    @Test
    fun endOnTheLastLineGoesToTheVeryEnd() {
        val paragraphs = paragraphsOf("abc")
        val layout = layoutOf(paragraphs)
        assertEquals(3, TextNavigation.lineEnd(layout, TextPosition(0, 0)).offset)
    }

    @Test
    fun theDownArrowKeepsTheColumn() {
        val paragraphs = paragraphsOf("abcdefghij", "abcdefghij")
        val layout = layoutOf(paragraphs)
        val moved = TextNavigation.down(layout, TextPosition(0, 4))
        assertEquals(TextPosition(1, 4), moved.position)
    }

    @Test
    fun movingThroughAShortLineAndBackReturnsToTheOriginalColumn() {
        // The single rule users notice the absence of. Without a remembered column, passing
        // through "ab" pulls the caret to column two and leaves it there.
        val paragraphs = paragraphsOf("abcdefghij", "ab", "abcdefghij")
        val layout = layoutOf(paragraphs)

        val first = TextNavigation.down(layout, TextPosition(0, 8))
        assertEquals(TextPosition(1, 2), first.position)

        val second = TextNavigation.down(layout, first.position, first.desiredX)
        assertEquals(TextPosition(2, 8), second.position)
    }

    @Test
    fun theUpArrowOnTheFirstLineGoesToTheStart() {
        val paragraphs = paragraphsOf("abcdef")
        val layout = layoutOf(paragraphs)
        assertEquals(
            TextPosition(0, 0),
            TextNavigation.up(layout, TextPosition(0, 3)).position,
        )
    }

    @Test
    fun theDownArrowOnTheLastLineGoesToTheEnd() {
        val paragraphs = paragraphsOf("abcdef")
        val layout = layoutOf(paragraphs)
        assertEquals(
            TextPosition(0, 6),
            TextNavigation.down(layout, TextPosition(0, 3)).position,
        )
    }

    @Test
    fun verticalMovementWorksWithinOneWrappedParagraph() {
        val paragraphs = paragraphsOf("aaaaa bbbbb ccccc")
        val layout = layoutOf(paragraphs)
        val start = TextPosition(0, 2)
        val moved = TextNavigation.down(layout, start)
        assertTrue(moved.position.offset > layout.lines[0].to - 1)
        assertEquals(0, moved.position.paragraph)
    }

    @Test
    fun pageDownMovesByAScreenOfLines() {
        val paragraphs = paragraphsOf(*Array(20) { "line $it" })
        val layout = layoutOf(paragraphs, width = 200f)
        val moved = TextNavigation.page(
            layout = layout,
            position = TextPosition(0, 0),
            heightPoints = 50f,
            down = true,
        )
        assertEquals(5, moved.position.paragraph)
    }

    @Test
    fun pageUpStopsAtTheTop() {
        val paragraphs = paragraphsOf(*Array(20) { "line $it" })
        val layout = layoutOf(paragraphs, width = 200f)
        val moved = TextNavigation.page(
            layout = layout,
            position = TextPosition(2, 0),
            heightPoints = 500f,
            down = false,
        )
        assertEquals(0, moved.position.paragraph)
    }

    @Test
    fun theDocumentEndsAreWhereTheyShouldBe() {
        val paragraphs = paragraphsOf("ab", "cde")
        assertEquals(TextPosition(0, 0), TextNavigation.documentStart())
        assertEquals(TextPosition(1, 3), TextNavigation.documentEnd(paragraphs))
    }

    @Test
    fun aStaleCaretIsClampedRatherThanThrowing() {
        // Reachable when another device shortens the paragraph the caret is in.
        val paragraphs = paragraphsOf("ab")
        assertEquals(
            TextPosition(0, 2),
            TextPosition(9, 99).coercedInto(paragraphs),
        )
        assertEquals(
            TextPosition(0, 2),
            TextNavigation.right(paragraphs, TextPosition(9, 99)),
        )
    }

    @Test
    fun selectAllCoversEverything() {
        val paragraphs = paragraphsOf("ab", "cde")
        val all = TextRange.all(paragraphs)
        assertEquals(TextPosition(0, 0), all.start)
        assertEquals(TextPosition(1, 3), all.end)
    }

    @Test
    fun aRangeKnowsWhichPartOfEachParagraphItCovers() {
        val paragraphs = paragraphsOf("alpha", "beta", "gamma")
        val range = TextRange(TextPosition(0, 2), TextPosition(2, 3))
        assertEquals(2..5, range.rangeIn(0, paragraphs[0]))
        assertEquals(0..4, range.rangeIn(1, paragraphs[1]))
        assertEquals(0..3, range.rangeIn(2, paragraphs[2]))
    }

    @Test
    fun aRangeCoversNothingOutsideItself() {
        val paragraphs = paragraphsOf("alpha", "beta")
        val range = TextRange(TextPosition(1, 0), TextPosition(1, 2))
        assertEquals(null, range.rangeIn(0, paragraphs[0]))
    }

    @Test
    fun aBackwardsSelectionReportsItsEndsInDocumentOrder() {
        val range = TextRange(TextPosition(2, 1), TextPosition(0, 4))
        assertEquals(TextPosition(0, 4), range.start)
        assertEquals(TextPosition(2, 1), range.end)
        assertTrue(range.isReversed)
    }
}
