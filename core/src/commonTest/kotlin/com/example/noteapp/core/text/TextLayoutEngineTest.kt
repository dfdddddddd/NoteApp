package com.example.noteapp.core.text

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The layout engine, measured against arithmetic rather than against a font.
 *
 * [FixedGlyphMetrics] makes every glyph exactly 6 points wide at the 10-point size used here, so
 * "this line holds ten characters" is a statement a test can make. That is the whole reason the
 * metrics are an injected interface: with a real face these assertions could only have been
 * "looks about right", checked by eye, once.
 */
class TextLayoutEngineTest {

    /** 10 pt text, 6 pt per glyph, 8 pt ascent, 2 pt descent: a 10 pt natural line. */
    private val metrics = FixedGlyphMetrics()
    private val engine = TextLayoutEngine(metrics)
    private val base = ResolvedCharacterStyle.DEFAULT.copy(sizePoints = 10f)

    private fun constraints(
        width: Float,
        height: Float? = null,
    ) = TextConstraints(widthPoints = width, maxHeightPoints = height, base = base)

    /** No space before or after, so line positions are the line heights and nothing else. */
    private fun plain(text: String, align: TextAlign = TextAlign.START) = RichParagraph(
        text = text,
        style = ParagraphStyle(
            align = align,
            spaceBeforePoints = 0f,
            spaceAfterPoints = 0f,
            lineHeightMultiple = 1f,
        ),
    )

    private fun assertClose(expected: Float, actual: Float, tolerance: Float = 0.01f) {
        assertTrue(
            abs(expected - actual) <= tolerance,
            "expected $expected but was $actual",
        )
    }

    @Test
    fun aShortParagraphIsOneLine() {
        val layout = engine.layout(listOf(plain("hello")), constraints(200f))
        assertEquals(1, layout.lines.size)
        assertEquals(0, layout.lines[0].from)
        assertEquals(5, layout.lines[0].to)
        assertClose(30f, layout.lines[0].inkWidthPoints)
    }

    @Test
    fun anEmptyParagraphStillGetsALine() {
        // A blank line is a real thing in a document and the caret has to have somewhere to sit.
        val layout = engine.layout(listOf(plain("")), constraints(200f))
        assertEquals(1, layout.lines.size)
        assertTrue(layout.lines[0].isEmpty)
        assertClose(10f, layout.lines[0].heightPoints)
    }

    @Test
    fun aLineWrapsAtTheLastSpaceThatFits() {
        // 60 pt measure = exactly ten glyphs. "alpha beta" is ten characters, so it fits; the
        // next word must go to the second line.
        val layout = engine.layout(listOf(plain("alpha beta gamma")), constraints(60f))
        assertEquals(2, layout.lines.size)
        assertEquals("alpha beta " to 0, layout.text(0) to layout.lines[0].from)
        assertEquals("gamma", layout.text(1))
    }

    @Test
    fun lineRangesTileTheParagraphWithNoGaps() {
        // Caret arithmetic depends on this, so it is asserted rather than assumed.
        val paragraph = plain("the quick brown fox jumps over the lazy dog")
        val layout = engine.layout(listOf(paragraph), constraints(70f))
        assertTrue(layout.lines.size > 3)
        assertEquals(0, layout.lines.first().from)
        assertEquals(paragraph.length, layout.lines.last().to)
        for (index in 0 until layout.lines.size - 1) {
            assertEquals(layout.lines[index].to, layout.lines[index + 1].from)
        }
    }

    @Test
    fun aWordLongerThanTheMeasureBreaksRatherThanDisappearing() {
        // There is no break opportunity inside it, so the only options are to break mid-word or
        // to lose the text off the edge of the frame.
        val layout = engine.layout(listOf(plain("supercalifragilistic")), constraints(30f))
        assertTrue(layout.lines.size > 1)
        assertEquals(20, layout.lines.last().to)
        for (line in layout.lines) assertTrue(line.length > 0)
    }

    @Test
    fun aMeasureNarrowerThanOneGlyphStillTerminates() {
        // The forced-progress guarantee. Without it this loops forever.
        val layout = engine.layout(listOf(plain("abcdef")), constraints(1f))
        assertEquals(6, layout.lines.size)
        assertEquals(6, layout.lines.last().to)
    }

