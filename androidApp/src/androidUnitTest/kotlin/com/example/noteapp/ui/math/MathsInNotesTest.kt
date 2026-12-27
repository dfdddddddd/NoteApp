package com.example.noteapp.ui.math

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.math.NoteMaths
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.tools.READ_MATHS_TAG
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.example.noteapp.core.math.check.AngleUnit
import com.example.noteapp.core.settings.MathsMarkSettings
import com.example.noteapp.core.math.check.AngleUse
import com.example.noteapp.core.math.check.Angles

/** With the app's own network, from ink in a note to an equation that was put right and is still so the next time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w900dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MathsInNotesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val library = LibraryFixture()
    private val note: NoteId = library.note(1, "Sums")
    private val editor = library.editor(note)
    private val maths: MathsOfSelection get() = editor.selectedMaths!!

    @After fun tearDown() = library.close()

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (true) {
            library.idle()
            // With nothing on the screen yet Compose waits two seconds for something.
            if (compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content).childCount > 0) compose.waitForIdle()
            if (condition()) return
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun stroke(vararg at: Float): ObjectId {
        // As a pen does it: many points, not only the corners.
        val (x, y) = ArrayList<Float>() to ArrayList<Float>()
        for (i in 0 until at.size / 2 - 1) for (s in 0..9) { x += at[2 * i] + (at[2 * i + 2] - at[2 * i]) * s / 9; y += at[2 * i + 1] + (at[2 * i + 3] - at[2 * i + 1]) * s / 9 }
        return editor.inkController!!.committer.commitStroke(editor.state.value.pages[0].id, StrokePoints(x.toFloatArray(), y.toFloatArray()), BrushSpec.DEFAULT_BALLPOINT)!!
    }

    /** 7+1=7 */
    private fun write(): List<ObjectId> {
        waitFor("the note") { editor.state.value.pages.isNotEmpty() && editor.inkController != null }
        return listOf(
            stroke(100f, 100f, 118f, 100f, 107f, 130f),
            stroke(128f, 117f, 146f, 117f), stroke(137f, 108f, 137f, 126f),
            stroke(158f, 107f, 165f, 100f, 165f, 130f),
            stroke(178f, 113f, 196f, 113f), stroke(178f, 121f, 196f, 121f),
            stroke(208f, 100f, 226f, 100f, 215f, 130f),
        )
    }

    private fun select(ids: List<ObjectId>) {
        editor.selectLasso()
        editor.selection!!.selectStrokes(editor.state.value.pages[0].id, ids)
        waitFor("the selection") { editor.state.value.hasSelection }
        editor.readSelectedMaths()
        waitFor("the reading") { maths.state.value?.busy == false }
    }

    private fun latex() = maths.state.value?.reading?.latex

    private fun show() = compose.setContent {
        NoteAppTheme(com.example.noteapp.core.settings.ThemeMode.LIGHT, dynamicColor = false) {
            Surface { val state by maths.state.collectAsState(); state?.let { MathsSheetContent(it, maths::correct, maths::takeApart, maths::putTogether, maths::forget) } }
        }
    }

    @Test
    fun aSelectedEquationIsReadWithTheAppsOwnNetwork() {
        select(write())
        assertEquals("7 + 1 = 7", latex())
    }

    @Test
    fun aSignThatWasPutRightIsStillSoTheNextTimeAndCanBeForgotten() {
        val ink = write()
        select(ink)
        show()
        compose.onNodeWithTag(mathsSignTag(2)).performScrollTo().performClick()
        compose.onNodeWithTag(mathsChoiceTag("4")).performScrollTo().performClick()
        waitFor("the new reading") { latex() == "7 + 4 = 7" }
        maths.close()
        editor.clearSelection()
        waitFor("it to be kept") { library.store.readMaths(note).corrections == listOf(SignCorrection(listOf(ink[3].value), "4")) }

        // With one sign less this time.
        select(ink.dropLast(1))
        assertEquals("7 + 4 =", latex())
        assertEquals(1, maths.state.value!!.corrected)
        maths.forget()
        waitFor("the first reading") { latex() == "7 + 1 =" }
        waitFor("it to be gone") { library.store.readMaths(note) == NoteMaths() }
        assertEquals(0, maths.state.value!!.corrected)
    }

    @Test
    fun tappingTheWritingChoosesTheSignUnderIt() {
        select(write())
        show()
        // 126 points wide and 30 high, in 110 dp: the stem of the first 7 is 52 points left of the middle.
        compose.onNodeWithTag(MATHS_INK_TAG).performTouchInput { click(centerLeft.copy(x = centerX - 52f * 3.67f * density)) }
        compose.onNodeWithText("What is it?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(mathsChoiceTag("2")).performScrollTo().performClick()
        waitFor("the new reading") { latex() == "2 + 1 = 7" }
    }

    @Test
    fun anEqualsSignCanBeTakenApartAndPutTogether() {
        select(write())
        show()
        compose.onNodeWithTag(mathsSignTag(3)).performScrollTo().performClick()
        compose.onNodeWithText("These are several signs").performScrollTo().performClick()
        waitFor("two signs") { maths.state.value!!.let { !it.busy && it.reading!!.signs.none { sign -> sign.strokeIds.size == 2 && it.reading.tokens[it.reading.signs.indexOf(sign)].text == "=" } } }
        maths.putTogether(library.store.readMaths(note).corrections.single().strokeIds)
        waitFor("one sign") { latex() == "7 + 1 = 7" }
    }

    @Test
    fun writtenWorkingIsCheckedAndCheckedAgainWhenASignIsPutRight() {
        val ink = write()
        select(ink)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                Surface { val state by maths.state.collectAsState(); state?.let { MathsSheetContent(it, maths::correct, maths::takeApart, maths::putTogether, maths::forget, maths::ask) } }
            }
        }
        compose.onNodeWithTag(MATHS_CHECK_TAG).performScrollTo().performClick()
        waitFor("the check") { maths.state.value?.help?.lines != null }
        compose.onNodeWithText("The first mistake is in line 1.").assertExists()
        assertEquals(setOf(ink.last().value), maths.state.value!!.help!!.lines!![0].marked)
        maths.correct(listOf(ink.last().value), "8")
        waitFor("the second check") { maths.state.value!!.let { it.reading?.latex == "7 + 1 = 8" && it.help?.lines != null } }
        compose.onNodeWithText("Every line follows from the one above.").assertExists()
    }

    @Test
    fun theUnitOfAnglesIsKeptForTheNextTime() {
        val ink = write()
        select(ink)
        assertEquals(AngleUse.NONE, maths.state.value!!.angleUse)
        maths.correct(listOf(ink[0].value), "\\sin")
        waitFor("the angles") { maths.state.value?.angleUse == AngleUse.ELSEWHERE }
        maths.chooseUnit(AngleUnit.DEGREES)
        waitFor("it to be kept") { library.settings.settings.value.angles == Angles(AngleUnit.DEGREES) }
        maths.close()
        select(ink)
        assertEquals(Angles(AngleUnit.DEGREES), maths.state.value!!.angles)
        assertEquals(AngleUse.ELSEWHERE, maths.state.value!!.angleUse)
    }

    @Test
    fun theEquationIsCopiedAsLatex() {
        select(write())
        show()
        compose.onNodeWithTag(MATHS_COPY_TAG).performScrollTo().performClick()
        val clip = compose.activity.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("7+1=7", assertNotNull(clip).getItemAt(0).text.toString().replace(" ", ""))
        compose.onNodeWithText("Copied").assertExists()
        compose.onNodeWithTag(MATHS_COPY_TEXT_TAG).performScrollTo().performClick()
        assertEquals("7 + 1 = 7", compose.activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun aDoubtfulSignSaysSoToWhoeverCannotSeeIt() {
        write().let(::select)
        val state = maths.state.value!!
        val doubtful = com.example.noteapp.core.math.MathReading("7+1=7", listOf(.99f, .99f, .4f, .99f, .99f).mapIndexed { i, sure -> com.example.noteapp.core.math.ReadSign(sure, strokeIds = listOf(state.ink[i].id)) })
        compose.setContent { NoteAppTheme(com.example.noteapp.core.settings.ThemeMode.LIGHT, dynamicColor = false) { MathsSheetContent(state.copy(reading = doubtful), { _, _ -> }, {}, {}, {}) } }
        compose.onNodeWithContentDescription("1, please check").assertExists()
        compose.onNodeWithContentDescription("+").assertExists()
    }

    @Test
    fun whatCannotBeReadOrFailsIsSaid() {
        write().let(::select)
        val state = maths.state.value!!
        var shown by androidx.compose.runtime.mutableStateOf(state.copy(reading = null))
        compose.setContent { NoteAppTheme(com.example.noteapp.core.settings.ThemeMode.LIGHT, dynamicColor = false) { MathsSheetContent(shown, { _, _ -> }, {}, {}, {}) } }
        compose.onNodeWithText("No equation could be read from this.").assertExists()
        assertTrue(compose.onAllNodesWithTag(MATHS_COPY_TAG).fetchSemanticsNodes().isEmpty())
        shown = state.copy(reading = null, failed = true)
        compose.onNodeWithText("The maths could not be read. Something went wrong.").assertExists()
    }

    @Test
    fun theLassosMenuOpensIt() {
        val ink = write()
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { NoteEditorScreen(editor, onBack = {}) } }
        editor.selectLasso()
        editor.selection!!.selectStrokes(editor.state.value.pages[0].id, ink)
        waitFor("the selection") { editor.state.value.hasSelection }
        compose.onNodeWithContentDescription("More for the selection").performClick()
        compose.onNodeWithTag(READ_MATHS_TAG).performClick()
        waitFor("the reading") { maths.state.value?.busy == false }
        compose.onNodeWithTag(MATHS_SHEET_TAG).assertExists()
        assertEquals("7 + 1 = 7", latex())
    }

    private lateinit var view: android.view.View
    private fun openInNote(ink: List<ObjectId>) {
        library.settings.update { it.copy(lowLatencyInk = false) }
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { view = androidx.compose.ui.platform.LocalView.current; NoteEditorScreen(editor, onBack = {}) }
        }
        select(ink)
        compose.waitForIdle()
    }
    private fun press(tag: String) { compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }
    private fun show(ink: List<ObjectId>) {
        openInNote(ink)
        compose.onNodeWithTag(MATHS_SHOW_ON_PAGE_TAG).performScrollTo().performClick()
        waitFor("the marks") { maths.state.value?.isOnPage == true }
        compose.waitForIdle()
    }

    /** Where on the screen something has this colour: from which row to which, and how many dots of it there are. */
    private fun seen(red: Int, green: Int, blue: Int): Triple<Int, Int, Int> {
        compose.waitForIdle()
        val rows = ArrayList<Int>()
        compose.runOnIdle {
            val picture = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(picture))
            val dots = IntArray(view.width * view.height).also { picture.getPixels(it, 0, view.width, 0, 0, view.width, view.height) }
            fun near(a: Int, b: Int) = kotlin.math.abs(a - b) <= 3
            dots.forEachIndexed { i, dot -> if (near(dot shr 16 and 255, red) && near(dot shr 8 and 255, green) && near(dot and 255, blue)) rows += i / view.width }
        }
        return Triple(rows.minOrNull() ?: -1, rows.maxOrNull() ?: -1, rows.size)
    }
    private fun washed(part: Int) = (part * 0.35f + 255 * 0.65f).toInt()

    @Test
    fun twoQuickTapsOnTheLookOfTheMarksBothCount() {
        show(write())
        press(MATHS_MARKS_LOOK_TAG)
        // Both as they were drawn, with nothing drawn anew between the two.
        val taps = listOf(mathsMarkStyleTag(MathsMarkSettings.Style.UNDERLINE), mathsMarkColorTag(3)).map { compose.onNodeWithTag(it).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!! }
        compose.runOnUiThread { taps.forEach { it() } }
        waitFor("both to be kept") { library.settings.settings.value.mathsMarks == MathsMarkSettings(MathsMarkSettings.Style.UNDERLINE, MathsMarkSettings.COLORS[3]) }
    }

    @Test
    fun aMistakeIsShownOnThePageAndExplainedAgain() {
        val ink = write()
        show(ink)
        compose.onNodeWithTag(MATHS_SHEET_TAG).assertDoesNotExist()
        compose.onNodeWithText("1 mistake marked").assertExists()
        waitFor("the selection to be let go") { !editor.state.value.hasSelection }
        val marked = maths.state.value!!.mistakes.single().marked
        val where = editor.inkController!!.cache.strokesInDrawOrder(editor.state.value.pages[0].id).filter { it.id.value in marked }.map { it.bounds }.reduce { a, b -> a.union(b) }
        assertEquals(where, editor.mathsMarks(maths.state.value!!.mistakes).single().single().bounds)

        // Over the writing as with a highlighter, and then under it.
        val wash = seen(washed(0xE5), washed(0x39), washed(0x35))
        assertTrue(wash.third > 300, "$wash")
        press(MATHS_MARKS_LOOK_TAG)
        press(mathsMarkStyleTag(MathsMarkSettings.Style.UNDERLINE))
        press(mathsMarkColorTag(3))
        waitFor("it to be kept") { library.settings.settings.value.mathsMarks == MathsMarkSettings(MathsMarkSettings.Style.UNDERLINE, MathsMarkSettings.COLORS[3]) }
        press(MATHS_MARKS_LOOK_TAG)
        assertTrue(seen(washed(0xE5), washed(0x39), washed(0x35)).third < 50)
        val line = seen(0x1E, 0x88, 0xE5)
        assertTrue(line.third > 50 && line.first > (wash.first + wash.second) / 2 && line.second - line.first < 12, "$line under $wash")

        press(MATHS_MARKS_WHY_TAG)
        compose.onNodeWithTag(MATHS_SHEET_TAG).assertExists()
        compose.onNodeWithText("The first mistake is in line 1.").assertExists()
        assertEquals(0, seen(0x1E, 0x88, 0xE5).third)
        // Asked for once more it is there at once.
        compose.onNodeWithTag(MATHS_SHOW_ON_PAGE_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        press(MATHS_MARKS_CLOSE_TAG)
        compose.onNodeWithTag(MATHS_MARKS_TAG).assertDoesNotExist()
        assertNull(maths.state.value)
        assertEquals(ink.size, editor.state.value.strokeCount)
    }

    @Test
    fun aMarkGoesWithWhatIsErased() {
        val ink = write()
        show(ink)
        editor.inkController!!.committer.eraseWholeStrokes(editor.state.value.pages[0].id, listOf(ink.first { it.value in maths.state.value!!.mistakes.single().marked }))
        editor.inkController!!.onCommitted()
        waitFor("the marks to go") { maths.state.value == null }
        compose.onNodeWithTag(MATHS_MARKS_TAG).assertDoesNotExist()
    }

    @Test
    fun theBackButtonRemovesTheMarksAndDoesNotLeaveTheNote() {
        show(write())
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("the marks to go") { maths.state.value == null }
        assertTrue(!compose.activity.isFinishing)
    }

    @Test
    fun whereNothingIsWrongTheSheetStaysAndSaysSo() {
        val ink = write()
        openInNote(ink)
        maths.correct(listOf(ink.last().value), "8")
        waitFor("the new reading") { latex() == "7 + 1 = 8" }
        compose.onNodeWithTag(MATHS_SHOW_ON_PAGE_TAG).performScrollTo().performClick()
        waitFor("the check") { maths.state.value?.help?.lines != null }
        compose.waitForIdle()
        compose.onNodeWithTag(MATHS_SHEET_TAG).assertExists()
        compose.onNodeWithText("Every line follows from the one above.").assertExists()
        assertTrue(!maths.state.value!!.isOnPage)
    }

    /** On a small screen the writing is right under the title, where the bar would be. */
    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
    fun theBarIsNotOverWhatItMarks() {
        show(write())
        press(MATHS_MARKS_LOOK_TAG)
        val bar = compose.onNodeWithTag(MATHS_MARKS_TAG).fetchSemanticsNode().boundsInRoot
        val wash = seen(washed(0xE5), washed(0x39), washed(0x35))
        assertTrue(wash.third > 100 && wash.second < bar.top, "$wash is under $bar")
    }

    @Test
    fun whatMayBeTheAppsOwnMistakeIsNotCalledOne() {
        val (sure, doubtful) = listOf(false, true).map { listOf(MathsMark(com.example.noteapp.core.doc.RectPt(0f, 0f, 9f, 9f), it)) }
        val marks = androidx.compose.runtime.mutableStateOf(listOf(sure, doubtful, sure))
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { MathsMarksBar(marks.value, MathsMarkSettings(), {}, {}, {}) } }
        compose.onNodeWithText("2 mistakes marked, 1 to check").assertExists()
        marks.value = listOf(doubtful)
        compose.onNodeWithText("1 to check").assertExists()
    }

    /** A highlighter marks what is written; it is no part of it. */
    @Test
    fun nothingButHighlighterIsNoHandwriting() {
        waitFor("the note") { editor.state.value.pages.isNotEmpty() && editor.inkController != null }
        val id = editor.inkController!!.committer.commitStroke(editor.state.value.pages[0].id, StrokePoints(FloatArray(9) { 100f + it * 9 }, FloatArray(9) { 100f }), BrushSpec.DEFAULT_HIGHLIGHTER)!!
        editor.selectLasso()
        editor.selection!!.selectStrokes(editor.state.value.pages[0].id, listOf(id))
        waitFor("the selection") { editor.state.value.hasSelection }
        editor.readSelectedMaths()
        waitFor("the message") { editor.state.value.message == "There is no handwriting in the selection." }
        assertNull(maths.state.value)
    }
}
