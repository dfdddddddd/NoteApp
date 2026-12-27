package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.MathEvaluation
import com.example.noteapp.core.math.MathParse
import com.example.noteapp.core.math.MathPrompt
import com.example.noteapp.core.math.MathPrompts
import com.example.noteapp.core.math.MathSample
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.recognition.InkStroke
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

/**
 * With ink drawn from set out equations, and a classifier that knows each whole sign and is fooled by its
 * parts as a real one would be: half an equals sign is a minus.
 */
class InkMathRecognizerTest {
    /** The strokes of a sign, as fractions of its box: x and y in turn. */
    private fun strokes(label: String): List<List<Float>> = when (label) {
        "=" -> listOf(listOf(0f, 0f, 1f, 0f), listOf(0f, 1f, 1f, 1f))
        "+" -> listOf(listOf(0f, .5f, 1f, .5f), listOf(.5f, 0f, .5f, 1f))
        "x" -> listOf(listOf(0f, 0f, 1f, 1f), listOf(1f, 0f, 0f, 1f))
        "\\pm" -> listOf(listOf(0f, .4f, 1f, .4f), listOf(.5f, 0f, .5f, .8f), listOf(0f, 1f, 1f, 1f))
        "\\le", "\\ge" -> listOf(listOf(1f, 0f, 0f, .4f, 1f, .8f), listOf(0f, 1f, 1f, 1f))
        "i", "!" -> listOf(listOf(.5f, .3f, .5f, 1f), listOf(.5f, 0f, .6f, .02f))
        ":", ";" -> listOf(listOf(.5f, 0f, .6f, .05f), listOf(.5f, .8f, .4f, 1f))
        "\\to" -> listOf(listOf(0f, .5f, 1f, .5f), listOf(.8f, 0f, 1f, .5f, .8f, 1f))
        "4", "5", "f", "t", "k", "y", "B", "Q" -> listOf(listOf(0f, 0f, .1f, .6f, 1f, .6f), listOf(.7f, .2f, .6f, 1f, 0f, .9f))
        "F", "E" -> listOf(listOf(0f, 0f, 0f, 1f), listOf(0f, 0f, 1f, 0f), listOf(0f, .5f, .8f, .5f))
        "\\sqrt" -> listOf(listOf(0f, .6f, .03f, 1f, .06f, 0f, 1f, 0f))
        "-" -> listOf(listOf(0f, .5f, 1f, .5f))
        else -> listOf(listOf(.5f, 0f, 0f, .4f, .5f, .6f, 1f, .3f, .5f, 0f, .5f, 1f, 1f, 1f))
    }

    private val labels = HashMap<String, Pair<String, Int>>()

    private fun ink(latex: String): List<InkStroke> {
        labels.clear()
        return LaidOut.marks(latex).withIndex().flatMap { (m, mark) ->
            val parts = strokes(mark.label)
            parts.mapIndexed { p, points ->
                labels["$m-$p"] = mark.label to parts.size
                InkStroke("$m-$p", FloatArray(points.size / 2) { mark.box.left + points[it * 2] * mark.box.width }, FloatArray(points.size / 2) { mark.box.top + points[it * 2 + 1] * mark.box.height }, LongArray(points.size / 2))
            }
        }
    }

    private var asked = 0
    private val classifier = SymbolClassifier { strokes ->
        asked++
        val marks = strokes.map { it.id.substringBefore('-') }.toSet()
        val (label, parts) = labels.getValue(strokes[0].id)
        val box = strokes.map { it.box }.together()
        when {
            marks.size == 1 && strokes.size == parts -> listOf(SymbolGuess(label, .9f), SymbolGuess("8", .06f), SymbolGuess(SymbolClassifier.JUNK, .04f))
            strokes.size == 1 && box.height < box.width * .2f -> listOf(SymbolGuess("-", .95f), SymbolGuess(SymbolClassifier.JUNK, .05f))
            strokes.size == 1 && box.width < box.height * .2f -> listOf(SymbolGuess("|", .9f), SymbolGuess("1", .1f))
            strokes.size == 1 -> listOf(SymbolGuess("/", .6f), SymbolGuess(SymbolClassifier.JUNK, .4f))
            else -> listOf(SymbolGuess(SymbolClassifier.JUNK, .9f), SymbolGuess("8", .1f))
        }
    }
    private val recognizer = InkMathRecognizer(classifier)
    private suspend fun read(latex: String) = recognizer.read(ink(latex))
    private fun isRight(latex: String, read: String?) = MathEvaluation.score(MathSample("", latex, emptyList()), listOfNotNull(read), 0).isRight

