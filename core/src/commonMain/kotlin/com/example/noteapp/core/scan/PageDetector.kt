package com.example.noteapp.core.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

/**
 * Finds the corners of a sheet of paper in a photograph.
 *
 * ## What it assumes, and so when it fails
 *
 * That the paper is *brighter than what it lies on*. A white page on a dark desk, a table or a
 * carpet is found reliably; a white page on a white desk, or a dark page on a light one, is not.
 * Failing is fine and is the design: [detect] returns null, the caller shows the whole frame, and
 * the person drags the four corners. A detector that always answered would be wrong more often and
 * would not say so.
 *
 * It is plain image processing on purpose - no library, no model - so it is Apache-2.0 code of our
 * own, works on a tablet with no Google services, and can be tested on synthetic images.
 *
 * ## The steps
 *
 * Blur, split into paper and not-paper at Otsu's threshold, keep the largest connected region of
 * paper, take the convex hull of its outline, and cut the hull down to four corners by repeatedly
 * dropping the corner that loses the least area. Text on the page does not matter: it makes holes
 * in the region, and the hull of a region with holes is the hull of its outline.
 */
object PageDetector {
    /** Smaller than this fraction of the photo is not a page; it is a bright patch. */
    const val MIN_AREA_FRACTION: Float = 0.15f

    /** Below this edge support, the best outline is not believed: the person places the corners. */
    const val MIN_EDGE_SUPPORT: Float = 0.42f

    /** No side may be this unsupported: one side cutting across the desk is not a page. */
    const val MIN_SIDE_SUPPORT: Float = 0.18f

    /**
     * At least this many sides must lie on a real edge inside the photo. The frame's own edges
     * count for a page that runs off it, but four of them - or three and a stray line - are just
     * the photo, and "the whole photo" is what the person gets anyway when nothing is found.
     */
    const val MIN_REAL_SIDES: Int = 2

    /** The corners, or null when no convincing page was found. */
    fun detect(gray: GrayImage): Quad? = best(gray)?.first

    /** The best outline and its score, for tests and diagnostics. */
    fun best(gray: GrayImage): Pair<Quad, QuadScorer.Score>? {
        val edges = EdgeMap.of(gray)
        val area = (gray.width * gray.height).toFloat()
        val candidates = ArrayList<Quad>()
        candidates += quadsFromLines(
            LineFinder.lines(edges) + LineFinder.frameLines(gray.width, gray.height),
            gray.width,
            gray.height,
        )
        regionCandidate(gray)?.let(candidates::add)

        // The best of the outlines that are believable at all - not the best outline, then a
        // verdict on it: a whole-frame outline can outscore a real but faint page and must not
        // hide it.
        var winner: Pair<Quad, QuadScorer.Score>? = null
        for (candidate in candidates) {
            if (!isPlausiblePage(candidate, area)) continue
            val score = QuadScorer.score(candidate, edges, gray)
            if (score.edges < MIN_EDGE_SUPPORT || score.weakestSide < MIN_SIDE_SUPPORT) continue
            if (score.realSides < MIN_REAL_SIDES) continue
            if (winner == null || score.total > winner.second.total) winner = candidate to score
        }
        val found = winner ?: return null
        return clampedTo(refined(found.first, edges), gray.width, gray.height) to found.second
    }

    /**
     * Outlines made of four straight lines: two roughly parallel pairs that cross each other.
     * "Roughly", because perspective tilts a page's opposite sides towards each other.
     */
    internal fun quadsFromLines(lines: List<ScanLine>, width: Int, height: Int): List<Quad> {
        val minSeparation = minOf(width, height) * 0.15f
        val centreX = width / 2f
        val centreY = height / 2f
        fun separation(a: ScanLine, b: ScanLine): Float {
            // How far line b, where it passes nearest the centre, is from line a.
            val ca = kotlin.math.cos(a.theta)
            val sa = kotlin.math.sin(a.theta)
            val cb = kotlin.math.cos(b.theta)
            val sb = kotlin.math.sin(b.theta)
            val d = centreX * cb + centreY * sb - b.rho
            val qx = centreX - d * cb
            val qy = centreY - d * sb
            return abs(qx * ca + qy * sa - a.rho)
        }
        val pairs = ArrayList<Pair<ScanLine, ScanLine>>()
        for (i in lines.indices) for (j in i + 1 until lines.size) {
            if (LineFinder.angleBetween(lines[i], lines[j]) <= 30f && separation(lines[i], lines[j]) >= minSeparation) {
                pairs += lines[i] to lines[j]
            }
        }
        val slackX = width * 0.1f
        val slackY = height * 0.1f
        val quads = ArrayList<Quad>()
        for (p in pairs.indices) for (q in p + 1 until pairs.size) {
            val (a1, a2) = pairs[p]
            val (b1, b2) = pairs[q]
            if (LineFinder.angleBetween(a1, b1) < 40f) continue
            val corners = listOf(a1.intersect(b1), a1.intersect(b2), a2.intersect(b2), a2.intersect(b1))
            if (corners.any { it == null }) continue
            val points = corners.filterNotNull()
            if (points.any { it.x < -slackX || it.y < -slackY || it.x > width + slackX || it.y > height + slackY }) continue
            ordered(points)?.let(quads::add)
        }
        return quads
    }

