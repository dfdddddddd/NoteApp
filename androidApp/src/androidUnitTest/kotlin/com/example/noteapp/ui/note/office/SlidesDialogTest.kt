package com.example.noteapp.ui.note.office

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class SlidesDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun eachAnswerIsWhatItSaysAndCancelIsNone() {
        val chosen = ArrayList<Boolean>()
        var dismissed = 0
        compose.setContent { SlidesDialog(onDismiss = { dismissed++ }) { chosen += it } }
        compose.onNodeWithText("As pages").performClick()
        compose.onNodeWithText("As pictures").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf(false, true), chosen)
        assertEquals(1, dismissed)
    }
}
