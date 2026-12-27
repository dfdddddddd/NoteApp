package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.PointerIntent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The gesture state machine. Two properties matter most, and they are in tension: one gesture must
 * become exactly one undo step, *and* the user must see the result while the gesture is still in
 * flight. These tests hold both.
 */
class InkSessionTest {

    private class Fixture {
        val clock = FakeClock()
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock, random = Random(13))
        val note: NoteStore.OpenNote = store.create(NoteId("note000000000001"), ACTOR_A, "Ink")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val session = InkSession(committer, cache, clock)
        val page: ObjectId get() = note.state.pages().single()

        fun pen(kind: PenKind = PenKind.BALLPOINT) =
            PointerIntent.Draw(BrushSpec.of(kind))

        fun eraser(mode: EraserMode, highlighterOnly: Boolean = false) =
            PointerIntent.Erase(
                EraserSettings(mode = mode, sizePoints = 20f, highlighterOnly = highlighterOnly),
            )

        fun line(y: Float = 0f, brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT): ObjectId {
            val count = 51
            val points = StrokePoints(
                x = FloatArray(count) { it * 2f },
                y = FloatArray(count) { y },
                pressure = FloatArray(count) { 0.5f },
                timeOffsetsMillis = IntArray(count) { it * 8 },
            )
            return committer.commitStroke(page, points, brush)!!
        }

