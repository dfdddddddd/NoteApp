package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokeOutlineTest {

    private fun line(count: Int, width: Float): RenderStroke = RenderStroke(
        x = FloatArray(count) { it * 10f },
        y = FloatArray(count),
        widthPoints = FloatArray(count) { width },
    )

    @Test
    fun outlineIsOneQuadPerSegmentPlusARoundCapAtEachEnd() {
        val outline = StrokeOutlineBuilder.build(line(5, width = 4f))
        // Four quads for the four segments, then the two caps. A straight line turns nowhere, so
        // it needs no joins in between.
        assertEquals(6, outline.contourCount)
        assertEquals(16, outline.size - capPoints(outline), "four points per quad")
        assertTrue(!outline.isEmpty)
    }

    /** Points in the contours after the quads: the caps and joins. */
    private fun capPoints(outline: StrokeOutline, quads: Int = 4): Int =
        outline.size - outline.contourStart(quads)

    /**
     * The invariant behind the whole representation: every contour wound the same way, so that
     * overlapping ones union under the non-zero rule instead of cancelling.
     */
    @Test
    fun everyContourIsWoundTheSameWay() {
        val strokes = listOf(
            line(6, width = 4f),
            RenderStroke(
                x = floatArrayOf(0f, 10f, 20f, 10f, 0f),
                y = floatArrayOf(0f, 5f, 0f, -5f, 0f),
                widthPoints = FloatArray(5) { 4f },
            ),
            // The two shapes that used to produce a self-intersecting quad, whose two lobes wind
            // oppositely however the quad as a whole is ordered: a reversal and a held pen.
            reversal(width = 4f),
            heldStill(width = 4f),
        )
        for (nib in listOf(null, StrokeOutlineBuilder.CALLIGRAPHY_NIB_DEGREES)) {
            for (stroke in strokes) {
                val outline = StrokeOutlineBuilder.build(stroke, nib)
                for (contour in 0 until outline.contourCount) {
                    assertTrue(
                        outline.contourDoubleSignedArea(contour) >= 0f,
                        "contour $contour winds the wrong way (nib $nib)",
                    )
                }
            }
        }
    }

    /**
     * The calligraphy pen's hole.
     *
     * A single closed ribbon that doubles back over itself has its two passes wound oppositely, so
     * the winding cancels in the overlap and the fill shows the paper through it - the stroke turns
     * white where it crosses itself. The chisel nib provokes it because its offset does not rotate
     * with the direction of travel, so reversing direction flips the ribbon over.
     */
    @Test
    fun aStrokeThatDoublesBackOverItselfHasNoHole() {
        // Out and straight back over the same ground, across the nib so the mark has width.
        // (Travelling *along* the 45 degree nib would correctly leave a hairline and nothing to
        // measure - that is the chisel working, not a hole.)
        val outAndBack = RenderStroke(
            x = floatArrayOf(0f, 10f, 20f, 30f, 20f, 10f, 0f),
            y = FloatArray(7),
            widthPoints = FloatArray(7) { 8f },
        )
        val outline = StrokeOutlineBuilder.build(
            outAndBack,
            StrokeOutlineBuilder.CALLIGRAPHY_NIB_DEGREES,
        )

        // Checked against the old single-ribbon geometry: its winding here was zero at every one
        // of these points - a hole running the whole length of the stroke.
        for (step in 1..5) {
            val along = step * 5f
            assertTrue(
                outline.windingNumberAt(along, 0f) != 0,
                "the overlap at ($along, 0) is unfilled: the stroke has a hole in it",
            )
        }
    }

    /** The same, for a round tip crossing itself in a loop - a cursive 'e' or a dotted 'i'. */
    @Test
    fun aLoopThatCrossesItselfHasNoHole() {
        val radius = 20f
        val count = 40
        // A circle and a bit, so the end laps over the start.
        val loop = RenderStroke(
            x = FloatArray(count) {
                (radius * kotlin.math.cos(2.4 * kotlin.math.PI * it / (count - 1))).toFloat()
            },
            y = FloatArray(count) {
                (radius * kotlin.math.sin(2.4 * kotlin.math.PI * it / (count - 1))).toFloat()
            },
            widthPoints = FloatArray(count) { 6f },
        )
        val outline = StrokeOutlineBuilder.build(loop)
        // The point where the overlap happens: on the circle, at the start angle.
        assertTrue(
            outline.windingNumberAt(radius, 0f) != 0,
            "the loop's overlap is unfilled",
        )
    }

    @Test
    fun aHorizontalLineOffsetsVerticallyByHalfItsWidth() {
        val outline = StrokeOutlineBuilder.build(line(5, width = 4f))
        // Travelling along x, the silhouette should sit 2 pt above and below.
        // Within one contour, the first and last points are the two edges at the same sample.
        val start = outline.contourStart(0)
        val end = outline.contourEnd(0) - 1
        assertEquals(2f, abs(outline.y[start]), absoluteTolerance = 1e-3f)
        assertEquals(2f, abs(outline.y[end]), absoluteTolerance = 1e-3f)
        assertTrue(
            outline.y[start] * outline.y[end] < 0f,
            "the two sides should be on opposite sides of the centre line",
        )
    }

    @Test
    fun theOutlineEnclosesRealArea() {
        val outline = StrokeOutlineBuilder.build(line(20, width = 3f))
        // 190 pt long by 3 pt wide, plus a round cap of radius 1.5 at each end - which together
        // come to one more disc of ink. Doubled, because this is twice the signed area; the caps
        // are separate contours and half of each laps over the ribbon, so this counts a little
        // more than is actually inked.
        val ribbon = 190f * 3f
        val caps = 2f * kotlin.math.PI.toFloat() * 1.5f * 1.5f
        assertEquals((ribbon + caps) * 2f, abs(outline.doubleSignedArea()), absoluteTolerance = 25f)
    }

    @Test
    fun widthVariationShowsUpInTheOutline() {
        val tapering = RenderStroke(
            x = FloatArray(10) { it * 10f },
            y = FloatArray(10),
            widthPoints = FloatArray(10) { 10f - it },
        )
        val outline = StrokeOutlineBuilder.build(tapering)
        // Travelling along x, the offsets are vertical, so |y| is the half-width at that sample.
        // The widest point of the first contour is the first sample, at 10 pt wide; the narrowest
        // of the last contour is the final sample, at 1 pt. Asked this way round because a
        // contour's point order depends on which way it had to be wound.
        fun offsets(contour: Int): List<Float> =
            (outline.contourStart(contour) until outline.contourEnd(contour))
                .map { abs(outline.y[it]) }

        // The quads come first and the caps after them, so the last quad is contour 8 of the
        // nine segments rather than the last contour of all.
        assertEquals(5f, offsets(0).max(), absoluteTolerance = 0.1f)
        assertEquals(0.5f, offsets(8).min(), absoluteTolerance = 0.1f)
    }

    /** A pen held still jitters within a sample or two; that is a tap, and a tap must mark. */
    @Test
    fun aStrokeThatNeverMovesStillLeavesADot() {
        val stuck = RenderStroke(
            x = FloatArray(4) { 5f },
            y = FloatArray(4) { 5f },
            widthPoints = FloatArray(4) { 3f },
        )
        val outline = StrokeOutlineBuilder.build(stuck)
        assertTrue(abs(outline.doubleSignedArea()) > 0f, "a stroke that never moved vanished")
        assertTrue(outline.windingNumberAt(5f, 5f) != 0, "the dot is not filled")
    }

    @Test
    fun aSingleSampleBecomesADot() {
        val dot = RenderStroke(floatArrayOf(10f), floatArrayOf(20f), floatArrayOf(6f))
        val outline = StrokeOutlineBuilder.build(dot)
        assertTrue(outline.size >= 8, "a dot needs enough segments to look round")
        for (index in 0 until outline.size) {
            assertEquals(
                3f,
                hypot(outline.x[index] - 10f, outline.y[index] - 20f),
                absoluteTolerance = 0.01f,
                message = "dot outline should sit on a circle of the stroke's radius",
            )
        }
    }

    /** However light the tap, it must leave something visible. */
    @Test
    fun aZeroWidthDotStillHasExtent() {
        val outline = StrokeOutlineBuilder.build(
            RenderStroke(floatArrayOf(0f), floatArrayOf(0f), floatArrayOf(0f)),
        )
        assertTrue(abs(outline.doubleSignedArea()) > 0f, "a tap must still make a mark")
    }

    @Test
    fun anEmptyStrokeHasNoOutline() {
        val outline = StrokeOutlineBuilder.build(RenderStroke.EMPTY)
        assertTrue(outline.isEmpty)
    }

    /**
     * A chisel nib is what makes calligraphy legible as calligraphy: broad across the nib, thin
     * along it. A round tip is equally wide whichever way it travels.
     */
    @Test
    fun aChiselNibVariesWidthWithDirectionAndARoundTipDoesNot() {
        fun thickness(angleDegrees: Float, nib: Float?): Float {
            val radians = angleDegrees * kotlin.math.PI.toFloat() / 180f
            val stroke = RenderStroke(
                x = FloatArray(6) { it * 10f * kotlin.math.cos(radians) },
                y = FloatArray(6) { it * 10f * kotlin.math.sin(radians) },
                widthPoints = FloatArray(6) { 6f },
            )
            val outline = StrokeOutlineBuilder.build(stroke, nib)
            // Area divided by length approximates the effective drawn width.
            val length = 50f
            return abs(outline.doubleSignedArea()) / 2f / length
        }

        val nib = StrokeOutlineBuilder.CALLIGRAPHY_NIB_DEGREES
        val along = thickness(nib, nib)
        val across = thickness(nib + 90f, nib)
        assertTrue(
            along < across * 0.3f,
            "a chisel nib should be far thinner along its angle: $along vs $across",
        )

        val roundAlong = thickness(nib, null)
        val roundAcross = thickness(nib + 90f, null)
        assertEquals(roundAlong, roundAcross, absoluteTolerance = 0.2f)
    }

    @Test
    fun onlyTheCalligraphyPenUsesAChiselNib() {
        assertEquals(
            StrokeOutlineBuilder.CALLIGRAPHY_NIB_DEGREES,
            StrokeOutlineBuilder.nibAngleDegreesFor(BrushSpec.of(PenKind.CALLIGRAPHY)),
        )
        for (kind in PenKind.entries - PenKind.CALLIGRAPHY) {
            assertEquals(
                null,
                StrokeOutlineBuilder.nibAngleDegreesFor(BrushSpec.of(kind)),
                "$kind should have a round tip",
            )
        }
    }

    @Test
    fun aSharpCornerDoesNotCollapseTheOutline() {
        // An L shape: a one-sided normal would notch the outside of the corner.
        val corner = RenderStroke(
            x = floatArrayOf(0f, 10f, 20f, 20f, 20f),
            y = floatArrayOf(0f, 0f, 0f, 10f, 20f),
            widthPoints = FloatArray(5) { 4f },
        )
        val outline = StrokeOutlineBuilder.build(corner)
        assertTrue(abs(outline.doubleSignedArea()) > 100f, "the corner collapsed the silhouette")
    }

    @Test
    fun coincidentSamplesDoNotProduceNaN() {
        val stuck = RenderStroke(
            x = floatArrayOf(5f, 5f, 5f),
            y = floatArrayOf(5f, 5f, 5f),
            widthPoints = FloatArray(3) { 2f },
        )
        val outline = StrokeOutlineBuilder.build(stuck)
        for (index in 0 until outline.size) {
            assertTrue(outline.x[index].isFinite() && outline.y[index].isFinite())
        }
    }

    // ------------------------------------------------- white spots, reported from a device

    /**
     * A pen taken out and straight back over its own path: 180 degrees in one sample.
     */
    private fun reversal(width: Float): RenderStroke = RenderStroke(
        x = floatArrayOf(0f, 10f, 20f, 30f, 20f, 10f, 0f),
        y = FloatArray(7),
        widthPoints = FloatArray(7) { width },
    )

    /**
     * A pen held in one place.
     *
     * The capture layer keeps sampling a stationary pen about thirty times a second so a change in
     * pressure is still recorded ([StrokeBuilder]), so what arrives is a handful of samples a
     * tenth of a point apart in no particular direction - exactly the input whose averaged
     * neighbour directions are meaningless.
     */
    private fun heldStill(width: Float): RenderStroke = RenderStroke(
        x = floatArrayOf(20f, 20.08f, 19.94f, 20.11f, 19.97f, 20.05f, 19.9f),
        y = floatArrayOf(30f, 29.95f, 30.07f, 30.02f, 29.91f, 30.1f, 29.98f),
        widthPoints = FloatArray(7) { width },
    )

    /**
     * Asserts that no paper shows anywhere the nib covered.
     *
     * A round tip inks exactly the points within half a width of the centre line, so that is what
     * is checked: a ring of probes around every step along every segment, each of which must have
     * a non-zero winding number - which *is* the non-zero fill rule, so this is the same question
     * the rasteriser will ask.
     *
     * [reach] stops a fraction short of the full half width, leaving room for the polygons that
     * stand in for the round joins; it is not a tolerance on the fault, which showed as notches
     * running the whole way through the stroke.
     */
    /**
     * Whether a point is inked, allowing for probes that land exactly on an internal edge.
     *
     * Where two quads share an offset they share their joint edge exactly, and a point sitting
     * *on* that edge is the undefined case for any crossing-count rule - it is neither inside nor
     * outside. Nudging a ten-thousandth of a point settles it without being able to hide a crack:
     * the smallest geometry that can leave one is a thousand times wider
     * ([StrokeOutlineBuilder.MIN_SEGMENT_POINTS]), and a gap narrower than this nudge is narrower
     * than anything a rasteriser could put a pixel in.
     */
    private fun isInked(outline: StrokeOutline, x: Float, y: Float): Boolean {
        if (outline.windingNumberAt(x, y) != 0) return true
        val nudge = 1.3e-4f
        return outline.windingNumberAt(x + nudge, y + nudge * 0.54f) != 0 ||
            outline.windingNumberAt(x - nudge, y - nudge * 0.54f) != 0
    }

    private fun assertNoPaperShowing(
        stroke: RenderStroke,
        outline: StrokeOutline,
        reach: Float = 0.85f,
        where: String = "",
    ) {
        val alongSteps = 6
        val around = 16
        for (segment in 0 until stroke.size - 1) {
            for (step in 0..alongSteps) {
                val t = step.toFloat() / alongSteps
                val x = stroke.x[segment] + (stroke.x[segment + 1] - stroke.x[segment]) * t
                val y = stroke.y[segment] + (stroke.y[segment + 1] - stroke.y[segment]) * t
                val half = (
                    stroke.widthPoints[segment] +
                        (stroke.widthPoints[segment + 1] - stroke.widthPoints[segment]) * t
                    ) * 0.5f
                for (spoke in 0 until around) {
                    val angle = 2f * kotlin.math.PI.toFloat() * spoke / around
                    for (fraction in listOf(0f, 0.45f, reach)) {
                        val px = x + kotlin.math.cos(angle) * half * fraction
                        val py = y + kotlin.math.sin(angle) * half * fraction
                        assertTrue(
                            isInked(outline, px, py),
                            "paper shows at ($px, $py): " +
                                "$fraction of a half width from sample $segment $where",
                        )
                    }
                }
            }
        }
    }

    /**
     * The reported fault, first half: "if i quickly change direction there are white spots".
     *
     * The quad at the turn was built from an averaged neighbour direction, which at a reversal
     * collapses - so the offset that should lie across the line lay along it, the quad became a
     * bowtie, and its second lobe subtracted the first under the non-zero rule.
     */
    @Test
    fun aReversalLeavesNoPaperShowing() {
        val stroke = reversal(width = 4f)
        assertNoPaperShowing(stroke, StrokeOutlineBuilder.build(stroke))
    }

    /**
     * The same for a corner rather than a full reversal, through every turn there is.
     *
     * Both senses, because the offset falls on one side of the line or the other depending on
     * which way the hand went round, and a bowtie is a question about exactly that.
     */
    @Test
    fun aCornerLeavesNoPaperShowingHoweverSharplyItTurns() {
        for (turn in listOf(-175f, -120f, -74f, -76f, -30f, -5f, 5f, 30f, 74f, 76f, 120f, 175f)) {
            val radians = turn * kotlin.math.PI.toFloat() / 180f
            // In along the x-axis to a corner at the origin, then out at the turn under test.
            val away = FloatArray(3) { (it + 1) * 10f }
            val stroke = RenderStroke(
                x = floatArrayOf(
                    -30f, -20f, -10f, 0f,
                    away[0] * kotlin.math.cos(radians),
                    away[1] * kotlin.math.cos(radians),
                    away[2] * kotlin.math.cos(radians),
                ),
                y = floatArrayOf(
                    0f, 0f, 0f, 0f,
                    away[0] * kotlin.math.sin(radians),
                    away[1] * kotlin.math.sin(radians),
                    away[2] * kotlin.math.sin(radians),
                ),
                widthPoints = FloatArray(7) { 3f },
            )
            assertNoPaperShowing(
                stroke,
                StrokeOutlineBuilder.build(stroke),
                where = "turning $turn degrees",
            )
        }
    }

    /**
     * The reported fault, second half: "if i hold the pen in one place there are white spots".
     */
    @Test
    fun aPenHeldStillLeavesNoPaperShowing() {
        val stroke = heldStill(width = 4f)
        assertNoPaperShowing(stroke, StrokeOutlineBuilder.build(stroke))
    }

    /** A pen whose samples land on exactly one point has no directions at all. */
    @Test
    fun aPenThatNeverMovedAtAllIsADotOfItsWidestSample() {
        val stroke = RenderStroke(
            x = FloatArray(5) { 7f },
            y = FloatArray(5) { 9f },
            widthPoints = floatArrayOf(1f, 2f, 5f, 2f, 1f),
        )
        val outline = StrokeOutlineBuilder.build(stroke)
        assertEquals(1, outline.contourCount, "a dot is one contour")
        // Pressing harder while holding the pen still earns the dot it asked for.
        assertEquals(2.5f, hypot(outline.x[0] - 7f, outline.y[0] - 9f), absoluteTolerance = 0.01f)
    }

    // ------------------------------------------------- what the joins cost

    private fun arc(samples: Int, sweepDegrees: Float, radius: Float, width: Float): RenderStroke {
        val sweep = sweepDegrees * kotlin.math.PI.toFloat() / 180f
        return RenderStroke(
            x = FloatArray(samples) { radius * kotlin.math.cos(sweep * it / (samples - 1)) },
            y = FloatArray(samples) { radius * kotlin.math.sin(sweep * it / (samples - 1)) },
            widthPoints = FloatArray(samples) { width },
        )
    }

    /**
     * Ordinary handwriting pays nothing for the joins.
     *
     * This is the claim that makes a join per corner affordable: at the rate a digitiser reports,
     * consecutive samples differ by a few degrees, which is nowhere near
     * [StrokeOutlineBuilder.CORNER_TURN_DEGREES] - so the geometry is exactly the quads it always
     * was, plus the two caps, and every one of those quads still shares its edges with its
     * neighbours.
     */
    @Test
    fun aSmoothCurveNeedsNoJoins() {
        val stroke = arc(samples = 31, sweepDegrees = 90f, radius = 100f, width = 4f)
        val outline = StrokeOutlineBuilder.build(stroke)
        assertEquals(30 + 2, outline.contourCount, "a gentle curve should need no joins")
        assertNoPaperShowing(stroke, outline)
    }

    /**
     * And every quad of it shares its joint edge with the next, exactly.
     *
     * This is the property the sharing exists for, and it has to be exact rather than close: two
     * edges a hundredth of a point apart leave a sliver of paper between them that anti-aliasing
     * renders as a fringe down the outside of the stroke. Compared bit for bit, not within a
     * tolerance, because the two quads are meant to be using the same numbers.
     */
    @Test
    fun aSmoothCurvesQuadsShareTheirEdgesExactly() {
        val stroke = arc(samples = 31, sweepDegrees = 90f, radius = 100f, width = 4f)
        val outline = StrokeOutlineBuilder.build(stroke)

        fun cornersOf(contour: Int): List<Pair<Float, Float>> =
            (outline.contourStart(contour) until outline.contourEnd(contour))
                .map { outline.x[it] to outline.y[it] }

        for (quad in 0 until 29) {
            val shared = cornersOf(quad).intersect(cornersOf(quad + 1).toSet())
            assertEquals(
                2,
                shared.size,
                "quads $quad and ${quad + 1} should meet on two points, not $shared",
            )
        }
    }

    /** And a corner sharp enough to show pays for exactly one. */
    @Test
    fun aCornerThatWouldShowGetsOneJoin() {
        val corner = RenderStroke(
            x = floatArrayOf(0f, 10f, 20f, 20f, 20f),
            y = floatArrayOf(0f, 0f, 0f, 10f, 20f),
            widthPoints = FloatArray(5) { 4f },
        )
        val outline = StrokeOutlineBuilder.build(corner)
        assertEquals(4 + 2 + 1, outline.contourCount, "four quads, two caps and the corner")
    }

    private fun joinsAtATurnOf(width: Float, turnDegrees: Float): Int {
        val turn = turnDegrees * kotlin.math.PI.toFloat() / 180f
        val stroke = RenderStroke(
            x = floatArrayOf(0f, 10f, 20f, 20f + 10f * kotlin.math.cos(turn)),
            y = floatArrayOf(0f, 0f, 0f, 10f * kotlin.math.sin(turn)),
            widthPoints = FloatArray(4) { width },
        )
        // Three quads and two caps; anything beyond that is a join.
        return StrokeOutlineBuilder.build(stroke).contourCount - 5
    }

    /**
     * A thinner pen turns further before a bend becomes a corner, because what it is losing is a
     * fraction of its width and it has less to lose.
     */
    @Test
    fun aThinnerPenToleratesASharperBendBeforeItNeedsAJoin() {
        assertEquals(
            0,
            joinsAtATurnOf(width = 0.4f, turnDegrees = 30f),
            "a 0.4 pt pen loses 0.007 pt at 30 degrees",
        )
        assertEquals(
            1,
            joinsAtATurnOf(width = 6f, turnDegrees = 30f),
            "a 6 pt pen loses 0.1 pt at the same bend",
        )
    }

    /**
     * Past the stated turn every pen is a corner, however thin, because beyond it the shared
     * direction itself cannot be trusted - see [StrokeOutlineBuilder.CORNER_TURN_DEGREES].
     */
    @Test
    fun aSharpTurnIsACornerForEveryWidthOfPen() {
        for (width in listOf(0.1f, 0.4f, 1.6f, 6f, 18f)) {
            assertEquals(
                1,
                joinsAtATurnOf(width, turnDegrees = StrokeOutlineBuilder.CORNER_TURN_DEGREES + 5f),
                "a sharp turn should be a corner at $width pt",
            )
        }
    }

    /** The turn at which a bend becomes a corner, stated once. */
    @Test
    fun aCornerIsATurnBeyondTheStatedAngle() {
        fun cosineOf(degrees: Float): Float =
            kotlin.math.cos(degrees * kotlin.math.PI.toFloat() / 180f)

        assertTrue(!StrokeOutlineBuilder.isCorner(cosineOf(0f)), "straight on")
        assertTrue(
            !StrokeOutlineBuilder.isCorner(
                cosineOf(StrokeOutlineBuilder.CORNER_TURN_DEGREES - 1f),
            ),
        )
        assertTrue(
            StrokeOutlineBuilder.isCorner(cosineOf(StrokeOutlineBuilder.CORNER_TURN_DEGREES + 1f)),
        )
        assertTrue(StrokeOutlineBuilder.isCorner(cosineOf(180f)), "a reversal")
    }

    // ------------------------------------------------- geometry that continues other geometry

    /**
     * A cap would be drawn twice where one piece of a stroke continues another - invisibly for ink
     * and as a darker blob for a pencil, whose bands are translucent and overlap by one sample.
     */
    @Test
    fun geometryThatContinuesAStrokeCarriesNoCap() {
        val outline = StrokeOutlineBuilder.build(
            line(5, width = 4f),
            roundStart = false,
            roundEnd = false,
        )
        assertEquals(4, outline.contourCount, "quads only")

        val startOnly = StrokeOutlineBuilder.build(line(5, width = 4f), roundEnd = false)
        assertEquals(5, startOnly.contourCount, "quads and the opening cap")
    }

    /** A chisel nib has a flat end and a mitred corner, so the flags do not reach it. */
    @Test
    fun aChiselNibIsUnaffectedByTheRoundEndFlags() {
        val capped = StrokeOutlineBuilder.build(
            line(5, width = 4f),
            StrokeOutlineBuilder.CALLIGRAPHY_NIB_DEGREES,
        )
        val bare = StrokeOutlineBuilder.build(
            line(5, width = 4f),
            StrokeOutlineBuilder.CALLIGRAPHY_NIB_DEGREES,
            roundStart = false,
            roundEnd = false,
        )
        assertEquals(4, capped.contourCount)
        assertEquals(capped.contourCount, bare.contourCount)
    }
}
