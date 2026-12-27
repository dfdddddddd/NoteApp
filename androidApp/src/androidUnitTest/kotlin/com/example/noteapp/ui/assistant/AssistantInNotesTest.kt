package com.example.noteapp.ui.assistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.assistant.Assistant
import com.example.noteapp.core.assistant.AssistantAnswer
import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.AssistantKind
import com.example.noteapp.core.assistant.AssistantPlan
import com.example.noteapp.core.assistant.AssistantWay
import com.example.noteapp.core.assistant.AssistantQuestion
import com.example.noteapp.core.assistant.AssistantTask
import com.example.noteapp.core.assistant.AssistantTrouble
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.plainText
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.graphics.pictureSize
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.lock.LocalNoteLock
import com.example.noteapp.ui.lock.LockViewModel
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.note.tools.ASK_ASSISTANT_TAG
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.tools.noteActionTag
import com.example.noteapp.ui.note.tools.noteMenuEntries
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A language model that says what it is told to, and remembers what it was shown. */
internal class ScriptedAssistant(private val names: List<String> = listOf("first", "second"), private val answer: suspend (AssistantQuestion) -> List<String>) : Assistant {
    val asked = ArrayList<AssistantQuestion>()
    override suspend fun models() = names
    override fun ask(question: AssistantQuestion): Flow<AssistantAnswer> = flow {
        asked += question
        val parts = answer(question)
        parts.forEachIndexed { i, text -> emit(AssistantAnswer(text, isDone = i == parts.lastIndex)) }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h1400dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AssistantInNotesTest {
    @get:Rule val compose = createComposeRule()
    private val library = LibraryFixture()
    private val lock = LockViewModel(library.koin.get())
    @After fun close() = library.close()

    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, 15_000) { library.idle(); condition() }
    private fun isThere(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun press(tag: String) { compose.onNodeWithTag(tag).performScrollTo().performClick() }

    private fun setUp(answer: suspend (AssistantQuestion) -> List<String>): ScriptedAssistant {
        val assistant = ScriptedAssistant(answer = answer)
        library.asked = { _, _ -> assistant }
        library.assistant.update { AssistantPlan(AssistantKind.OWN_COMPUTER, "192.168.1.20", ownModel = "first") }
        return assistant
    }

    private fun open(id: NoteId): NoteEditorViewModel {
        val editor = library.editor(id)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                CompositionLocalProvider(LocalAssistant provides library.assistant, LocalNoteLock provides lock) { Box(Modifier.fillMaxSize()) { NoteEditorScreen(editor, onBack = {}, showToolbar = false) } }
            }
        }
        waitFor("the note opens") { editor.state.value.pages.size == 1 }
        return editor
    }
    private fun inked() = library.note(1, "Kinematics") { note ->
        val points = StrokePoints(FloatArray(20) { 50f + 5 * it }, FloatArray(20) { 50f + 5 * it })
        note.document.addStroke(note.state.pages().first(), note.writeStrokeData(points), BrushSpec(), points.bounds())
    }
    private fun openSheet() {
        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.ASSISTANT)).performScrollTo().performClick()
        waitFor("it says what would be sent") { isThere(assistantTaskTag(AssistantTask.SUMMARY)) || compose.onAllNodesWithTag(ASSISTANT_SENT_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun whoeverHasNotSetItUpDoesNotSeeIt() {
        fun offered(canAsk: Boolean, locked: Boolean?) = NoteAction.ASSISTANT in noteMenuEntries(true, 1, canSync = false, locked = locked, canAsk = canAsk)
        assertFalse(offered(canAsk = false, locked = null))
        assertTrue(offered(canAsk = true, locked = null))
        assertTrue(offered(canAsk = true, locked = false))
        assertFalse(offered(canAsk = true, locked = true), "a locked note is for nobody else")
        assertNull(library.assistant.ready())
        library.assistant.update { it.copy(kind = AssistantKind.CLAUDE, claudeModel = "some") }
        assertNull(library.assistant.ready(), "there is no key")
        library.asked = { _, key -> ScriptedAssistant { listOf(key) } }
        library.assistant.setKey(" abc ")
        assertEquals("abc", library.assistant.key())
        assertEquals("", library.assistant.key(AssistantPlan(AssistantKind.OWN_COMPUTER)), "one is not told the other's key")
        assertNotNull(library.assistant.ready())
    }

    @Test
    fun nothingIsSentBeforeAButtonIsPressedAndTheAnswerGoesIntoTheNote() {
        val goOn = CompletableDeferred<Unit>()
        val model = setUp { goOn.await(); listOf("Speed", "Speed:\n$$ v = \\frac{s}{t} $$\nThat is all.") }
        val editor = open(inked())
        openSheet()
        waitFor("the picture is made") { isThere(assistantTaskTag(AssistantTask.SUMMARY)) }
        compose.onNodeWithText("This picture goes to 192.168.1.20", substring = true).assertExists()
        assertTrue(model.asked.isEmpty(), "only looked at so far")
        press(assistantTaskTag(AssistantTask.SUMMARY))
        waitFor("it is asked") { model.asked.size == 1 }
        val size = assertNotNull(pictureSize(assertNotNull(model.asked.single().png)))
        assertTrue(maxOf(size.width, size.height) in 800..1600, "${size.width} x ${size.height}")
        compose.onNodeWithTag(ASSISTANT_STOP_TAG).assertExists()
        assertFalse(isThere(ASSISTANT_INSERT_TAG))
        goOn.complete(Unit)
        waitFor("it answers") { isThere(ASSISTANT_INSERT_TAG) }
        compose.onNodeWithText("That is all.").assertExists()
        press(ASSISTANT_INSERT_TAG)
        waitFor("the sheet closes") { !isThere(ASSISTANT_SHEET_TAG) }
        fun text(id: NoteId) = runBlocking { library.koin.get<NoteSessions>().withNote(id) { it.state.plainText() } }
        val id = editor.state.value.noteId!!
        assertContains(text(id), "Speed:")
        assertContains(text(id), "That is all.")
        // It went in as one thing, and goes as one.
        compose.runOnIdle { editor.undo() }
        waitFor("it can be undone") { text(id).isBlank() }
        compose.runOnIdle { editor.redo() }
        waitFor("and done again") { "That is all." in text(id) }
    }

    @Test
    fun whatTheLassoHoldsIsAskedAboutAlone() {
        val model = setUp { listOf("A line") }
        val editor = open(inked())
        editor.selectLasso()
        editor.selection!!.selectStrokes(editor.state.value.pages[0].id, runBlocking { library.koin.get<NoteSessions>().withNote(editor.state.value.noteId!!) { it.state.strokesOn(it.state.pages().first()) } })
        waitFor("the selection") { editor.state.value.hasSelection }
        compose.onNodeWithContentDescription("More for the selection").performClick()
        compose.onNodeWithTag(ASK_ASSISTANT_TAG).performScrollTo().performClick()
        waitFor("the picture is made") { isThere(assistantTaskTag(AssistantTask.EXPLAIN)) }
        press(assistantTaskTag(AssistantTask.EXPLAIN))
        waitFor("it answers") { isThere(ASSISTANT_INSERT_TAG) }
        // The stroke is as wide as it is high, and the page is not.
        val size = assertNotNull(pictureSize(assertNotNull(model.asked.single().png)))
        assertTrue(kotlin.math.abs(size.width - size.height) < 20 && size.width in 200..400, "${size.width} x ${size.height}")
    }

    @Test
    fun aLockedNoteIsShownToNobody() {
        setUp { listOf("") }
        val editor = open(inked())
        assertEquals("192.168.1.20:11434", editor.selectedMaths!!.otherPlace)
        val locking = library.koin.get<NoteLocking>()
        runBlocking { locking.keep(locking.preparePassword("password", RecoveryWords.Language.ENGLISH)); locking.lock(editor.state.value.noteId!!) }
        compose.waitForIdle()
        assertNull(editor.selectedMaths!!.otherPlace)
        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.ASSISTANT)).assertDoesNotExist()
    }

    @Test
    fun theWholeNoteIsSentAsItsTextAndOneWithoutTextSaysSo() {
        val model = setUp { listOf("Yes") }
        val editor = open(inked())
        openSheet()
        waitFor("the picture is made") { isThere(assistantTaskTag(AssistantTask.SUMMARY)) }
        press(assistantAboutTag(com.example.noteapp.assistant.AssistantAbout.NOTE))
        waitFor("it says that there is no text") { compose.onAllNodesWithText("There is no typed text in this note", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(assistantTaskTag(AssistantTask.SUMMARY)).assertDoesNotExist()
        compose.runOnIdle { editor.putAnswer("Newton was here"); editor.assistant!!.open(com.example.noteapp.assistant.AssistantAbout.NOTE, listOf(com.example.noteapp.assistant.AssistantAbout.NOTE)) }
        waitFor("there is text") { isThere(assistantTaskTag(AssistantTask.SUMMARY)) }
        compose.onNodeWithTag(assistantTaskTag(AssistantTask.WORD_PROBLEM)).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_QUESTION_TAG).performScrollTo().performTextReplacement("Who was here?")
        press(assistantTaskTag(AssistantTask.ASK))
        waitFor("it answers") { isThere(ASSISTANT_INSERT_TAG) }
        val asked = model.asked.single()
        assertNull(asked.png)
        assertContains(asked.text, "Newton was here")
        assertContains(asked.text, "Who was here?")
    }

    @Test
    fun theAnswersToQuestionsAreShownWhenAskedFor() {
        setUp { listOf("1. What is speed?\n---\n1. Way by time.") }
        open(inked()); openSheet()
        waitFor("the picture is made") { isThere(assistantTaskTag(AssistantTask.QUESTIONS)) }
        press(assistantTaskTag(AssistantTask.QUESTIONS))
        waitFor("it answers") { isThere(ASSISTANT_REST_TAG) }
        compose.onNodeWithText("1. What is speed?").assertExists()
        compose.onNodeWithText("1. Way by time.").assertDoesNotExist()
        press(ASSISTANT_REST_TAG)
        compose.onNodeWithText("1. Way by time.").assertExists()
    }

    @Test
    fun aWordProblemIsSolvedByTheAppAndTroubleIsSaidInWords() {
        var answers = listOf("LET\nx = Anna's age\nEQUATIONS\nx + 4 = 20\nFIND\nx")
        var trouble: AssistantFailed? = null
        setUp { trouble?.let { failed -> throw failed }; answers }
        open(inked()); openSheet()
        waitFor("the picture is made") { isThere(assistantTaskTag(AssistantTask.WORD_PROBLEM)) }
        press(assistantTaskTag(AssistantTask.WORD_PROBLEM))
        waitFor("it is solved") { compose.onAllNodesWithTag(ASSISTANT_ANSWER_TAG).fetchSemanticsNodes().isNotEmpty() && !isThere(ASSISTANT_STOP_TAG) }
        compose.onNodeWithText("x = Anna's age").assertExists()
        compose.onAllNodesWithContentDescription("x=16", substring = true).fetchSemanticsNodes().also { assertTrue(it.isNotEmpty()) }
        answers = listOf("NONE")
        press(assistantTaskTag(AssistantTask.WORD_PROBLEM))
        waitFor("there are none") { !isThere(ASSISTANT_STOP_TAG) }
        compose.onNodeWithText("No equations came of this", substring = true).assertExists()
        trouble = AssistantFailed(AssistantTrouble.MODEL, "model 'first' not found")
        press(assistantTaskTag(AssistantTask.EXPLAIN))
        waitFor("it says so") { isThere(ASSISTANT_FAILED_TAG) }
        compose.onNodeWithTag(ASSISTANT_FAILED_TAG).assertTextContains("model 'first' not found", substring = true)
    }

    @Test
    fun itIsSetUpInSettings() {
        var isOn = false
        library.asked = { plan, key ->
            if (!isOn) throw AssertionError("asked too early: $plan $key")
            ScriptedAssistant { listOf("") }
        }
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { Box(Modifier.verticalScroll(rememberScrollState())) { AssistantSettings(library.assistant) } } }
        compose.onNodeWithTag(ASSISTANT_STATUS_TAG).assertDoesNotExist()
        press(assistantKindTag(AssistantKind.OWN_COMPUTER))
        compose.onNodeWithTag(ASSISTANT_FIND_MODELS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_ADDRESS_TAG).performTextReplacement("not an address")
        compose.onNodeWithTag(ASSISTANT_FIND_MODELS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_ADDRESS_TAG).performTextReplacement("192.168.1.20")
        assertNull(library.assistant.ready())
        isOn = true
        press(ASSISTANT_FIND_MODELS_TAG)
        waitFor("they are found") { isThere(assistantModelTag("second")) }
        assertEquals("first", library.assistant.plan.value.model)
        press(assistantModelTag("second"))
        compose.onNodeWithTag(ASSISTANT_STATUS_TAG).assertTextContains("Asks second")
        assertNotNull(library.assistant.ready())
        press(assistantKindTag(AssistantKind.CLAUDE))
        compose.onNodeWithTag(ASSISTANT_ADDRESS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_FIND_MODELS_TAG).assertDoesNotExist()
        press(assistantKindTag(AssistantKind.OFF))
        assertNull(library.assistant.ready())
        // Switched on again it is as it was.
        press(assistantKindTag(AssistantKind.OWN_COMPUTER))
        assertEquals("second", library.assistant.plan.value.model)
    }

    @Test
    fun providersAreAddedInSettings() {
        val many = (1..40).map { "model-$it" }
        val reached = ArrayList<Pair<String, String>>()
        library.asked = { plan, key -> reached += plan.place to key; ScriptedAssistant(many) { listOf("") } }
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { Box(Modifier.verticalScroll(rememberScrollState())) { AssistantSettings(library.assistant) } } }
        val plan = { library.assistant.plan.value }
        press(ASSISTANT_ADD_TAG)
        press(assistantKnownTag("OpenAI"))
        val first = plan().provider!!
        compose.onNodeWithTag(assistantKnownTag("OpenAI")).assertDoesNotExist()
        // All that is asked for is the key.
        compose.onNodeWithTag(ASSISTANT_ADDRESS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_FIND_MODELS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_KEY_TAG).performTextReplacement("key-1")
        press(ASSISTANT_FIND_MODELS_TAG)
        waitFor("they are found") { isThere(assistantModelTag("model-1")) }
        assertEquals("api.openai.com" to "key-1", reached.last())
        assertEquals("", plan().model, "which of them can read is for a person to know")
        assertNull(library.assistant.ready())
        assertFalse(isThere(assistantModelTag("model-40")), "not all of them at once")
        compose.onNodeWithTag(ASSISTANT_MODEL_NAME_TAG).performTextReplacement("L-40")
        compose.onNodeWithTag(ASSISTANT_STATUS_TAG).assertTextContains("is not in the provider", substring = true)
        press(assistantModelTag("model-40"))
        compose.onNodeWithTag(ASSISTANT_STATUS_TAG).assertTextContains("Asks model-40")
        assertNotNull(library.assistant.ready())

        press(ASSISTANT_ADD_TAG)
        press(assistantKnownTag(""))
        compose.onNodeWithTag(ASSISTANT_KEY_TAG).performTextReplacement("key-2")
        compose.onNodeWithTag(ASSISTANT_ADDRESS_TAG).performTextReplacement("http://ai.example.org")
        compose.onNodeWithTag(ASSISTANT_FIND_MODELS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_ADDRESS_TAG).performTextReplacement("https://ai.example.org/v1")
        compose.onNodeWithTag(ASSISTANT_NAME_TAG).performTextReplacement("Mine")
        press(assistantWayTag(AssistantWay.CLAUDE))
        // Without a list the name is typed.
        compose.onNodeWithTag(ASSISTANT_MODEL_NAME_TAG).performTextReplacement("their-model")
        compose.onNodeWithTag(ASSISTANT_STATUS_TAG).assertTextContains("Asks their-model")
        library.assistant.ready()
        assertEquals("ai.example.org" to "key-2", reached.last())
        val second = plan().provider!!
        assertEquals(listOf("Mine", "https://ai.example.org/v1", "their-model"), listOf(second.name, second.address, second.model))
        assertEquals(AssistantWay.CLAUDE, second.way)

        // From one to the other and back, each as it was left.
        press(assistantProviderTag(first.id))
        assertEquals("model-40", plan().model)
        assertEquals("key-1", library.assistant.key())
        press(assistantProviderTag(second.id))
        press(ASSISTANT_REMOVE_TAG)
        compose.onNodeWithTag(ASSISTANT_REMOVE_YES_TAG).performClick()
        compose.waitForIdle()
        assertEquals(AssistantKind.OFF, plan().kind, "nobody is asked whom nobody chose")
        assertEquals(listOf(first.id), plan().providers.map { it.id })
        assertEquals("", library.assistant.key(AssistantPlan().adding(second)), "its key is gone")
        compose.onNodeWithTag(ASSISTANT_KEY_TAG).assertDoesNotExist()
    }
}
