package com.example.noteapp.ui.note.ink

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An Apple Pencil's numbers, as Android gives those of an S Pen. */
class PencilNumbersTest {
    private fun same(expected: Double, actual: Float) = assertEquals(expected.toFloat(), actual, 1e-5f)

    @Test
    fun anOrdinaryTouchIsAnOrdinaryTouch() {
        same(0.0, pressureOf(0.0, 4.17)); same(1.0, pressureOf(4.17, 4.17)); same(1.0, pressureOf(9.0, 4.17))
        assertTrue(pressureOf(1.0, 4.17) in 0.38f..0.48f, "${pressureOf(1.0, 4.17)}")
        same(1.0, pressureOf(0.0, 0.0))
        assertTrue(pressureOf(1.0, 4.17) < pressureOf(1.1, 4.17))
    }

    @Test
    fun aPenHeldUprightHasNoTilt() {
        same(0.0, tiltOf(PI / 2)); same(PI / 2, tiltOf(0.0)); same(PI / 4, tiltOf(PI / 4))
    }

    @Test
    fun theTipPointsAwayFromTheHand() {
        // The other end to the right (0 for Apple): the tip points left, which is -90 degrees for Android.
        same(-PI / 2, orientationOf(0.0))
        // The other end towards the person, as most people hold it: the tip points up.
        same(0.0, orientationOf(PI / 2))
        same(PI / 2, orientationOf(PI)); same(PI, orientationOf(3 * PI / 2))
        same(-PI / 2, orientationOf(2 * PI))
    }
}
