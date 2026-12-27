package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.format.StrokePoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LassoPathTest {

    private fun stroke(
        name: String,
        vararg coordinates: Pair<Float, Float>,
        brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT,
    ) = LoadedStroke(
        id = ObjectId(name),
        dataId = name,
        points = StrokePoints(
            x = coordinates.map { it.first }.toFloatArray(),
            y = coordinates.map { it.second }.toFloatArray(),
        ),
        storedBrush = brush,
    )

    @Test
    fun aRectangleContainsWhatIsInsideIt() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        assertTrue(lasso.contains(50f, 50f))
        assertFalse(lasso.contains(150f, 50f))
        assertFalse(lasso.contains(50f, -10f))
    }

    @Test
    fun aRectangleIsTheSameWhicheverCornerItIsDraggedFrom() {
        val forwards = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val backwards = LassoPath.rectangle(100f, 100f, 0f, 0f)
        assertEquals(forwards.bounds, backwards.bounds)
        assertTrue(backwards.contains(50f, 50f))
    }

    /**
     * The failure the winding rule exists to prevent. People loop round a word and overshoot, so a
     * lasso crosses itself constantly - and under the even-odd rule the overlap would count as
     * *outside*, leaving a hole in the selection exactly where the user was most emphatic.
     */
    @Test
    fun aLoopThatCrossesItselfHasNoHoleInTheSelection() {
        // A figure-of-eight-ish loop: out, round, back across its own path.
        val lasso = LassoPath(
            x = floatArrayOf(0f, 100f, 100f, 50f, 50f, 0f),
            y = floatArrayOf(0f, 0f, 100f, 100f, 50f, 50f),
        )
        // The overlapping region must still read as inside.
        assertTrue(lasso.contains(25f, 25f), "the overlap should be inside")
        assertTrue(lasso.contains(75f, 75f))
    }

    @Test
    fun aTapIsNotALasso() {
        assertFalse(LassoPath(floatArrayOf(10f), floatArrayOf(10f)).enclosesAnything)
        assertFalse(LassoPath.rectangle(0f, 0f, 2f, 2f).enclosesAnything)
        assertTrue(LassoPath.rectangle(0f, 0f, 40f, 40f).enclosesAnything)
    }

    /**
     * Whole-stroke containment is the default because of exactly this case: a loop round a word
     * should take the word, not the underline running past it on both sides.
     */
    @Test
    fun containmentTakesOnlyStrokesEntirelyInsideTheLoop() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val word = stroke("word", 20f to 50f, 40f to 40f, 60f to 55f)
        val underline = stroke("underline", -200f to 80f, 300f to 80f)

        val caught = LassoSelection.select(lasso, listOf(word, underline))
        assertEquals(listOf(word.id), caught)
    }

    @Test
    fun touchingCatchesAnythingTheLoopCrosses() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val underline = stroke("underline", -200f to 80f, 300f to 80f)

        val caught = LassoSelection.select(
            lasso,
            listOf(underline),
            SelectionCoverage.TOUCHES,
        )
        assertEquals(listOf(underline.id), caught)
    }

    @Test
    fun aStrokeFarAwayIsRejectedWithoutTestingEverySample() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val elsewhere = stroke("elsewhere", 900f to 900f, 950f to 950f)
        assertTrue(LassoSelection.select(lasso, listOf(elsewhere)).isEmpty())
    }

    /** Overlapping strokes are constant in handwriting; a tap means the one you can see. */
    @Test
    fun aTapTakesTheTopmostStrokeUnderIt() {
        val under = stroke("under", 0f to 50f, 100f to 50f)
        val over = stroke("over", 0f to 52f, 100f to 52f)

        val hit = LassoSelection.strokeAt(listOf(under, over), 50f, 51f)
        assertSame(over, hit)
    }

    @Test
    fun aTapOnEmptyPaperHitsNothing() {
        val line = stroke("line", 0f to 50f, 100f to 50f)
        assertNull(LassoSelection.strokeAt(listOf(line), 50f, 400f))
    }

    /** A thick marker line has to be tappable in the middle, like the eraser can erase it. */
    @Test
    fun aThickStrokeIsHitFromFurtherAway() {
        val marker = stroke(
            "marker",
            0f to 50f,
            100f to 50f,
            brush = BrushSpec.of(PenKind.MARKER).copy(sizePoints = 40f),
        )
        val hairline = stroke(
            "hairline",
            0f to 200f,
            100f to 200f,
            brush = BrushSpec.DEFAULT_BALLPOINT.copy(sizePoints = 0.5f),
        )

        assertSame(marker, LassoSelection.strokeAt(listOf(marker), 50f, 68f))
        assertNull(LassoSelection.strokeAt(listOf(hairline), 50f, 218f))
    }

    // ----------------------------------------------------------------- drawn by a hand

    /** One sample past the loop used to leave the whole letter behind. */
    @Test
    fun aLoopThatClipsTheTailOfALetterStillTakesIt() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val letter = stroke("g", 50f to 20f, 50f to 60f, 50f to 105f)
        assertEquals(listOf(letter.id), LassoSelection.select(lasso, listOf(letter)))
    }

    @Test
    fun aStrokeHalfInTheLoopIsNotCircled() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val half = stroke("half", 50f to 50f, 150f to 50f)
        assertTrue(LassoSelection.select(lasso, listOf(half)).isEmpty())
    }

    /** A pen held still piles samples up. They are no more of the stroke than one would be. */
    @Test
    fun howMuchIsInsideIsMeasuredAlongTheStroke() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val held = stroke("held", *Array(50) { 50f to 50f }, 300f to 50f)
        assertTrue(LassoSelection.select(lasso, listOf(held)).isEmpty())
    }

    @Test
    fun aLineDrawnAcrossTouchesWhatItCrossesAndNotWhatItsEndsWouldEnclose() {
        // An L: down, then right. Joined up it would take in the middle of the triangle.
        val line = LassoPath(floatArrayOf(0f, 0f, 100f), floatArrayOf(0f, 100f, 100f))
        assertTrue(line.isLine)
        val crossed = stroke("crossed", 40f to 80f, 40f to 120f)
        val between = stroke("between", 30f to 60f, 35f to 65f)
        assertEquals(
            listOf(crossed.id),
            LassoSelection.select(line, listOf(crossed, between), SelectionCoverage.TOUCHES),
        )
    }

    @Test
    fun aDraggedRectangleIsNeverALine() {
        assertFalse(LassoPath.rectangle(0f, 0f, 10f, 500f).isLine)
    }

    @Test
    fun anObjectIsGoneRoundOnlyWhenMostOfItIsInside() {
        val lasso = LassoPath.rectangle(0f, 0f, 100f, 100f)
        val inside = PickableObject(ObjectId("inside"), RectPt(10f, 10f, 60f, 60f))
        val page = PickableObject(ObjectId("page"), RectPt(-300f, -300f, 300f, 300f))
        assertEquals(inside, ObjectPick.enclosedBy(lasso, listOf(page, inside)))
        assertNull(ObjectPick.enclosedBy(lasso, listOf(page)))
    }
}
