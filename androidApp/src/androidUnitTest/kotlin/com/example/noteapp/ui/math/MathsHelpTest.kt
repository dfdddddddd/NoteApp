package com.example.noteapp.ui.math

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.AssistantTrouble
import com.example.noteapp.core.assistant.MathsByAssistant
import com.example.noteapp.core.math.MathLexer
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.NoteMaths
import com.example.noteapp.core.math.ReadSign
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.math.check.AngleUnit
import com.example.noteapp.core.math.check.AngleUse
import com.example.noteapp.core.math.check.Angles
import com.example.noteapp.core.math.check.Verdict
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What is said of a working in the sheet, whatever it was read from. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w900dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MathsHelpTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val chosen = ArrayList<Angles>()

    /** Each sign of [latex] is a stroke called after its place, one line under another. */
    private fun open(latex: String, doubtful: Map<Int, ReadSign> = emptyMap(), angles: Angles = Angles(), corrected: (List<SignCorrection>) -> String? = { null }): MathsOfSelection {
        var line = 0
        val ink = MathLexer.tokens(latex).mapIndexed { i, token -> if (token.text == "\\\\") line++; InkStroke("s$i", floatArrayOf(i * 10f, i * 10f + 6), floatArrayOf(line * 30f, line * 30f + 12), longArrayOf(0, 10)) }
        fun reading(text: String) = MathReading(text, MathLexer.tokens(text).mapIndexed { i, token -> if (token.text == "\\\\") ReadSign(1f) else ReadSign(doubtful[i]?.sure ?: 0.99f, doubtful[i]?.alternatives.orEmpty(), listOf("s$i")) })
        val kept = object : MathsOfSelection.Kept { override fun load() = NoteMaths(); override fun save(maths: NoteMaths) = Unit }
        val maths = MathsOfSelection(CoroutineScope(Dispatchers.Unconfined), { _, corrections -> reading(corrected(corrections) ?: latex) }, kept, Dispatchers.Unconfined, Dispatchers.Unconfined, { angles }, { chosen += it })
        maths.open(ink)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                Surface { val state by maths.state.collectAsState(); state?.let { MathsSheetContent(it, maths::correct, maths::takeApart, maths::putTogether, maths::forget, maths::ask, maths::chooseUnit) } }
            }
        }
        return maths
    }
    private fun press(tag: String) { compose.onNodeWithTag(tag).performScrollTo().assertHeightIsAtLeast(44.dp).performClick() }
    private fun choose(tag: String) { compose.onNodeWithTag(tag).performScrollTo().performClick() }
    private fun says(text: String) = compose.onNodeWithText(text).assertExists()

    @Test
    fun theFirstMistakeIsNamedAndNothingIsSolvedForAnybodyWhoOnlyAskedForThat() {
        val maths = open("2x+3=11\\\\2x=11+3\\\\x=7")
        assertNull(maths.state.value!!.help)
        press(MATHS_CHECK_TAG)
        says("The first mistake is in line 2.")
        says("Check the plus and minus signs. One of them should be the other way round.")
        compose.onNodeWithContentDescription("Wrong").assertExists()
        compose.onNodeWithContentDescription("Right").assertExists()
        assertEquals(setOf("s13", "s14"), maths.state.value!!.help!!.lines!![1].marked)
        assertNull(maths.state.value!!.help!!.solution)
        // Once more puts it away.
        press(MATHS_CHECK_TAG)
        compose.onNodeWithTag(MATHS_HELP_TAG).assertDoesNotExist()
        compose.onNodeWithTag(MATHS_RESULT_TAG).assertExists()
    }

    @Test
    fun aHintSaysWhatToDoAndShowsItOnlyWhenAsked() {
        open("2x+3=11\\\\2x=14")
        press(MATHS_HINT_TAG)
        says("Line 2 has a mistake in it. This is how to go on from the line before it.")
        says("Bring the unknown to one side and the rest to the other")
        compose.onNodeWithContentDescription("2x=8").assertDoesNotExist()
        press(MATHS_SHOW_STEP_TAG)
        compose.onNodeWithContentDescription("2x=8").assertExists()
    }

    @Test
    fun solvingShowsEachStepWithWhatIsDone() {
        open("2x+3=11")
        press(MATHS_SOLVE_TAG)
        says("Divide both sides by")
        compose.onNodeWithContentDescription("x=4").assertExists()
    }

    @Test
    fun whatIsFinishedOrNotKnownIsSaid() {
        open("2x=8\\\\x=4")
        press(MATHS_CHECK_TAG)
        says("Every line follows from the one above.")
        press(MATHS_HINT_TAG)
        says("There is nothing left to do. You have the solution.")
    }

    @Test
    fun whatTheAppCannotSolveItSaysSoOf() {
        open("\\iint x\\mathrm{d}x\\mathrm{d}y")
        press(MATHS_SOLVE_TAG)
        says("The app cannot solve this one yet. It can still check your steps.")
        press(MATHS_CHECK_TAG)
        says("No mistake found, but the app cannot judge every line.")
    }

    @Test
    fun aSignThatWasPerhapsMisreadIsAskedAboutAndNotCalledAMistake() {
        val maths = open("2x=14\\\\x=1", mapOf(8 to ReadSign(0.6f, listOf("7")))) { all -> if (all.any { it.strokeIds == listOf("s8") && it.sign == "7" }) "2x=14\\\\x=7" else null }
        press(MATHS_CHECK_TAG)
        says("Line 2 does not follow from the one above, but it may have been read wrong. Compare it with what you wrote first.")
        compose.onNodeWithContentDescription("Wrong").assertDoesNotExist()
        press(MATHS_MISREAD_TAG)
        // Checked again by itself.
        compose.waitUntil(5_000) { maths.state.value?.help?.lines?.last()?.check?.verdict == Verdict.RIGHT }
        says("Every line follows from the one above.")
    }

    @Test
    fun aLostSolutionIsShown() {
        open("x(x-3)=0\\\\x=3")
        press(MATHS_CHECK_TAG)
        says("No mistake, but have a look at line 2.")
        compose.onNodeWithContentDescription("x=0").assertExists()
    }

    @Test
    fun aMissingConstantIsWorthALookAndNoMistake() {
        open("\\int 2x dx = x^2")
        press(MATHS_CHECK_TAG)
        says("No mistake, but have a look at line 1.")
        says("An integral is only known up to a constant. Add + C at the end.")
        compose.onNodeWithContentDescription("Have a look").assertExists()
    }

    @Test
    fun aSlopeSaysWhichRuleWasForgotten() {
        open("(\\sin 2x)' = \\cos 2x")
        press(MATHS_CHECK_TAG)
        says("The first mistake is in line 1.")
        says("Multiply by the derivative of what is inside as well.")
        press(MATHS_HINT_TAG)
        says("Line 1 has a mistake in it. This is how it begins.")
        says("The chain rule: the derivative of the outside, times the derivative of the inside")
    }

    @Test
    fun matricesAreCheckedAndSolved() {
        open("\\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}\\cdot\\begin{pmatrix}5&6\\\\7&8\\end{pmatrix}=\\begin{pmatrix}5&12\\\\21&32\\end{pmatrix}")
        press(MATHS_CHECK_TAG)
        says("The first mistake is in line 1.")
        says("Matrices are multiplied rows by columns, not number by number.")
        press(MATHS_SOLVE_TAG)
        for (it in listOf("Multiply the rows of the first by the columns of the second", "Work out each place")) says(it)
    }

    @Test
    fun physicsIsCheckedAndSolvedWithItsUnits() {
        open("s=2km\\\\v=20m/s\\\\v=\\frac{s}{t}\\\\t=0.1s")
        press(MATHS_CHECK_TAG)
        says("The first mistake is in line 4.")
        says("The number is off by a conversion. Put everything into the same units first.")
        press(MATHS_SOLVE_TAG)
        for (it in listOf("Convert to basic units: metres, kilograms, seconds", "Rearrange the formula so that what you look for stands alone", "Put in the numbers with their units")) says(it)
    }

    @Test
    fun complexNumbersAreCheckedAndSolved() {
        open("(2+3i)(1-i)=-1+i")
        press(MATHS_CHECK_TAG)
        says("i² is −1, not 1.")
        press(MATHS_SOLVE_TAG)
        for (it in listOf("Multiply every part of one by every part of the other", "i² is −1, so put that in and add up")) says(it)
    }

    @Test
    fun differentialEquationsAreCheckedAndSolved() {
        open("y'=2xy\\\\ \\ln|y|=x^2")
        press(MATHS_CHECK_TAG)
        press(MATHS_SOLVE_TAG)
        for (it in listOf("What has y goes to one side with dy, what has x to the other with dx", "Integrate both sides")) says(it)
    }

    @Test
    fun likelihoodsAreCheckedAndSolved() {
        open("P(A)=0.3\\\\ P(B)=0.5\\\\ P(A\\cap B)=0.1\\\\ P(A\\cup B)=")
        press(MATHS_SOLVE_TAG)
        says("Add both and take away what is counted twice")
    }

    @Test
    fun whatIsTakenAsZeroIsSaidAndSolved() {
        open("e^{x+2}-3=")
        press(MATHS_SOLVE_TAG)
        says("Nothing stands after the =, so the app took it as = 0.")
        says("Take the logarithm of both sides")
        compose.onNodeWithTag(angleUnitTag(AngleUse.ELSEWHERE, AngleUnit.DEGREES)).assertDoesNotExist()
        compose.onNodeWithTag(angleUnitTag(AngleUse.CALCULUS, AngleUnit.DEGREES)).assertDoesNotExist()
    }

    @Test
    fun degreesAreChosenWhereTheyMatterAndEverythingIsWorkedOutAgain() {
        val maths = open("\\sin 30 = \\frac{1}{2}")
        compose.onNodeWithTag(angleUnitTag(AngleUse.ELSEWHERE, AngleUnit.AUTOMATIC)).assertIsSelected()
        press(MATHS_CHECK_TAG)
        says("No mistake found, but the app cannot judge every line.")
        choose(angleUnitTag(AngleUse.ELSEWHERE, AngleUnit.DEGREES))
        compose.onNodeWithTag(angleUnitTag(AngleUse.ELSEWHERE, AngleUnit.DEGREES)).assertIsSelected()
        says("Every line follows from the one above.")
        assertEquals(Verdict.RIGHT, maths.state.value!!.help!!.lines!![0].check.verdict)
        choose(angleUnitTag(AngleUse.ELSEWHERE, AngleUnit.RADIANS))
        says("The first mistake is in line 1.")
        assertEquals(listOf(Angles(AngleUnit.DEGREES), Angles(AngleUnit.RADIANS)), chosen)
        // The one that is chosen already is no new choice.
        choose(angleUnitTag(AngleUse.ELSEWHERE, AngleUnit.RADIANS))
        assertEquals(2, chosen.size)
    }

    @Test
    fun calculusIsAskedAboutApart() {
        open("(\\sin x)' =", angles = Angles(AngleUnit.DEGREES))
        compose.onNodeWithTag(angleUnitTag(AngleUse.CALCULUS, AngleUnit.RADIANS)).assertIsSelected()
        compose.onNodeWithTag(angleUnitTag(AngleUse.CALCULUS, AngleUnit.AUTOMATIC)).assertDoesNotExist()
        press(MATHS_SOLVE_TAG)
        compose.onNodeWithContentDescription("cos x", substring = true).assertExists()
        choose(angleUnitTag(AngleUse.CALCULUS, AngleUnit.DEGREES))
        says("Write the angle in radians, as the rules only hold for those")
        says("And with the angle in degrees again")
        assertEquals(listOf(Angles(AngleUnit.DEGREES, AngleUnit.DEGREES)), chosen)
    }

    @Test
    fun anIntegralIsSolvedStepByStep() {
        open("\\int_0^1 x e^x dx")
        press(MATHS_SOLVE_TAG)
        for (it in listOf("First the integral without its bounds", "By parts:", "Integrate", "Now with the bounds", "Put in the upper bound, and take away what the lower one gives", "The result")) says(it)
    }

    @Test
    fun aLanguageModelMayReadWhatTheAppMisreadAndItsSignsCanBePutRight() {
        val latex = "2x=14\\\\x=1"
        val signs = MathLexer.tokens(latex).mapIndexed { i, token -> if (token.text == "\\\\") ReadSign(1f) else ReadSign(0.9f, listOf("7"), listOf("s$i")) }
        val ink = signs.indices.map { InkStroke("s$it", floatArrayOf(it * 10f, it * 10f + 6), floatArrayOf(it * 4f, it * 4f + 12), longArrayOf(0, 10)) }
        var saved = 0
        val kept = object : MathsOfSelection.Kept { override fun load() = NoteMaths(); override fun save(maths: NoteMaths) { saved++ } }
        var answer: String? = "2x = 14\nx = 8"
        var trouble: AssistantFailed? = null
        val other = object : MathsOfSelection.OtherReader {
            override val place = "192.168.1.20"
            override suspend fun read(ink: List<InkStroke>, own: MathReading?): MathReading? { trouble?.let { throw it }; return answer?.let { MathsByAssistant.reading(it, own) } }
        }
        val maths = MathsOfSelection(CoroutineScope(Dispatchers.Unconfined), { _, _ -> MathReading(latex, signs) }, kept, Dispatchers.Unconfined, Dispatchers.Unconfined, other = other)
        maths.open(ink)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                Surface { val state by maths.state.collectAsState(); state?.let { MathsSheetContent(it, maths::correct, maths::takeApart, maths::putTogether, maths::forget, maths::ask, maths::chooseUnit, maths::showOnPage, maths.otherPlace, maths::readByOther) } }
            }
        }
        says("Shows the ink to the AI helper: a picture of it goes to 192.168.1.20.")
        press(MATHS_READ_WITH_AI_TAG)
        assertEquals("192.168.1.20", maths.state.value!!.readBy)
        press(MATHS_CHECK_TAG)
        says("The first mistake is in line 2.")
        // What it took for an 8 is a 7. Where that is is a guess, and not kept with the note.
        val eight = maths.state.value!!.reading!!.let { reading -> reading.signs[reading.tokens.indexOfFirst { it.text == "8" }].strokeIds }
        maths.correct(eight, "7"); compose.waitForIdle()
        assertEquals("2x=14\\\\x=7", maths.state.value!!.reading!!.latex.replace(" ", ""))
        assertEquals(0, saved)
        compose.onNodeWithText("The first mistake is in line 2.").assertDoesNotExist()
        maths.forget(); compose.waitForIdle()
        assertNull(maths.state.value!!.readBy)
        assertEquals(latex, maths.state.value!!.reading!!.latex)
        assertEquals(0, saved)
        answer = null
        press(MATHS_READ_WITH_AI_TAG)
        says("AI found no maths in it either.")
        assertEquals(latex, maths.state.value!!.reading!!.latex)
        trouble = AssistantFailed(AssistantTrouble.REFUSED)
        press(MATHS_READ_WITH_AI_TAG)
        says("It declined to answer this.")
        assertEquals(latex, maths.state.value!!.reading!!.latex)
    }
}
