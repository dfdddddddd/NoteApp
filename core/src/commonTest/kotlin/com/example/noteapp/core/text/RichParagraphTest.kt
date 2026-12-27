package com.example.noteapp.core.text

import com.example.noteapp.core.doc.ArgbColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Run splicing, which is where every off-by-one in a text editor lives.
 *
 * The cases here are the ones that go wrong in practice: an edit exactly on a run boundary, a
 * restyle that starts inside one run and ends inside another, and a paragraph that has been made
 * to hold overlapping runs by something other than this code.
 */
class RichParagraphTest {

    private val bold = CharacterStyle(bold = true)
    private val italic = CharacterStyle(italic = true)

    /** "hello world" with "hello" bold. */
    private fun helloWorld() = RichParagraph(
        text = "hello world",
        runs = listOf(StyleRun(0, 5, bold)),
    )

    @Test
    fun aStyleRunCoversItsOwnRangeAndNotTheNext() {
        val paragraph = helloWorld()
        assertEquals(bold, paragraph.styleAt(0))
        assertEquals(bold, paragraph.styleAt(4))
        assertEquals(CharacterStyle.NONE, paragraph.styleAt(5))
    }

    @Test
    fun theStyleAtTheEndIsTheStyleOfTheLastCharacter() {
        // The caret parked after the text must continue the formatting it is in, or typing at the
        // end of a bold word comes out unbold.
        val paragraph = RichParagraph("hi", listOf(StyleRun(0, 2, bold)))
        assertEquals(bold, paragraph.styleAt(2))
    }

    @Test
    fun typingInsideARunExtendsIt() {
        val result = helloWorld().insert(3, "XX")
        assertEquals("helXXlo world", result.text)
        assertEquals(listOf(StyleRun(0, 7, bold)), result.runs)
    }

    @Test
    fun typingJustAfterARunContinuesItsStyle() {
        // This is the case a user hits constantly: finish a bold word, keep typing, expect bold.
        val result = helloWorld().insert(5, "!")
        assertEquals("hello! world", result.text)
        assertEquals(listOf(StyleRun(0, 6, bold)), result.runs)
    }

    @Test
    fun typingAtTheVeryStartTakesTheStyleOfWhatFollows() {
        // There is no preceding character to continue from, so the rule falls back to the one
        // after the caret. Typing at the front of a bold paragraph gives bold, rather than
        // stranding one unstyled word before it.
        val result = helloWorld().insert(0, "oh ")
        assertEquals("oh hello world", result.text)
        assertEquals(listOf(StyleRun(0, 8, bold)), result.runs)
    }

    @Test
    fun typingIntoAnEmptyParagraphTakesNoStyleAtAll() {
        val result = RichParagraph("").insert(0, "x")
        assertEquals("x", result.text)
        assertTrue(result.runs.isEmpty())
    }

    @Test
    fun anExplicitStyleWinsOverWhatSurroundsIt() {
        val result = RichParagraph("ab").insert(1, "X", italic)
        assertEquals(listOf(StyleRun(1, 2, italic)), result.runs)
    }

    @Test
    fun deletingInsideARunShrinksIt() {
        val result = helloWorld().delete(1, 3)
        assertEquals("hlo world", result.text)
        assertEquals(listOf(StyleRun(0, 3, bold)), result.runs)
    }

    @Test
    fun deletingAcrossARunBoundaryJoinsWhatIsLeft() {
        val result = helloWorld().delete(3, 8)
        assertEquals("helrld", result.text)
        assertEquals(listOf(StyleRun(0, 3, bold)), result.runs)
    }

    @Test
    fun deletingAWholeRunRemovesIt() {
        val result = helloWorld().delete(0, 5)
        assertEquals(" world", result.text)
        assertTrue(result.runs.isEmpty())
    }

    @Test
    fun replacingKeepsTheStyleThatWasThere() {
        val result = helloWorld().replace(0, 5, "HI")
        assertEquals("HI world", result.text)
        assertEquals(listOf(StyleRun(0, 2, bold)), result.runs)
    }

