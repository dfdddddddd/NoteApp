package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** A recognised shape, with the samples that will replace the stroke. */
class SnapResult(
    val shape: SnapShape,
    val outline: ShapeOutline,
    val points: StrokePoints,
)

/**
 * Thresholds the recogniser works to.
 *
 * A value rather than constants so each one can be moved in a test without touching the others -
 * shape recognition is all thresholds, and a recogniser whose thresholds are buried is a
 * recogniser nobody can tune.
 */
data class ShapeSnapSettings(
    /** Shapes smaller than this are not snapped: a flick of the pen is not a deliberate circle. */
    val minSizePoints: Float = 28f,
    val minSamples: Int = 6,
    /**
     * Corner-detection tolerance for open strokes, as a fraction of the diagonal.
     *
     * Fine, because an arrow head is small next to its shaft: at a coarse tolerance the tip of a
     * long arrow deviates less than that, so simplification erases the head and leaves a plain line.
     */
    val openSimplifyFraction: Float = 0.035f,
    /** Start-to-end gap, as a fraction of the path, below which a stroke counts as closed. */
    val closeFraction: Float = 0.22f,
    /**
     * Largest deviation from the straight line between the ends, as a fraction of their distance,
     * below which an open stroke is a line.
     *
     * Deviation rather than the ratio of path length to that distance, which is the obvious
     * measure and the wrong one: a hand's jitter inflates path length by a tenth or more over a
     * densely sampled stroke, so a perfectly straight drawn line fails a path-length test while
     * its deviation from the chord stays under a point.
     */
    val straightFraction: Float = 0.05f,
    /**
     * How far the corners of a four-sided shape may be from right angles, on average and at worst,
     * and it still be a rectangle. A hand's sides lean; a diamond's lean more.
     */
    val rectangleAngleTolerance: Float = 13f,
    val rectangleWorstAngle: Float = 25f,
    /** How close to an axis a shape has to be before it is squared up to it. */
    val axisAlignTolerance: Float = 12f,
    /** Shorter side over longer, above which a rectangle was meant as a square and becomes one. */
    val squareAspect: Float = 0.87f,
    /** Inner over outer radius, below which alternating corners read as a star. */
    val starRadiusRatio: Float = 0.75f,
    /** Spread of the radii within one ring, above which it is not a regular star. */
    val starRadiusSpread: Float = 0.3f,
    /** Spread of the corners' distances from the middle, up to which a polygon is made regular. */
    val regularSpread: Float = 0.12f,
    /** Past this many sides a polygon drawn by hand is a circle. */
    val maxPolygonSides: Int = 8,
    /**
     * How far the ink may be from a shape's edges, on average, as a share of a quarter of its
     * outline (see [DrawnLoop]). Further, and it was not that shape.
     */
    val polygonFit: Float = 0.05f,
    /** The same for a polygon that is no named or regular shape, where straightness is all there is to go by. */
    val unevenFit: Float = 0.02f,
    /** An L has six sides. Uneven shapes of more are blobs far more often than they are meant. */
    val maxUnevenSides: Int = 6,
    /** The same for circles and ellipses, which hands draw less well. */
    val roundFit: Float = 0.08f,
    /**
     * A polygon has to lie this much closer to the ink than the best ellipse does. Enough corners
     * follow a circle closely too, and lying closer only because there are many is no evidence.
     */
    val polygonOverRound: Float = 0.62f,
    /** Everything after the shaft must stay this close to its end to read as an arrow head. */
    val arrowHeadFraction: Float = 0.45f,
    /** Axis ratio above which an ellipse is treated as a circle. */
    val circleAspect: Float = 0.8f,
) {
    companion object {
        val DEFAULT = ShapeSnapSettings()
    }
}