    @Test
    fun everyPromptIsReadFromItsStrokes() = runTest {
        val wrong = MathPrompts.ALL.mapNotNull { prompt -> read(prompt.latex)?.latex.let { if (isRight(prompt.latex, it)) null else "${prompt.id} ${prompt.latex}\n    $it" } }
        assertEquals(emptyList(), wrong, wrong.joinToString("\n", "\n"))
        // Each question takes a tablet some hundredths of a second.
        assertTrue(asked < MathPrompts.ALL.sumOf { ink(it.latex).size } * 3, "$asked")
    }

    @Test
    fun equationsNoRuleWasMadeForAreReadAsWell() = runTest {
        val wrong = UNSEEN.mapNotNull { latex -> read(latex)?.latex.let { if (isRight(latex, it)) null else "$latex\n    $it" } }
        assertEquals(emptyList(), wrong, wrong.joinToString("\n", "\n"))
    }

    @Test
    fun strokesALittleOutOfPlaceAndBarsDrawnFirstAreStillRead() = runTest {
        val random = Random(5)
        val wrong = ArrayList<String>()
        for (latex in MathPrompts.ALL.map { it.latex } + UNSEEN) repeat(10) {
            val ink = ink(latex).map { stroke ->
                val by = minOf(40f, maxOf(stroke.box.width, stroke.box.height) * 1.4f) * 0.05f
                val (dx, dy) = (random.nextFloat() * 2 - 1) * by to (random.nextFloat() * 2 - 1) * by
                InkStroke(stroke.id, FloatArray(stroke.x.size) { stroke.x[it] + dx }, FloatArray(stroke.y.size) { stroke.y[it] + dy }, stroke.timeMillis)
            }
            val read = recognizer.read(if (random.nextBoolean()) ink else barsFirst(ink))?.latex
            if (!isRight(latex, read)) wrong += "$latex\n    $read"
        }
        assertTrue(wrong.size <= 5, "${wrong.size}\n" + wrong.joinToString("\n"))
    }

    /** Some people draw the bar of a fraction before what is above and below it. */
    private fun barsFirst(ink: List<InkStroke>): List<InkStroke> {
        val out = ink.toMutableList()
        for (bar in ink.filter { it.box.height < 1f && it.box.width > 10f }.sortedBy { it.box.width }) {
            out -= bar
            val at = out.indexOfFirst { it.box.x in bar.box.left..bar.box.right && abs(it.box.y - bar.box.y) < 40f && it.id.substringBefore('-') != bar.id.substringBefore('-') }
            out.add(if (at < 0) ink.indexOf(bar).coerceAtMost(out.size) else at, bar)
        }
        return out
    }

    @Test
    fun aPartOfTheEquationKnowsWhichStrokesItWasReadFrom() = runTest {
        val reading = read("\\frac{x+1}{3}=2")!!
        val fraction = (reading.expr as MathParse.Good).expr.parts[0]
        fun written(ids: Set<String>) = ids.map { labels.getValue(it).first }.toSet()
        assertEquals(setOf("x", "+", "1", "3", "-"), written(reading.strokesOf(fraction)))
        assertEquals(setOf("3"), written(reading.strokesOf(fraction.parts[1])))
        assertEquals(.9f, reading.surenessOf(fraction))
    }

    @Test
    fun noStrokeIsEverLeftOut() = runTest {
        for (prompt in MathPrompts.ALL) {
            val ink = ink(prompt.latex)
            assertEquals(ink.map { it.id }.toSet(), recognizer.read(ink)!!.signs.flatMap { it.strokeIds }.toSet(), prompt.latex)
        }
    }

    @Test
    fun whatIsNoEquationIsReadAsTheLikelyOneThatIs() = runTest {
        // "3x+" and then something that looks a little more like a closing bracket than like a 1.
        val ink = ink("3x+1")
        val last = ink.last().id
        val unsure = InkMathRecognizer { strokes -> if (strokes.map { it.id } == listOf(last)) listOf(SymbolGuess(")", .5f), SymbolGuess("1", .45f)) else classifier.classify(strokes) }
        val reading = unsure.read(ink)!!
        assertTrue(isRight("3x+1", reading.latex), reading.latex)
        assertEquals(listOf(")"), reading.signs.last().alternatives)
        assertTrue(reading.signs.last().isDoubtful, "${reading.signs.last().sure}")
    }

    @Test
    fun aDoubtfulSignGivesOtherReadings() = runTest {
        val ink = ink("7-4=3")
        val unsure = InkMathRecognizer { strokes -> if (strokes[0].id == ink[0].id && strokes.size == 1) listOf(SymbolGuess("1", .5f), SymbolGuess("7", .4f)) else classifier.classify(strokes) }
        val reading = unsure.read(ink)!!
        assertTrue(isRight("1-4=3", reading.latex), reading.latex)
        assertTrue(isRight("7-4=3", reading.others[0]), reading.others.toString())
    }