    /**
     * [quad] with each side re-fitted to the edge pixels along it, and the corners re-found where
     * the fitted sides meet.
     *
     * A line from the Hough grid is only as exact as its bins - a degree and a pixel - and at the
     * size the finder works at, that is a pixel or two at the corners of a photo several times
     * larger: enough for a scan to keep a sliver of desk along one edge. The pixels themselves are
     * exact to a fraction of a pixel. A side with too few edge pixels near it (one along the frame,
     * say) keeps its line.
     */
    internal fun refined(quad: Quad, edges: EdgeMap): Quad {
        val corners = quad.corners
        val centre = ScanPoint(corners.sumOf { it.x.toDouble() }.toFloat() / 4f, corners.sumOf { it.y.toDouble() }.toFloat() / 4f)
        val lines = (0 until 4).map { s -> fitSide(corners[s], corners[(s + 1) % 4], centre, edges) }
        val refinedCorners = (0 until 4).map { k ->
            val before = lines[(k + 3) % 4]
            val after = lines[k]
            if (before == null || after == null) corners[k] else intersectFitted(before, after) ?: corners[k]
        }
        val result = Quad(refinedCorners[0], refinedCorners[1], refinedCorners[2], refinedCorners[3])
        // A refinement that moved a corner far was fitting something else; keep the original.
        val moved = result.corners.zip(corners).maxOf { (a, b) -> a.distanceTo(b) }
        return if (result.isConvex && moved <= MAX_REFINE_SHIFT) result else quad
    }

    private const val MAX_REFINE_SHIFT = 6f
    private const val SIDE_BAND = 3f

    /** A fitted line: a point on it and its unit direction. */
    private class Fitted(val px: Float, val py: Float, val dx: Float, val dy: Float)