    @Test
    fun aSurrogatePairIsNeverSplitAcrossLines() {
        val layout = engine.layout(listOf(plain("a😀b")), constraints(7f))
        for (line in layout.lines) {
            assertTrue(
                GraphemeBreaker.isBoundary(layout.paragraphs[0].text, line.from),
                "line started mid-cluster at ${line.from}",
            )
        }
    }

    @Test
    fun trailingSpacesHangPastTheMarginRatherThanWrapping() {
        // "ab" plus four spaces is 36 pt of advances in a 20 pt measure, but the spaces take no
        // room at a line end, so this stays one line.
        val layout = engine.layout(listOf(plain("ab    ")), constraints(20f))
        assertEquals(1, layout.lines.size)
        assertClose(12f, layout.lines[0].inkWidthPoints)
    }

    @Test
    fun aParagraphExactlyAsWideAsItsMeasureDoesNotOrphanItsLastCharacter() {
        // The classic float-rounding bug: ten 6 pt glyphs in a 60 pt measure sum to 60.000002.
        val layout = engine.layout(listOf(plain("abcdefghij")), constraints(60f))
        assertEquals(1, layout.lines.size)
    }

    @Test
    fun lineHeightComesFromTheTallestStyleOnTheLine() {
        val paragraph = plain("small BIG").copy(
            runs = listOf(StyleRun(6, 9, CharacterStyle(sizePoints = 40f))),
        )
        val layout = engine.layout(listOf(paragraph), constraints(400f))
        assertEquals(1, layout.lines.size)
        // 40 pt text: 32 pt ascent, 8 pt descent.
        assertClose(40f, layout.lines[0].heightPoints)
        assertClose(32f, layout.lines[0].ascentPoints)
    }

    @Test
    fun aLineHeightMultipleIsSplitAboveAndBelowTheText() {
        val paragraph = RichParagraph(
            text = "x",
            style = ParagraphStyle(
                spaceBeforePoints = 0f,
                spaceAfterPoints = 0f,
                lineHeightMultiple = 2f,
            ),
        )
        val layout = engine.layout(listOf(paragraph), constraints(200f))
        val line = layout.lines[0]
        assertClose(20f, line.heightPoints)
        // Half of the extra 10 pt goes above, so the baseline is at 5 + 8.
        assertClose(13f, line.baselinePoints)
    }

    @Test
    fun spaceBeforeAndAfterSeparateParagraphs() {
        val paragraphs = listOf(
            RichParagraph("a", style = ParagraphStyle(spaceBeforePoints = 0f, spaceAfterPoints = 7f, lineHeightMultiple = 1f)),
            RichParagraph("b", style = ParagraphStyle(spaceBeforePoints = 3f, spaceAfterPoints = 0f, lineHeightMultiple = 1f)),
        )
        val layout = engine.layout(paragraphs, constraints(200f))
        assertClose(0f, layout.lines[0].topPoints)
        assertClose(20f, layout.lines[1].topPoints)
        assertClose(30f, layout.heightPoints)
    }

    @Test
    fun centringOffsetsTheLineByHalfTheSlack() {
        val layout = engine.layout(listOf(plain("abc", TextAlign.CENTER)), constraints(100f))
        assertClose(41f, layout.lines[0].startXPoints)
    }

    @Test
    fun endAlignmentPushesTheLineToTheRightMargin() {
        val layout = engine.layout(listOf(plain("abc", TextAlign.END)), constraints(100f))
        assertClose(82f, layout.lines[0].startXPoints)
    }

    @Test
    fun justificationWidensTheSpacesOfEveryLineButTheLast() {
        val layout = engine.layout(
            listOf(plain("aa bb cc dd ee ff", TextAlign.JUSTIFY)),
            constraints(60f),
        )
        assertTrue(layout.lines.size >= 2)
        assertTrue(layout.lines.first().justifySpacePoints > 0f)
        // A justified final line would spread one word across the full measure, which is not what
        // justification means.
        assertClose(0f, layout.lines.last().justifySpacePoints)
    }

