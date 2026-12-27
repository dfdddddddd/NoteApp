package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Shapes the way a hand draws them, by the hundred.
 *
 * [ShapeSnapperTest] has one neat example of each. A tablet reported that circles snapped and
 * rectangles came out as odd shapes, and every example there passed: they all had sharp corners and
 * sides that met. What a hand does is here - corners taken round, sides that lean, a finish that
 * runs past the start or stops short of it, a pen that then rests - and what is asked is how many
 * out of hundreds come out as what was meant.
 */
class HandDrawnShapesTest {

    /** How a shape is drawn. Each length is a share of the shape's shorter side. */
    private class Hand(
        val round: Float = 0.12f,
        val lean: Float = 0.07f,
        val shake: Float = 0.012f,
        val overshoot: Float = 0.12f,
        val gap: Float = 0.12f,
    )

    private val hand = Hand()

    /** [corners] drawn by [hand]: from anywhere on the outline, either way round, and held at the end. */
    private fun drawn(random: Random, corners: List<Pair<Float, Float>>, hand: Hand = this.hand): StrokePoints {
        val sides = corners.indices.map { corners[it].to(corners[(it + 1) % corners.size]) }
        val short = sides.minOf { (a, b) -> hypot(b.first - a.first, b.second - a.second) }
        fun off(by: Float) = (random.nextFloat() * 2f - 1f) * by * short
        val leaning = corners.map { (x, y) -> x + off(hand.lean) to y + off(hand.lean) }
        val rounded = roundCorners(leaning, random.nextFloat() * hand.round * short)
        return traced(random, rounded, short, hand)
    }

    /** A closed path of many points, drawn from a random place on it with a finish that does not meet. */
    private fun traced(random: Random, closedPath: List<Pair<Float, Float>>, short: Float, hand: Hand): StrokePoints {
        var path = closedPath
        val from = random.nextInt(path.size)
        path = path.drop(from) + path.take(from)
        if (random.nextBoolean()) path = path.reversed()
        val finish = random.nextFloat() * (hand.overshoot + hand.gap) - hand.gap
        val step = hypot(path[1].first - path[0].first, path[1].second - path[0].second).coerceAtLeast(0.01f)
        val extra = (finish * short / step).toInt()
        val line = if (extra >= 0) path + path.take(extra + 1) else path.dropLast(min(-extra, path.size / 4))

        // A hand's shake is slow, not a new one at every sample.
        val waves = List(4) { Triple(1f + random.nextFloat() * 7f, random.nextFloat() * 6.28f, random.nextFloat() * 6.28f) }
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        line.forEachIndexed { index, (x, y) ->
            val at = index.toFloat() / line.size * 2f * PI.toFloat()
            // Drifting apart from the start, as a finish does from the beginning.
            xs += x + waves.sumOf { (f, p, _) -> sin(at * f + p).toDouble() }.toFloat() * hand.shake * short / 2f
            ys += y + waves.sumOf { (f, _, p) -> sin(at * f + p).toDouble() }.toFloat() * hand.shake * short / 2f
        }
        // Held still, which is what asks for the shape.
        repeat(40) {
            xs += xs[line.size - 1] + (random.nextFloat() - 0.5f) * 0.5f
            ys += ys[line.size - 1] + (random.nextFloat() - 0.5f) * 0.5f
        }
        return StrokePoints(
            xs.toFloatArray(), ys.toFloatArray(), FloatArray(xs.size) { 0.6f },
            timeOffsetsMillis = IntArray(xs.size) { it * 8 }, startTimeMillis = 1_000L,
        )
    }