    private fun fitSide(a: ScanPoint, b: ScanPoint, centre: ScanPoint, edges: EdgeMap): Fitted? {
        val length = a.distanceTo(b)
        if (length < 8f) return null
        val ux = (b.x - a.x) / length
        val uy = (b.y - a.y) / length
        val nx = -uy
        val ny = ux
        // Edge pixels near the side, kept with the sign of their gradient across it: the side of a
        // sheet changes brightness the same way all along it, and a neighbouring edge a few pixels
        // away - a second sheet, a shadow's far side - usually faces the other way.
        val near = ArrayList<FloatArray>() // x, y, weight, sign
        val minX = (minOf(a.x, b.x) - SIDE_BAND).toInt().coerceAtLeast(0)
        val maxX = (maxOf(a.x, b.x) + SIDE_BAND).toInt().coerceAtMost(edges.width - 1)
        val minY = (minOf(a.y, b.y) - SIDE_BAND).toInt().coerceAtLeast(0)
        val maxY = (maxOf(a.y, b.y) + SIDE_BAND).toInt().coerceAtMost(edges.height - 1)
        for (y in minY..maxY) for (x in minX..maxX) {
            val i = y * edges.width + x
            if (edges.magnitude[i] < edges.threshold) continue
            val rx = x - a.x
            val ry = y - a.y
            val along = rx * ux + ry * uy
            // The middle of the side only: near the corners the other side's pixels are close.
            if (along < length * 0.1f || along > length * 0.9f) continue
            if (abs(rx * nx + ry * ny) > SIDE_BAND) continue
            val facing = edges.nx[i] * nx + edges.ny[i] * ny
            if (abs(facing) < 0.8f) continue
            near += floatArrayOf(x.toFloat(), y.toFloat(), edges.magnitude[i], if (facing > 0f) 1f else -1f)
        }
        val positive = near.filter { it[3] > 0f }.sumOf { it[2].toDouble() }
        val negative = near.filter { it[3] < 0f }.sumOf { it[2].toDouble() }
        // Which sign points into the outline: a page is nearly always brighter than what it lies
        // on, so its edge's gradient points inwards. That way is preferred unless the edge facing
        // the other way is much the stronger - a dark page on a light desk.
        val inwardSign = if ((centre.x - a.x) * nx + (centre.y - a.y) * ny > 0f) 1f else -1f
        val inward = if (inwardSign > 0f) positive else negative
        val outward = if (inwardSign > 0f) negative else positive
        val dominant = if (inward >= outward * 0.5) inwardSign else -inwardSign
        var sw = 0.0
        var sx = 0.0
        var sy = 0.0
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val ws = ArrayList<Float>()
        for (p in near) {
            if (p[3] != dominant) continue
            xs += p[0]; ys += p[1]; ws += p[2]
            sw += p[2]; sx += p[2] * p[0]; sy += p[2] * p[1]
        }
        if (xs.size < 10 || sw <= 0.0) return null
        val mx = (sx / sw).toFloat()
        val my = (sy / sw).toFloat()
        var cxx = 0.0
        var cxy = 0.0
        var cyy = 0.0
        for (k in xs.indices) {
            val dx = (xs[k] - mx).toDouble()
            val dy = (ys[k] - my).toDouble()
            cxx += ws[k] * dx * dx; cxy += ws[k] * dx * dy; cyy += ws[k] * dy * dy
        }
        val angle = 0.5 * kotlin.math.atan2(2 * cxy, cxx - cyy)
        return Fitted(mx, my, kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat())
    }

    private fun intersectFitted(p: Fitted, q: Fitted): ScanPoint? {
        val denominator = p.dx * q.dy - p.dy * q.dx
        if (abs(denominator) < 0.17f) return null
        val t = ((q.px - p.px) * q.dy - (q.py - p.py) * q.dx) / denominator
        return ScanPoint(p.px + t * p.dx, p.py + t * p.dy)
    }

    /** [quad] with any corner past the frame brought back onto it: a page that runs off the photo. */
    private fun clampedTo(quad: Quad, width: Int, height: Int): Quad {
        fun clamp(p: ScanPoint) = ScanPoint(p.x.coerceIn(0f, width.toFloat()), p.y.coerceIn(0f, height.toFloat()))
        return Quad(clamp(quad.topLeft), clamp(quad.topRight), clamp(quad.bottomRight), clamp(quad.bottomLeft))
    }

    /** The previous finder: the largest bright region's outline. Now one source of candidates. */
    internal fun regionCandidate(gray: GrayImage): Quad? {
        val blurred = boxBlur(gray, radius = 2)
        val threshold = otsu(blurred)
        val mask = BooleanArray(gray.width * gray.height) { (blurred.pixels[it].toInt() and 0xFF) > threshold }

        val region = largestRegion(mask, gray.width, gray.height) ?: return null
        val total = gray.width * gray.height
        // No contrast to speak of means the "region" is just the biggest half of noise.
        if (threshold < 20 || region.pixelCount < total * MIN_AREA_FRACTION) return null

        val hull = convexHull(region.outline)
        if (hull.size < 4) return null
        return ordered(reduceTo(hull, 4))
    }

    /** Four corners that could be a page: convex, big enough, and no angle far from a right angle. */
    fun isPlausiblePage(quad: Quad, imageArea: Float): Boolean {
        if (!quad.isConvex) return false
        if (quad.area < imageArea * MIN_AREA_FRACTION) return false
        val c = quad.corners
        for (i in c.indices) {
            val angle = angleDegrees(c[(i + 3) % 4], c[i], c[(i + 1) % 4])
            if (angle < MIN_ANGLE || angle > MAX_ANGLE) return false
        }
        return true
    }

    private const val MIN_ANGLE = 45f
    private const val MAX_ANGLE = 135f

