package com.example.noteapp.ui.note.ink

import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import com.example.noteapp.MainActivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Samsung sends while the S Pen's button is held, made into what everybody else understands. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class SPenEventsTest {

    private fun pen(action: Int, buttons: Int, vararg path: Pair<Float, Float>, startedAt: Long = 100L): MotionEvent {
        val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 3; toolType = MotionEvent.TOOL_TYPE_STYLUS })
        fun at(p: Pair<Float, Float>) = arrayOf(
            MotionEvent.PointerCoords().apply { x = p.first; y = p.second; pressure = 0.4f; setAxisValue(MotionEvent.AXIS_TILT, 0.3f) },
        )
        val event = MotionEvent.obtain(
            100L, startedAt, action, 1, properties, at(path.first()), 0, buttons, 1f, 1f, 7, 0,
            InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        path.drop(1).forEachIndexed { i, p -> event.addBatch(startedAt + (i + 1) * 4L, at(p), 0) }
        return event
    }

    @Test
    fun eachSamsungActionBecomesTheOrdinaryOneWithTheButtonHeld() {
        val expected = mapOf(
            211 to MotionEvent.ACTION_DOWN, 212 to MotionEvent.ACTION_UP,
            213 to MotionEvent.ACTION_MOVE, 214 to MotionEvent.ACTION_CANCEL,
        )
        for ((samsung, ordinary) in expected) for (buttons in listOf(0, MotionEvent.BUTTON_STYLUS_PRIMARY)) {
            val event = assertNotNull(SPenEvents.standard(pen(samsung, buttons, 10f to 20f)))
            assertEquals(ordinary, event.actionMasked, "$samsung")
            assertTrue(PointerMapping.isStylusButtonDown(event), "$samsung lost the button")
            assertEquals(MotionEvent.TOOL_TYPE_STYLUS, event.getToolType(0))
            assertEquals(3, event.getPointerId(0))
        }
    }

    @Test
    fun ordinaryEventsAreLeftAlone() {
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_HOVER_MOVE)) {
            assertNull(SPenEvents.standard(pen(action, MotionEvent.BUTTON_STYLUS_PRIMARY, 1f to 1f)))
        }
    }

    @Test
    fun thePointsBundledWithAMoveAreKept() {
        for (buttons in listOf(0, MotionEvent.BUTTON_STYLUS_PRIMARY)) {
            val event = assertNotNull(SPenEvents.standard(pen(213, buttons, 1f to 2f, 3f to 4f, 5f to 6f)))
            assertEquals(2, event.historySize)
            assertEquals(listOf(1f, 3f, 5f), listOf(event.getHistoricalX(0, 0), event.getHistoricalX(0, 1), event.x))
            assertEquals(listOf(100L, 104L, 108L), listOf(event.getHistoricalEventTime(0), event.getHistoricalEventTime(1), event.eventTime))
            assertEquals(0.4f, event.getHistoricalPressure(0, 0), 0.001f)
            assertEquals(0.3f, event.getAxisValue(MotionEvent.AXIS_TILT), 0.001f)
        }
    }

    /** All the way: from the window, through Compose, to where the canvas listens. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun theCanvasIsGivenATouchMadeWithTheButtonHeldWhicheverWayItArrives() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val seen = mutableListOf<Pair<Int, Boolean>>()
        activity.setContent {
            Box(Modifier.fillMaxSize().pointerInteropFilter { event ->
                seen += event.actionMasked to PointerMapping.isStylusButtonDown(event)
                true
            })
        }
        shadowOf(Looper.getMainLooper()).idle()
        val ways = listOf<(MotionEvent) -> Boolean>(activity::dispatchTouchEvent, activity::dispatchGenericMotionEvent)
        for ((round, send) in ways.withIndex()) {
            seen.clear()
            val at = 100L + round * 1_000L
            send(pen(211, MotionEvent.BUTTON_STYLUS_PRIMARY, 50f to 50f, startedAt = at))
            send(pen(213, MotionEvent.BUTTON_STYLUS_PRIMARY, 60f to 60f, startedAt = at + 10))
            send(pen(212, MotionEvent.BUTTON_STYLUS_PRIMARY, 60f to 60f, startedAt = at + 20))
            assertEquals(
                listOf(MotionEvent.ACTION_DOWN to true, MotionEvent.ACTION_MOVE to true, MotionEvent.ACTION_UP to true), seen,
                "way $round",
            )
        }
    }
}