    /** Points every 1.5 along the outline, each corner an arc of about [radius]. */
    private fun roundCorners(corners: List<Pair<Float, Float>>, radius: Float): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        fun line(a: Pair<Float, Float>, b: Pair<Float, Float>) {
            val steps = (hypot(b.first - a.first, b.second - a.second) / 1.5f).toInt().coerceAtLeast(1)
            for (s in 0 until steps) out += a.first + (b.first - a.first) * s / steps to a.second + (b.second - a.second) * s / steps
        }
        fun towards(a: Pair<Float, Float>, b: Pair<Float, Float>, by: Float): Pair<Float, Float> {
            val d = hypot(b.first - a.first, b.second - a.second)
            return a.first + (b.first - a.first) * by / d to a.second + (b.second - a.second) * by / d
        }
        for (i in corners.indices) {
            val before = corners[(i - 1 + corners.size) % corners.size]
            val at = corners[i]
            val after = corners[(i + 1) % corners.size]
            val next = corners[(i + 2) % corners.size]
            val enter = towards(at, before, radius)
            val leave = towards(at, after, radius)
            for (s in 0 until 8) {
                val t = s / 8f
                val u = 1 - t
                out += u * u * enter.first + 2 * u * t * at.first + t * t * leave.first to
                    u * u * enter.second + 2 * u * t * at.second + t * t * leave.second
            }
            line(leave, towards(after, at, radius).also { next.first })
        }
        return out
    }

    private fun turned(points: List<Pair<Float, Float>>, degrees: Float): List<Pair<Float, Float>> {
        val r = degrees * PI.toFloat() / 180f
        return points.map { (x, y) -> 300f + x * cos(r) - y * sin(r) to 300f + x * sin(r) + y * cos(r) }
    }

    private fun box(width: Float, height: Float) = listOf(
        -width / 2 to -height / 2, width / 2 to -height / 2, width / 2 to height / 2, -width / 2 to height / 2,
    )

    private fun regular(radius: Float, sides: Int) = List(sides) {
        val a = -PI.toFloat() / 2 + 2 * PI.toFloat() * it / sides
        cos(a) * radius to sin(a) * radius
    }

    private fun Random.between(a: Float, b: Float) = a + nextFloat() * (b - a)

    private class Tally(val right: Int, val of: Int, val got: Map<String, Int>) {
        val share get() = right.toFloat() / of
        override fun toString() = "$right of $of, came out as $got"
    }

    private fun tally(times: Int = 300, seed: Int = 7, draw: (Random) -> StrokePoints, right: (SnapResult?) -> Boolean): Tally {
        val random = Random(seed)
        var good = 0
        val got = HashMap<String, Int>()
        repeat(times) {
            val result = ShapeSnapper.recognise(draw(random))
            if (right(result)) good += 1
            val name = result?.let { "${it.shape}${it.outline.size}" } ?: "as drawn"
            got[name] = (got[name] ?: 0) + 1
        }
        return Tally(good, times, got)
    }

    private fun sidesOf(outline: ShapeOutline) = List(outline.size) {
        val n = (it + 1) % outline.size
        hypot(outline.x[n] - outline.x[it], outline.y[n] - outline.y[it])
    }

    private fun tiltOf(outline: ShapeOutline): Float {
        var a = ShapeGeometry.degreesOf(outline.x[1] - outline.x[0], outline.y[1] - outline.y[0]) % 90f
        if (a > 45f) a -= 90f
        if (a < -45f) a += 90f
        return abs(a)
    }

    private fun assertMostly(least: Float, tally: Tally) = assertTrue(tally.share >= least, "$tally")

    // ----------------------------------------------------------------- four sides

    @Test
    fun rectanglesComeOutUprightAsRectangles() = assertMostly(0.97f, tally(
        draw = { r -> val h = r.between(35f, 200f); drawn(r, turned(box(h * r.between(1.4f, 3.5f), h), r.between(-6f, 6f))) },
    ) { it?.shape == SnapShape.RECTANGLE && tiltOf(it.outline) < 0.01f && sidesOf(it.outline).let { s -> s[0] > s[1] * 1.1f } })

    /** Nearly the same is the same: a square a hair wider than it is high looks like a mistake. */
    @Test
    fun squaresComeOutUprightWithFourEqualSides() = assertMostly(0.93f, tally(
        draw = { r -> val h = r.between(35f, 250f); drawn(r, turned(box(h, h), r.between(-6f, 6f))) },
    ) { it?.shape == SnapShape.RECTANGLE && tiltOf(it.outline) < 0.01f && sidesOf(it.outline).let { s -> s.max() - s.min() < 0.1f } })

    @Test
    fun aTiltThatWasMeantIsKept() {
        var tilt = 0f
        assertMostly(0.95f, tally(
            draw = { r ->
                val h = r.between(50f, 200f)
                tilt = r.between(18f, 38f)
                drawn(r, turned(box(h * r.between(1.5f, 3f), h), tilt))
            },
        ) { it?.shape == SnapShape.RECTANGLE && abs(tiltOf(it.outline) - tilt) < 6f })
    }

    /** The corners are where the sides meet, not where the pen cut across, so its size is the drawing's. */
    @Test
    fun aRectangleIsAsBigAsItWasDrawn() = assertMostly(0.95f, tally(
        draw = { r -> drawn(r, turned(box(200f, 100f), 0f)) },
    ) { result -> result != null && sidesOf(result.outline).sorted().let { abs(it[0] - 100f) < 10f && abs(it[3] - 200f) < 12f } })

    @Test
    fun diamondsStandOnTheirCorner() = assertMostly(0.93f, tally(
        draw = { r -> val h = r.between(40f, 150f); val k = r.between(.45f, .75f); drawn(r, turned(listOf(0f to -h * k, h to 0f, 0f to h * k, -h to 0f), 0f)) },
    ) {
        it?.shape == SnapShape.POLYGON && it.outline.size == 4 &&
            minOf(abs(it.outline.x[0] - it.outline.x[2]), abs(it.outline.y[0] - it.outline.y[2])) < 0.1f
    })

    // ----------------------------------------------------------------- the rest

    @Test
    fun trianglesComeOutAsTriangles() = assertMostly(0.97f, tally(
        draw = { r -> val h = r.between(50f, 250f); drawn(r, turned(listOf(0f to -h / 2, h * r.between(.3f, .8f) to h / 2, -h * r.between(.3f, .8f) to h / 2), r.between(-6f, 6f))) },
    ) { it?.shape == SnapShape.TRIANGLE })

    @Test
    fun circlesStayCircles() = assertMostly(0.98f, tally(
        draw = { r -> val h = r.between(20f, 150f); traced(r, turned(regular(h, 90), 0f), h, hand) },
    ) { it?.shape == SnapShape.CIRCLE })

    /** An ellipse drawn at a slant was made upright, and one at 45 degrees became a circle. */
    @Test
    fun ellipsesKeepTheirSlant() {
        var slant = 0f
        assertMostly(0.97f, tally(
            draw = { r ->
                val h = r.between(20f, 100f)
                val k = r.between(1.6f, 3f)
                slant = r.between(20f, 70f)
                traced(r, turned(regular(h, 90).map { (x, y) -> x * k to y }, slant), h, hand)
            },
        ) { result ->
            // The first vertex is the end of the long axis.
            result?.shape == SnapShape.ELLIPSE && result.outline.let {
                val half = it.size / 2
                val angle = (ShapeGeometry.degreesOf(it.x[0] - it.x[half], it.y[0] - it.y[half]) + 360f) % 180f
                abs(angle - slant) < 8f
            }
        })
    }

    @Test
    fun pentagonsAndHexagonsKeepTheirSides() {
        for (sides in listOf(5, 6)) assertMostly(0.96f, tally(
            draw = { r -> drawn(r, turned(regular(r.between(40f, 150f), sides), 0f)) },
        ) { it?.shape == SnapShape.POLYGON && it.outline.size == sides })
    }

    @Test
    fun starsComeOutAsStarsDrawnRoundTheOutlineOrInFiveLines() {
        assertMostly(0.97f, tally(draw = { r ->
            val h = r.between(50f, 150f)
            drawn(r, turned(List(10) { i -> val a = -PI.toFloat() / 2 + PI.toFloat() * i / 5; val q = if (i % 2 == 0) h else h * .42f; cos(a) * q to sin(a) * q }, 0f))
        }) { it?.shape == SnapShape.STAR && it.outline.size == 10 })
        assertMostly(0.97f, tally(draw = { r ->
            val p = regular(r.between(50f, 150f), 5)
            drawn(r, turned(listOf(p[0], p[2], p[4], p[1], p[3]), 0f), Hand(round = .03f, lean = .05f, overshoot = .05f, gap = .05f))
        }) { it?.shape == SnapShape.STAR && it.outline.size == 10 })
    }

    /** An L-shaped outline used to be made into a regular hexagon. Its sides are straightened, no more. */
    @Test
    fun anUnevenShapeKeepsItsOwnCorners() {
        val corners = listOf(0f to 0f, 80f to 0f, 80f to 120f, 200f to 120f, 200f to 200f, 0f to 200f)
        assertMostly(0.9f, tally(
            draw = { r -> drawn(r, corners, Hand(lean = 0.03f)) },
        ) { result -> result?.shape == SnapShape.POLYGON && corners.all { (x, y) -> (0 until result.outline.size).any { hypot(result.outline.x[it] - x, result.outline.y[it] - y) < 14f } } })
    }

    @Test
    fun aFigureOfEightOrABeanIsLeftAsDrawn() {
        val eight = List(120) { val a = 2 * PI.toFloat() * it / 120; sin(a) * cos(a) * 60f to cos(a) * 80f }
        val bean = List(120) { val a = 2 * PI.toFloat() * it / 120; val q = 60f * (1f + 0.45f * cos(2 * a) + 0.3f * sin(3 * a)); cos(a) * q to sin(a) * q }
        for (shape in listOf(eight, bean)) assertMostly(0.97f, tally(times = 100, draw = { r -> traced(r, turned(shape, 0f), 60f, hand) }) { it == null })
    }

    // ----------------------------------------------------------------- and drawn with a pen

    /**
     * What a tablet showed: the shape was right and its drawing was not. Smoothing averages each
     * sample with its neighbours, and cut every corner but the one the shape starts at.
     */
    @Test
    fun aPensSmoothingLeavesEveryCornerWhereItIs() {
        val source = drawn(Random(1), turned(box(60f, 60f), 0f))
        val outlines = listOf(
            ShapeGeometry.rectangle(300f, 300f, 30f, 30f),
            ShapeGeometry.rectangle(300f, 300f, 90f, 20f, 25f),
            ShapeGeometry.through(floatArrayOf(300f, 340f, 260f), floatArrayOf(260f, 330f, 335f), closed = true),
            ShapeGeometry.star(300f, 300f, 50f, 20f),
            ShapeGeometry.arrow(100f, 100f, 200f, 120f),
        )
        for (outline in outlines) for (smoothing in listOf(0.3f, 1f)) {
            val brush = com.example.noteapp.core.doc.BrushSpec.DEFAULT_BALLPOINT.copy(smoothing = smoothing)
            val drawn = StrokeSmoother.toRenderStroke(outline.toStrokePoints(source), brush)
            for (corner in 0 until outline.size) {
                val nearest = drawn.x.indices.minOf { hypot(drawn.x[it] - outline.x[corner], drawn.y[it] - outline.y[corner]) }
                assertTrue(nearest < 0.05f, "corner $corner is drawn $nearest pt away at smoothing $smoothing")
            }
        }
    }

    @Test
    fun aPensSmoothingLeavesACircleRound() {
        val source = drawn(Random(1), turned(box(60f, 60f), 0f))
        for (radius in listOf(15f, 60f, 200f)) {
            val brush = com.example.noteapp.core.doc.BrushSpec.DEFAULT_BALLPOINT.copy(smoothing = 1f)
            val drawn = StrokeSmoother.toRenderStroke(ShapeGeometry.circle(0f, 0f, radius).toStrokePoints(source), brush)
            val radii = drawn.x.indices.map { hypot(drawn.x[it], drawn.y[it]) }
            assertTrue(radii.max() - radii.min() < 0.9f, "a circle of $radius is drawn between ${radii.min()} and ${radii.max()}")
        }
    }
}