    private fun angleDegrees(a: ScanPoint, corner: ScanPoint, b: ScanPoint): Float {
        val ux = a.x - corner.x
        val uy = a.y - corner.y
        val vx = b.x - corner.x
        val vy = b.y - corner.y
        val lengths = hypot(ux, uy) * hypot(vx, vy)
        if (lengths == 0f) return 0f
        val cosine = ((ux * vx + uy * vy) / lengths).coerceIn(-1f, 1f)
        return (acos(cosine).toDouble() * 180.0 / PI).toFloat()
    }

    // ------------------------------------------------------------------ blur and threshold

    internal fun boxBlur(image: GrayImage, radius: Int): GrayImage {
        val w = image.width
        val h = image.height
        val horizontal = IntArray(w * h)
        for (y in 0 until h) {
            var sum = 0
            var left = 0
            var right = -1
            for (x in 0 until w) {
                val want = minOf(w - 1, x + radius)
                while (right < want) { right += 1; sum += image[right, y] }
                val from = maxOf(0, x - radius)
                while (left < from) { sum -= image[left, y]; left += 1 }
                horizontal[y * w + x] = sum / (right - left + 1)
            }
        }
        val out = ByteArray(w * h)
        for (x in 0 until w) {
            var sum = 0
            var top = 0
            var bottom = -1
            for (y in 0 until h) {
                val want = minOf(h - 1, y + radius)
                while (bottom < want) { bottom += 1; sum += horizontal[bottom * w + x] }
                val from = maxOf(0, y - radius)
                while (top < from) { sum -= horizontal[top * w + x]; top += 1 }
                out[y * w + x] = (sum / (bottom - top + 1)).toByte()
            }
        }
        return GrayImage(w, h, out)
    }

    /** Otsu's method: the threshold that best separates the histogram into two groups. */
    internal fun otsu(image: GrayImage): Int {
        val histogram = IntArray(256)
        for (b in image.pixels) histogram[b.toInt() and 0xFF] += 1
        val total = image.pixels.size
        var sumAll = 0L
        for (i in 0..255) sumAll += i.toLong() * histogram[i]
        var sumBackground = 0L
        var weightBackground = 0
        var best = 0
        var bestVariance = -1.0
        for (t in 0..255) {
            weightBackground += histogram[t]
            if (weightBackground == 0) continue
            val weightForeground = total - weightBackground
            if (weightForeground == 0) break
            sumBackground += t.toLong() * histogram[t]
            val meanBackground = sumBackground.toDouble() / weightBackground
            val meanForeground = (sumAll - sumBackground).toDouble() / weightForeground
            val between = weightBackground.toDouble() * weightForeground *
                (meanBackground - meanForeground) * (meanBackground - meanForeground)
            if (between > bestVariance) { bestVariance = between; best = t }
        }
        return best
    }

    // ------------------------------------------------------------------ the region

    internal class Region(val pixelCount: Int, val outline: List<ScanPoint>)