    @Test
    fun theCaretOnAJustifiedLineFollowsTheWidenedSpaces() {
        val paragraph = plain("aa bb cc dd ee ff", TextAlign.JUSTIFY)
        val layout = engine.layout(listOf(paragraph), constraints(60f))
        val line = layout.lines.first()
        val afterFirstSpace = line.xAt(3, paragraph.text)
        assertClose(12f + 6f + line.justifySpacePoints, afterFirstSpace)
    }

    @Test
    fun anIndentMovesTheWholeParagraphAndShortensItsMeasure() {
        val paragraph = RichParagraph(
            text = "abcdefghij",
            style = ParagraphStyle(
                indentPoints = 30f,
                spaceBeforePoints = 0f,
                spaceAfterPoints = 0f,
                lineHeightMultiple = 1f,
            ),
        )
        val layout = engine.layout(listOf(paragraph), constraints(60f))
        assertClose(30f, layout.lines[0].startXPoints)
        // Only 30 pt of measure is left, so five glyphs per line.
        assertEquals(5, layout.lines[0].to)
    }

    @Test
    fun aFirstLineIndentAppliesOnlyToTheFirstLine() {
        val paragraph = RichParagraph(
            text = "aaaa bbbb cccc",
            style = ParagraphStyle(
                firstLineIndentPoints = 12f,
                spaceBeforePoints = 0f,
                spaceAfterPoints = 0f,
                lineHeightMultiple = 1f,
            ),
        )
        val layout = engine.layout(listOf(paragraph), constraints(60f))
        assertClose(12f, layout.lines[0].startXPoints)
        assertClose(0f, layout.lines[1].startXPoints)
    }

    @Test
    fun aBulletIsPlacedInTheIndentItCreated() {
        val item = RichParagraph(
            text = "item",
            style = ParagraphStyle(listKind = ListKind.BULLET),
        )
        val layout = engine.layout(listOf(item), constraints(200f))
        val marker = assertNotNull(layout.lines[0].marker)
        assertEquals("\u2022", marker.text)
        // Text indented one level; the bullet sits to its left, inside the frame.
        assertClose(ParagraphStyle.INDENT_STEP_POINTS, layout.lines[0].startXPoints)
        assertTrue(marker.xPoints >= 0f)
        assertTrue(marker.xPoints < layout.lines[0].startXPoints)
    }

    @Test
    fun onlyTheFirstLineOfAListItemCarriesItsMarker() {
        val item = RichParagraph(
            text = "a much longer item that has to wrap",
            style = ParagraphStyle(listKind = ListKind.BULLET),
        )
        val layout = engine.layout(listOf(item), constraints(80f))
        assertTrue(layout.lines.size > 1)
        assertNotNull(layout.lines[0].marker)
        assertNull(layout.lines[1].marker)
    }

    @Test
    fun numberingIsComputedAcrossParagraphs() {
        val items = (1..3).map {
            RichParagraph("item $it", style = ParagraphStyle(listKind = ListKind.NUMBERED))
        }
        val layout = engine.layout(items, constraints(200f))
        assertEquals(listOf("1.", "2.", "3."), layout.lines.mapNotNull { it.marker?.text })
    }

    @Test
    fun aParagraphOfProseResetsANumberedList() {
        val items = listOf(
            RichParagraph("a", style = ParagraphStyle(listKind = ListKind.NUMBERED)),
            RichParagraph("b", style = ParagraphStyle(listKind = ListKind.NUMBERED)),
            RichParagraph("prose"),
            RichParagraph("c", style = ParagraphStyle(listKind = ListKind.NUMBERED)),
        )
        val layout = engine.layout(items, constraints(200f))
        assertEquals(listOf("1.", "2.", "1."), layout.lines.mapNotNull { it.marker?.text })
    }

    /** A chosen marker style is what gets laid out, counter and all. */
    @Test
    fun aChosenMarkerStyleIsUsedForEveryItem() {
        val items = (1..3).map {
            RichParagraph(
                "item $it",
                style = ParagraphStyle(
                    listKind = ListKind.NUMBERED,
                    listMarker = ListMarkerStyle.LOWER_ALPHA,
                ),
            )
        }
        val layout = engine.layout(items, constraints(200f))
        assertEquals(listOf("a.", "b.", "c."), layout.lines.mapNotNull { it.marker?.text })
    }