    @Test
    fun aSubstringCarriesItsOwnRunsRebased() {
        val result = helloWorld().substring(3, 8)
        assertEquals("lo wo", result.text)
        assertEquals(listOf(StyleRun(0, 2, bold)), result.runs)
    }

    @Test
    fun splittingDividesTheRuns() {
        val (head, tail) = helloWorld().splitAt(3)
        assertEquals("hel", head.text)
        assertEquals(listOf(StyleRun(0, 3, bold)), head.runs)
        assertEquals("lo world", tail.text)
        assertEquals(listOf(StyleRun(0, 2, bold)), tail.runs)
    }

    @Test
    fun pressingReturnAtTheEndOfAHeadingStartsBodyText() {
        val heading = RichParagraph("Chapter", style = ParagraphStyle(role = StyleRole.HEADING_1))
        val (head, tail) = heading.splitAt(7)
        assertEquals(StyleRole.HEADING_1, head.style.role)
        assertEquals(StyleRole.BODY, tail.style.role)
    }

    @Test
    fun splittingAHeadingInTheMiddleLeavesBothHalvesHeadings() {
        val heading = RichParagraph("Chapter", style = ParagraphStyle(role = StyleRole.HEADING_1))
        val (head, tail) = heading.splitAt(3)
        assertEquals(StyleRole.HEADING_1, head.style.role)
        assertEquals(StyleRole.HEADING_1, tail.style.role)
    }

    @Test
    fun appendingShiftsTheSecondParagraphsRuns() {
        val first = RichParagraph("ab", listOf(StyleRun(0, 2, bold)))
        val second = RichParagraph("cd", listOf(StyleRun(0, 2, italic)))
        val joined = first.append(second)
        assertEquals("abcd", joined.text)
        assertEquals(
            listOf(StyleRun(0, 2, bold), StyleRun(2, 4, italic)),
            joined.runs,
        )
    }

    @Test
    fun joiningParagraphsKeepsTheFirstOnesFormatting() {
        val heading = RichParagraph("Title", style = ParagraphStyle(role = StyleRole.HEADING_1))
        val body = RichParagraph(" and text")
        assertEquals(StyleRole.HEADING_1, heading.append(body).style.role)
    }

    @Test
    fun restylingAcrossTwoRunsSplitsBothCorrectly() {
        // The case clipping runs in place gets wrong: the range begins inside the bold run and
        // ends inside the italic one.
        val paragraph = RichParagraph(
            text = "aaabbb",
            runs = listOf(StyleRun(0, 3, bold), StyleRun(3, 6, italic)),
        )
        val result = paragraph.applyStyle(2, 4, CharacterStyle(underline = true))
        assertEquals(
            listOf(
                StyleRun(0, 2, bold),
                StyleRun(2, 3, CharacterStyle(bold = true, underline = true)),
                StyleRun(3, 4, CharacterStyle(italic = true, underline = true)),
                StyleRun(4, 6, italic),
            ),
            result.runs,
        )
    }

    @Test
    fun restylingTheWholeParagraphProducesOneRun() {
        val result = RichParagraph("abc").applyStyle(0, 3, bold)
        assertEquals(listOf(StyleRun(0, 3, bold)), result.runs)
    }

    @Test
    fun clearingStyleLeavesNoRunsAtAll() {
        val result = helloWorld().clearStyle(0, 11)
        assertTrue(result.runs.isEmpty())
    }

    @Test
    fun adjacentRunsWithTheSameStyleAreMergedIntoOne() {
        val messy = RichParagraph(
            text = "abcdef",
            runs = listOf(StyleRun(0, 3, bold), StyleRun(3, 6, bold)),
        )
        assertEquals(listOf(StyleRun(0, 6, bold)), messy.normalised().runs)
    }