        fun sample(x: Float, y: Float, time: Long = 0L) =
            InkSample(x = x, y = y, pressure = 0.6f, timeMillis = time)
    }

    // ----------------------------------------------------------------- drawing

    @Test
    fun drawingAccumulatesAndThenCommits() {
        val fixture = Fixture()
        assertTrue(fixture.session.begin(fixture.page, fixture.pen(), fixture.sample(0f, 0f, 100)))
        assertTrue(fixture.session.isActive)

        fixture.session.extend(
            (1..20).map { fixture.sample(it * 3f, it * 2f, 100L + it * 8) },
        )
        val live = fixture.session.liveStroke
        assertNotNull(live, "the stroke should be visible while it is being drawn")
        assertTrue(live.size > 1)
        assertEquals(PenKind.BALLPOINT, fixture.session.liveBrush?.pen)

        val strokeId = fixture.session.end(fixture.sample(70f, 45f, 300))
        assertNotNull(strokeId)
        assertFalse(fixture.session.isActive)
        assertNull(fixture.session.liveStroke)
        assertEquals(listOf(strokeId), fixture.note.state.strokesOn(fixture.page))
    }

    @Test
    fun oneStrokeIsOneUndoStep() {
        val fixture = Fixture()
        fixture.session.begin(fixture.page, fixture.pen(), fixture.sample(0f, 0f))
        fixture.session.extend((1..30).map { fixture.sample(it * 2f, 0f, it * 8L) })
        fixture.session.end(fixture.sample(60f, 0f, 250))

        assertTrue(fixture.note.document.undo())
        assertEquals(emptyList(), fixture.note.state.strokesOn(fixture.page))
    }

    @Test
    fun cancellingDiscardsTheStroke() {
        val fixture = Fixture()
        // Creating the note is itself a committed transaction, so the undo stack is not empty to
        // begin with; what matters is that cancelling adds nothing to it.
        val undoDepthBefore = fixture.note.document.undoManager.undoDepth

        fixture.session.begin(fixture.page, fixture.pen(), fixture.sample(0f, 0f))
        fixture.session.extend((1..10).map { fixture.sample(it * 2f, 0f) })

        fixture.session.cancel()

        assertFalse(fixture.session.isActive)
        assertEquals(emptyList(), fixture.note.state.strokesOn(fixture.page))
        assertEquals(
            undoDepthBefore,
            fixture.note.document.undoManager.undoDepth,
            "a cancelled gesture must not become an undo step",
        )
    }

    @Test
    fun aTapBecomesADot() {
        val fixture = Fixture()
        fixture.session.begin(fixture.page, fixture.pen(), fixture.sample(10f, 10f))
        val strokeId = fixture.session.end(fixture.sample(10f, 10f))
        assertNotNull(strokeId, "a deliberate dot is a stroke")
    }

    @Test
    fun panAndIgnoreAreNotThisSessionsBusiness() {
        val fixture = Fixture()
        assertFalse(
            fixture.session.begin(fixture.page, PointerIntent.Pan, fixture.sample(0f, 0f)),
        )
        assertFalse(
            fixture.session.begin(fixture.page, PointerIntent.Ignore, fixture.sample(0f, 0f)),
        )
        assertFalse(fixture.session.isActive)
    }

    @Test
    fun beginningAGestureAbandonsAnyGestureStillOpen() {
        val fixture = Fixture()
        fixture.session.begin(fixture.page, fixture.pen(), fixture.sample(0f, 0f))
        fixture.session.extend((1..5).map { fixture.sample(it * 2f, 0f) })

        fixture.session.begin(fixture.page, fixture.pen(), fixture.sample(100f, 100f))
        fixture.session.end(fixture.sample(110f, 100f))

        assertEquals(
            1,
            fixture.note.state.strokesOn(fixture.page).size,
            "the abandoned gesture must not also have committed",
        )
    }

    // ----------------------------------------------------------------- whole-stroke erasing

    @Test
    fun wholeStrokeErasingHidesStrokesImmediatelyAndCommitsOnce() {
        val fixture = Fixture()
        val first = fixture.line(y = 0f)
        val second = fixture.line(y = 6f)
        fixture.line(y = 400f)

        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.WHOLE_STROKE),
            fixture.sample(20f, 2f),
        )
        fixture.session.extend((1..10).map { fixture.sample(20f + it * 4f, 2f) })

        // Visible straight away, before anything is committed.
        assertTrue(fixture.session.isPendingErased(first))
        assertTrue(fixture.session.isPendingErased(second))
        assertEquals(3, fixture.note.state.strokesOn(fixture.page).size, "nothing committed yet")

        fixture.session.end()

        assertEquals(1, fixture.note.state.strokesOn(fixture.page).size)
        assertTrue(fixture.note.document.undo(), "the sweep should be one undo step")
        assertEquals(3, fixture.note.state.strokesOn(fixture.page).size)
    }

    @Test
    fun anEraserThatTouchesNothingCommitsNothing() {
        val fixture = Fixture()
        fixture.line()
        val hashBefore = fixture.note.state.contentHash()

        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.WHOLE_STROKE),
            fixture.sample(500f, 500f),
        )
        fixture.session.extend((1..5).map { fixture.sample(500f + it * 4f, 500f) })
        fixture.session.end()

        assertEquals(hashBefore, fixture.note.state.contentHash())
    }

    // ----------------------------------------------------------------- partial erasing

    @Test
    fun partialErasingPreviewsTheFragmentsBeforeCommitting() {
        val fixture = Fixture()
        val stroke = fixture.line()

        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.PARTIAL),
            fixture.sample(50f, 0f),
        )

        val preview = fixture.session.previewOf(stroke)
        assertNotNull(preview, "the user should see the cut before releasing")
        assertEquals(2, preview.size)
        assertEquals(
            listOf(stroke),
            fixture.note.state.strokesOn(fixture.page),
            "nothing should be committed until the gesture ends",
        )

        fixture.session.end()

        val after = fixture.note.state.strokesOn(fixture.page)
        assertEquals(2, after.size)
        assertFalse(stroke in after)
    }

    @Test
    fun partialErasingIsOneUndoStepHoweverLongTheSweep() {
        val fixture = Fixture()
        repeat(4) { index -> fixture.line(y = index * 8f) }

        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.PARTIAL),
            fixture.sample(50f, 12f),
        )
        fixture.session.extend((1..40).map { fixture.sample(50f + it * 0.5f, 12f) })
        fixture.session.end()

        val afterErase = fixture.note.state.strokesOn(fixture.page).size
        assertTrue(afterErase > 4, "the strokes should have been cut into fragments")

        assertTrue(fixture.note.document.undo())
        assertEquals(4, fixture.note.state.strokesOn(fixture.page).size)
    }

    @Test
    fun theEraserOutlineIsAvailableWhileErasing() {
        val fixture = Fixture()
        fixture.line()
        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.PARTIAL),
            fixture.sample(30f, 0f),
        )
        val outline = fixture.session.liveEraser
        assertNotNull(outline, "the eraser needs a cursor the user can aim with")
        assertEquals(10f, outline.radiusPoints, absoluteTolerance = 0.01f)
    }

    @Test
    fun highlighterOnlyErasingSparesTheInk() {
        val fixture = Fixture()
        val ink = fixture.line(y = 0f, brush = BrushSpec.of(PenKind.BALLPOINT))
        val highlight = fixture.line(y = 1f, brush = BrushSpec.of(PenKind.HIGHLIGHTER))

        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.WHOLE_STROKE, highlighterOnly = true),
            fixture.sample(50f, 0f),
        )
        fixture.session.extend((1..6).map { fixture.sample(50f + it * 3f, 0f) })

        assertTrue(fixture.session.isPendingErased(highlight))
        assertFalse(
            fixture.session.isPendingErased(ink),
            "the writing underneath must not be touched",
        )

        fixture.session.end()
        assertEquals(listOf(ink), fixture.note.state.strokesOn(fixture.page))
    }

    @Test
    fun cancellingAnEraseLeavesEverythingAlone() {
        val fixture = Fixture()
        val stroke = fixture.line()

        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.PARTIAL),
            fixture.sample(50f, 0f),
        )
        fixture.session.cancel()

        assertEquals(listOf(stroke), fixture.note.state.strokesOn(fixture.page))
        assertNull(fixture.session.previewOf(stroke))
    }

    @Test
    fun erasingUsesTheBrushOfTheStrokeNotTheActiveOne() {
        val fixture = Fixture()
        val wide = fixture.line(brush = BrushSpec.of(PenKind.MARKER).copy(sizePoints = 20f))

        // 14 pt clear of the centre line: inside the marker's own half-width plus the eraser, and
        // outside what a thin pen would have been.
        fixture.session.begin(
            fixture.page,
            fixture.eraser(EraserMode.WHOLE_STROKE),
            fixture.sample(50f, 18f),
        )
        assertTrue(
            fixture.session.isPendingErased(wide),
            "a thick stroke should be caught from further away",
        )
    }

    // ----------------------------------------------------------------- circling to erase

    private fun Fixture.circle(vararg points: Pair<Float, Float>, highlighterOnly: Boolean = false) {
        session.begin(page, eraser(EraserMode.CIRCLE, highlighterOnly), sample(points[0].first, points[0].second, 100))
        points.toList().zipWithNext().forEach { (from, to) ->
            session.extend((1..20).map { sample(from.first + (to.first - from.first) * it / 20f, from.second + (to.second - from.second) * it / 20f, 200) })
        }
    }

    @Test
    fun circlingErasesWhateverTheLoopTouchesWholeAndInOneStep() {
        val f = Fixture()
        val inside = f.line(y = 0f)
        val partly = f.committer.commitStroke(
            f.page,
            StrokePoints(floatArrayOf(50f, 50f), floatArrayOf(10f, 400f), floatArrayOf(.5f, .5f), timeOffsetsMillis = intArrayOf(0, 9)),
            BrushSpec.DEFAULT_BALLPOINT,
        )!!
        val outside = f.line(y = 200f)

        f.circle(-20f to -20f, 120f to -20f, 120f to 30f, -20f to 30f, -20f to -15f)
        assertNotNull(f.session.liveEraseLoop, "nothing to show while the loop is drawn")
        assertNull(f.session.liveEraser)
        assertEquals(3, f.note.state.strokesOn(f.page).size, "erased before the pen was lifted")
        f.session.end()

        // The one that runs across `outside` far below is only partly in the loop, and goes whole.
        assertEquals(listOf(outside), f.note.state.strokesOn(f.page))
        f.note.document.undo()
        assertEquals(setOf(inside, partly, outside), f.note.state.strokesOn(f.page).toSet())
    }

    /** Guessing what a line was meant to go round would be guessing at what to delete. */
    @Test
    fun aLineThatNeverCameRoundErasesNothing() {
        val f = Fixture()
        f.line(y = 0f)
        f.circle(50f to -100f, 50f to 100f, 60f to 110f)
        f.session.end()
        assertEquals(1, f.note.state.strokesOn(f.page).size)
    }

    @Test
    fun circlingWithHighlighterOnlyLeavesTheWriting() {
        val f = Fixture()
        val word = f.line(y = 0f)
        f.line(y = 5f, brush = BrushSpec.DEFAULT_HIGHLIGHTER)
        var asked = false
        f.session.objectsInLoop = { _, _ -> asked = true; emptyList() }
        f.circle(-20f to -20f, 120f to -20f, 120f to 30f, -20f to 30f, -20f to -15f, highlighterOnly = true)
        f.session.end()
        assertEquals(listOf(word), f.note.state.strokesOn(f.page))
        assertFalse(asked, "pictures are not highlighting")
    }
}
