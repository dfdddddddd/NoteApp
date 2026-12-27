package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What is a scribble, and - the half that matters - what is not.
 *
 * A pen on paper makes zigzags constantly, and a gesture that deletes things must never fire on
 * handwriting. So most of these are shapes a pen makes *without* meaning to strike anything out.
 * Each is built the way a digitiser reports it: dense samples with a fraction of a point of jitter,
 * rather than the handful of clean vertices that would make every shape trivially recognisable.
 */
class ScribbleDetectorTest {

    /** A polyline densified to a sample every ~1.2 points, with deterministic jitter. */
    private fun pen(vararg vertices: Pair<Float, Float>): StrokePoints {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        var wobble = 0
        for (index in 0 until vertices.size - 1) {
            val (x0, y0) = vertices[index]
            val (x1, y1) = vertices[index + 1]
            val length = hypot(x1 - x0, y1 - y0)
            val steps = (length / 1.2f).toInt().coerceAtLeast(1)
            for (step in 0 until steps) {
                val t = step.toFloat() / steps
                wobble += 1
                xs += x0 + (x1 - x0) * t + (if (wobble % 3 == 0) 0.3f else -0.2f)
                ys += y0 + (y1 - y0) * t + (if (wobble % 2 == 0) 0.25f else -0.25f)
            }
        }
        xs += vertices.last().first
        ys += vertices.last().second
        return StrokePoints(xs.toFloatArray(), ys.toFloatArray())
    }

    /**
     * A horizontal scribble: [legs] sweeps back and forth across [width], working [rise] down per
     * sweep, which is what a hand scrubbing out a word does.
     */
    private fun scribble(
        left: Float = 100f,
        top: Float = 200f,
        width: Float = 70f,
        legs: Int = 6,
        rise: Float = 3f,
    ): StrokePoints {
        val vertices = (0..legs).map { leg ->
            val x = if (leg % 2 == 0) left else left + width
            x to top + leg * rise
        }
        return pen(*vertices.toTypedArray())
    }

    private fun verticalScribble(height: Float = 60f, legs: Int = 6): StrokePoints {
        val vertices = (0..legs).map { leg ->
            val y = if (leg % 2 == 0) 100f else 100f + height
            (100f + leg * 3f) to y
        }
        return pen(*vertices.toTypedArray())
    }

    // ------------------------------------------------------------------ what it accepts

    @Test
    fun aScribbleOverAWordIsRecognised() {
        val verdict = assertNotNull(ScribbleDetector.detect(scribble()))

        assertTrue(verdict.reversals >= 4, "only ${verdict.reversals} reversals")
        assertEquals(70f, verdict.medianSweepPoints, absoluteTolerance = 6f)
        assertTrue(verdict.pathToDiagonal >= 3f, "ratio ${verdict.pathToDiagonal}")
    }

    @Test
    fun theVerdictCarriesTheAreaThatWasScribbledOver() {
        val verdict = assertNotNull(ScribbleDetector.detect(scribble(left = 100f, top = 200f)))

        assertEquals(100f, verdict.bounds.left, absoluteTolerance = 1f)
        assertEquals(170f, verdict.bounds.right, absoluteTolerance = 1f)
        assertEquals(200f, verdict.bounds.top, absoluteTolerance = 1f)
    }

    @Test
    fun aVerticalScribbleIsRecognisedToo() {
        assertNotNull(ScribbleDetector.detect(verticalScribble()))
    }

    @Test
    fun aHurriedUnevenScrawlIsRecognised() {
        // Sweeps of different lengths that overshoot each other, as a quick hand makes them.
        val scrawl = pen(
            100f to 200f, 165f to 203f, 98f to 207f, 172f to 209f,
            102f to 214f, 160f to 215f, 97f to 220f, 170f to 222f,
        )

        assertNotNull(ScribbleDetector.detect(scrawl))
    }

    @Test
    fun aDenseFastScribbleWithTinyProgressIsRecognised() {
        assertNotNull(ScribbleDetector.detect(scribble(width = 40f, legs = 10, rise = 1.5f)))
    }

    /**
     * A real hand rounds its turns; it never makes a corner.
     *
     * The sharpness requirement exists to refuse spirals, and it must not refuse this: a sinusoid
     * sweeping 70 points across while working down 3 points per sweep, whose every turn is a
     * curve rather than a corner.
     */
    @Test
    fun aScribbleWithRoundedTurnsIsStillRecognised() {
        val sweeps = 7
        val samples = (0..sweeps * 40).map {
            val t = it / 40f // in sweeps
            (135f + 35f * cos(t * PI.toFloat())) to (200f + t * 3f)
        }

        assertNotNull(ScribbleDetector.detect(pen(*samples.toTypedArray())))
    }

    // ------------------------------------------------------------------ what it must refuse

    @Test
    fun aStraightLineIsNotAScribble() {
        assertNull(ScribbleDetector.detect(pen(100f to 200f, 300f to 200f)))
    }

    @Test
    fun aCircleIsNotAScribble() {
        val circle = (0..72).map {
            val angle = it * 2f * PI.toFloat() / 72f
            (200f + 30f * cos(angle)) to (200f + 30f * sin(angle))
        }
        assertNull(ScribbleDetector.detect(pen(*circle.toTypedArray())))
    }

