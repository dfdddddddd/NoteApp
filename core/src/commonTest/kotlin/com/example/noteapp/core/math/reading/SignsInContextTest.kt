package com.example.noteapp.core.math.reading

import com.example.noteapp.core.recognition.InkStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Writing of size 100: a capital is 70 high, and the line is at 0. */
class SignsInContextTest {
    private fun sign(left: Float, top: Float, bottom: Float, vararg guesses: Pair<String, Float>) =
        WrittenSign(listOf("$left"), Box(left, top, left + 40f, bottom), guesses.map { SymbolGuess(it.first, it.second) })

    private fun second(vararg signs: WrittenSign) = SignsInContext.weigh(signs.toList(), 100f)[1].label

    private val b = sign(0f, -70f, 0f, "b" to 0.95f)

    @Test
    fun whatHangsBelowTheLineIsAQAndWhatStandsOnItANine() {
        val guesses = arrayOf("9" to 0.5f, "q" to 0.45f)
        assertEquals("9", second(b, sign(50f, -70f, 0f, *guesses)))
        assertEquals("q", second(b, sign(50f, -48f, 22f, *guesses)))
    }

    @Test
    fun aTallSignIsAFiveAndASmallOneAnS() {
        val guesses = arrayOf("5" to 0.4f, "s" to 0.5f)
        assertEquals("5", second(b, sign(50f, -72f, 0f, *guesses)))
        assertEquals("s", second(b, sign(50f, -48f, 0f, *guesses)))
    }

    /** An exponent is small and high: no reason to take a 2 for something else. */
    @Test
    fun aSmallRaisedSignIsStillWhatItLooksLike() = assertEquals("2", second(b, sign(50f, -95f, -47f, "2" to 0.6f, "z" to 0.4f)))

    @Test
    fun aRareSignGivesWayToACommonOneThatLooksAlike() {
        assertEquals("n", second(b, sign(50f, -48f, 0f, "\\eta" to 0.8f, "n" to 0.15f)))
        assertEquals("\\eta", second(b, sign(50f, -48f, 22f, "\\eta" to 0.98f, "n" to 0.001f)))
    }

    /** One that a person has named has one guess, and what is around it does not change that. */
    @Test
    fun whatAPersonSaidIsNotWeighed() {
        val said = WrittenSign(listOf("a"), Box(50f, -48f, 90f, 22f), listOf(SymbolGuess("9", 1f)), "9")
        val after = SignsInContext.weigh(listOf(b, said), 100f)[1]
        assertEquals("9" to 1f, after.said to after.guesses[0].chance)
    }

    @Test
    fun whatIsFarTooLargeForASignCostsMore() {
        assertEquals(0.0, SignsInContext.tooLarge("x", Box(0f, 0f, 60f, 70f), 100f))
        assertTrue(SignsInContext.tooLarge("x", Box(0f, 0f, 60f, 170f), 100f) > 0.5)
        assertEquals(0.0, SignsInContext.tooLarge("\\int", Box(0f, 0f, 60f, 270f), 100f))
    }

    @Test
    fun aStrokeThatHangsFromTheLineIsACommaHoweverLong() {
        val guesses = arrayOf("(" to 0.9f, "1" to 0.05f)
        assertEquals(",", second(b, sign(46f, -8f, 50f, *guesses)))
        assertEquals("(", second(b, sign(46f, -75f, 10f, *guesses)))
        val dotted = arrayOf("i" to 0.65f, ";" to 0.3f)
        assertEquals(";", second(b, sign(46f, -25f, 38f, *dotted)))
        assertEquals("i", second(b, sign(46f, -68f, 0f, *dotted)))
    }

    @Test
    fun anOpenCIsASubsetOnlyBetweenSets() {
        val guesses = arrayOf("\\subset" to 0.97f, "c" to 0.01f)
        val open = sign(50f, -48f, 0f, *guesses)
        assertEquals("c", second(b, open))
        assertEquals("\\subset", second(sign(0f, -70f, 0f, "A" to 0.95f), open, sign(100f, -70f, 0f, "B" to 0.95f)))
    }

    /** One of these is only a dot, a tail or a line that the network sees as something of its own. */
    @Test
    fun strokesOnOthersAreNoSignsButGoWithThem() {
        val flat = drawn("flat", 0, 0, 60, 0)
        val steep = drawn("steep", 100, -35, 100, 35)
        val finder = SignFinder { strokes -> listOf(SymbolGuess(if (strokes.size > 1) SymbolClassifier.JUNK else if (strokes[0].id == "steep") "1" else "A", 0.9f)) }
        fun signs(vararg more: InkStroke) = finder.find(listOf(flat, steep) + more).map { it.label to it.strokeIds.toSet() }.toSet()
        val alone = setOf("-" to setOf("flat"), "1" to setOf("steep"))
        assertEquals(alone, signs())
        assertEquals(setOf("-" to setOf("flat", "dot"), "1" to setOf("steep")), signs(drawn("dot", 30, 0, 31, 1)))
        assertEquals(setOf("-" to setOf("flat", "again"), "1" to setOf("steep")), signs(drawn("again", 35, 2, 62, 3)))
        assertEquals(alone + ("\\cdot" to setOf("dot")), signs(drawn("dot", 80, 0, 81, 1)))
    }

    @Test
    fun aFiveWithoutItsLineLooksLikeABAndIsOneOnlyInAFraction() {
        val body = drawn("body", 5, 0, 3, 28, 28, 35, 20, 65, 0, 65)
        val cap = drawn("cap", 6, -4, 45, -6)
        val over = drawn("over", 15, -70, 30, -45, 20, -20)
        val finder = SignFinder { strokes -> if (strokes.size > 1) listOf(SymbolGuess(SymbolClassifier.JUNK, 0.9f), SymbolGuess("8", 0.1f)) else listOf(SymbolGuess(when (strokes[0].id) { "cap" -> "-"; "over" -> "a"; else -> "b" }, 0.95f)) }
        assertEquals(listOf("5"), finder.find(listOf(body, cap)).map { it.label })
        assertEquals(setOf("a", "-", "b"), finder.find(listOf(over, cap, body)).map { it.label }.toSet())
    }

    @Test
    fun aLimitThatTouchesTheIntegralIsNoPartOfIt() {
        val integral = drawn("int", 30, -100, 15, -90, 15, 50, 0, 60)
        val limit = drawn("limit", 32, -105, 40, -125, 40, -80)
        // Surer of the two together than of the limit, as the network is.
        val finder = SignFinder { strokes -> listOf(if (strokes.any { it.id == "int" }) SymbolGuess("\\int", 0.99f) else SymbolGuess("1", 0.6f)) }
        assertEquals(setOf("\\int", "1"), finder.find(listOf(integral, limit)).map { it.label }.toSet())
    }
}