    @Test
    fun aRunReachingPastTheTextIsClippedRatherThanRejected() {
        // Reachable from a file written by something else. A slightly wrong note must still open.
        val messy = RichParagraph(text = "abc", runs = listOf(StyleRun(0, 99, bold)))
        assertEquals(listOf(StyleRun(0, 3, bold)), messy.normalised().runs)
    }

    @Test
    fun overlappingRunsAreResolvedInFavourOfTheLater() {
        val messy = RichParagraph(
            text = "abcdef",
            runs = listOf(StyleRun(0, 4, bold), StyleRun(2, 6, italic)),
        )
        assertEquals(
            listOf(StyleRun(0, 2, bold), StyleRun(2, 6, italic)),
            messy.normalised().runs,
        )
    }

    @Test
    fun anEmptyStyleIsNotStoredAsARun() {
        val messy = RichParagraph(text = "abc", runs = listOf(StyleRun(0, 3, CharacterStyle.NONE)))
        assertTrue(messy.normalised().runs.isEmpty())
    }


    @Test
    fun resolvedSpansCoverEveryCharacterExactlyOnce() {
        val paragraph = RichParagraph(
            text = "aaabbbccc",
            runs = listOf(StyleRun(3, 6, bold)),
        )
        val spans = paragraph.resolvedSpans()
        assertEquals(0, spans.first().from)
        assertEquals(9, spans.last().to)
        for (index in 0 until spans.size - 1) {
            assertEquals(spans[index].to, spans[index + 1].from)
        }
    }

    @Test
    fun aRunOverridesOnlyWhatItStates() {
        val paragraph = RichParagraph(
            text = "ab",
            runs = listOf(StyleRun(0, 1, CharacterStyle(bold = true))),
            style = ParagraphStyle(
                role = StyleRole.BODY,
                character = CharacterStyle(sizePoints = 20f, color = ArgbColor.WHITE),
            ),
        )
        val resolved = paragraph.resolvedStyleAt(0)
        assertTrue(resolved.bold)
        // The paragraph's size and colour show through the run that only said "bold".
        assertEquals(20f, resolved.sizePoints)
        assertEquals(ArgbColor.WHITE, resolved.color)
    }

    @Test
    fun aRoleContributesItsOwnDefaults() {
        val heading = RichParagraph("T", style = ParagraphStyle(role = StyleRole.HEADING_1))
        val resolved = heading.resolvedStyleAt(0)
        assertTrue(resolved.bold)
        assertTrue(resolved.sizePoints > ResolvedCharacterStyle.DEFAULT.sizePoints)
    }

    @Test
    fun anAbsurdFontSizeIsClampedRatherThanTrusted() {
        val paragraph = RichParagraph(
            text = "a",
            runs = listOf(StyleRun(0, 1, CharacterStyle(sizePoints = -5f))),
        )
        assertEquals(CharacterStyle.MIN_SIZE_POINTS, paragraph.resolvedStyleAt(0).sizePoints)
    }

    @Test
    fun colourDoesNotSplitTheMetricsCache() {
        // Two runs differing only in colour must share one metrics key, or a multi-coloured page
        // measures every run separately.
        val red = CharacterStyle(color = ArgbColor.of(0xFF, 0xFF, 0, 0))
        val plain = RichParagraph("ab").resolvedStyleAt(0)
        val coloured = RichParagraph("ab", listOf(StyleRun(0, 1, red))).resolvedStyleAt(0)
        assertEquals(plain.metrics, coloured.metrics)
    }

    @Test
    fun superscriptChangesTheMetricsKeyAndTheBaseline() {
        val superscript = CharacterStyle(baseline = BaselineShift.SUPERSCRIPT)
        val resolved = RichParagraph("x2", listOf(StyleRun(1, 2, superscript))).resolvedStyleAt(1)
        assertTrue(resolved.metrics.sizePoints < ResolvedCharacterStyle.DEFAULT.sizePoints)
        assertTrue(resolved.baselineOffsetPoints < 0f)
    }
}
