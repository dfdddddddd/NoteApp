package com.example.noteapp.ui.performance

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.ui.note.canvas.TestClock
import com.example.noteapp.ui.theme.NoteAppTheme
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PerformanceTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theTimesSayWhatIsUsualWhatIsSlowAndHowManyCameTooLate() {
        val times = assertNotNull(FrameTimes.of((1L..101).map { Frame(it * 1_000_000, at = it * 10_000_000, app = 2_000_000, drawing = 3_000_000, chip = 4_000_000) }.shuffled(), frameNanos = 81_000_000))
        assertEquals(101, times.frames)
        assertEquals(51f, times.typical); assertEquals(96f, times.slow); assertEquals(101f, times.longest)
        assertEquals(20 / 101f, times.lateShare)
        assertEquals(100f, times.rate)
        assertEquals(listOf(2f, 3f, 4f), listOf(times.app, times.drawing, times.chip))
        assertNull(FrameTimes.of(emptyList(), 1))
        // Where the system says how long a frame may take, that counts and not the display's rate.
        assertEquals(0.5f, FrameTimes.of(listOf(Frame(20, allowed = 25), Frame(30, allowed = 25)), frameNanos = 16)!!.lateShare)
        assertEquals(Durations(2f, 9f), Durations.of(listOf(9_000_000, 1_000_000, 2_000_000)))
    }

    @Test
    fun aFrameThatIsReportedTwiceCountsOnce() {
        val frames = (1L..101).map { Frame(it * 1_000_000, at = it * 10_000_000, app = 2_000_000) }
        val once = assertNotNull(FrameTimes.of(frames, frameNanos = 81_000_000))
        assertEquals(once, FrameTimes.of(frames.flatMap { listOf(it, it) }, frameNanos = 81_000_000))
        // Where the two differ it is the longer one that says when the picture was there.
        assertEquals(once, FrameTimes.of(frames + frames.map { it.copy(total = it.total / 2, app = 0) }, frameNanos = 81_000_000))
        assertEquals(once, FrameTimes.of(frames.map { it.copy(total = it.total / 2, app = 0) } + frames, frameNanos = 81_000_000))
    }

    @Test
    fun framesThatDoNotSayWhenTheyBeganAreAllCounted() {
        assertEquals(3, FrameTimes.of(List(3) { Frame(5_000_000) }, frameNanos = 16_000_000)!!.frames)
    }

    @Test
    fun whatIsLookedAtIsTheInk() {
        val ink = RectPt(-100f, 50f, 2_400f, 3_400f)
        for (step in PerformanceStep.entries) for (at in 0..20) {
            val seen = step.viewportAt(at / 20f, ink, 2_560f, 1_600f).visiblePageRect(2_560f, 1_600f)
            assertTrue(seen.intersects(ink), "$step at $at looks at nothing")
        }
        fun all(step: PerformanceStep, at: Float) = step.viewportAt(at, ink, 2_560f, 1_600f).visiblePageRect(2_560f, 1_600f).let {
            it.left <= ink.left && it.top <= ink.top && it.right >= ink.right && it.bottom >= ink.bottom
        }
        assertTrue(all(PerformanceStep.WRITE, 0.3f) && all(PerformanceStep.ZOOM, 0f) && all(PerformanceStep.ZOOM, 0.5f))
        assertFalse(all(PerformanceStep.ZOOM, 0.25f) || all(PerformanceStep.READ, 0f))
    }

    @Test
    fun theNoteHasAsManyStrokesAsItSaysAndCanBeStopped() {
        val directory = Files.createTempDirectory("huge").toFile()
        try {
            val told = mutableListOf<Float>()
            val note = HugeNote.make(directory, TestClock(), strokes = 600) { told += it }
            val page = note.state.pages().single()
            assertEquals(600, note.state.strokesOn(page).size)
            assertEquals(600, PageInkCache(note).strokesInDrawOrder(page).size)
            assertEquals(1f, told.last())
            assertFailsWith<IllegalStateException> { HugeNote.make(directory, TestClock(), strokes = 600) { error("stop") } }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun theTestRunsByItselfAndLeavesNothingBehind() {
        var shared: String? = null
        val library = Files.createTempDirectory("library").toFile()
        compose.setContent {
            // The rule runs an effect on whichever thread it was woken from, and only one may touch the views.
            val files = kotlinx.coroutines.Dispatchers.Unconfined
            NoteAppTheme { PerformanceScreen(TestClock(), onBack = {}, onShare = { shared = it }, strokes = 400, ordinary = 200, pace = 0.1f, library = library, files = files) }
        }
        val directory = File(compose.activity.cacheDir, "performance")
        compose.onNodeWithTag(PERFORMANCE_START_TAG).performClick()
        compose.waitUntil(40_000) { compose.onAllNodesWithText("Share…").fetchSemanticsNodes().isNotEmpty() }
        assertFalse(directory.exists())
        compose.onNodeWithTag(PERFORMANCE_REPORT_TAG).assertTextContains("Zooming in and out", substring = true)
        compose.onNodeWithTag(PERFORMANCE_REPORT_TAG).assertTextContains("lifting the pen: ", substring = true)
        compose.onNodeWithTag(PERFORMANCE_REPORT_TAG).assertTextContains("where your notes are", substring = true)
        assertEquals(emptyList(), library.list()!!.toList())
        library.delete()
        compose.onNodeWithText("Share…").performClick()
        val text = assertNotNull(shared)
        assertTrue(text.contains("200 strokes on dotted paper") && text.contains("400 strokes"))
        // Each of the four things once in the ordinary note, and in the huge one both ways.
        assertEquals(8, Regex("usual\\)").findAll(text).count(), text)
        assertEquals(4, Regex("Every stroke drawn").findAll(text).count())
    }

    @Test
    fun thePenWritesOneLineAfterTheOther() {
        val sent = mutableListOf<Int>()
        val view = object : android.view.View(compose.activity) {
            override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
                assertEquals(android.view.MotionEvent.TOOL_TYPE_STYLUS, event.getToolType(0))
                sent += event.actionMasked
                return true
            }
        }
        val pen = PerformancePen(view, 1_000f, 800f, pace = 1f)
        pen.at(0f); pen.at(0.3f)
        assertEquals(0, pen.lifting.size)
        pen.at(0.5f); pen.at(0.55f)
        assertEquals(listOf(0, 2, 1), sent, "between two lines it is off the paper")
        sent.clear(); pen.lifting.clear()
        for (i in 0..100) pen.at(0.6f + i * 0.016f)
        pen.lift()
        assertEquals(3, sent.count { it == android.view.MotionEvent.ACTION_DOWN })
        assertEquals(3, sent.count { it == android.view.MotionEvent.ACTION_UP })
        assertEquals(3, pen.lifting.size)
        assertEquals(listOf(0, 2), sent.take(2)); assertEquals(1, sent.last())
    }
}