    /**
     * The biggest 4-connected blob of true pixels, as a count and the left and right extreme of each
     * row it occupies - which is all the hull needs.
     */
    internal fun largestRegion(mask: BooleanArray, width: Int, height: Int): Region? {
        val seen = BooleanArray(mask.size)
        val stack = IntArray(mask.size)
        var best: Region? = null
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var top = 0
            stack[top++] = start
            seen[start] = true
            var count = 0
            val minX = IntArray(height) { Int.MAX_VALUE }
            val maxX = IntArray(height) { Int.MIN_VALUE }
            while (top > 0) {
                val p = stack[--top]
                count += 1
                val x = p % width
                val y = p / width
                if (x < minX[y]) minX[y] = x
                if (x > maxX[y]) maxX[y] = x
                if (x > 0 && mask[p - 1] && !seen[p - 1]) { seen[p - 1] = true; stack[top++] = p - 1 }
                if (x < width - 1 && mask[p + 1] && !seen[p + 1]) { seen[p + 1] = true; stack[top++] = p + 1 }
                if (y > 0 && mask[p - width] && !seen[p - width]) { seen[p - width] = true; stack[top++] = p - width }
                if (y < height - 1 && mask[p + width] && !seen[p + width]) { seen[p + width] = true; stack[top++] = p + width }
            }
            if (best == null || count > best.pixelCount) {
                val outline = ArrayList<ScanPoint>()
                for (y in 0 until height) {
                    if (minX[y] == Int.MAX_VALUE) continue
                    outline += ScanPoint(minX[y].toFloat(), y.toFloat())
                    outline += ScanPoint(maxX[y] + 1f, y.toFloat())
                    outline += ScanPoint(minX[y].toFloat(), y + 1f)
                    outline += ScanPoint(maxX[y] + 1f, y + 1f)
                }
                best = Region(count, outline)
            }
        }
        return best
    }

    // ------------------------------------------------------------------ the corners

    /** Andrew's monotone chain. Clockwise on screen (y down). */
    internal fun convexHull(points: List<ScanPoint>): List<ScanPoint> {
        val sorted = points.distinct().sortedWith(compareBy({ it.x }, { it.y }))
        if (sorted.size < 3) return sorted
        fun cross(o: ScanPoint, a: ScanPoint, b: ScanPoint) =
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = ArrayList<ScanPoint>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower += p
        }
        val upper = ArrayList<ScanPoint>()
        for (p in sorted.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper += p
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /** The four hull vertices that enclose the most area. See [bestQuadIndices]. */
    internal fun reduceTo(hull: List<ScanPoint>, count: Int): List<ScanPoint> {
        require(count == 4) { "only quadrilaterals are supported" }
        return bestQuadIndices(hull).map { hull[it] }
    }

    /** Beyond this many hull vertices the search is thinned first, to keep it cubic in a small n. */
    private const val MAX_SEARCH_VERTICES = 120

    /**
     * The indices of the four vertices of a convex polygon that enclose the greatest area.
     *
     * Those are the corners. The alternative - dropping the vertex that loses the least area until
     * four remain - looks equivalent and is not: a hull has vertices along a corner's pixel
     * staircase, dropping them in the wrong order can discard the corner itself, and the survivor
     * sat seven pixels along the edge in a test. The outermost four points cannot be fooled that
     * way, because the corner is by definition the farthest point.
     *
     * For each pair of opposite corners the best partners are found independently, one on each side
     * of that diagonal, which makes the search cubic rather than quartic.
     */
    internal fun bestQuadIndices(hull: List<ScanPoint>): List<Int> {
        require(hull.size >= 4) { "a quadrilateral needs at least four points" }
        val candidates = if (hull.size <= MAX_SEARCH_VERTICES) {
            hull.indices.toList()
        } else {
            List(MAX_SEARCH_VERTICES) { it * hull.size / MAX_SEARCH_VERTICES }
        }
        val m = candidates.size
        fun twiceArea(a: Int, b: Int, c: Int): Float {
            val p = hull[candidates[a]]
            val q = hull[candidates[b]]
            val r = hull[candidates[c]]
            return abs((q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x))
        }
        var best = -1f
        var result = listOf(0, 1, 2, 3)
        for (i in 0 until m) for (k in i + 2 until m) {
            var jBest = -1
            var jArea = -1f
            for (j in i + 1 until k) {
                val area = twiceArea(i, j, k)
                if (area > jArea) { jArea = area; jBest = j }
            }
            var lBest = -1
            var lArea = -1f
            for (offset in 1 until m - (k - i)) {
                val l = (k + offset) % m
                if (l == i) break
                val area = twiceArea(k, l, i)
                if (area > lArea) { lArea = area; lBest = l }
            }
            if (jBest < 0 || lBest < 0) continue
            if (jArea + lArea > best) {
                best = jArea + lArea
                result = listOf(i, jBest, k, lBest).sorted()
            }
        }
        return result.map { candidates[it] }
    }

    /** Puts four corners in reading order, or null if they are not four distinct points. */
    internal fun ordered(four: List<ScanPoint>): Quad? {
        if (four.size != 4) return null
        val centreX = four.sumOf { it.x.toDouble() }.toFloat() / 4f
        val centreY = four.sumOf { it.y.toDouble() }.toFloat() / 4f
        // Clockwise on screen from the corner nearest the top-left, which is the one with the
        // smallest x + y: unlike "smallest angle", it does not care how the page is turned.
        val clockwise = four.sortedBy { kotlin.math.atan2((it.y - centreY).toDouble(), (it.x - centreX).toDouble()) }
        val start = clockwise.indices.minByOrNull { clockwise[it].x + clockwise[it].y } ?: return null
        val rotated = List(4) { clockwise[(start + it) % 4] }
        return Quad(rotated[0], rotated[1], rotated[2], rotated[3])
    }
}