/**
 * Recognises what a held stroke was meant to be.
 *
 * ## Why recognition lives in shared code
 *
 * It is pure geometry over an array of samples, it is entirely threshold-driven, and the only way
 * to know whether it works is to feed it a few dozen deliberately wobbly shapes and check what
 * comes back. That is a test suite, not a device session - and a device session could never cover
 * it, because a human cannot draw the same wobbly pentagon twice.
 *
 * ## The pipeline
 *
 * 1. Reject strokes too small or too short to be deliberate.
 * 2. Decide whether the stroke closes on itself, by comparing the start-to-end gap with the path
 *    length. This is the single most important branch: an open stroke can only be a line or an
 *    arrow, a closed one can only be a shape.
 * 3. An open stroke is a line when it is straight, and an arrow when a long shaft ends in a small
 *    flourish.
 * 4. A closed one is compared with what it could be: polygons fitted to its sides, and the ellipse
 *    with its area and balance. The simplest that lies close enough to the ink wins. See [DrawnLoop]
 *    for why shapes are fitted and corners not counted.
 *
 * ## What is deliberately *not* snapped
 *
 * An open stroke that is neither straight nor an arrow comes back null, and so does a closed one
 * that lies close to nothing, and anything tiny. Handwriting is mostly open, wobbly strokes, and a
 * recogniser that turned a letter into a triangle because the pen paused would be worse than no
 * recogniser at all. Null means "leave the stroke exactly as drawn", which is always a safe answer.
 */
object ShapeSnapper {

    fun recognise(
        points: StrokePoints,
        settings: ShapeSnapSettings = ShapeSnapSettings.DEFAULT,
    ): SnapResult? {
        if (points.size < settings.minSamples) return null
        val bounds = points.bounds()
        val diagonal = sqrt(bounds.width * bounds.width + bounds.height * bounds.height)
        if (diagonal < settings.minSizePoints) return null

        val pathLength = StrokeGeometry.length(points)
        if (pathLength <= 0f) return null
        val gap = distance(
            points.x[0],
            points.y[0],
            points.x[points.size - 1],
            points.y[points.size - 1],
        )
        val outline = if (gap <= settings.closeFraction * pathLength) {
            closedShape(points, settings)
        } else {
            openShape(points, gap, max(diagonal * settings.openSimplifyFraction, 1f), settings)
        } ?: return null

        return SnapResult(
            shape = outline.first,
            outline = outline.second,
            points = outline.second.toStrokePoints(points),
        )
    }

    // ----------------------------------------------------------------- open strokes

    private fun openShape(
        points: StrokePoints,
        gap: Float,
        epsilon: Float,
        settings: ShapeSnapSettings,
    ): Pair<SnapShape, ShapeOutline>? {
        val last = points.size - 1
        if (gap > 0f && maxDeviationFromChord(points) / gap <= settings.straightFraction) {
            return SnapShape.LINE to ShapeGeometry.snappedLine(
                points.x[0],
                points.y[0],
                points.x[last],
                points.y[last],
            )
        }

        val vertices = simplify(points, epsilon)
        arrowFrom(points, vertices, settings)?.let { return SnapShape.ARROW to it }
        return null
    }

    /**
     * An arrow is a long stroke with a small flourish at the end.
     *
     * Deliberately that loose a description, because people draw arrow heads every way there is: a
     * single barb, two barbs with the pen doubling back over the tip, a little triangle. What they
     * all share is a dominant shaft followed by short travel that stays near its end, and that is
     * what this tests - rather than trying to match the head's own shape, which would reject most
     * real arrows.
     */
    private fun arrowFrom(
        points: StrokePoints,
        vertices: IntArray,
        settings: ShapeSnapSettings,
    ): ShapeOutline? {
        if (vertices.size < 3 || vertices.size > 6) return null
        val tail = vertices[0]
        val tip = vertices[1]
        val shaft = distance(points.x[tail], points.y[tail], points.x[tip], points.y[tip])
        if (shaft <= 0f) return null

        // The shaft has to be the dominant segment, and everything after it has to stay near the
        // tip - otherwise this is a zigzag, not an arrow.
        val reach = shaft * settings.arrowHeadFraction
        for (index in 2 until vertices.size) {
            val vertex = vertices[index]
            val fromTip =
                distance(points.x[tip], points.y[tip], points.x[vertex], points.y[vertex])
            if (fromTip > reach) return null
        }
        // Every sample after the tip, not just the corners: a long tail hiding between two corners
        // near the tip would otherwise pass.
        for (index in tip until points.size) {
            val fromTip =
                distance(points.x[tip], points.y[tip], points.x[index], points.y[index])
            if (fromTip > reach) return null
        }

        return ShapeGeometry.arrow(
            tailX = points.x[tail],
            tailY = points.y[tail],
            tipX = points.x[tip],
            tipY = points.y[tip],
        )
    }