    /** Enclosed numerals are one glyph each, so they have to be measured as one. */
    @Test
    fun enclosedNumeralsAreLaidOutAsSingleGlyphs() {
        val items = (1..2).map {
            RichParagraph(
                "item $it",
                style = ParagraphStyle(
                    listKind = ListKind.NUMBERED,
                    listMarker = ListMarkerStyle.CIRCLED_DECIMAL,
                ),
            )
        }
        val layout = engine.layout(items, constraints(200f))
        val markers = layout.lines.mapNotNull { it.marker }
        assertEquals(listOf("\u2460", "\u2461"), markers.map { it.text })
        // Measured, not assumed: a marker of zero width would let the text sit on top of it.
        assertTrue(markers.all { it.widthPoints > 0f })
    }

    /**
     * Counters are per level and the deeper ones reset on the way out.
     *
     * The glyphs changed when marker styles arrived - an unset style now follows the level, so the
     * second level letters rather than repeating decimals, which is what every word processor does
     * and what the markers were added for. The *counting* is what this test is about, and it is
     * unchanged: 1, then a and b inside it, then 2, then a again because leaving the deeper level
     * ended that list.
     */
    @Test
    fun nestedNumberingCountsPerLevelAndResetsOnTheWayOut() {
        val items = listOf(
            RichParagraph("a", style = ParagraphStyle(listKind = ListKind.NUMBERED, listLevel = 0)),
            RichParagraph("i", style = ParagraphStyle(listKind = ListKind.NUMBERED, listLevel = 1)),
            RichParagraph("ii", style = ParagraphStyle(listKind = ListKind.NUMBERED, listLevel = 1)),
            RichParagraph("b", style = ParagraphStyle(listKind = ListKind.NUMBERED, listLevel = 0)),
            RichParagraph("i", style = ParagraphStyle(listKind = ListKind.NUMBERED, listLevel = 1)),
        )
        val layout = engine.layout(items, constraints(200f))
        assertEquals(
            listOf("1.", "a.", "b.", "2.", "a."),
            layout.lines.mapNotNull { it.marker?.text },
        )
    }

    /** Forcing one style everywhere keeps the per-level counting but not the per-level glyph. */
    @Test
    fun anExplicitStyleStillCountsPerLevel() {
        val items = listOf(
            RichParagraph("a", style = decimalAtLevel(0)),
            RichParagraph("i", style = decimalAtLevel(1)),
            RichParagraph("ii", style = decimalAtLevel(1)),
            RichParagraph("b", style = decimalAtLevel(0)),
        )
        val layout = engine.layout(items, constraints(200f))
        assertEquals(
            listOf("1.", "1.", "2.", "2."),
            layout.lines.mapNotNull { it.marker?.text },
        )
    }

    private fun decimalAtLevel(level: Int) = ParagraphStyle(
        listKind = ListKind.NUMBERED,
        listLevel = level,
        listMarker = ListMarkerStyle.DECIMAL,
    )

    @Test
    fun deeperBulletsUseADifferentGlyph() {
        val items = listOf(
            RichParagraph("a", style = ParagraphStyle(listKind = ListKind.BULLET, listLevel = 0)),
            RichParagraph("b", style = ParagraphStyle(listKind = ListKind.BULLET, listLevel = 1)),
        )
        val layout = engine.layout(items, constraints(200f))
        val glyphs = layout.lines.mapNotNull { it.marker?.text }
        assertEquals(2, glyphs.size)
        assertTrue(glyphs[0] != glyphs[1])
    }

    @Test
    fun aCheckboxReservesRoomWithoutMeasuringAGlyph() {
        val item = RichParagraph(
            text = "task",
            style = ParagraphStyle(listKind = ListKind.CHECKBOX, checked = true),
        )
        val layout = engine.layout(listOf(item), constraints(200f))
        val marker = assertNotNull(layout.lines[0].marker)
        assertEquals(ListKind.CHECKBOX, marker.kind)
        assertTrue(marker.checked)
        assertTrue(marker.widthPoints > 0f)
    }

