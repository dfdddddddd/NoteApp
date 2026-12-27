package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.GestureSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * Choosing what a scribble and a double-tap do.
 *
 * The section is tested on its own with the settings held in a variable, as the settings screen
 * holds them in the store: choosing writes the *whole* record back, so the easy way for this to be
 * wrong is for choosing one gesture to quietly reset the other.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1400dp")
class GestureSettingsSectionTest {

    @get:Rule
    val compose = createComposeRule()

    private var current = GestureSettings()
    private var writes = mutableListOf<GestureSettings>()

    private fun section(start: GestureSettings = GestureSettings()) {
        current = start
        compose.setContent {
            var shown by remember { mutableStateOf(current) }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GestureSettingsSection(
                    gestures = shown,
                    onChange = { updated ->
                        shown = updated
                        current = updated
                        writes += updated
                    },
                )
            }
        }
    }

    private fun option(group: String, label: String) =
        hasText(label) and hasAnyAncestor(hasTestTag(group))

    @Test
    fun bothGesturesStartOff() {
        section()

        compose.onNode(option(SCRIBBLE_CHOICES_TAG, "Off")).assertIsSelected()
        compose.onNode(option(DOUBLE_TAP_CHOICES_TAG, "Off")).assertIsSelected()
    }

    @Test
    fun scribbleIsEraseOrOff() {
        section()

        compose.onNode(option(SCRIBBLE_CHOICES_TAG, "Erase")).performClick()
        assertEquals(GestureAction.REMOVE, current.scribble)

        compose.onNode(option(SCRIBBLE_CHOICES_TAG, "Off")).performClick()
        assertEquals(GestureAction.OFF, current.scribble)
    }

    /** There is no select version of scribbling something out. */
    @Test
    fun scribbleOffersNoSelect() {
        section()

        compose.onAllNodes(option(SCRIBBLE_CHOICES_TAG, "Select")).assertCountEquals(0)
    }

    /** A file from when scribble could select must not show a choice that is not on the list. */
    @Test
    fun aStoredSelectForScribbleIsShownAsOff() {
        section(GestureSettings(scribble = GestureAction.SELECT))

        compose.onNode(option(SCRIBBLE_CHOICES_TAG, "Off")).assertIsSelected()
    }

    @Test
    fun doubleTapCanToggleTheEraser() {
        section()

        compose.onNode(option(DOUBLE_TAP_CHOICES_TAG, "Toggle eraser")).performClick()

        assertEquals(GestureAction.TOGGLE_ERASER, current.doubleTap)
        compose.onNode(option(DOUBLE_TAP_CHOICES_TAG, "Toggle eraser")).assertIsSelected()
    }

    @Test
    fun doubleTapCanBeSetToSelectAndToRemove() {
        section()

        compose.onNode(option(DOUBLE_TAP_CHOICES_TAG, "Select")).performClick()
        assertEquals(GestureAction.SELECT, current.doubleTap)

        compose.onNode(option(DOUBLE_TAP_CHOICES_TAG, "Remove")).performClick()
        assertEquals(GestureAction.REMOVE, current.doubleTap)
    }

    /** The point of the test: choosing one gesture must not reset the other. */
    @Test
    fun choosingOneGestureLeavesTheOtherAlone() {
        section(GestureSettings(scribble = GestureAction.REMOVE, doubleTap = GestureAction.SELECT))

        compose.onNode(option(DOUBLE_TAP_CHOICES_TAG, "Remove")).performClick()
        assertEquals(GestureAction.REMOVE, current.scribble, "the scribble choice was reset")
        assertEquals(GestureAction.REMOVE, current.doubleTap)

        compose.onNode(option(SCRIBBLE_CHOICES_TAG, "Off")).performClick()
        assertEquals(GestureAction.OFF, current.scribble)
        assertEquals(GestureAction.REMOVE, current.doubleTap, "the double-tap choice was reset")
    }

    @Test
    fun theCurrentChoiceIsShownSelected() {
        section(GestureSettings(scribble = GestureAction.REMOVE, doubleTap = GestureAction.REMOVE))

        compose.onNode(option(SCRIBBLE_CHOICES_TAG, "Erase")).assertIsSelected()
        compose.onNode(option(DOUBLE_TAP_CHOICES_TAG, "Remove")).assertIsSelected()
    }

    @Test
    fun theSectionSaysWhatTheGesturesCost() {
        section()

        // The caveats are part of the setting, not fine print: the choice is meant to be informed.
        compose.onNodeWithText("looks the same as scribbling it out", substring = true)
            .assertExists()
        compose.onNodeWithText("a full stop, an ellipsis", substring = true).assertExists()
    }

    // ------------------------------------------------------------------ the distance slider

    private fun setDistance(millimetres: Float) {
        val slider = compose.onNodeWithTag(DOUBLE_TAP_DISTANCE_TAG)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(millimetres) }
    }

    @Test
    fun theDistanceStartsAtThreeMillimetres() {
        section()

        compose.onNodeWithText("3.0 mm", substring = true).assertExists()
    }

    @Test
    fun theSliderSetsTheDistanceAndLeavesTheChoicesAlone() {
        section(
            GestureSettings(scribble = GestureAction.REMOVE, doubleTap = GestureAction.TOGGLE_ERASER),
        )

        setDistance(9f)

        assertEquals(9f, current.doubleTapSlopMm)
        assertEquals(GestureAction.TOGGLE_ERASER, current.doubleTap, "the choice was reset")
        assertEquals(GestureAction.REMOVE, current.scribble, "the scribble choice was reset")
        compose.onNodeWithText("9.0 mm", substring = true).assertExists()
    }

    /** Half a millimetre is finer than a hand can tell apart, and coarse enough to land on. */
    @Test
    fun theDistanceSnapsToHalfAMillimetre() {
        section(GestureSettings(doubleTap = GestureAction.SELECT))

        setDistance(7.3f)

        assertEquals(7.5f, current.doubleTapSlopMm)
    }

    @Test
    fun theSliderReachesTheWidestAllowed() {
        section(GestureSettings(doubleTap = GestureAction.SELECT))

        setDistance(15f)

        assertEquals(GestureSettings.MAX_SLOP_MM, current.doubleTapSlopMm)
    }

    /** It governs nothing while double-tap is off, so it cannot be moved - but it is there. */
    @Test
    fun theSliderIsDisabledWhileDoubleTapIsOff() {
        section(GestureSettings(doubleTap = GestureAction.OFF))

        compose.onNodeWithTag(DOUBLE_TAP_DISTANCE_TAG).assertIsNotEnabled()
    }

    @Test
    fun theSliderIsEnabledOnceDoubleTapIsChosen() {
        section(GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER))

        compose.onNodeWithTag(DOUBLE_TAP_DISTANCE_TAG).assertIsEnabled()
    }

    // ------------------------------------------------------------------ the time slider

    private fun setTime(millis: Float) {
        val slider = compose.onNodeWithTag(DOUBLE_TAP_TIME_TAG)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(millis) }
    }

    @Test
    fun theTimeStartsAtThreeHundredAndFiftyMilliseconds() {
        section()

        compose.onNodeWithText("350 ms", substring = true).assertExists()
    }

    @Test
    fun theTimeSliderSetsTheTimeAndLeavesTheRestAlone() {
        section(
            GestureSettings(
                scribble = GestureAction.REMOVE,
                doubleTap = GestureAction.TOGGLE_ERASER,
                doubleTapSlopMm = 8f,
            ),
        )

        setTime(600f)

        assertEquals(600, current.doubleTapWindowMillis)
        assertEquals(8f, current.doubleTapSlopMm, "the distance was reset")
        assertEquals(GestureAction.TOGGLE_ERASER, current.doubleTap, "the choice was reset")
        assertEquals(GestureAction.REMOVE, current.scribble, "the scribble choice was reset")
        compose.onNodeWithText("600 ms", substring = true).assertExists()
    }

    @Test
    fun theDistanceSliderLeavesTheTimeAlone() {
        section(GestureSettings(doubleTap = GestureAction.SELECT, doubleTapWindowMillis = 550))

        setDistance(9f)

        assertEquals(550, current.doubleTapWindowMillis, "the time was reset by the distance")
    }

    /** Fifty milliseconds is finer than a person can tell apart by feel. */
    @Test
    fun theTimeSnapsToFiftyMilliseconds() {
        section(GestureSettings(doubleTap = GestureAction.SELECT))

        setTime(432f)

        assertEquals(450, current.doubleTapWindowMillis)
    }

    @Test
    fun theTimeSliderReachesBothEnds() {
        section(GestureSettings(doubleTap = GestureAction.SELECT))

        setTime(800f)
        assertEquals(GestureSettings.MAX_WINDOW_MILLIS, current.doubleTapWindowMillis)

        setTime(150f)
        assertEquals(GestureSettings.MIN_WINDOW_MILLIS, current.doubleTapWindowMillis)
    }

    @Test
    fun theTimeSliderIsDisabledWhileDoubleTapIsOff() {
        section(GestureSettings(doubleTap = GestureAction.OFF))

        compose.onNodeWithTag(DOUBLE_TAP_TIME_TAG).assertIsNotEnabled()
    }

    @Test
    fun theTimeSliderIsEnabledOnceDoubleTapIsChosen() {
        section(GestureSettings(doubleTap = GestureAction.REMOVE))

        compose.onNodeWithTag(DOUBLE_TAP_TIME_TAG).assertIsEnabled()
    }
}