    // ----------------------------------------------------------------- closed strokes

    private fun closedShape(points: StrokePoints, settings: ShapeSnapSettings): Pair<SnapShape, ShapeOutline>? {
        val loop = DrawnLoop.of(points, settings.closeFraction) ?: return null
        val polygons = loop.polygons(most = STAR_CORNERS.max())
        val ellipse = loop.ellipse()
        val roundness = ellipse?.let(loop::distanceFrom) ?: Double.MAX_VALUE

        polygons[5]?.let { corners ->
            if (isPentagram(corners) && loop.distanceFrom(corners) <= settings.polygonFit) {
                return SnapShape.STAR to pentagramFrom(corners)
            }
        }
        for (count in STAR_CORNERS) {
            val corners = polygons[count] ?: continue
            val fit = loop.distanceFrom(corners)
            if (fit > settings.polygonFit || fit > roundness * settings.polygonOverRound || !zigzags(corners)) continue
            starFrom(corners.map { it.x.toFloat() to it.y.toFloat() }, settings)?.let { return SnapShape.STAR to it }
        }

        // The fewest corners that lie about as close as any number does: one more corner always
        // fits a little better, and on a hand's wobble that is all it fits.
        val fits = (3..settings.maxPolygonSides).mapNotNull { count ->
            polygons[count]?.let { corners -> corners to loop.distanceFrom(corners) }
        }
        val closest = fits.minOf { it.second }
        val (corners, fit) = fits.first { it.second <= max(closest * MUCH_CLOSER, SLACK + closest) }
        if (fit <= settings.polygonFit && fit <= roundness * settings.polygonOverRound && !crossesItself(corners)) {
            return when (corners.size) {
                3 -> SnapShape.TRIANGLE to through(corners)
                4 -> fourSided(corners, settings)
                else -> polygonFrom(corners, fit, settings)?.let { SnapShape.POLYGON to it }
            }
        }
        if (ellipse == null || roundness > settings.roundFit) return null
        return roundFrom(ellipse, settings)
    }

    /**
     * Whether each corner turns the other way from the last, as a star's tips and valleys do. The
     * middles of a square's sides are as near its centre as a star's valleys, and do not turn at all.
     */
    private fun zigzags(corners: List<Corner>): Boolean {
        val turns = corners.indices.map { turnBetween(side(corners, it), side(corners, (it + 1) % corners.size)) }
        return turns.indices.all { abs(turns[it]) > LEAST_ZIGZAG && turns[it] * turns[(it + 1) % turns.size] < 0 }
    }

    private fun through(corners: List<Corner>): ShapeOutline = ShapeGeometry.through(
        FloatArray(corners.size) { corners[it].x.toFloat() },
        FloatArray(corners.size) { corners[it].y.toFloat() },
        closed = true,
    )

    /** Largest perpendicular distance of any sample from the line joining the two ends. */
    private fun maxDeviationFromChord(points: StrokePoints): Float {
        val last = points.size - 1
        var worst = 0f
        for (index in 1 until last) {
            val deviation = perpendicularDistance(
                points.x[index],
                points.y[index],
                points.x[0],
                points.y[0],
                points.x[last],
                points.y[last],
            )
            if (deviation > worst) worst = deviation
        }
        return worst
    }