    /** The strokes of the [n]th sign written. */
    private fun of(n: Int, ink: List<InkStroke>) = ink.map { it.id }.filter { it.startsWith("$n-") }

    @Test
    fun whatAPersonSaysOfASignIsHowItIs() = runTest {
        val ink = ink("7-4=3")
        val reading = recognizer.read(ink, listOf(SignCorrection(of(0, ink), "1")))!!
        assertTrue(isRight("1-4=3", reading.latex), reading.latex)
        assertEquals(1f, reading.signs[0].sure)
        assertTrue(!reading.signs[0].isDoubtful)
        assertEquals(of(0, ink), reading.signs[0].strokeIds)
    }

    /** The network has one name for x, X and a multiplication sign: the difference is the person's to say. */
    @Test
    fun signsThatLookAlikeCanBeToldApart() = runTest {
        val ink = ink("2x+1")
        for (said in listOf("X", "\\times", "x", "u", "\\cup")) assertEquals("2 $said + 1", recognizer.read(ink, listOf(SignCorrection(of(1, ink), said)))!!.latex)
    }

    @Test
    fun whatIsSaidToBeSeveralSignsIsNotOne() = runTest {
        val ink = ink("a=b")
        val reading = recognizer.read(ink, listOf(SignCorrection(of(1, ink), apart = true)))!!
        assertTrue(reading.signs.none { it.strokeIds.size > 1 }, reading.latex)
        assertEquals(ink.map { it.id }.toSet(), reading.signs.flatMap { it.strokeIds }.toSet())
    }

    @Test
    fun whatIsSaidToBeOneSignIsOne() = runTest {
        val ink = ink("2+13")
        val both = of(2, ink) + of(3, ink)
        val reading = recognizer.read(ink, listOf(SignCorrection(both)))!!
        assertEquals("2 + 8", reading.latex)
        assertEquals(both.toSet(), reading.signs.last().strokeIds.toSet())
    }

    @Test
    fun aFractionBarThatIsSaidToBeAMinusIsOne() = runTest {
        val ink = ink("\\frac{1}{2}")
        val bar = recognizer.read(ink)!!.let { reading -> reading.signs[reading.tokens.indexOfFirst { it.text == "\\frac" }].strokeIds }
        val reading = recognizer.read(ink, listOf(SignCorrection(bar, "-")))!!
        assertTrue("\\frac" !in reading.latex && "-" in reading.latex, reading.latex)
        assertTrue(isRight("\\frac{1}{2}", recognizer.read(ink, listOf(SignCorrection(bar, "\\frac")))!!.latex))
    }

    /** Strokes that were erased, or are not in this selection. */
    @Test
    fun whatWasSaidOfOtherStrokesDoesNothing() = runTest {
        val ink = ink("7-4=3")
        val gone = listOf(SignCorrection(listOf("gone"), "8"), SignCorrection(of(0, ink) + "gone", "8"), SignCorrection(emptyList(), "8"))
        assertEquals(recognizer.read(ink)!!.latex, recognizer.read(ink, gone)!!.latex)
    }

    @Test
    fun everySignThatCanBeChosenCanBeReadAgain() = runTest {
        val ink = ink("2x3")
        for (sign in with(MathSignChoices) { DIGITS + OPERATORS + SMALL + CAPITAL + GREEK }) {
            val reading = recognizer.read(ink, listOf(SignCorrection(of(1, ink), sign)))!!
            assertTrue(reading.signs.any { it.strokeIds.toSet() == of(1, ink).toSet() && it.sure == 1f }, "$sign ${reading.latex}")
            if (sign !in setOf("\\frac", "'")) assertTrue(sign in reading.latex, "$sign ${reading.latex}")
        }
    }

    /** A drawing among the maths, or a page of scribbles: slow is bad enough, but it must end, and not throw. */
    @Test
    fun aScribbleIsNoCrashAndNoEndlessWork() = runTest {
        val random = Random(9)
        var asked = 0
        val any = InkMathRecognizer { strokes ->
            asked++
            val some = LaidOut.ALL_LABELS.shuffled(Random(strokes.sumOf { it.id.toInt() } + 1000 * strokes.size)).take(3)
            some.mapIndexed { i, label -> SymbolGuess(label, .5f / (i + 1)) } + SymbolGuess(SymbolClassifier.JUNK, .1f)
        }
        for (round in 0 until 60) {
            val wide = if (round % 3 == 0) 60 else 600
            val ink = List(if (round == 0) 150 else 25) { i ->
                val (x, y) = random.nextInt(wide) to random.nextInt(wide / 3)
                InkStroke("$i", FloatArray(6) { x + random.nextFloat() * 40 }, FloatArray(6) { y + random.nextFloat() * 40 }, LongArray(6))
            }
            asked = 0
            val reading = any.read(ink)!!
            assertEquals(ink.map { it.id }.toSet(), reading.signs.flatMap { it.strokeIds }.toSet())
            assertTrue(asked < ink.size * 60, "$asked for ${ink.size}")
        }
    }

