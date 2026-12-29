package com.example.noteapp.ui.note.text

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** What was read, shown to be put right before it is typed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h900dp")
class TypeWritingDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val done = mutableListOf<Pair<String, Boolean>>()

    @Test
    fun whatIsPutRightIsWhatIsTyped() {
        compose.setContent { TypeWritingDialog("Hallo", 0, { text, keep -> done += text to keep }, {}) }
        compose.onNodeWithText("stays as it is", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(TYPE_WRITING_FIELD_TAG).performTextReplacement(" ")
        compose.onNodeWithTag(TYPE_WRITING_DONE_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(TYPE_WRITING_FIELD_TAG).performTextReplacement("Hello")
        compose.onNodeWithTag(TYPE_WRITING_DONE_TAG).performClick()
        compose.onNodeWithTag(TYPE_WRITING_KEEP_TAG).performClick()
        compose.onNodeWithTag(TYPE_WRITING_DONE_TAG).performClick()
        assertEquals(listOf("Hello" to false, "Hello" to true), done)
    }

    @Test
    fun itSaysWhenSomethingWasNotRead() {
        compose.setContent { TypeWritingDialog("Hello", 2, { _, _ -> }, {}) }
        compose.onNodeWithText("stays as it is", substring = true).assertExists()
    }
}
