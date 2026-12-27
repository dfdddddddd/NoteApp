package com.example.noteapp.ui.settings

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.noteapp.recognition.ModelStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class RecognitionSectionTest {
    @get:Rule val compose = createComposeRule()

    private val log = mutableListOf<String>()

    private fun show(
        automatic: Boolean = false,
        language: String = "en",
        statuses: Map<String, ModelStatus> = mapOf(
            "en" to ModelStatus.DOWNLOADED, "cs" to ModelStatus.NOT_DOWNLOADED,
            "de" to ModelStatus.FAILED, "sk" to ModelStatus.DOWNLOADING,
        ),
    ) {
        compose.setContent {
            RecognitionSectionContent(
                automatic, language, statuses,
                onOnlyWhenAsked = { log += "asked=$it" },
                onLanguage = { log += "language=$it" },
                onDownload = { log += "download=$it" },
                onDelete = { log += "delete=$it" },
            )
        }
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun everyLanguageSaysWhetherItsModelIsOnTheDevice() {
        show()
        compose.onNodeWithTag(recognitionStatusTag("en"), useUnmergedTree = true).assertTextContains("On this device", substring = true)
        compose.onNodeWithTag(recognitionStatusTag("cs"), useUnmergedTree = true).assertTextContains("Not downloaded", substring = true)
        compose.onNodeWithTag(recognitionStatusTag("de"), useUnmergedTree = true).assertTextContains("failed", substring = true)
        compose.onNodeWithTag(recognitionStatusTag("sk"), useUnmergedTree = true).assertTextContains("Downloading", substring = true)
    }

    @Test
    fun theRightActionIsOfferedForEachState() {
        show()
        assertEquals(1, count(recognitionDeleteTag("en")), "a downloaded model can be removed")
        assertEquals(1, count(recognitionDownloadTag("cs")))
        assertEquals(1, count(recognitionDownloadTag("de")), "a failed download can be retried")
        assertEquals(0, count(recognitionDownloadTag("sk")) + count(recognitionDeleteTag("sk")), "nothing to do mid-download")
    }

    @Test
    fun theSwitchLanguageAndButtonsReportWhatWasDone() {
        show()
        compose.onNodeWithTag(RECOGNITION_SWITCH_TAG).performClick()
        compose.onNodeWithTag(recognitionLanguageTag("cs")).performClick()
        compose.onNodeWithTag(recognitionDownloadTag("cs")).performClick()
        compose.onNodeWithTag(recognitionDeleteTag("en")).performClick()
        assertEquals(listOf("asked=false", "language=cs", "download=cs", "delete=en"), log)
    }

    @Test
    fun theChoiceSaysWhatLeavesTheDevice() {
        show()
        compose.onNodeWithTag(RECOGNITION_SWITCH_TAG).assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasText("nothing you write is sent anywhere", substring = true, ignoreCase = true))
            .fetchSemanticsNodes().also { assertEquals(1, it.size) }
    }

    @Test
    fun handwritingIsReadByItselfUnlessToldNotTo() {
        assertEquals(false, com.example.noteapp.core.settings.AppSettings().readHandwritingOnlyWhenAsked)
        show(automatic = true)
        compose.onNodeWithTag(RECOGNITION_SWITCH_TAG).assertIsOff()
        compose.onNodeWithTag(RECOGNITION_SWITCH_TAG).performClick()
        assertEquals(listOf("asked=true"), log)
    }

    @Test
    fun theModelInUseCannotBeRemovedFromUnderneath() {
        show(automatic = true)
        assertEquals(0, count(recognitionDeleteTag("en")))
    }
}