    @Test
    fun theMostDoubtfulSignIsTheFirstToBeReadOtherwise() = runTest {
        val ink = ink("7-4=3")
        val unsure = InkMathRecognizer { strokes ->
            when {
                strokes.size == 1 && strokes[0].id == ink[0].id -> listOf(SymbolGuess("7", .6f), SymbolGuess("1", .3f))
                strokes.size == 1 && strokes[0].id == ink.last().id -> listOf(SymbolGuess("3", .5f), SymbolGuess("8", .4f))
                else -> classifier.classify(strokes)
            }
        }
        val others = unsure.read(ink)!!.others
        assertTrue(isRight("7-4=8", others[0]) && isRight("1-4=3", others[1]), others.toString())
    }

    /** The person goes on writing while the last thing is still being read. */
    @Test
    fun readingStopsWhenNobodyWantsItAnyMore() = runTest {
        val ink = ink("a_1+a_2+a_3+a_4+a_5+a_6=b_1+b_2+b_3")
        var asked = 0
        lateinit var job: Job
        val slow = InkMathRecognizer { strokes -> asked++; job.cancel(); classifier.classify(strokes) }
        job = launch { slow.read(ink) }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(asked < 10, "$asked")
    }

    @Test
    fun nothingWrittenIsNotRead() = runTest {
        assertNull(recognizer.read(emptyList()))
        assertNull(recognizer.read(listOf(InkStroke("a", floatArrayOf(), floatArrayOf(), longArrayOf()))))
    }

    @Test
    fun workingIsCutIntoItsLines() {
        for (prompt in MathPrompts.ALL) assertEquals(if (prompt.level == MathPrompt.Level.WORKING) 3 else 1, InkLines.split(ink(prompt.latex)).size, prompt.latex)
    }

    companion object {
        internal val UNSEEN = listOf(
            "3x^2-5x+2=0", "x^{n+1}-x^{n-1}", "a_{n+1}=2a_n-1", "x_1^2+x_2^2=r^2", "\\sqrt[3]{8}=2", "\\sqrt{\\frac{a}{b}}=\\frac{\\sqrt{a}}{\\sqrt{b}}",
            "\\frac{1}{1+\\frac{1}{x}}", "\\frac{x^2-1}{x+1}=x-1", "e^{-\\frac{t}{2}}", "(x+y)(x-y)", "\\sin^2 x+\\cos^2 x=1", "\\log_2 8=3", "\\ln(x+1)",
            "|x-3|<5", "f'(x)=3x^2", "\\int_a^b f(x)dx", "\\sum_{k=0}^{n}k^2", "\\lim_{n\\to\\infty}\\frac{1}{n}=0", "\\begin{pmatrix}a&b\\\\c&d\\end{pmatrix}",
            "\\begin{pmatrix}1&0&2\\\\0&1&3\\\\4&0&1\\end{pmatrix}", "\\begin{vmatrix}a&b\\\\c&d\\end{vmatrix}=ad-bc", "\\vec{F}=m\\vec{a}", "x\\in\\mathbb{R}",
            "v_0t+\\frac{1}{2}gt^2", "P=UI", "\\rho=\\frac{m}{V}", "\\frac{\\partial u}{\\partial t}=k\\frac{\\partial^2 u}{\\partial x^2}", "\\left(\\frac{a}{b}\\right)^2", "2^{10}=1024", "0.25=25\\%",
            "\\sqrt{x+1}+\\sqrt{x}", "y=-2x+7", "\\overline{AB}=5", "\\frac{a}{b}:\\frac{c}{d}", "n!=n(n-1)!", "x\\ne 0", "\\alpha=30^{\\circ}", "\\int\\sin x\\,dx=-\\cos x+C", "\\frac{-1}{2}", "\\prod_{i=1}^{n}i",
            "\\sqrt{\\frac{a}{b}}-3", "2\\sqrt{\\frac{1}{1+\\frac{a}{b}}}+3", "\\begin{pmatrix}x^2&1\\\\2&y^2\\end{pmatrix}", "\\begin{cases}x^2+y=1\\\\x-y^2=0\\end{cases}",
        )
    }
}
