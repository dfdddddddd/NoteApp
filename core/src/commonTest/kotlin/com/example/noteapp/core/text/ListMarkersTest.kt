package com.example.noteapp.core.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What a list item's marker says.
 *
 * Small arithmetic, all of it easy to get subtly wrong and impossible to notice in review: roman
 * numerals have four subtractive pairs, letter sequences have to carry past z, and Unicode's
 * enclosed numerals run out at twenty. A list that quietly says "iv" as "iiii", or stops numbering
 * at item 21, is the kind of defect that ships.
 */
class ListMarkersTest {

    @Test
    fun bulletsAreFixedGlyphsAndIgnoreTheNumber() {
        for (number in 1..5) {
            assertEquals("\u2022", ListMarkers.text(ListKind.BULLET, ListMarkerStyle.DISC, 0, number))
        }
        assertEquals("\u25E6", ListMarkers.text(ListKind.BULLET, ListMarkerStyle.CIRCLE, 0, 1))
        assertEquals("\u25AA", ListMarkers.text(ListKind.BULLET, ListMarkerStyle.SQUARE, 0, 1))
        assertEquals("\u2013", ListMarkers.text(ListKind.BULLET, ListMarkerStyle.DASH, 0, 1))
    }

    /**
     * An unset style follows the nesting level, which is why indenting an item does not have to
     * rewrite it.
     */
    @Test
    fun automaticMarkersCycleWithTheLevel() {
        val bullets = (0..3).map { ListMarkers.text(ListKind.BULLET, ListMarkerStyle.AUTO, it, 1) }
        assertEquals(listOf("\u2022", "\u25E6", "\u25AA", "\u2022"), bullets)

        val numbers = (0..3).map { ListMarkers.text(ListKind.NUMBERED, ListMarkerStyle.AUTO, it, 2) }
        assertEquals(listOf("2.", "b.", "ii.", "2."), numbers)
    }

    /** An explicit style overrides the level, all the way down. */
    @Test
    fun anExplicitStyleIsKeptAtEveryLevel()  {
        for (level in 0..4) {
            assertEquals(
                "\u25AA",
                ListMarkers.text(ListKind.BULLET, ListMarkerStyle.SQUARE, level, 1),
            )
        }
    }

    /**
     * A style left behind by a change of kind is ignored rather than drawn.
     *
     * This happens for real: turn a numbered list into bullets and the stored `DECIMAL` is still
     * on every item. Drawing "1." against a bulleted list would be worse than falling back.
     */
    @Test
    fun aStyleThatDoesNotFitTheKindFallsBack() {
        assertEquals("\u2022", ListMarkers.text(ListKind.BULLET, ListMarkerStyle.DECIMAL, 0, 1))
        assertEquals("1.", ListMarkers.text(ListKind.NUMBERED, ListMarkerStyle.SQUARE, 0, 1))
        assertFalse(ListMarkerStyle.DECIMAL.appliesTo(ListKind.BULLET))
        assertFalse(ListMarkerStyle.SQUARE.appliesTo(ListKind.NUMBERED))
        assertTrue(ListMarkerStyle.DECIMAL.appliesTo(ListKind.NUMBERED))
    }

    /** A checkbox is drawn, not set, so it has no marker text and no styles to offer. */
    @Test
    fun aCheckboxHasNoMarkerText() {
        assertEquals("", ListMarkers.text(ListKind.CHECKBOX, ListMarkerStyle.AUTO, 0, 1))
        assertEquals(emptyList(), ListMarkers.choicesFor(ListKind.CHECKBOX))
        assertEquals(emptyList(), ListMarkers.choicesFor(ListKind.NONE))
    }

    @Test
    fun decimalMarkersCountUp() {
        assertEquals("1.", ListMarkers.text(ListKind.NUMBERED, ListMarkerStyle.DECIMAL, 0, 1))
        assertEquals("10.", ListMarkers.text(ListKind.NUMBERED, ListMarkerStyle.DECIMAL, 0, 10))
        assertEquals("137.", ListMarkers.text(ListKind.NUMBERED, ListMarkerStyle.DECIMAL, 0, 137))
    }

    /** Letters have to carry past z, and the sequence is the one a web export would produce. */
    @Test
    fun lettersCarryPastTheAlphabet() {
        assertEquals("a", ListMarkers.alpha(1, upper = false))
        assertEquals("z", ListMarkers.alpha(26, upper = false))
        assertEquals("aa", ListMarkers.alpha(27, upper = false))
        assertEquals("ab", ListMarkers.alpha(28, upper = false))
        assertEquals("az", ListMarkers.alpha(52, upper = false))
        assertEquals("ba", ListMarkers.alpha(53, upper = false))
        assertEquals("AA", ListMarkers.alpha(27, upper = true))
        // Every value up to three full alphabets is distinct, which is the property that matters:
        // two items with the same marker is the bug this guards.
        val seen = (1..78).map { ListMarkers.alpha(it, upper = false) }
        assertEquals(seen.size, seen.distinct().size)
    }

    @Test
    fun romanNumeralsUseTheSubtractivePairs() {
        val expected = listOf(
            1 to "i", 2 to "ii", 3 to "iii", 4 to "iv", 5 to "v",
            9 to "ix", 10 to "x", 14 to "xiv", 19 to "xix", 40 to "xl",
            49 to "xlix", 90 to "xc", 400 to "cd", 900 to "cm",
            1_987 to "mcmlxxxvii", 3_999 to "mmmcmxcix",
        )
        for ((number, text) in expected) {
            assertEquals(text, ListMarkers.roman(number, upper = false), "roman($number)")
        }
        assertEquals("MCMLXXXVII", ListMarkers.roman(1_987, upper = true))
    }

    /** Past the notation's range it has to render something rather than nothing. */
    @Test
    fun romanNumeralsFallBackWhenTheyRunOut() {
        assertEquals("4000", ListMarkers.roman(4_000, upper = false))
        assertEquals("0", ListMarkers.roman(0, upper = false))
    }

    /**
     * Enclosed numerals stop at twenty, and the fallback is the point of the test.
     *
     * A tofu box at item 21 reads as a missing font, not as a limit of the notation.
     */
    @Test
    fun enclosedNumeralsFallBackAfterTwenty() {
        assertEquals("\u2460", ListMarkers.circled(1))
        assertEquals("\u2473", ListMarkers.circled(20))
        assertEquals("21.", ListMarkers.circled(21))
        assertEquals("\u24EA", ListMarkers.circled(0))
        // Each of the twenty is a single character, which is what makes them measurable as one
        // glyph rather than as a composed sequence.
        for (number in 1..20) assertEquals(1, ListMarkers.circled(number).length)
    }

    /** A menu has to be able to show what it is offering. */
    @Test
    fun everyOfferedStyleHasASample() {
        for (kind in listOf(ListKind.BULLET, ListKind.NUMBERED)) {
            val choices = ListMarkers.choicesFor(kind)
            assertTrue(choices.isNotEmpty())
            for (style in choices) {
                assertTrue(style.appliesTo(kind), "$style should apply to $kind")
                assertTrue(
                    ListMarkers.sample(kind, style).isNotEmpty(),
                    "$style has nothing to show in a menu",
                )
            }
            // No duplicates, and nothing offered twice under two names.
            val samples = choices.map { ListMarkers.sample(kind, it) }
            assertEquals(samples.size, samples.distinct().size, "two choices look the same: $samples")
        }
    }
}
