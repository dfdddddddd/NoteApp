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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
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
    fun aTapeIsNotAPenToChooseNorStraightenedLater() {
        assertFalse(PenKind.TAPE in PenKind.writing)
        assertEquals(PenKind.entries.size - 1, PenKind.writing.size)
        val id = box(90f, 100f, 210f, 120f)!!
        assertEquals(0, committer.straightenStrokes(page, listOf(id)))
    }

    // ----------------------------------------------------------------- snapped to shapes

    private val freehand = TapeSettings(shape = TapeShape.FREEHAND, widthPoints = 20f)

    /** Lays [way] and holds the pen still at its end, then moves it on to [then], if anywhere. */
    private fun held(settings: TapeSettings, way: List<Pair<Float, Float>>, vararg then: Pair<Float, Float>): LoadedStroke {
        session.shapeSnapHoldMillis = 400L
        fun sample(at: Pair<Float, Float>, after: Long = 8) = InkSample(at.first, at.second, pressure = 0.5f, timeMillis = time.also { time += after })
        assertTrue(session.begin(page, PointerIntent.Draw(settings.brush), sample(way.first())))
        for (at in way.drop(1)) session.extend(sample(at))
        repeat(8) { session.extend(sample(way.last(), after = 100)) }
        for (at in then) session.extend(sample(at))
        val id = assertNotNull(session.end())
        return strokes.single { it.id == id }
    }

    private fun strip(toX: Float, toY: Float) = (0..40).map { 100f + (toX - 100f) * it / 40 to 100f + (toY - 100f) * it / 40 + 2f * sin(it / 40f * PI.toFloat()) }

    private val circle = (0..60).map { 300f + 80f * cos(it / 60f * 2f * PI.toFloat()) + it % 3 - 1f to 300f + 80f * sin(it / 60f * 2f * PI.toFloat()) }

    private val rectangle = listOf(100f to 100f, 300f to 100f, 300f to 200f, 100f to 200f, 100f to 101f)
        .zipWithNext().flatMap { (from, to) -> (0 until 15).map { from.first + (to.first - from.first) * it / 15 to from.second + (to.second - from.second) * it / 15 } }

    @Test
    fun aHeldStripBecomesStraightWithSquareEnds() {
        // At an angle that is none of the even ones a line is drawn to.
        val stroke = held(freehand, strip(300f, 183f))
        assertEquals(2, stroke.points.size)
        assertFalse(stroke.brush.filled, "a strip has nothing to fill")
        assertEquals(20f, stroke.brush.sizePoints)
        // Its square ends reach half its width past where it was begun and ended, corners and all.
        val length = hypot(200f, 83f)
        fun at(along: Float, across: Float) = 100f + (200f * along - 83f * across) / length to 100f + (83f * along + 200f * across) / length
        for (along in listOf(-7f, length / 2, length + 7f)) for (across in listOf(-7f, 0f, 7f)) {
            val (x, y) = at(along, across)
            assertTrue(CoverTapes.covers(stroke, x, y), "$along, $across")
        }
        for ((along, across) in listOf(-14f to 0f, length + 14f to 0f, length / 2 to 14f, length / 2 to -14f)) {
            val (x, y) = at(along, across)
            assertFalse(CoverTapes.covers(stroke, x, y), "$along, $across")
        }
    }

    @Test
    fun aSlantedStripIsErasedAndCircledLikeAnyOther() {
        for (mode in EraserMode.entries) {
            val stroke = held(freehand, strip(300f, 183f))
            if (mode == EraserMode.CIRCLE) erase(mode, 190f to 130f, 210f to 130f, 210f to 150f, 190f to 150f, 190f to 131f) else erase(mode, 250f to 160f)
            assertFalse(stroke.id in ids(), "$mode")
        }
    }

    @Test
    fun aHeldClosedShapeCoversAllThatIsInIt() {
        for ((way, middle) in listOf(circle to (300f to 300f), rectangle to (200f to 150f))) {
            val stroke = held(freehand, way)
            assertTrue(stroke.brush.filled)
            assertTrue(CoverTapes.covers(stroke, middle.first, middle.second))
            assertEquals(stroke.id, tapes.at(strokes, middle.first, middle.second)?.id)
            assertTrue(tapes.isHidden(strokes, middle.first, middle.second))
            // Half the width of the tape past the line it follows, and no further.
            val right = stroke.points.x.max()
            assertTrue(CoverTapes.covers(stroke, right + 8f, middle.second))
            assertFalse(CoverTapes.covers(stroke, right + 12f, middle.second))
            assertFalse(CoverTapes.covers(stroke, stroke.points.x.min() - 8f, stroke.points.y.min() - 8f))
        }
    }

    @Test
    fun onlyTheOutlineIsOnlyTheOutline() {
        val stroke = held(freehand.copy(filled = false), circle)
        assertFalse(stroke.brush.filled)
        assertFalse(CoverTapes.covers(stroke, 300f, 300f))
        assertTrue(CoverTapes.covers(stroke, 380f, 300f))
    }

    @Test
    fun whatIsNotAClosedShapeIsNotFilled() {
        // Never held, and a box, which has an inside of its own.
        gesture(PointerIntent.Draw(freehand.brush), *circle.toTypedArray())
        box(100f, 100f, 200f, 200f)
        assertEquals(listOf(false, false), strokes.map { it.brush.filled })
        val arrow = listOf(100f to 500f, 300f to 500f, 270f to 480f, 300f to 500f, 270f to 520f)
            .zipWithNext().flatMap { (from, to) -> (0..12).map { from.first + (to.first - from.first) * it / 12 to from.second + (to.second - from.second) * it / 12 } }
        assertFalse(held(freehand, arrow).brush.filled)
    }

    @Test
    fun aTapeDoesNotSnapWhenHoldingIsSwitchedOff() {
        session.shapeSnapHoldMillis = 0L
        session.begin(page, PointerIntent.Draw(freehand.brush), InkSample(100f, 100f, timeMillis = 1))
        circle.forEachIndexed { index, (x, y) -> session.extend(InkSample(x, y, timeMillis = 9L + index * 8)) }
        repeat(8) { session.extend(InkSample(circle.last().first, circle.last().second, timeMillis = 1_000L + it * 100)) }
        assertNull(session.snappedShape)
        session.cancel()
    }

    @Test
    fun theFilledShapeIsShownBeforeThePenIsLifted() {
        session.shapeSnapHoldMillis = 400L
        session.begin(page, PointerIntent.Draw(freehand.brush), InkSample(circle[0].first, circle[0].second, timeMillis = 1))
        circle.drop(1).forEachIndexed { index, (x, y) -> session.extend(InkSample(x, y, timeMillis = 9L + index * 8)) }
        assertFalse(session.liveBrush!!.filled)
        repeat(8) { session.extend(InkSample(circle.last().first, circle.last().second, timeMillis = 1_000L + it * 100)) }
        assertTrue(session.liveBrush!!.filled)
        // The page draws it: laid over a stroke that grows at its end, it would be drawn twice.
        assertTrue(session.liveStrokeIsRedrawn)
    }

    @Test
    fun aHeldShapeIsResizedByMovingOn() {
        session.shapeAdjust = true
        val stroke = held(freehand, circle, 400f to 300f, 460f to 300f)
        assertTrue(stroke.brush.filled)
        assertTrue(CoverTapes.covers(stroke, 430f, 300f))
        assertEquals(2, held(freehand, strip(300f, 183f), 320f to 260f, 300f to 300f).points.size)
    }

    @Test
    fun aFilledShapeIsErasedFromItsMiddle() {
        for (mode in EraserMode.entries) {
            val word = line(280f, 300f, 320f)
            val stroke = held(freehand, circle)
            if (mode == EraserMode.CIRCLE) erase(mode, 290f to 320f, 310f to 320f, 310f to 335f, 290f to 335f, 290f to 321f) else erase(mode, 300f to 300f)
            assertFalse(stroke.id in ids(), "$mode left the tape")
            assertTrue(word in ids(), "$mode took what was hidden")
            committer.eraseWholeStrokes(page, ids().toList())
        }
    }

    @Test
    fun anOutlineIsNotErasedFromItsMiddle() {
        val stroke = held(freehand.copy(filled = false), circle)
        for (mode in listOf(EraserMode.WHOLE_STROKE, EraserMode.PARTIAL)) erase(mode, 300f to 300f)
        erase(EraserMode.CIRCLE, 290f to 290f, 310f to 290f, 310f to 310f, 290f to 310f, 290f to 291f)
        assertEquals(setOf(stroke.id), ids())
    }

    @Test
    fun aFilledShapeIsPickedByATapInItsMiddle() {
        val stroke = held(freehand, circle)
        assertEquals(stroke.id, LassoSelection.strokeAt(strokes, 300f, 300f)?.id)
        assertNull(LassoSelection.strokeAt(strokes, 300f, 420f))
    }

    @Test
    fun aFilledShapeStaysOneWhenItIsMovedTurnedAndResized() {
        val id = held(freehand, rectangle).id
        committer.transformStrokes(page, listOf(id), StrokeTransform.translate(100f, 100f).then(StrokeTransform.rotateAbout(300f, 250f, 90f)).then(StrokeTransform.scaleAbout(300f, 250f, 2f)))
        val moved = strokes.single()
        assertTrue(moved.brush.filled)
        assertTrue(CoverTapes.covers(moved, 300f, 250f) && CoverTapes.covers(moved, 300f, 430f))
        assertFalse(CoverTapes.covers(moved, 480f, 250f))
    }

    @Test
    fun aFilledShapeIsFilledWhenTheNoteIsOpenedAgain() {
        held(freehand, circle)
        note.close()
        val again = store.open(NoteId("note000000000009"), ACTOR_A)
        val stroke = PageInkCache(again).strokesInDrawOrder(page).single()
        assertTrue(stroke.brush.filled && CoverTapes.covers(stroke, 300f, 300f))
    }

    @Test
    fun theOutlineOfAFilledShapeHasNoHoles() {
        for (way in listOf(circle, circle.reversed(), rectangle, rectangle.reversed())) {
            val stroke = held(freehand, way)
            val outline = StrokeOutlineBuilder.filled(StrokeSmoother.toRenderStroke(stroke.points, stroke.brush))
            for (x in 90..390 step 7) for (y in 90..390 step 7) {
                // Away from the very edge, where a curve drawn in short straight pieces decides.
                val near = StrokeGeometry.distanceToCentreLine(stroke.points, x.toFloat(), y.toFloat())
                if (abs(near - stroke.halfWidth) < 0.5f) continue
                assertEquals(CoverTapes.covers(stroke, x.toFloat(), y.toFloat()), outline.windingNumberAt(x.toFloat(), y.toFloat()) != 0, "$x, $y")
            }
            committer.eraseWholeStrokes(page, ids().toList())
        }
    }

    @Test
    fun aFilledShapeIsNeverDrawnAsAThinLine() {
        val stroke = held(freehand, circle)
        assertEquals(LevelOfDetail.Detail.FULL, LevelOfDetail.detailFor(stroke, 0.05f))
        assertEquals(LevelOfDetail.Detail.FULL, LevelOfDetail.detailInProgress(stroke.points, stroke.brush, 0.05f))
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