    @Test
    fun aBoundedFrameReportsWhereItsContinuationStarts() {
        // Four lines of 10 pt in a 25 pt frame: two fit, and the overflow names the third.
        val paragraph = plain("aaaaaaaaaa bbbbbbbbbb cccccccccc dddddddddd")
        val layout = engine.layout(listOf(paragraph), constraints(60f, height = 25f))
        assertEquals(2, layout.lines.size)
        val overflow = assertNotNull(layout.overflowFrom)
        assertEquals(0, overflow.paragraph)
        assertEquals(layout.lines.last().to, overflow.offset)
    }

    @Test
    fun overflowIsNullWhenEverythingFits() {
        val layout = engine.layout(listOf(plain("short")), constraints(200f, height = 500f))
        assertNull(layout.overflowFrom)
        assertFalse(layout.hasOverflow)
    }

    @Test
    fun aFrameTooShortForEvenOneLineStillPlacesIt() {
        // The progress guarantee for a chain of continuation frames: without it, a page shorter
        // than its own first line would hand the whole text to the next page forever.
        val layout = engine.layout(listOf(plain("abc")), constraints(200f, height = 2f))
        assertEquals(1, layout.lines.size)
        assertNull(layout.overflowFrom)
    }

    @Test
    fun overflowNamesTheParagraphItStartsIn() {
        val paragraphs = listOf(plain("one"), plain("two"), plain("three"))
        val layout = engine.layout(paragraphs, constraints(200f, height = 25f))
        assertEquals(2, layout.lines.size)
        assertEquals(TextPosition(2, 0), layout.overflowFrom)
    }

    @Test
    fun measuringHeightIgnoresTheFrameBound() {
        val paragraph = plain("aaaaaaaaaa bbbbbbbbbb cccccccccc")
        val bounded = constraints(60f, height = 15f)
        assertClose(30f, engine.measureHeight(listOf(paragraph), bounded))
    }

    @Test
    fun aNegativeFrameWidthDoesNotHangTheLayout() {
        // Reachable from a mis-sized text box. It must render oddly, not loop.
        val layout = engine.layout(listOf(plain("abcdef")), constraints(-50f))
        assertTrue(layout.lines.isNotEmpty())
        assertEquals(6, layout.lines.last().to)
    }

    @Test
    fun segmentsCoverTheLineAndCarryTheirOwnStyles() {
        val paragraph = plain("aaabbb").copy(
            runs = listOf(StyleRun(3, 6, CharacterStyle(bold = true))),
        )
        val layout = engine.layout(listOf(paragraph), constraints(200f))
        val segments = layout.lines[0].segments
        assertEquals(2, segments.size)
        assertEquals(0, segments[0].from)
        assertEquals(3, segments[0].to)
        assertEquals(6, segments[1].to)
        assertTrue(segments[1].style.bold)
        assertClose(segments[0].xPoints + segments[0].widthPoints, segments[1].xPoints)
    }

    private fun TextLayout.text(lineIndex: Int): String {
        val line = lines[lineIndex]
        return paragraphs[line.paragraphIndex].text.substring(line.from, line.to)
    }
}

/** Hit-testing and caret geometry, which every click and arrow key goes through. */
class TextLayoutHitTestTest {

    private val engine = TextLayoutEngine(FixedGlyphMetrics())
    private val base = ResolvedCharacterStyle.DEFAULT.copy(sizePoints = 10f)

    private fun layoutOf(vararg texts: String, width: Float = 60f): TextLayout = engine.layout(
        texts.map {
            RichParagraph(
                text = it,
                style = ParagraphStyle(
                    spaceBeforePoints = 0f,
                    spaceAfterPoints = 0f,
                    lineHeightMultiple = 1f,
                ),
            )
        },
        TextConstraints(widthPoints = width, base = base),
    )

    @Test
    fun clickingTheLeftHalfOfAGlyphPutsTheCaretBeforeIt() {
        val layout = layoutOf("abcdefghij")
        assertEquals(TextPosition(0, 0), layout.positionAt(1f, 5f))
        assertEquals(TextPosition(0, 1), layout.positionAt(5f, 5f))
        assertEquals(TextPosition(0, 1), layout.positionAt(7f, 5f))
    }

    @Test
    fun clickingPastTheEndOfALineLandsAtItsEnd() {
        val layout = layoutOf("abc")
        assertEquals(TextPosition(0, 3), layout.positionAt(500f, 5f))
    }