    /**
     * Mean distance from the closed polygon through [corners] to the stroke, averaged along the
     * stroke's length rather than over its samples.
     *
     * The weighting is not a refinement; without it the measure is wrong in the one case that
     * matters most. Shape snapping fires when the pen is *held still*, and a stationary pen keeps
     * reporting - so by the time a shape is recognised, a fifth of the samples can be piled up on
     * a single point, all with a deviation of zero. Averaging per sample let that pile drag the
     * mean down by nearly a third and turned held circles into hexagons. Weighting each sample by
     * the length of path it represents gives a duplicate sample no weight at all, and also makes
     * the measure independent of how densely the digitiser happened to sample.
     *
     * Distance to the *nearest* edge rather than to the corresponding one: a stroke's samples are
     * not evenly distributed between its corners, so pairing them up by index would measure the
     * wrong thing near a corner.
     */
    private fun meanDeviation(
        points: StrokePoints,
        corners: List<Pair<Float, Float>>,
    ): Float {
        val cornerCount = corners.size
        if (cornerCount < 3) return Float.MAX_VALUE
        val count = points.size
        var weighted = 0f
        var totalWeight = 0f
        for (index in 0 until count) {
            val px = points.x[index]
            val py = points.y[index]
            var best = Float.MAX_VALUE
            for (corner in 0 until cornerCount) {
                val (ax, ay) = corners[corner]
                val (bx, by) = corners[(corner + 1) % cornerCount]
                val squared = StrokeGeometry.segmentDistanceSquared(ax, ay, bx, by, px, py)
                if (squared < best) best = squared
            }
            val before = if (index == 0) 0f else {
                distance(points.x[index - 1], points.y[index - 1], px, py)
            }
            val after = if (index == count - 1) 0f else {
                distance(px, py, points.x[index + 1], points.y[index + 1])
            }
            val weight = (before + after) / 2f
            weighted += sqrt(best) * weight
            totalWeight += weight
        }
        if (totalWeight <= 0f) return Float.MAX_VALUE
        return weighted / totalWeight
    }

    private fun roundFrom(ellipse: DrawnLoop.FittedEllipse, settings: ShapeSnapSettings): Pair<SnapShape, ShapeOutline> {
        val x = ellipse.x.toFloat()
        val y = ellipse.y.toFloat()
        val long = ellipse.long.toFloat()
        val short = ellipse.short.toFloat()
        if (short / long >= settings.circleAspect) return SnapShape.CIRCLE to ShapeGeometry.circle(x, y, (long + short) / 2f)
        return SnapShape.ELLIPSE to ShapeGeometry.ellipse(x, y, long, short, levelled(ellipse.degrees.toFloat(), settings))
    }

    /** [degrees], or the nearest quarter turn when it is close enough to one to have been meant. */
    private fun levelled(degrees: Float, settings: ShapeSnapSettings): Float {
        val square = round(degrees / 90f) * 90f
        return if (abs(degrees - square) <= settings.axisAlignTolerance) square else degrees
    }

