package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.recognition.forRecognition
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.InputRouter
import com.example.noteapp.core.tools.PointerIntent
import com.example.noteapp.core.tools.PointerTool
import com.example.noteapp.core.tools.TapeSettings
import com.example.noteapp.core.tools.TapeShape
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.core.tools.ToolPalette
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoverTapesTest {

    private val clock = FakeClock()
    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock, random = Random(5))
    private val note = store.create(NoteId("note000000000009"), ACTOR_A, "Tapes")
    private val cache = PageInkCache(note)
    private val committer = InkCommitter(note, cache)
    private val session = InkSession(committer, cache, clock)
    private val tapes = session.tapes
    private val page: ObjectId = note.state.pages().single()
    private val tape = TapeSettings().brush
    private var time = 1_000L

    private val strokes get() = cache.strokesInDrawOrder(page)
    private fun ids() = strokes.map { it.id }.toSet()

    private fun line(fromX: Float, y: Float, toX: Float) =
        committer.commitStroke(page, StrokePoints(FloatArray(41) { fromX + (toX - fromX) * it / 40 }, FloatArray(41) { y }), BrushSpec())!!

    private fun gesture(intent: PointerIntent, vararg way: Pair<Float, Float>): ObjectId? {
        fun sample(at: Pair<Float, Float>) = InkSample(at.first, at.second, pressure = 0.5f, timeMillis = time.also { time += 8 })
        assertTrue(session.begin(page, intent, sample(way.first())))
        for (at in way.drop(1)) session.extend(sample(at))
        return session.end()
    }

    private fun box(fromX: Float, fromY: Float, toX: Float, toY: Float) =
        gesture(PointerIntent.Draw(tape, rectangle = true), fromX to fromY, 500f to 700f, toX to toY)

    private fun erase(mode: EraserMode, vararg way: Pair<Float, Float>) =
        gesture(PointerIntent.Erase(EraserSettings(mode, sizePoints = 10f)), *way)

    // ----------------------------------------------------------------- the box

    @Test
    fun aRectangleGoesFromWhereThePenWentDownToWhereItWasLifted() {
        for ((from, to) in listOf((100f to 100f) to (200f to 130f), (200f to 130f) to (100f to 100f), (300f to 200f) to (320f to 400f), (100f to 300f) to (150f to 250f))) {
            val id = assertNotNull(box(from.first, from.second, to.first, to.second))
            val stroke = strokes.single { it.id == id }
            val (left, right) = listOf(from.first, to.first).sorted()
            val (top, bottom) = listOf(from.second, to.second).sorted()
            val outline = StrokeOutlineBuilder.rectangle(StrokeSmoother.toRenderStroke(stroke.points, stroke.brush))
            assertEquals(left, outline.x.min(), 0.11f)
            assertEquals(right, outline.x.max(), 0.11f)
            assertEquals(top, outline.y.min(), 0.11f)
            assertEquals(bottom, outline.y.max(), 0.11f)
            assertTrue(outline.windingNumberAt((left + right) / 2, (top + bottom) / 2) != 0)
            // The corners are covered, and nothing beyond them.
            for (x in listOf(left + 1, right - 1)) for (y in listOf(top + 1, bottom - 1)) assertTrue(CoverTapes.covers(stroke, x, y), "$x, $y")
            assertFalse(CoverTapes.covers(stroke, left - 1, top + 5))
            assertFalse(CoverTapes.covers(stroke, right - 5, bottom + 1))
        }
    }

    @Test
    fun theBoxIsShownWhileItIsOpened() {
        session.begin(page, PointerIntent.Draw(tape, rectangle = true), InkSample(100f, 100f, timeMillis = 1))
        assertNull(session.liveStroke)
        session.extend(InkSample(180f, 120f, timeMillis = 9))
        assertTrue(session.liveStrokeIsRedrawn)
        assertEquals(2, session.liveStroke!!.size)
        assertEquals(20f, session.liveBrush!!.sizePoints)
        session.extend(InkSample(180f, 150f, timeMillis = 17))
        assertEquals(50f, session.liveBrush!!.sizePoints)
    }

    @Test
    fun aTapLeavesNoBoxAndAFlatOneStillCovers() {
        assertNull(gesture(PointerIntent.Draw(tape, rectangle = true), 100f to 100f, 101f to 101f))
        assertTrue(strokes.isEmpty())
        box(100f, 100f, 200f, 100f)
        assertEquals(CoverTapes.MIN_RECTANGLE_POINTS, strokes.single().brush.sizePoints)
    }

    @Test
    fun aRectangleStaysOneWhenItIsTurnedAndResized() {
        val id = box(100f, 100f, 200f, 140f)!!
        committer.transformStrokes(page, listOf(id), StrokeTransform.rotateAbout(150f, 120f, 90f))
        val turned = strokes.single()
        assertTrue(CoverTapes.covers(turned, 131f, 71f) && CoverTapes.covers(turned, 169f, 169f))
        assertFalse(CoverTapes.covers(turned, 101f, 120f))
        committer.transformStrokes(page, listOf(id), StrokeTransform.scaleAbout(150f, 120f, 2f))
        assertTrue(CoverTapes.covers(strokes.single(), 112f, 22f))
        assertFalse(CoverTapes.covers(strokes.single(), 108f, 22f))
    }

    // ----------------------------------------------------------------- over the ink

    @Test
    fun aTapeLiesOverWhatIsWrittenLater() {
        val before = line(100f, 110f, 200f)
        val cover = box(90f, 100f, 210f, 120f)!!
        val after = line(100f, 115f, 200f)
        assertEquals(listOf(before, after, cover), strokes.map { it.id })
    }

    @Test
    fun aTapeIsAlwaysSolid() {
        assertEquals(0xFF, TapeSettings(color = ArgbColor(0x20123456)).brush.color.alpha)
        assertEquals(1f, tape.opacity)
    }

    @Test
    fun aTapeIsNotReadAsWriting() {
        val word = line(100f, 110f, 200f)
        box(90f, 100f, 210f, 120f)
        assertEquals(listOf(word.value), strokes.forRecognition().map { it.id })
    }

    @Test
    fun aTapeIsNotAPenToChooseNorStraightened() {
        assertFalse(PenKind.TAPE in PenKind.writing)
        assertEquals(PenKind.entries.size - 1, PenKind.writing.size)
        val id = box(90f, 100f, 210f, 120f)!!
        assertEquals(0, committer.straightenStrokes(page, listOf(id)))
    }

    // ----------------------------------------------------------------- lifting

    @Test
    fun aTappedTapeIsLiftedAndCoveredAgain() {
        val lower = box(100f, 100f, 200f, 140f)!!
        val upper = box(150f, 100f, 250f, 140f)!!
        assertEquals(upper, tapes.at(strokes, 170f, 120f)?.id)
        assertEquals(lower, tapes.at(strokes, 120f, 120f)?.id)
        assertNull(tapes.at(strokes, 120f, 160f))
        tapes.toggle(lower)
        assertFalse(tapes.isHidden(strokes, 120f, 120f))
        assertTrue(tapes.isHidden(strokes, 170f, 120f))
        tapes.toggle(lower)
        assertTrue(tapes.isHidden(strokes, 120f, 120f))
        tapes.lift(listOf(lower, upper))
        tapes.coverAll()
        assertTrue(tapes.lifted.isEmpty())
    }

    @Test
    fun writingThatBeginsOnATapeLiftsIt() {
        val on = box(100f, 100f, 200f, 140f)!!
        val beside = box(100f, 200f, 200f, 240f)!!
        gesture(PointerIntent.Draw(BrushSpec()), 150f to 120f, 150f to 180f, 150f to 220f)
        assertEquals(setOf(on), tapes.lifted)
        assertFalse(tapes.isLifted(beside))
        // Another tape on top of it is not writing.
        tapes.coverAll()
        gesture(PointerIntent.Draw(tape), 150f to 120f, 190f to 120f)
        assertTrue(tapes.lifted.isEmpty())
    }

    // ----------------------------------------------------------------- the eraser

    @Test
    fun theEraserTakesTheTapeAndLeavesWhatItHid() {
        for (mode in listOf(EraserMode.WHOLE_STROKE, EraserMode.PARTIAL)) {
            val word = line(100f, 110f, 200f)
            val cover = box(90f, 100f, 210f, 120f)!!
            erase(mode, 150f to 90f, 150f to 110f, 150f to 130f)
            assertTrue(word in ids(), "$mode took the word")
            assertFalse(cover in ids(), "$mode left the tape")
            committer.eraseWholeStrokes(page, ids().toList())
        }
    }

    /** A box is two samples far apart, and the eraser used to find it only near them and halfway between. */
    @Test
    fun aTapeIsErasedWhereverTheEraserMeetsIt() {
        for (mode in listOf(EraserMode.WHOLE_STROKE, EraserMode.PARTIAL)) {
            for ((x, y) in listOf(130f to 110f, 290f to 110f, 370f to 104f, 92f to 101f, 408f to 119f, 200f to 124f)) {
                val cover = box(90f, 100f, 410f, 120f)!!
                erase(mode, x to y)
                assertFalse(cover in ids(), "$mode at $x, $y")
            }
            // Past it by more than the eraser's own size is past it.
            val cover = box(90f, 100f, 410f, 120f)!!
            for ((x, y) in listOf(200f to 126f, 416f to 110f, 84f to 110f)) erase(mode, x to y)
            // One quick sweep across, with nothing sampled on the tape itself.
            assertTrue(cover in ids(), "$mode took a tape it did not meet")
            erase(mode, 150f to 20f, 150f to 300f)
            assertFalse(cover in ids(), "$mode, quickly")
        }
    }

    @Test
    fun aStraightLineIsErasedBetweenItsEndsAndIsSafeUnderATape() {
        fun straight() = committer.commitStroke(page, StrokePoints(floatArrayOf(100f, 400f), floatArrayOf(110f, 110f)), BrushSpec())!!
        straight()
        erase(EraserMode.WHOLE_STROKE, 170f to 112f)
        assertTrue(ids().isEmpty())
        val line = straight()
        val cover = box(150f, 100f, 200f, 120f)!!
        erase(EraserMode.WHOLE_STROKE, 175f to 110f)
        assertEquals(setOf(line), ids())
        assertFalse(cover in ids())
    }

    @Test
    fun tapeOnlyTakesTapesCoveredOrLiftedAndNothingElse() {
        val loop = arrayOf(80f to 90f, 420f to 90f, 420f to 130f, 80f to 130f, 80f to 91f)
        val word = line(100f, 110f, 200f)
        for (mode in EraserMode.entries) for (lifted in listOf(false, true)) {
            val cover = box(90f, 100f, 210f, 120f)!!
            if (lifted) tapes.toggle(cover)
            val way = if (mode == EraserMode.CIRCLE) loop else arrayOf(130f to 90f, 130f to 130f)
            gesture(PointerIntent.Erase(EraserSettings(mode, sizePoints = 10f, tapeOnly = true)), *way)
            assertEquals(setOf(word), ids(), "$mode, lifted: $lifted")
            // With no tape there it does nothing at all.
            gesture(PointerIntent.Erase(EraserSettings(mode, sizePoints = 10f, tapeOnly = true)), *way)
            assertEquals(setOf(word), ids(), "$mode")
        }
    }

    @Test
    fun aSmallLoopOnATapeTakesIt() {
        val cover = box(90f, 100f, 410f, 180f)!!
        erase(EraserMode.CIRCLE, 200f to 110f, 230f to 110f, 230f to 130f, 200f to 130f, 200f to 111f)
        assertFalse(cover in ids())
    }

    @Test
    fun overALiftedTapeTheEraserTakesTheWriting() {
        for (mode in listOf(EraserMode.WHOLE_STROKE, EraserMode.PARTIAL)) {
            val word = line(100f, 110f, 200f)
            val cover = box(90f, 100f, 210f, 120f)!!
            tapes.toggle(cover)
            erase(mode, 150f to 90f, 150f to 110f, 150f to 130f)
            assertFalse(word in ids(), "$mode left the word")
            assertTrue(cover in ids(), "$mode took the tape")
            committer.eraseWholeStrokes(page, ids().toList())
        }
    }

    @Test
    fun theEraserStillWorksBesideATape() {
        val word = line(100f, 110f, 200f)
        val cover = box(150f, 100f, 210f, 120f)!!
        erase(EraserMode.WHOLE_STROKE, 110f to 90f, 110f to 130f)
        assertEquals(setOf(cover), ids())
        assertFalse(word in ids())
    }

    @Test
    fun whatTheEraserIsAboutToTakeIsWhatItTakes() {
        val word = line(100f, 110f, 200f)
        val cover = box(90f, 100f, 210f, 120f)!!
        session.begin(page, PointerIntent.Erase(EraserSettings(EraserMode.PARTIAL, sizePoints = 10f)), InkSample(150f, 110f, timeMillis = 1))
        assertTrue(session.isPendingErased(cover))
        assertFalse(session.isPendingErased(word))
        assertNull(session.previewOf(word))
        session.cancel()
    }

    @Test
    fun aLoopTakesATapeWithWhatItHidesButNotALiftedOne() {
        val loop = arrayOf(80f to 90f, 220f to 90f, 220f to 130f, 80f to 130f, 80f to 91f)
        line(100f, 110f, 200f)
        val cover = box(90f, 100f, 210f, 120f)!!
        tapes.toggle(cover)
        erase(EraserMode.CIRCLE, *loop)
        assertEquals(setOf(cover), ids())
        line(100f, 110f, 200f)
        tapes.coverAll()
        erase(EraserMode.CIRCLE, *loop)
        assertTrue(ids().isEmpty())
    }

    @Test
    fun aScribbleOnATapeIsNotAnOrderToDeleteWhatIsUnderIt() {
        session.scribbleAction = GestureAction.REMOVE
        var scribbles = 0
        session.onScribble = { scribbles++; true }
        line(100f, 110f, 160f)
        val zigzag = (0..80).map { 100f + (if (it / 8 % 2 == 0) it % 8 else 8 - it % 8) * 7f + it * 0.05f to 104f + it * 0.15f }.toTypedArray()
        gesture(PointerIntent.Draw(BrushSpec()), *zigzag)
        assertEquals(1, scribbles, "the fixture does not scribble")
        box(90f, 95f, 175f, 125f)
        gesture(PointerIntent.Draw(BrushSpec()), *zigzag)
        assertEquals(1, scribbles)
        // Nor is a tape laid in a zigzag one.
        gesture(PointerIntent.Draw(tape), *zigzag)
        assertEquals(1, scribbles)
    }

    @Test
    fun theTapeInHandDrawsWithItsOwnSettings() {
        fun decide(settings: TapeSettings, pointer: PointerTool, seen: Boolean = true) =
            InputRouter.decide(pointer, Tool.Tape(settings), ToolPalette(), stylusSeen = seen)
        val pen = TapeSettings(color = ArgbColor.of(0xFF, 1, 2, 3), widthPoints = 30f, shape = TapeShape.FREEHAND)
        assertEquals(PointerIntent.Draw(pen.brush, rectangle = false), decide(pen, PointerTool.STYLUS))
        assertEquals(30f, pen.brush.sizePoints)
        assertEquals(PointerIntent.Draw(tape, rectangle = true), decide(TapeSettings(), PointerTool.STYLUS))
        assertEquals(PointerIntent.Pan, decide(pen, PointerTool.FINGER))
        assertEquals(PointerIntent.Draw(pen.brush), decide(pen, PointerTool.FINGER, seen = false))
    }
}
