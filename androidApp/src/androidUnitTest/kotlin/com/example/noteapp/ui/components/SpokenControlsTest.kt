package com.example.noteapp.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.ColorMath
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.note.tools.COLOUR_SQUARE_TAG
import com.example.noteapp.ui.note.tools.ColorPicker
import com.example.noteapp.ui.note.tools.HUE_STRIP_TAG
import com.example.noteapp.ui.note.tools.OPACITY_STRIP_TAG
import com.example.noteapp.ui.theme.NoteAppTheme
import com.example.noteapp.ui.workspace.SplitPaneLayout
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What TalkBack says of the controls, and what can be done with them through it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpokenControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(content: @Composable () -> Unit) = compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { content() } }
    private fun tagged(tag: String) = compose.onNodeWithTag(tag)
    private val SemanticsNodeInteraction.config get() = fetchSemanticsNode().config
    private val SemanticsNodeInteraction.state get() = config.getOrNull(SemanticsProperties.StateDescription)
    private fun SemanticsNodeInteraction.act(label: String) = compose.runOnUiThread {
        config[SemanticsActions.CustomActions].first { it.label == label }.action()
    }

    @Test
    fun whatIsLitOrTickedIsSaidToBe() {
        show {
            Column {
                IconAction(Res.drawable.ic_tool_ruler, "Ruler", {}, active = true)
                IconAction(Res.drawable.ic_tool_text, "Text", {})
                MenuRow("By name", {}, trailing = Res.drawable.ic_check)
                MenuRow("By date", {}, trailing = Res.drawable.ic_keyboard_arrow_right)
            }
        }
        compose.onNodeWithContentDescription("Ruler").assertIsSelected()
        compose.onNodeWithText("By name").assertIsSelected()
        assertEquals(null, compose.onNodeWithContentDescription("Text").config.getOrNull(SemanticsProperties.Selected))
        assertEquals(null, compose.onNodeWithText("By date").config.getOrNull(SemanticsProperties.Selected))
    }

    @Test
    fun aSliderHasItsNameAndItsValueAsShown() {
        show { LabelledSlider("Size", "2.4 pt", 2.4f, {}, 1f..10f, sliderModifier = Modifier.testTag("slider")) }
        val slider = tagged("slider")
        assertEquals(listOf("Size"), slider.config.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals("2.4 pt", slider.state)
        assertTrue(abs(slider.getUnclippedBoundsInRoot().top.value - compose.onNodeWithText("Size").getUnclippedBoundsInRoot().top.value) < 20f, "not on one line")
    }

    @Test
    fun withLargeTextTheSliderHasALineOfItsOwn() {
        RuntimeEnvironment.setFontScale(2f)
        show { LabelledSlider("Size", "2.4 pt", 2.4f, {}, 1f..10f, sliderModifier = Modifier.testTag("slider")) }
        assertTrue(tagged("slider").getUnclippedBoundsInRoot().top >= compose.onNodeWithText("Size").getUnclippedBoundsInRoot().bottom)
        assertTrue(tagged("slider").getUnclippedBoundsInRoot().let { it.right - it.left }.value > 500f)
    }

    @Test
    fun aColourCanBeMadeWithoutPointingAtOne() {
        var color by mutableStateOf(ArgbColor.parse("#1976D2"))
        show { ColorPicker(color, emptyList(), { color = it }) }
        assertEquals("blue", tagged(COLOUR_SQUARE_TAG).state)

        tagged(HUE_STRIP_TAG).performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.waitForIdle()
        assertEquals("red", tagged(COLOUR_SQUARE_TAG).state)
        assertEquals(0f, tagged(HUE_STRIP_TAG).config[SemanticsProperties.ProgressBarRangeInfo].current)

        val before = ColorMath.toHsv(color)
        tagged(COLOUR_SQUARE_TAG).act("Darker"); compose.waitForIdle()
        tagged(COLOUR_SQUARE_TAG).act("Paler"); compose.waitForIdle()
        val after = ColorMath.toHsv(color)
        assertEquals(before.value - 0.1f, after.value, 0.01f)
        assertEquals(before.saturation - 0.1f, after.saturation, 0.01f)
        tagged(COLOUR_SQUARE_TAG).act("Brighter"); compose.waitForIdle()
        tagged(COLOUR_SQUARE_TAG).act("Stronger"); compose.waitForIdle()
        assertEquals(before.value, ColorMath.toHsv(color).value, 0.01f)
        assertEquals(before.saturation, ColorMath.toHsv(color).saturation, 0.01f)

        tagged(OPACITY_STRIP_TAG).performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        compose.waitForIdle()
        assertEquals(128, color.alpha)
        assertEquals("50 %", tagged(OPACITY_STRIP_TAG).state)
    }

    @Test
    fun theSamplesAreNamedAndTheOneInUseIsSaidToBeChosen() {
        var color by mutableStateOf(ArgbColor.parse("#000000"))
        show { ColorPicker(color, listOf(ArgbColor.parse("#00FF00")), { color = it }) }
        compose.onNodeWithContentDescription("green 2").assertDoesNotExist()
        val sample = compose.onNodeWithContentDescription("very light turquoise")
        sample.assertIsNotSelected().performClick()
        compose.waitForIdle()
        sample.assertIsSelected()
        assertEquals("very light turquoise", color.spokenName())
    }

    @Test
    fun coloursThatSoundTheSameAreNumbered() {
        val red = ArgbColor.parse("#D32F2F"); val alike = ArgbColor.parse("#D42F2F")
        assertEquals(listOf("red", "blue", "red 2", "no colour"), listOf(red, ArgbColor.parse("#0000FF"), alike, ArgbColor.TRANSPARENT).spokenNames().map { it.lowercase() })
    }

    @Test
    fun thePanesCanBeResizedAndSwappedWithoutDragging() {
        var fraction by mutableStateOf(0.5f)
        var swapped = 0
        show { SplitPaneLayout(SplitAxis.ROW, fraction, { fraction = it }, { }, { }, onSwap = { swapped++ }) }
        val line = compose.onNodeWithContentDescription("Line between the two panes")
        assertEquals("50 %", line.state)
        assertEquals(ProgressBarRangeInfo(0.5f, 0f..1f), line.config[SemanticsProperties.ProgressBarRangeInfo])
        line.performSemanticsAction(SemanticsActions.SetProgress) { it(0.3f) }
        compose.waitForIdle()
        assertEquals("30 %", line.state)
        line.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, swapped)
    }
}
