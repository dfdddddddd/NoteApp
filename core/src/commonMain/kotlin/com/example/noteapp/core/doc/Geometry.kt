package com.example.noteapp.core.doc

import kotlin.math.floor
import kotlinx.serialization.Serializable

/**
 * Everything positional in a document is stored in **typographic points** (1/72 inch).
 *
 * Not pixels, and not device-independent pixels. A note is a document with a physical size: A4
 * has to measure 210 mm when it is printed, exported to PDF, or opened on a phone whose density
 * differs from the tablet it was written on. Storing points and converting to pixels only at draw
 * time is what makes that true, and it means an export is a unit change rather than a re-layout.
 */
object Units {
    const val POINTS_PER_INCH: Float = 72f
    const val MM_PER_INCH: Float = 25.4f
    const val POINTS_PER_MM: Float = POINTS_PER_INCH / MM_PER_INCH

    // Conversions go through Double and narrow at the end. In Float arithmetic, US Legal via
    // millimetres lands on 1008.00006 pt rather than 1008, and a page size that is a hair off
    // shows up as a wrong paper name in a PDF export.
    fun mmToPoints(mm: Float): Float = mmToPoints(mm.toDouble())

    /**
     * Double overload, used for the paper catalogue.
     *
     * `355.6f` is already 355.600006 as a Float, so a Float-to-Double conversion cannot recover
     * what the literal lost - and US Legal would come out as 1008.00006 pt instead of exactly
     * 1008, which surfaces as the wrong paper name in a PDF export.
     */
    fun mmToPoints(mm: Double): Float =
        (mm / MM_PER_INCH.toDouble() * POINTS_PER_INCH.toDouble()).toFloat()

    fun pointsToMm(points: Float): Float =
        (points.toDouble() / POINTS_PER_INCH.toDouble() * MM_PER_INCH.toDouble()).toFloat()

    fun inchesToPoints(inches: Float): Float =
        (inches.toDouble() * POINTS_PER_INCH.toDouble()).toFloat()

    fun pointsToInches(points: Float): Float =
        (points.toDouble() / POINTS_PER_INCH.toDouble()).toFloat()
}

@Serializable
enum class LengthUnit { POINTS, MILLIMETRES, INCHES;

    fun toPoints(value: Float): Float = when (this) {
        POINTS -> value
        MILLIMETRES -> Units.mmToPoints(value)
        INCHES -> Units.inchesToPoints(value)
    }

    fun fromPoints(points: Float): Float = when (this) {
        POINTS -> points
        MILLIMETRES -> Units.pointsToMm(points)
        INCHES -> Units.pointsToInches(points)
    }
}

@Serializable
data class Vec2(val x: Float = 0f, val y: Float = 0f) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2) = Vec2(x - other.x, y - other.y)
}

/** Axis-aligned rectangle in points. Used for object bounds and tile queries. */
@Serializable
data class RectPt(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun intersects(other: RectPt): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun union(other: RectPt): RectPt = RectPt(
        minOf(left, other.left),
        minOf(top, other.top),
        maxOf(right, other.right),
        maxOf(bottom, other.bottom),
    )

    fun inflate(by: Float): RectPt = RectPt(left - by, top - by, right + by, bottom + by)

    fun movedBy(dx: Float, dy: Float): RectPt = RectPt(left + dx, top + dy, right + dx, bottom + dy)

    /** What this and [other] share, or null when they do not meet. */
    fun intersection(other: RectPt): RectPt? =
        if (!intersects(other)) null
        else RectPt(maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom))

    companion object {
        val EMPTY = RectPt(0f, 0f, 0f, 0f)

        fun ofPoints(xs: FloatArray, ys: FloatArray): RectPt {
            if (xs.isEmpty()) return EMPTY
            var l = xs[0]; var r = xs[0]; var t = ys[0]; var b = ys[0]
            for (i in xs.indices) {
                if (xs[i] < l) l = xs[i]
                if (xs[i] > r) r = xs[i]
                if (ys[i] < t) t = ys[i]
                if (ys[i] > b) b = ys[i]
            }
            return RectPt(l, t, r, b)
        }
    }
}

@Serializable
enum class Orientation { PORTRAIT, LANDSCAPE }

/**
 * Paper formats offered in paged mode. Dimensions are the real ISO/ANSI ones in millimetres;
 * the US sizes convert to whole points exactly (8.5 in = 612 pt), so nothing is rounded.
 */
@Serializable
enum class PaperFormat(val widthMm: Double, val heightMm: Double) {
    A3(297.0, 420.0),
    A4(210.0, 297.0),
    A5(148.0, 210.0),
    A6(105.0, 148.0),
    B5(176.0, 250.0),
    LETTER(215.9, 279.4),
    LEGAL(215.9, 355.6),
    TABLOID(279.4, 431.8),
}