    /**
     * Four sides: a rectangle or a square, a diamond, or - when it leans like neither - what was
     * drawn, with its sides made straight.
     *
     * Squared to the axes when it was drawn within a few degrees of upright, because that is what
     * the user was aiming at and a 3-degree tilt reads as a failed snap. Beyond that the tilt is
     * taken as deliberate and kept.
     */
    private fun fourSided(corners: List<Corner>, settings: ShapeSnapSettings): Pair<SnapShape, ShapeOutline> {
        val sides = List(4) { side(corners, it) }
        val centreX = (corners.sumOf { it.x } / 4).toFloat()
        val centreY = (corners.sumOf { it.y } / 4).toFloat()

        val off = List(4) { abs(angleBetween(sides[it], sides[(it + 1) % 4]) - 90.0) }
        if (off.average() <= settings.rectangleAngleTolerance && off.max() <= settings.rectangleWorstAngle) {
            // Every side has its say about the tilt, the longer the more; opposite sides, which lean
            // apart in a hand's rectangle, cancel out.
            var c = 0.0
            var s = 0.0
            for ((dx, dy) in sides) {
                val quarter = 4 * atan2(dy, dx)
                c += cos(quarter) * hypot(dx, dy)
                s += sin(quarter) * hypot(dx, dy)
            }
            var tilt = levelled((atan2(s, c) / 4 * 180 / PI).toFloat(), settings)
            // The sides that run along the tilt are the width, whichever the pen drew first.
            val along = abs(cos(atan2(sides[0].second, sides[0].first) - tilt * PI / 180)) > 0.7
            val first = ((length(sides[0]) + length(sides[2])) / 4).toFloat()
            val second = ((length(sides[1]) + length(sides[3])) / 4).toFloat()
            var halfWidth = if (along) first else second
            var halfHeight = if (along) second else first
            if (min(halfWidth, halfHeight) / max(halfWidth, halfHeight) >= settings.squareAspect) {
                halfWidth = (halfWidth + halfHeight) / 2f
                halfHeight = halfWidth
                // A square stood on its corner is stood there exactly.
                if (45f - abs(tilt) <= settings.axisAlignTolerance) tilt = 45f
            }
            return SnapShape.RECTANGLE to ShapeGeometry.rectangle(centreX, centreY, halfWidth, halfHeight, tilt)
        }

        // Its diagonals, halved. They cross in the middle of both in a parallelogram.
        val (ax, ay) = (corners[2].x - corners[0].x) / 2 to (corners[2].y - corners[0].y) / 2
        val (bx, by) = (corners[3].x - corners[1].x) / 2 to (corners[3].y - corners[1].y) / 2
        val apart = hypot(
            corners[0].x + corners[2].x - corners[1].x - corners[3].x,
            corners[0].y + corners[2].y - corners[1].y - corners[3].y,
        ) / 2
        val lengths = sides.map(::length)
        if (apart > lengths.average() * PARALLEL_SLACK || lengths.min() / lengths.max() < DIAMOND_SIDES) {
            return SnapShape.POLYGON to through(corners)
        }
        // A diamond: diagonals square to each other, and upright when they nearly are.
        val a = atan2(ay, ax) * 180 / PI
        val b = atan2(by, bx) * 180 / PI
        val turn = if (((b - a) % 360 + 360) % 360 < 180) 90.0 else -90.0
        val first = levelled(((a + a + ((b - turn - a + 540) % 360 - 180)) / 2).toFloat(), settings) * PI / 180
        val second = first + turn * PI / 180
        val alongA = hypot(ax, ay)
        val alongB = hypot(bx, by)
        return SnapShape.POLYGON to through(
            listOf(
                Corner(centreX - cos(first) * alongA, centreY - sin(first) * alongA),
                Corner(centreX - cos(second) * alongB, centreY - sin(second) * alongB),
                Corner(centreX + cos(first) * alongA, centreY + sin(first) * alongA),
                Corner(centreX + cos(second) * alongB, centreY + sin(second) * alongB),
            ),
        )
    }

    /** Whether any two sides that are not neighbours cross, as an eight's do. */
    private fun crossesItself(corners: List<Corner>): Boolean {
        val count = corners.size
        fun at(index: Int) = corners[index % count].let { it.x.toFloat() to it.y.toFloat() }
        for (first in 0 until count) for (second in first + 2 until count) {
            if (first == 0 && second == count - 1) continue
            val (ax, ay) = at(first)
            val (bx, by) = at(first + 1)
            val (cx, cy) = at(second)
            val (dx, dy) = at(second + 1)
            if (StrokeGeometry.segmentsIntersect(ax, ay, bx, by, cx, cy, dx, dy)) return true
        }
        return false
    }

    private fun side(corners: List<Corner>, index: Int): Pair<Double, Double> {
        val a = corners[index]
        val b = corners[(index + 1) % corners.size]
        return b.x - a.x to b.y - a.y
    }

    private fun length(side: Pair<Double, Double>): Double = hypot(side.first, side.second)

