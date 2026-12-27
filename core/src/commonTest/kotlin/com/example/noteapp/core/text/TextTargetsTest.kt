package com.example.noteapp.core.text

import com.example.noteapp.core.doc.RectPt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Which words a double-tap or a scribble lands on.
 *
 * With [FixedGlyphMetrics] every glyph is 6 points wide and a line is 10 points tall, so the text
 * "the quick brown fox" has "quick" at x 24..54, and "which characters is the scribble over" is a
 * sum rather than a judgement. Two things recur: the range is always whole words, and a gesture
 * that is *near* text is not *on* it.
 */
class TextTargetsTest {

    private val engine = TextLayoutEngine(FixedGlyphMetrics())
    private val base = ResolvedCharacterStyle.DEFAULT.copy(sizePoints = 10f)

    private fun paragraph(text: String) = RichParagraph(
        text = text,
        style = ParagraphStyle(
            spaceBeforePoints = 0f,
            spaceAfterPoints = 0f,
            lineHeightMultiple = 1f,
        ),
    )

    private fun layout(vararg paragraphs: String, width: Float = 400f) = engine.layout(
        paragraphs.map(::paragraph),
        TextConstraints(widthPoints = width, maxHeightPoints = null, base = base),
    )

    private fun TextRange.within(layout: TextLayout): String =
        layout.paragraphs[start.paragraph].text.substring(start.offset, end.offset)

    // ------------------------------------------------------------------ a point

    @Test
    fun aPointOnAWordGivesThatWord() {
        val text = layout("the quick brown fox")

        // x 30 is inside "quick", which runs 24..54; y 5 is mid-line.
        assertEquals("quick", assertNotNull(TextTargets.wordAt(text, 30f, 5f)).within(text))
    }

    @Test
    fun aPointOnTheFirstAndLastWordsWorks() {
        val text = layout("the quick brown fox")

        assertEquals("the", TextTargets.wordAt(text, 3f, 5f)!!.within(text))
        assertEquals("fox", TextTargets.wordAt(text, 110f, 5f)!!.within(text))
    }

    /** The layout's own lookup clamps; a gesture that deletes must not. */
    @Test
    fun aPointBelowTheTextIsNotOnAWord() {
        val text = layout("the quick brown fox")

        assertNull(TextTargets.wordAt(text, 30f, 60f))
    }

    @Test
    fun aPointFarBeyondTheEndOfALineIsNotOnAWord() {
        val text = layout("the quick brown fox")

        assertNull(TextTargets.wordAt(text, 300f, 5f), "the margin was taken for the last word")
    }

    @Test
    fun aPointOnTheSpaceBetweenWordsIsNotOnAWord() {
        val text = layout("the  quick")

        // Two spaces, at x 18..30: a point in the middle of them.
        assertNull(TextTargets.wordAt(text, 24f, 5f))
    }

    @Test
    fun aPointOnAnEmptyFrameIsNotOnAWord() {
        assertNull(TextTargets.wordAt(layout(""), 5f, 5f))
    }

    // ------------------------------------------------------------------ a scribble

    @Test
    fun aScribbleOverOneWordTakesThatWord() {
        val text = layout("the quick brown fox")

        // Over x 24..54, exactly "quick", at line height.
        val range = TextTargets.rangeUnder(text, RectPt(24f, 0f, 54f, 10f))

        assertEquals("quick", assertNotNull(range).within(text))
    }

    /** A scribble starting and ending part-way through words takes both, whole. */
    @Test
    fun aScribbleThatEndsInsideWordsWidensToWholeWords() {
        val text = layout("the quick brown fox")

        // x 28 is inside "quick"; x 70 is inside "brown" (which runs 60..90).
        val range = TextTargets.rangeUnder(text, RectPt(28f, 0f, 70f, 10f))

        assertEquals("quick brown", assertNotNull(range).within(text))
    }

    @Test
    fun spaceAtEitherEndIsTrimmed() {
        val text = layout("the quick brown fox")

        // From the space before "quick" (x 18..24) to the space after it (54..60).
        val range = TextTargets.rangeUnder(text, RectPt(19f, 0f, 59f, 10f))

        assertEquals("quick", assertNotNull(range).within(text))
    }

    @Test
    fun aScribbleBesideTheTextCoversNothing() {
        val text = layout("the quick brown fox")

        assertNull(TextTargets.rangeUnder(text, RectPt(300f, 0f, 340f, 10f)))
    }

    @Test
    fun aScribbleBelowTheTextCoversNothing() {
        val text = layout("the quick brown fox")

        assertNull(TextTargets.rangeUnder(text, RectPt(24f, 40f, 54f, 52f)))
    }

    /** Clipping the descenders of the line above is not scribbling over it. */
    @Test
    fun aScribbleThatOnlyClipsTheLineAboveDoesNotTakeIt() {
        val text = layout("first line", "second line", width = 400f)

        // The second line is y 10..20; this reaches up only 2 points into the first.
        val range = TextTargets.rangeUnder(text, RectPt(0f, 8f, 60f, 20f))

        assertEquals(1, assertNotNull(range).start.paragraph)
        assertEquals(1, range.end.paragraph)
    }

    @Test
    fun aScribbleOverTwoLinesTakesEverythingBetween() {
        val text = layout("first line", "second line", width = 400f)

        // From inside "line" on the first, to inside "second" on the second.
        val range = assertNotNull(TextTargets.rangeUnder(text, RectPt(40f, 0f, 30f + 6f, 20f)))
        // Reversed or not, it is contiguous and runs from the first line into the second.
        assertEquals(0, range.start.paragraph)
        assertEquals(1, range.end.paragraph)
    }

    @Test
    fun aScribbleOverAWholeLineTakesTheWholeLine() {
        val text = layout("the quick brown fox")

        val range = TextTargets.rangeUnder(text, RectPt(-5f, 0f, 400f, 10f))

        assertEquals("the quick brown fox", assertNotNull(range).within(text))
    }

    @Test
    fun aScribbleOverAnEmptyFrameCoversNothing() {
        assertNull(TextTargets.rangeUnder(layout(""), RectPt(0f, 0f, 50f, 10f)))
    }
}