    @Test
    fun clickingBelowTheLastLineLandsInIt() {
        val layout = layoutOf("abc", "def")
        assertEquals(1, layout.positionAt(0f, 900f).paragraph)
    }

    @Test
    fun clickingPicksTheLineTheYCoordinateIsIn() {
        val layout = layoutOf("aaa", "bbb", "ccc")
        assertEquals(0, layout.positionAt(0f, 5f).paragraph)
        assertEquals(1, layout.positionAt(0f, 15f).paragraph)
        assertEquals(2, layout.positionAt(0f, 25f).paragraph)
    }

    @Test
    fun aClickNeverLandsInsideAGraphemeCluster() {
        val layout = layoutOf("a😀b")
        for (x in 0..30) {
            val position = layout.positionAt(x.toFloat(), 5f)
            assertTrue(
                GraphemeBreaker.isBoundary("a😀b", position.offset),
                "x=$x gave offset ${position.offset}, which is inside a cluster",
            )
        }
    }

    @Test
    fun theCaretIsAsTallAsItsLine() {
        val layout = layoutOf("abc")
        val rect = layout.caretRect(TextPosition(0, 1))
        assertEquals(0f, rect.top)
        assertEquals(10f, rect.bottom)
        assertTrue(rect.left > 0f)
        assertTrue(rect.width > 0f)
    }

    @Test
    fun theCaretAtAWrapPointSitsAtTheStartOfTheSecondLine() {
        // Typing the last character that fits must leave the caret visible on the next line, not
        // hanging off the right edge of the previous one.
        // Sixty points is exactly ten glyphs, so this wraps after "alpha beta ".
        val layout = layoutOf("alpha beta gamma")
        assertEquals(2, layout.lines.size)
        val wrap = layout.lines[1].from
        val rect = layout.caretRect(TextPosition(0, wrap))
        assertEquals(layout.lines[1].topPoints, rect.top)
    }

    @Test
    fun aSelectionWithinOneLineIsOneRectangle() {
        val layout = layoutOf("abcdefghij")
        val rects = layout.selectionRects(
            TextRange(TextPosition(0, 2), TextPosition(0, 5)),
        )
        assertEquals(1, rects.size)
        assertEquals(12f, rects[0].left)
        assertEquals(30f, rects[0].right)
    }

    @Test
    fun aSelectionAcrossLinesIsOneRectanglePerLine() {
        val layout = layoutOf("aaa", "bbb", "ccc")
        val rects = layout.selectionRects(
            TextRange(TextPosition(0, 1), TextPosition(2, 2)),
        )
        assertEquals(3, rects.size)
    }

    @Test
    fun anEmptySelectionHighlightsNothing() {
        val layout = layoutOf("abc")
        assertTrue(layout.selectionRects(TextRange.collapsed(TextPosition(0, 1))).isEmpty())
    }

    @Test
    fun aSelectedBlankLineStillShows() {
        val layout = layoutOf("abc", "", "def")
        val rects = layout.selectionRects(
            TextRange(TextPosition(0, 0), TextPosition(2, 3)),
        )
        assertEquals(3, rects.size)
        assertTrue(rects[1].width > 0f)
    }

    @Test
    fun aDoubleClickSelectsTheWordUnderIt() {
        val layout = layoutOf("alpha beta", width = 200f)
        val range = layout.wordAt(40f, 5f)
        assertEquals(6, range.start.offset)
        assertEquals(10, range.end.offset)
    }

    @Test
    fun aTripleClickSelectsTheWholeParagraph() {
        val layout = layoutOf("alpha beta", width = 200f)
        val range = layout.paragraphAt(40f, 5f)
        assertEquals(0, range.start.offset)
        assertEquals(10, range.end.offset)
    }

    @Test
    fun theXOfAnOffsetAndTheOffsetOfThatXAgree() {
        val layout = layoutOf("the quick brown fox", width = 200f)
        val line = layout.lines[0]
        val text = layout.paragraphs[0].text
        for (offset in 0..text.length) {
            val x = line.xAt(offset, text)
            assertEquals(offset, line.offsetAt(x, text), "round trip failed at $offset")
        }
    }
}