/**
 * Concrete page size in points.
 *
 * The points are authoritative; [format] is remembered only so the UI can show "A4" rather than
 * "595 × 842 pt" and so an export can name the paper. A page whose [format] is null is a custom
 * size, which the spec requires alongside the named ones.
 *
 * A page can be widened at the sides, to write beside a PDF. That is kept apart from its size: the
 * size is still the sheet everything on the page was placed on, a PDF page still fills exactly that,
 * and the point (0, 0) is still its corner. Only the [paper] reaches further, to the left of zero too.
 */
@Serializable
data class PageSize(
    val widthPoints: Float,
    val heightPoints: Float,
    val format: PaperFormat? = null,
    val orientation: Orientation = Orientation.PORTRAIT,
    val spaceLeftPoints: Float = 0f,
    val spaceRightPoints: Float = 0f,
) {
    init {
        require(widthPoints > 0f && heightPoints > 0f) {
            "page must have positive extent, got ${widthPoints}x$heightPoints pt"
        }
        require(spaceLeftPoints >= 0f && spaceRightPoints >= 0f) { "the space at a side cannot be negative" }
    }

    val hasSideSpace: Boolean get() = spaceLeftPoints > 0f || spaceRightPoints > 0f

    /** The whole paper in the page's own coordinates, the space at its sides included. */
    val paper: RectPt get() = RectPt(0f - spaceLeftPoints, 0f, widthPoints + spaceRightPoints, heightPoints)

    /** This size with the space at the sides that [other] has. */
    fun withSideSpaceOf(other: PageSize): PageSize =
        copy(spaceLeftPoints = other.spaceLeftPoints, spaceRightPoints = other.spaceRightPoints)

    fun withOrientation(target: Orientation): PageSize =
        if (target == orientation) this
        else copy(widthPoints = heightPoints, heightPoints = widthPoints, orientation = target)

    companion object {
        fun of(format: PaperFormat, orientation: Orientation = Orientation.PORTRAIT): PageSize {
            val portrait = PageSize(
                widthPoints = Units.mmToPoints(format.widthMm),
                heightPoints = Units.mmToPoints(format.heightMm),
                format = format,
                orientation = Orientation.PORTRAIT,
            )
            return portrait.withOrientation(orientation)
        }

        fun custom(width: Float, height: Float, unit: LengthUnit): PageSize = PageSize(
            widthPoints = unit.toPoints(width),
            heightPoints = unit.toPoints(height),
            format = null,
        )

        val DEFAULT: PageSize = of(PaperFormat.A4)
    }
}

/**
 * Position on an unbounded canvas, as a tile index plus a local offset.
 *
 * A single `Float` cannot carry an infinite canvas. Float32 has 24 bits of mantissa, so once a
 * user pans a few hundred thousand points from the origin, coordinate steps become coarser than a
 * pen sample and strokes visibly quantise. Splitting into an integer tile and a local float keeps
 * precision uniform no matter how far from the origin the user wanders, and it doubles as the
 * spatial key for the tiled renderer in milestone 3.
 */
@Serializable
data class TiledPoint(val tile: Long, val x: Float, val y: Float) {

    val tileX: Int get() = (tile shr 32).toInt()
    val tileY: Int get() = (tile and 0xFFFFFFFFL).toInt()

    fun absoluteX(): Double = tileX.toDouble() * TILE_SIZE_POINTS + x
    fun absoluteY(): Double = tileY.toDouble() * TILE_SIZE_POINTS + y

    companion object {
        /** Tile edge in points. 2048 pt is ~72 cm: big enough that most strokes sit in one tile. */
        const val TILE_SIZE_POINTS: Int = 2048

        fun packTile(tileX: Int, tileY: Int): Long =
            (tileX.toLong() shl 32) or (tileY.toLong() and 0xFFFFFFFFL)

        /** Normalises absolute canvas coordinates so the local offset always lands in [0, tile). */
        fun fromAbsolute(x: Double, y: Double): TiledPoint {
            val tileX = floor(x / TILE_SIZE_POINTS).toInt()
            val tileY = floor(y / TILE_SIZE_POINTS).toInt()
            return TiledPoint(
                tile = packTile(tileX, tileY),
                x = (x - tileX.toDouble() * TILE_SIZE_POINTS).toFloat(),
                y = (y - tileY.toDouble() * TILE_SIZE_POINTS).toFloat(),
            )
        }

        val ORIGIN = TiledPoint(packTile(0, 0), 0f, 0f)
    }
}
