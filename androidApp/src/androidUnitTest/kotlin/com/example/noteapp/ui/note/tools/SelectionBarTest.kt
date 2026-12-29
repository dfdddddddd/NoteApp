package com.example.noteapp.ui.note.tools

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class SelectionBarTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun picturesWithoutInkCanBeSentToTheBackAndAreNotOfferedWhatIsForInk() {
        var sent = 0
        rule.setContent {
            SelectionBar(
                count = 0, objects = 2, onCopy = {}, onCut = {}, onPaste = null, onDuplicate = {}, onDelete = {}, onStraighten = {},
                onRecolour = {}, onReadMaths = {}, onAssistant = {}, onBringToFront = {}, onSendToBack = { sent++ }, onDismiss = {}, onType = {},
            )
        }
        rule.onNodeWithContentDescription("More", substring = true).performClick()
        for (ofInk in listOf("Duplicate", "Straighten")) rule.onAllNodesWithText(ofInk, substring = true).assertCountEquals(0)
        rule.onNodeWithText("Send to back").performClick()
        assertEquals(1, sent)
    }
}
