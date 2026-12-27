package com.example.noteapp.recognition

import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.core.recognition.StrokeGrouper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What is handed to Google's recogniser, built with its real classes.
 *
 * The reading itself needs a device and a downloaded model. Everything before it does not - and
 * that is where it went wrong: the library throws for a context without a pre-context, each throw
 * was counted as writing nobody could read, and handwriting was never recognised at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class MlKitRequestTest {
    private val group = StrokeGrouper.group(
        listOf(
            InkStroke("h", floatArrayOf(100f, 100f), floatArrayOf(200f, 220f), longArrayOf(0, 40)),
            InkStroke("i", floatArrayOf(110f, 110f), floatArrayOf(208f, 220f), longArrayOf(0, 30)),
        ),
    ).single()

    @Test
    fun theLibraryAcceptsTheContextAndIsToldTheHeightOfOneLine() {
        val context = MlKitRecognizer().contextOf(group)
        assertEquals("", context.preContext)
        assertEquals(20f, context.writingArea!!.height)
        assertEquals(10f, context.writingArea!!.width)
    }

    @Test
    fun theInkStartsAtItsOwnCornerAndTimeRunsOn() {
        val strokes = MlKitRecognizer().inkOf(group).strokes
        assertEquals(2, strokes.size)
        assertEquals(0f, strokes[0].points[0].x)
        assertEquals(0f, strokes[0].points[0].y)
        val times = strokes.flatMap { s -> s.points.map { it.timestamp!! } }
        assertTrue(times.zipWithNext().all { (a, b) -> b > a }, "$times")
    }
}
