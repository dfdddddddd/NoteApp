package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineDasherTest {
    private fun brush(kind: LineKind, dash: Float = 10f, gap: Float = 6f, width: Float = 2f) =
        BrushSpec(sizePoints = width, line = LinePattern(kind, dash, gap))

    private fun line(xs: List<Float>, y: (Float) -> Float = { 0f }) =
        RenderStroke(xs.toFloatArray(), FloatArray(xs.size) { y(xs[it]) }, FloatArray(xs.size) { 2f }, null)

    private val straight = line((0..50).map { it * 2f })

    @Test
    fun dashesAreAsLongAndAsFarApartAsTheySay() {
        val pieces = LineDasher.cut(straight, brush(LineKind.DASHES))
        assertTrue(pieces.size >= 6)
        for ((index, piece) in pieces.dropLast(1).withIndex()) {
            // The round nib adds half its width at both ends.
            val left = piece.stroke.x.first() - 1f
            val right = piece.stroke.x.last() + 1f
            assertEquals(10f, right - left, 0.01f)
            assertEquals(6f, pieces[index + 1].stroke.x.first() - 1f - right, 0.01f)
            assertTrue(piece.starts && piece.ends)
        }
    }

    @Test
    fun dotsAreEvenlySpacedHoweverThePenWent() {
        // Samples bunched up and spread out, as a hand slowing down and speeding up leaves them.
        val uneven = line(listOf(0f, 0.1f, 0.3f, 5f, 19f, 19.5f, 40f, 71f, 71.2f, 100f))
        for (stroke in listOf(uneven, straight)) {
            val dots = LineDasher.cut(stroke, brush(LineKind.DOTS))
            assertTrue(dots.all { it.stroke.size == 1 })
            assertEquals((0..12).map { it * 8f }, dots.map { (it.stroke.x[0] * 100).toInt() / 100f })
        }
    }

    @Test
    fun roundACurveDotsAreSpacedAlongIt() {
        val circle = RenderStroke(FloatArray(400) { 50f * cos(it * 2f * PI.toFloat() / 399) }, FloatArray(400) { 50f * sin(it * 2f * PI.toFloat() / 399) }, FloatArray(400) { 2f }, null)
        val dots = LineDasher.cut(circle, brush(LineKind.DOTS))
        for ((a, b) in dots.zipWithNext()) {
            assertEquals(8f, hypot(a.stroke.x[0] - b.stroke.x[0], a.stroke.y[0] - b.stroke.y[0]), 0.05f)
        }
    }

    @Test
    fun aDashDotLineHasADotInTheMiddleOfEveryGap() {
        val pieces = LineDasher.cut(straight, brush(LineKind.DASH_DOT))
        assertEquals(listOf(false, true, false, true), pieces.take(4).map { it.stroke.size == 1 })
        val dash = pieces[0].stroke.x.last()
        assertEquals(pieces[2].stroke.x.first() - pieces[1].stroke.x[0], pieces[1].stroke.x[0] - dash, 0.01f)
    }

    /** What the stroke under the pen needs: cut in slices, it is the line it will be when it is done. */
    @Test
    fun slicesOfAStrokeAreCutLikeTheWholeOfIt() {
        for (kind in LineKind.entries) for (step in listOf(1, 3, 7)) {
            val whole = LineDasher.cut(straight, brush(kind))
            val covered = mutableListOf<ClosedFloatingPointRange<Float>>()
            var starts = 0
            var from = 0
            while (from < straight.size - 1) {
                val to = minOf(from + step, straight.size - 1)
                for (piece in LineDasher.cut(straight.slice(from, to), brush(kind), LineDasher.distanceTo(straight, from), last = to == straight.size - 1)) {
                    if (piece.starts) starts++
                    covered += piece.stroke.x.first()..piece.stroke.x.last()
                }
                from = to
            }
            assertEquals(whole.size, starts, "$kind in slices of $step")
            assertEquals(whole.sumOf { (it.stroke.x.last() - it.stroke.x.first()).toDouble() }, covered.sumOf { (it.endInclusive - it.start).toDouble() }, 0.01)
            for (range in covered) assertTrue(whole.any { range.start >= it.stroke.x.first() - 0.01f && range.endInclusive <= it.stroke.x.last() + 0.01f }, "$range is in a gap")
        }
    }

    @Test
    fun aTapIsADot() {
        val tap = RenderStroke(floatArrayOf(5f), floatArrayOf(5f), floatArrayOf(2f), null)
        assertEquals(1, LineDasher.cut(tap, brush(LineKind.DASHES)).size)
        val held = RenderStroke(floatArrayOf(5f, 5f), floatArrayOf(5f, 5f), floatArrayOf(2f, 2f), null)
        assertEquals(1, LineDasher.cut(held, brush(LineKind.DOTS)).size)
    }

    @Test
    fun aBrushWithoutAPatternIsLeftWhole() {
        val pieces = LineDasher.cut(straight, BrushSpec())
        assertEquals(1, pieces.size)
        assertTrue(pieces.single().stroke === straight)
    }

    @Test
    fun resizingAStrokeResizesItsPattern() {
        val stroke = LoadedStroke(
            ObjectId("s"), "d", StrokePoints(floatArrayOf(0f, 200f), floatArrayOf(0f, 0f)),
            brush(LineKind.DASHES), StrokeTransform.scaleAbout(0f, 0f, 2f),
        )
        assertEquals(LinePattern(LineKind.DASHES, 20f, 12f), stroke.brush.line)
        assertEquals(4f, stroke.brush.sizePoints)
    }

    @Test
    fun aThinDashedLineIsNotDrawnWholeWhileItsGapsCanBeSeen() {
        val points = StrokePoints(FloatArray(100) { it * 3f }, FloatArray(100) { 0f })
        val dashed = LoadedStroke(ObjectId("a"), "d", points, brush(LineKind.DASHES, width = 0.8f))
        val plain = LoadedStroke(ObjectId("b"), "d", points, BrushSpec(sizePoints = 0.8f))
        assertEquals(LevelOfDetail.Detail.HAIRLINE, LevelOfDetail.detailFor(plain, 1f))
        assertEquals(LevelOfDetail.Detail.FULL, LevelOfDetail.detailFor(dashed, 1f))
        assertEquals(LevelOfDetail.Detail.HAIRLINE, LevelOfDetail.detailFor(dashed, 0.1f))
    }

    @Test
    fun outlinesPutTogetherKeepEveryContour() {
        val a = StrokeOutlineBuilder.circle(0f, 0f, 2f)
        val b = StrokeOutlineBuilder.circle(20f, 0f, 2f)
        val both = StrokeOutline.together(listOf(a, StrokeOutline.EMPTY, b))
        assertEquals(2, both.contourCount)
        assertTrue(both.windingNumberAt(0f, 0f) != 0 && both.windingNumberAt(20f, 0f) != 0)
        assertEquals(0, both.windingNumberAt(10f, 0f))
        assertTrue(abs(both.doubleSignedArea() - a.doubleSignedArea() - b.doubleSignedArea()) < 0.01f)
    }
}