    /** How far one side turns from the one before it, in degrees, 0 to 180. */
    private fun angleBetween(a: Pair<Double, Double>, b: Pair<Double, Double>): Double =
        abs(turnBetween(a, b))

    private fun turnBetween(a: Pair<Double, Double>, b: Pair<Double, Double>): Double =
        atan2(a.first * b.second - a.second * b.first, a.first * b.first + a.second * b.second) * 180 / PI

    /** Five long lines drawn without lifting: going round it turns twice, where a pentagon turns once. */
    private fun isPentagram(corners: List<Corner>): Boolean {
        val turns = corners.indices.map { turnBetween(side(corners, it), side(corners, (it + 1) % corners.size)) }
        return abs(turns.sum()) > 540 && (turns.all { it > 0 } || turns.all { it < 0 })
    }

    /** The star five crossing lines make, as its outline: the lines inside it are not kept. */
    private fun pentagramFrom(corners: List<Corner>): ShapeOutline {
        val x = corners.sumOf { it.x } / 5
        val y = corners.sumOf { it.y } / 5
        val radius = corners.sumOf { hypot(it.x - x, it.y - y) } / 5
        return ShapeGeometry.star(
            x.toFloat(), y.toFloat(), radius.toFloat(), (radius * PENTAGRAM_INNER).toFloat(), points = 5,
            rotationDegrees = uprightTurn(corners, x, y, tips = 5),
        )
    }

    /**
     * Which way the first tip of an evenly spaced figure points, going by all of them rather than
     * by whichever the pen drew first, and upright when that is near.
     */
    private fun uprightTurn(corners: List<Corner>, x: Double, y: Double, tips: Int): Float {
        var c = 0.0
        var s = 0.0
        for (corner in corners) {
            val angle = atan2(corner.y - y, corner.x - x) * tips
            c += cos(angle)
            s += sin(angle)
        }
        val turn = (atan2(s, c) / tips * 180 / PI).toFloat()
        // Upright is a tip straight up, or a side level at the bottom, which for a hexagon differ.
        val every = 180f / tips
        val nearest = -90f + round((turn + 90f) / every) * every
        return if (abs(turn - nearest) <= min(UPRIGHT_TOLERANCE, every * 0.4f)) nearest else turn
    }

    /**
     * A regular polygon when it is near enough to one; otherwise what was drawn, its sides made
     * straight. For that its sides have to have been drawn straight in the first place: any blob
     * lies near some uneven polygon, and is not one. Null then.
     */
    private fun polygonFrom(corners: List<Corner>, fit: Double, settings: ShapeSnapSettings): ShapeOutline? {
        val x = corners.sumOf { it.x } / corners.size
        val y = corners.sumOf { it.y } / corners.size
        val radii = corners.map { hypot(it.x - x, it.y - y).toFloat() }
        val lengths = corners.indices.map { length(side(corners, it)).toFloat() }
        if (spread(radii) > settings.regularSpread || spread(lengths) > settings.regularSpread * 2) {
            return if (corners.size <= settings.maxUnevenSides && fit <= settings.unevenFit) through(corners) else null
        }
        return ShapeGeometry.regularPolygon(
            x.toFloat(), y.toFloat(), radii.average().toFloat(), corners.size,
            uprightTurn(corners, x, y, corners.size),
        )
    }

