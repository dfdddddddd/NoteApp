package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.StylusSettings
import com.example.noteapp.resources.Res
import com.example.noteapp.resources.pencil_squeeze
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1400dp")
class PencilSettingsSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private var now by mutableStateOf(StylusSettings())

    private fun choice(tag: String, name: String) = compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(tag)))

    @Test
    fun squeezeTapAndVibrationAreEachChosenByThemselves() {
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { PencilSettingsSection(now) { now = it } } }
        choice(PENCIL_SQUEEZE_TAG, "Toggle eraser").assertIsSelected()
        choice(PENCIL_TAP_TAG, "Toggle eraser").assertIsSelected()
        choice(PENCIL_SQUEEZE_TAG, "Erase while squeezed").performScrollTo().performClick()
        choice(PENCIL_TAP_TAG, "Undo").performScrollTo().performClick()
        compose.onNodeWithText("Feel shapes snap").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(StylusSettings(squeezeAction = StylusButtonAction.ERASER, sideTapAction = StylusButtonAction.UNDO, vibrates = false), now)
        choice(PENCIL_SQUEEZE_TAG, "Erase while squeezed").assertIsSelected()
        choice(PENCIL_TAP_TAG, "Erase while squeezed").assertDoesNotExist()
    }

    @Test
    fun whereThereIsNoPencilTheSearchDoesNotKnowIt() = assertTrue(findSettings("pencil").none { it.title == Res.string.pencil_squeeze })
}
