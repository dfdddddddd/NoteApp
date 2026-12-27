package com.example.noteapp.ui.note.text

import com.example.noteapp.core.text.FixedGlyphMetrics
import com.example.noteapp.core.text.FontFamily
import com.example.noteapp.core.text.MetricsKey
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The glyph-metrics seam, against a real font.
 *
 * The shared text engine's one platform dependency, and the one piece of milestone 4 that no
 * amount of shared code can verify: whether the numbers coming out of `android.graphics.Paint`
 * mean what the engine thinks they mean. The sign convention is the specific hazard - `Paint`
 * measures ascent *upwards as a negative number* and the engine wants both ascent and descent
 * positive, so a missing negation would put every baseline in the wrong place and look like a
 * layout bug rather than a units bug.
 *
 * These run under Robolectric's native graphics mode. Without it `Paint` reports every glyph as
 * zero wide, which is the state in which every one of these assertions would pass vacuously -
 * hence the explicit non-zero checks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FontGlyphMetricsTest {

    private val metrics = FontGlyphMetrics()

    private fun key(
        sizePoints: Float = 11f,
        bold: Boolean = false,
        italic: Boolean = false,
        family: FontFamily = FontFamily.SERIF,
    ) = MetricsKey(family, sizePoints, bold, italic)

    @Test
    fun advancesAreRealAndPositive() {
        val out = FloatArray(5)
        metrics.advances("hello", 0, 5, key(), out)
        assertTrue(out.all { it > 0f }, "advances were ${out.toList()}")
    }

    @Test
    fun advancesAreFilledFromIndexZeroWhateverTheRange() {
        // What the interface promises, and what the layout engine's prefix sums rely on.
        val whole = FloatArray(5)
        metrics.advances("hello", 0, 5, key(), whole)
        val tail = FloatArray(3)
        metrics.advances("hello", 2, 5, key(), tail)
        assertEquals(whole[2], tail[0])
        assertEquals(whole[3], tail[1])
        assertEquals(whole[4], tail[2])
    }

    @Test
    fun advancesSumToTheMeasuredWidth() {
        val out = FloatArray(11)
        metrics.advances("hello world", 0, 11, key(), out)
        val summed = out.sum()
        val measured = metrics.measure("hello world", key())
        assertTrue(
            kotlin.math.abs(summed - measured) < 1f,
            "sum was $summed but measure was $measured",
        )
    }

    @Test
    fun aBiggerSizeIsWider() {
        assertTrue(
            metrics.measure("hello", key(sizePoints = 22f)) >
                metrics.measure("hello", key(sizePoints = 11f)),
        )
    }

    @Test
    fun ascentAndDescentAreBothPositive() {
        // The sign-convention test. Paint reports ascent as negative; the engine wants it up.
        val line = metrics.lineMetrics(key())
        assertTrue(line.ascent > 0f, "ascent was ${line.ascent}")
        assertTrue(line.descent > 0f, "descent was ${line.descent}")
        assertTrue(line.height > line.ascent)
    }

    @Test
    fun aBiggerSizeIsTaller() {
        assertTrue(
            metrics.lineMetrics(key(sizePoints = 22f)).ascent >
                metrics.lineMetrics(key(sizePoints = 11f)).ascent,
        )
    }

    @Test
    fun monospaceGivesEveryGlyphTheSameAdvance() {
        val out = FloatArray(4)
        metrics.advances("iWiW", 0, 4, key(family = FontFamily.MONOSPACE), out)
        assertTrue(out.distinct().size == 1, "monospace advances differed: ${out.toList()}")
    }

    @Test
    fun aProportionalFaceDoesNot() {
        val out = FloatArray(4)
        metrics.advances("iWiW", 0, 4, key(family = FontFamily.SERIF), out)
        assertTrue(out.distinct().size > 1, "serif advances were uniform: ${out.toList()}")
    }

    @Test
    fun onePaintIsReusedPerStyle() {
        // A page of body text asks for the same key thousands of times; a fresh Paint each time
        // redoes the typeface lookup and the metrics.
        assertSame(metrics.paintFor(key()), metrics.paintFor(key()))
    }

    @Test
    fun theTextSizeIsSetInPointsNotPixels() {
        // Measuring in pixels would make text reflow when the user zoomed.
        assertEquals(17f, metrics.paintFor(key(sizePoints = 17f)).textSize)
    }

    @Test
    fun clearingDropsTheCache() {
        val before = metrics.paintFor(key())
        metrics.clear()
        assertTrue(before !== metrics.paintFor(key()))
    }

    @Test
    fun theDeterministicFallbackAgreesInShapeIfNotInNumbers() {
        // The core's fallback has to be wrong by a believable margin rather than absurdly, since
        // it is what paginates a note on a platform with no metrics implementation yet.
        val fallback = FixedGlyphMetrics()
        val real = metrics.measure("hello world", key())
        val approximate = fallback.measure("hello world", key())
        assertTrue(
            approximate > real * 0.5f && approximate < real * 2.5f,
            "fallback said $approximate where the real font said $real",
        )
    }
}