    @Test
    fun aSpiralIsNotAScribble() {
        val spiral = (0..160).map {
            val angle = it * 2f * PI.toFloat() / 40f
            val radius = 4f + it * 0.2f
            (200f + radius * cos(angle)) to (200f + radius * sin(angle))
        }
        assertNull(ScribbleDetector.detect(pen(*spiral.toTypedArray())))
    }

    /**
     * A wavy underline turns constantly and is not a scribble.
     *
     * It travels along its axis, so its projection on that axis only ever goes one way - which is
     * the whole reason the detector measures along the principal axis.
     */
    @Test
    fun aWavyUnderlineIsNotAScribble() {
        val wave = (0..120).map { (100f + it * 2f) to (200f + 10f * sin(it * 2f * PI.toFloat() / 15f)) }

        assertNull(ScribbleDetector.detect(pen(*wave.toTypedArray())))
    }

    @Test
    fun aSawtoothBorderIsNotAScribble() {
        val teeth = (0..12).map { (100f + it * 18f) to (if (it % 2 == 0) 200f else 222f) }

        assertNull(ScribbleDetector.detect(pen(*teeth.toTypedArray())))
    }

    /** Cursive "mmmm": plenty of turns, none of them long. This is the case that must not fire. */
    @Test
    fun handwrittenMsAreNotAScribble() {
        val ms = (0..10).map { (100f + it * 5f) to (if (it % 2 == 0) 200f else 190f) }

        assertNull(ScribbleDetector.detect(pen(*ms.toTypedArray())))
    }

    @Test
    fun handwrittenWsInALargeHandAreNotAScribble() {
        val ws = (0..8).map { (100f + it * 4f) to (if (it % 2 == 0) 200f else 188f) }

        assertNull(ScribbleDetector.detect(pen(*ws.toTypedArray())))
    }

    @Test
    fun aScribbleTooSmallToBeSureOfIsLeftAlone() {
        assertNull(ScribbleDetector.detect(scribble(width = 12f, legs = 8, rise = 1f)))
    }

    @Test
    fun aWOrAnNIsTooFewTurnsToBeAScribble() {
        assertNull(ScribbleDetector.detect(pen(100f to 200f, 130f to 240f, 160f to 200f, 190f to 240f)))
        assertNull(ScribbleDetector.detect(pen(100f to 240f, 100f to 200f, 160f to 240f, 160f to 200f)))
    }

    @Test
    fun aTapAndAnEmptyStrokeAreNotScribbles() {
        assertNull(ScribbleDetector.detect(StrokePoints(floatArrayOf(5f), floatArrayOf(5f))))
        assertNull(ScribbleDetector.detect(StrokePoints(floatArrayOf(), floatArrayOf())))
    }

    /** Jitter inside a sweep is not a turn: a bumpy straight stroke stays a stroke. */
    @Test
    fun aShakyStraightStrokeIsNotAScribble() {
        val shaky = (0..80).map { (100f + it * 2.5f) to (200f + (if (it % 2 == 0) 2f else -2f)) }

        assertNull(ScribbleDetector.detect(pen(*shaky.toTypedArray())))
    }

    // ------------------------------------------------------------------ what it covers

    private fun stroke(id: String, vararg vertices: Pair<Float, Float>) = LoadedStroke(
        id = ObjectId(id),
        dataId = id,
        points = pen(*vertices),
        storedBrush = BrushSpec.DEFAULT_BALLPOINT,
    )

    private val area = RectPt(100f, 200f, 170f, 220f)

    @Test
    fun aStrokeInsideTheScribbledAreaIsCovered() {
        val word = stroke("inside00000000", 110f to 210f, 140f to 212f, 160f to 209f)

        assertEquals(listOf(word.id), ScribbleTargets.strokesCovered(listOf(word), area).map { it.id })
    }

    /**
     * An underline running well past the scribble is not taken with the word on it.
     *
     * Striking out a word must not strike out the line it sits on - the same reason the lasso takes
     * whole strokes by default.
     */
    @Test
    fun aStrokeThatRunsWellPastTheAreaIsNotCovered() {
        val underline = stroke("underline00000", 20f to 215f, 400f to 215f)

        assertTrue(ScribbleTargets.strokesCovered(listOf(underline), area).isEmpty())
    }

    @Test
    fun aStrokeElsewhereIsNotCovered() {
        val far = stroke("far0000000000", 300f to 400f, 340f to 410f)

        assertTrue(ScribbleTargets.strokesCovered(listOf(far), area).isEmpty())
    }

    @Test
    fun aStrokeMostlyInsideIsCoveredAndOneMostlyOutsideIsNot() {
        val mostlyIn = stroke("mostlyin000000", 105f to 210f, 165f to 210f, 185f to 210f) // ~75% in
        val mostlyOut = stroke("mostlyout00000", 160f to 210f, 260f to 210f) // ~10% in

        val covered = ScribbleTargets.strokesCovered(listOf(mostlyIn, mostlyOut), area)

        assertEquals(listOf(mostlyIn.id), covered.map { it.id })
    }
}
