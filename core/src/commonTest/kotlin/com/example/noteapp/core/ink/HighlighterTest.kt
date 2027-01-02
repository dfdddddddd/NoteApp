package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.tools.PointerIntent
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The two settings a highlighter has of its own: always straight, and as thick as the text is high. */
class HighlighterTest {

    private class Fixture {
        val clock = FakeClock()
        val note = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock, random = Random(13)).create(NoteId("note000000000001"), ACTOR_A, "Ink")
        val cache = PageInkCache(note)
        val session = InkSession(InkCommitter(note, cache), cache, clock)
        val page: ObjectId get() = note.state.pages().single()

        fun down(brush: BrushSpec, x: Float, y: Float) = session.begin(page, PointerIntent.Draw(brush), InkSample(x, y, timeMillis = 1))

        /** From one place to another with a hand that shakes. */
        fun sweep(brush: BrushSpec, x0: Float, y0: Float, x1: Float, y1: Float) {
            down(brush, x0, y0)
            for (i in 1..40) {
                val t = i / 40f
                session.extend(InkSample(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t + if (i == 40) 0f else 4f * sin(i * 0.7f), timeMillis = 1L + i * 8))
            }
        }

        fun lift(): LoadedStroke = cache.get(page, assertNotNull(session.end()))!!
    }

    private val marker = BrushSpec.of(PenKind.HIGHLIGHTER)
    private val straight = marker.copy(straight = true)
    private val fitting = marker.copy(fitsText = true)

    @Test
    fun aStraightHighlighterRunsStraightInEveryDirection() {
        for ((x1, y1) in listOf(300f to 100f, 250f to 260f, 100f to 300f, 20f to 30f)) {
            val f = Fixture()
            f.sweep(straight, 100f, 100f, x1, y1)
            val live = f.session.liveStroke!!
            val stroke = f.lift().points
            assertEquals(2, stroke.size, "to $x1, $y1")
            assertEquals(listOf(100f, 100f, x1, y1), listOf(stroke.x[0], stroke.y[0], stroke.x[1], stroke.y[1]))
            assertEquals(stroke.x.toList() + stroke.y.toList(), live.x.toList() + live.y.toList(), "what was seen is what is kept")
        }
    }

    @Test
    fun aLineThatIsNearlyLevelIsMadeLevel() {
        val f = Fixture()
        f.sweep(straight, 100f, 100f, 300f, 105f)
        val stroke = f.lift().points
        assertEquals(stroke.y[0], stroke.y[1])
    }

    @Test
    fun theWholeStrokeIsDrawnAnewWhileItIsHeldStraight() {
        val f = Fixture()
        f.sweep(straight, 100f, 100f, 300f, 160f)
        assertTrue(f.session.liveStrokeIsRedrawn)
    }

    @Test
    fun withoutTheSettingItGoesWhereTheHandGoes() {
        val f = Fixture()
        f.sweep(marker, 100f, 100f, 300f, 160f)
        assertFalse(f.session.liveStrokeIsRedrawn)
        assertTrue(f.lift().points.size > 10)
    }

    @Test
    fun theSettingsAreOfTheHighlighterAlone() {
        val f = Fixture()
        f.session.textLineUnder = { _, _, _, _, _ -> TextLine(0f, 0f, 0f, 30f) }
        f.sweep(BrushSpec.DEFAULT_BALLPOINT.copy(straight = true, fitsText = true), 100f, 100f, 300f, 160f)
        val stroke = f.lift()
        assertTrue(stroke.points.size > 10)
        assertEquals(BrushSpec.DEFAULT_BALLPOINT, stroke.storedBrush)
    }

    @Test
    fun aTapStaysADot() {
        val f = Fixture()
        f.down(straight, 100f, 100f)
        assertEquals(1, f.lift().points.size)
    }

    @Test
    fun itIsAsThickAsTheTextAndLiesOverItsMiddle() {
        val f = Fixture()
        f.session.textLineUnder = { _, _, _, _, _ -> TextLine(0f, 90f, 0f, 24f) }
        f.sweep(straight.copy(fitsText = true), 100f, 100f, 300f, 104f)
        val stroke = f.lift()
        assertEquals(24f, stroke.storedBrush.sizePoints)
        assertEquals(listOf(90f, 90f), stroke.points.y.toList())
        assertEquals(listOf(100f, 300f), stroke.points.x.toList())
    }

    @Test
    fun aStraightOneFollowsTextThatIsAskew() {
        val f = Fixture()
        f.session.textLineUnder = { _, _, _, _, _ -> TextLine(0f, 0f, 0.1f, 20f) }
        f.sweep(straight.copy(fitsText = true), 100f, 12f, 300f, 28f)
        val stroke = f.lift().points
        assertEquals(0.1f, kotlin.math.atan2(stroke.y[1] - stroke.y[0], stroke.x[1] - stroke.x[0]), 0.001f)
    }

    @Test
    fun aFreehandOneKeepsItsShapeAndIsMovedOverTheText() {
        val f = Fixture()
        f.session.textLineUnder = { _, _, _, _, _ -> TextLine(0f, 90f, 0f, 24f) }
        f.sweep(fitting, 100f, 100f, 300f, 100f)
        assertTrue(f.session.liveStrokeIsRedrawn)
        val stroke = f.lift()
        assertEquals(24f, stroke.storedBrush.sizePoints)
        assertEquals(90f, stroke.points.y.average().toFloat(), 0.01f)
        assertTrue(stroke.points.y.max() - stroke.points.y.min() > 4f)
    }

    @Test
    fun whereThereIsNoTextItIsAsThickAsItWasSet() {
        val f = Fixture()
        f.sweep(fitting, 100f, 100f, 300f, 100f)
        assertEquals(marker, f.lift().storedBrush)
    }

    @Test
    fun theNoteDoesNotKeepHowItWasDrawn() {
        val f = Fixture()
        f.sweep(straight.copy(fitsText = true), 100f, 100f, 300f, 160f)
        assertEquals(marker, f.lift().storedBrush)
    }
}