    /**
     * A star is two rings of corners: tips far from the centre, valleys close to it.
     *
     * Testing the radii rather than the angles is what makes this robust to a hand-drawn star
     * whose points are different lengths - the two rings stay clearly separated even when neither
     * is tidy.
     */
    private fun starFrom(
        corners: List<Pair<Float, Float>>,
        settings: ShapeSnapSettings,
    ): ShapeOutline? {
        val count = corners.size
        if (count < 8 || count % 2 != 0) return null
        val centreX = corners.map { it.first }.average().toFloat()
        val centreY = corners.map { it.second }.average().toFloat()
        val radii = corners.map { distance(centreX, centreY, it.first, it.second) }

        val even = radii.filterIndexed { index, _ -> index % 2 == 0 }
        val odd = radii.filterIndexed { index, _ -> index % 2 == 1 }
        if (spread(even) > settings.starRadiusSpread) return null
        if (spread(odd) > settings.starRadiusSpread) return null

        val evenMean = even.average().toFloat()
        val oddMean = odd.average().toFloat()
        val outer = max(evenMean, oddMean)
        val inner = min(evenMean, oddMean)
        if (outer <= 0f) return null
        if (inner / outer > settings.starRadiusRatio) return null

        val tips = corners.filterIndexed { index, _ -> (index % 2 == 0) == (evenMean >= oddMean) }
            .map { Corner(it.first.toDouble(), it.second.toDouble()) }
        val rotation = uprightTurn(tips, centreX.toDouble(), centreY.toDouble(), tips.size)
        return ShapeGeometry.star(
            centreX = centreX,
            centreY = centreY,
            outerRadius = outer,
            innerRadius = inner,
            points = count / 2,
            rotationDegrees = rotation,
        )
    }

    // ----------------------------------------------------------------- geometry helpers

    /**
     * Ramer-Douglas-Peucker, iteratively.
     *
     * Iterative rather than recursive because a stroke can be thousands of samples long and the
     * worst case - a perfectly smooth curve - recurses once per sample.
     */
    internal fun simplify(points: StrokePoints, epsilon: Float): IntArray {
        val count = points.size
        if (count <= 2) return IntArray(count) { it }
        val keep = BooleanArray(count)
        keep[0] = true
        keep[count - 1] = true

        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to count - 1)
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            if (end - start < 2) continue
            var worst = -1
            var worstDistance = 0f
            for (index in start + 1 until end) {
                val deviation = perpendicularDistance(
                    points.x[index],
                    points.y[index],
                    points.x[start],
                    points.y[start],
                    points.x[end],
                    points.y[end],
                )
                if (deviation > worstDistance) {
                    worstDistance = deviation
                    worst = index
                }
            }
            if (worst >= 0 && worstDistance > epsilon) {
                keep[worst] = true
                stack.addLast(start to worst)
                stack.addLast(worst to end)
            }
        }

        var kept = 0
        for (flag in keep) if (flag) kept += 1
        val result = IntArray(kept)
        var cursor = 0
        for (index in 0 until count) {
            if (keep[index]) result[cursor++] = index
        }
        return result
    }

    private fun perpendicularDistance(
        px: Float,
        py: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
    ): Float {
        val dx = bx - ax
        val dy = by - ay
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared == 0f) return distance(px, py, ax, ay)
        val cross = abs(dx * (py - ay) - dy * (px - ax))
        return cross / sqrt(lengthSquared)
    }

    private fun spread(values: List<Float>): Float {
        if (values.isEmpty()) return Float.MAX_VALUE
        val mean = values.average().toFloat()
        if (mean <= 0f) return Float.MAX_VALUE
        var variance = 0f
        for (value in values) variance += (value - mean) * (value - mean)
        return sqrt(variance / values.size) / mean
    }

    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        return sqrt(dx * dx + dy * dy)
    }

    /** Stars of five, four and six points, by corners. */
    private val STAR_CORNERS = listOf(10, 8, 12)

    /** Inner over outer radius of the star five straight lines make. */
    private const val PENTAGRAM_INNER = 0.382

    /** A shape with more corners has to lie this many times closer to be believed over a simpler one. */
    private const val MUCH_CLOSER = 1.7

    /** And at least this much closer, as a share of its size: rounded corners are not corners. */
    private const val SLACK = 0.014

    /** The least a star's valley turns back by, in degrees. */
    private const val LEAST_ZIGZAG = 15.0

    private const val PARALLEL_SLACK = 0.14
    private const val DIAMOND_SIDES = 0.78
    private const val UPRIGHT_TOLERANCE = 10f
}
