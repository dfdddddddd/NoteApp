package com.example.noteapp.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a stored gesture choice means, including ones an earlier version could write. */
class GestureSettingsTest {

    @Test
    fun aScribbleIsEraseOrNothing() {
        assertEquals(GestureAction.REMOVE, GestureSettings(scribble = GestureAction.REMOVE).effectiveScribble)
        assertEquals(GestureAction.OFF, GestureSettings(scribble = GestureAction.OFF).effectiveScribble)
    }

    /**
     * A file written when scribble could *select* must not turn into erasing.
     *
     * Off is the one reading of an unknown choice that cannot delete anything the user did not ask
     * to delete.
     */
    @Test
    fun aStoredSelectForScribbleReadsAsOff() {
        val old = GestureSettings(scribble = GestureAction.SELECT)

        assertEquals(GestureAction.OFF, old.effectiveScribble)
        assertFalse(old.isAnyOn)
    }

    /** Eraser toggling has no meaning for a scribble, and must not become an erase. */
    @Test
    fun aToggleEraserChoiceForScribbleReadsAsOff() {
        assertEquals(
            GestureAction.OFF,
            GestureSettings(scribble = GestureAction.TOGGLE_ERASER).effectiveScribble,
        )
    }

    @Test
    fun doubleTapKeepsEveryChoice() {
        for (action in GestureAction.entries) {
            assertEquals(action, GestureSettings(doubleTap = action).doubleTap)
        }
        assertTrue(GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER).isAnyOn)
    }

    @Test
    fun millimetresBecomePoints() {
        // 25.4 mm is an inch, which is 72 points.
        assertEquals(72f, GestureSettings.POINTS_PER_MM * 25.4f, absoluteTolerance = 0.01f)
        assertEquals(8.5f, GestureSettings().doubleTapSlopPoints, absoluteTolerance = 0.1f)
    }

    /** The old fixed value was 8 points; the default distance is meant to be that, not a surprise. */
    @Test
    fun theDefaultMatchesWhatItWasBeforeItWasASetting() {
        assertEquals(8f, GestureSettings().doubleTapSlopPoints, absoluteTolerance = 1f)
    }

    @Test
    fun aDistanceOutsideTheSliderIsHeldToIt() {
        assertEquals(
            GestureSettings.MIN_SLOP_MM * GestureSettings.POINTS_PER_MM,
            GestureSettings(doubleTapSlopMm = 0f).doubleTapSlopPoints,
        )
        assertEquals(
            GestureSettings.MAX_SLOP_MM * GestureSettings.POINTS_PER_MM,
            GestureSettings(doubleTapSlopMm = 500f).doubleTapSlopPoints,
        )
    }

    // ------------------------------------------------------------------ the time between taps

    /** It was 350 ms before it was a setting, and nothing should move for anyone who leaves it. */
    @Test
    fun theTimeBetweenTapsDefaultsToWhatItWas() {
        assertEquals(350, GestureSettings().doubleTapWindowMillis)
        assertEquals(350L, GestureSettings().doubleTapWindow)
    }

    @Test
    fun aTimeOutsideTheSliderIsHeldToIt() {
        assertEquals(
            GestureSettings.MIN_WINDOW_MILLIS.toLong(),
            GestureSettings(doubleTapWindowMillis = 0).doubleTapWindow,
        )
        assertEquals(
            GestureSettings.MAX_WINDOW_MILLIS.toLong(),
            GestureSettings(doubleTapWindowMillis = 60_000).doubleTapWindow,
        )
    }

    /** A negative or absurd stored value must not turn the gesture into one that never matches. */
    @Test
    fun aNegativeStoredTimeIsHeldToTheMinimumNotTreatedAsNever() {
        assertEquals(
            GestureSettings.MIN_WINDOW_MILLIS.toLong(),
            GestureSettings(doubleTapWindowMillis = -5).doubleTapWindow,
        )
    }
}

