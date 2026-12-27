package com.example.noteapp.ui.assistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.noteapp.core.assistant.AssistantKind
import com.example.noteapp.core.assistant.AssistantPlan
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h1400dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OwnComputerHelpTest {
    @get:Rule val compose = createComposeRule()
    private val library = LibraryFixture()
    @After fun close() = library.close()

    private fun steps(program: HelpProgram, system: HelpSystem) = OwnComputerSteps.tailscale(program, system) + OwnComputerSteps.program(program, system) + OwnComputerSteps.noteApp(program)

    @Test
    fun itIsOpenedNextToTheChoiceAndChangesNothing() {
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { Box(Modifier.verticalScroll(rememberScrollState())) { AssistantSettings(library.assistant) } } }
        compose.onNodeWithTag(OWN_HELP_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ASSISTANT_HELP_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(OWN_HELP_TAG).assertExists()
        assertEquals(AssistantKind.OFF, library.assistant.plan.value.kind, "reading about it is not choosing it")
    }

    @Test
    fun itSaysWhatFitsTheProgramAndTheComputer() {
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { OwnComputerHelp() } }
        fun isThere(code: String) = compose.onAllNodesWithTag(helpCopyTag(code)).fetchSemanticsNodes().isNotEmpty()
        assertTrue(isThere("OLLAMA_HOST"), "Windows, as most have it")
        for (program in HelpProgram.entries) for (system in HelpSystem.entries) {
            compose.onNodeWithTag(helpProgramTag(program)).performScrollTo().performClick()
            compose.onNodeWithTag(helpSystemTag(system)).performScrollTo().performClick()
            compose.onNodeWithTag(helpSystemTag(system)).assertIsSelected()
            val codes = steps(program, system).flatMap { it.code }
            for (code in codes) assertTrue(isThere(code), "$program on $system: $code")
            for (other in HelpProgram.entries.flatMap { p -> HelpSystem.entries.flatMap { s -> steps(p, s) } }.flatMap { it.code } - codes.toSet()) assertFalse(isThere(other), "$program on $system: $other")
        }
        val last = "openclaw gateway auth-token --show"
        compose.onNodeWithTag(helpCopyTag(last)).performScrollTo().performClick()
        val clipboard = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getSystemService(android.content.ClipboardManager::class.java)
        assertEquals(last, clipboard.primaryClip!!.getItemAt(0).text.toString())
        compose.onNodeWithText(last).assertExists()
    }

    /** What the help tells a person to type has to be what the app takes. */
    @Test
    fun theExamplesAreAddressesTheAppUnderstands() {
        val reached = HelpProgram.entries.associateWith { AssistantPlan.baseOf(it.example) }
        assertEquals("http://$EXAMPLE_ADDRESS:11434", reached[HelpProgram.OLLAMA])
        assertEquals("http://$EXAMPLE_ADDRESS:1234", reached[HelpProgram.LM_STUDIO])
        assertEquals(EXAMPLE_NAME, reached[HelpProgram.OPENCLAW])
        // Where a key is made there is a place shown for it, and the other way round.
        for (program in HelpProgram.entries) for (system in HelpSystem.entries) {
            val all = steps(program, system)
            assertEquals(1, all.count { it.picture == HelpPicture.NOTEAPP })
            assertEquals(program != HelpProgram.OPENCLAW, all.any { it.picture == HelpPicture.ADDRESS })
            assertTrue(all.count { it.picture != null } >= 3, "$program on $system has pictures")
        }
        val shown = HelpProgram.entries.flatMap { p -> HelpSystem.entries.flatMap { steps(p, it) } }.mapNotNull { it.picture }.toSet() + HelpPicture.WAY
        assertEquals(HelpPicture.entries.toSet(), shown)
    }
}
