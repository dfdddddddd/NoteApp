package com.example.noteapp.core.doc

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GeometryTest {

    @Test
    fun a4IsTheRealA4() {
        val a4 = PageSize.of(PaperFormat.A4)
        // 210 x 297 mm in points, to within a rounding step.
        assertTrue(abs(a4.widthPoints - 595.2756f) < 0.01f, "A4 width was ${a4.widthPoints}")
        assertTrue(abs(a4.heightPoints - 841.8898f) < 0.01f, "A4 height was ${a4.heightPoints}")
    }

    @Test
    fun usSizesConvertToWholePoints() {
        val letter = PageSize.of(PaperFormat.LETTER)
        assertEquals(612f, letter.widthPoints)
        assertEquals(792f, letter.heightPoints)

        val legal = PageSize.of(PaperFormat.LEGAL)
        assertEquals(612f, legal.widthPoints)
        assertEquals(1008f, legal.heightPoints)

        val tabloid = PageSize.of(PaperFormat.TABLOID)
        assertEquals(792f, tabloid.widthPoints)
        assertEquals(1224f, tabloid.heightPoints)
    }

    @Test
    fun everyPaperFormatIsPortraitByDefaultAndPositive() {
        for (format in PaperFormat.entries) {
            val size = PageSize.of(format)
            assertTrue(size.widthPoints > 0f && size.heightPoints > 0f, "$format has no extent")
            assertTrue(
                size.heightPoints > size.widthPoints,
                "$format should be taller than it is wide in portrait",
            )
        }
    }

    @Test
    fun landscapeSwapsTheAxes() {
        val portrait = PageSize.of(PaperFormat.A4)
        val landscape = PageSize.of(PaperFormat.A4, Orientation.LANDSCAPE)
        assertEquals(portrait.widthPoints, landscape.heightPoints)
        assertEquals(portrait.heightPoints, landscape.widthPoints)
        assertEquals(Orientation.LANDSCAPE, landscape.orientation)

        // Asking for the orientation it already has must change nothing.
        assertEquals(landscape, landscape.withOrientation(Orientation.LANDSCAPE))
    }

    @Test
    fun customSizesAcceptMillimetresAndInches() {
        val metric = PageSize.custom(100f, 150f, LengthUnit.MILLIMETRES)
        assertTrue(abs(metric.widthPoints - 283.4646f) < 0.01f)
        assertEquals(null, metric.format)

        val imperial = PageSize.custom(4f, 6f, LengthUnit.INCHES)
        assertEquals(288f, imperial.widthPoints)
        assertEquals(432f, imperial.heightPoints)
    }

    @Test
    fun zeroSizedPagesAreRejected() {
        assertFailsWith<IllegalArgumentException> { PageSize(0f, 100f) }
        assertFailsWith<IllegalArgumentException> { PageSize(100f, -1f) }
    }

    @Test
    fun unitConversionsAreInverses() {
        for (mm in listOf(1f, 5f, 7f, 25.4f, 210f, 297f)) {
            assertTrue(abs(Units.pointsToMm(Units.mmToPoints(mm)) - mm) < 1e-3f)
        }
        for (inches in listOf(0.5f, 1f, 8.5f, 11f)) {
            assertEquals(inches, Units.pointsToInches(Units.inchesToPoints(inches)))
        }
    }

    @Test
    fun tiledPointsNormaliseIntoTheirTile() {
        val size = TiledPoint.TILE_SIZE_POINTS
        val point = TiledPoint.fromAbsolute(size * 3.25, size * -2.5)

        assertEquals(3, point.tileX)
        assertEquals(-3, point.tileY, "negative coordinates must floor, not truncate")
        assertTrue(point.x >= 0f && point.x < size.toFloat(), "local x was ${point.x}")
        assertTrue(point.y >= 0f && point.y < size.toFloat(), "local y was ${point.y}")
    }

    @Test
    fun tiledPointsRoundTripThroughAbsoluteCoordinates() {
        val random = Random(3)
        repeat(2_000) {
            val x = random.nextDouble(-5_000_000.0, 5_000_000.0)
            val y = random.nextDouble(-5_000_000.0, 5_000_000.0)
            val point = TiledPoint.fromAbsolute(x, y)
            assertTrue(abs(point.absoluteX() - x) < 0.01, "x $x -> ${point.absoluteX()}")
            assertTrue(abs(point.absoluteY() - y) < 0.01, "y $y -> ${point.absoluteY()}")
        }
    }

    /**
     * The reason tiling exists: a bare Float loses sub-pen precision far from the origin, while a
     * tile index plus a local Float does not.
     */
    @Test
    fun tilingKeepsPrecisionFarFromTheOrigin() {
        val far = 4_000_000.0
        val naive = far.toFloat()
        val naiveStep = (far + 0.05).toFloat() - naive
        assertEquals(0f, naiveStep, "a bare Float should be unable to represent a 0.05 pt step here")

        val tiled = TiledPoint.fromAbsolute(far, far)
        val tiledNudged = TiledPoint.fromAbsolute(far + 0.05, far)
        assertTrue(
            abs(tiledNudged.absoluteX() - tiled.absoluteX()) > 0.01,
            "tiled coordinates must still resolve a 0.05 pt step far from the origin",
        )
    }

    @Test
    fun tilePackingSurvivesNegativeIndices() {
        for (x in listOf(-100_000, -1, 0, 1, 100_000)) {
            for (y in listOf(-100_000, -1, 0, 1, 100_000)) {
                val point = TiledPoint(TiledPoint.packTile(x, y), 0f, 0f)
                assertEquals(x, point.tileX, "tileX for ($x,$y)")
                assertEquals(y, point.tileY, "tileY for ($x,$y)")
            }
        }
    }

    @Test
    fun rectangleOperations() {
        val a = RectPt(0f, 0f, 10f, 10f)
        val b = RectPt(5f, 5f, 20f, 20f)
        assertTrue(a.intersects(b))
        assertTrue(a.contains(5f, 5f))
        assertEquals(RectPt(0f, 0f, 20f, 20f), a.union(b))
        assertEquals(RectPt(-1f, -1f, 11f, 11f), a.inflate(1f))
        assertEquals(10f, a.width)

        val disjoint = RectPt(100f, 100f, 110f, 110f)
        assertTrue(!a.intersects(disjoint))
    }

    @Test
    fun boundsOfPointsIsTight() {
        val bounds = RectPt.ofPoints(
            floatArrayOf(3f, -4f, 10f),
            floatArrayOf(7f, 2f, -5f),
        )
        assertEquals(RectPt(-4f, -5f, 10f, 7f), bounds)
        assertEquals(RectPt.EMPTY, RectPt.ofPoints(FloatArray(0), FloatArray(0)))
    }

    @Test
    fun colourParsingAndFormatting() {
        assertEquals(ArgbColor(0xFF112233.toInt()), ArgbColor.parse("#FF112233"))
        assertEquals(ArgbColor(0xFF112233.toInt()), ArgbColor.parse("112233"))
        assertEquals("#FF112233", ArgbColor.parse("#112233").toHex())
        assertEquals("#80FF0000", ArgbColor.of(0x80, 0xFF, 0, 0).toHex())

        val colour = ArgbColor.parse("#FF3366CC")
        assertEquals(0xFF, colour.alpha)
        assertEquals(0x33, colour.red)
        assertEquals(0x66, colour.green)
        assertEquals(0xCC, colour.blue)

        assertFailsWith<IllegalArgumentException> { ArgbColor.parse("#ABC") }
        assertFailsWith<IllegalArgumentException> { ArgbColor.parse("not a colour") }
    }

    @Test
    fun colourAlphaHelpers() {
        val opaque = ArgbColor.BLACK
        assertEquals(0x80, opaque.withAlpha(0x80).alpha)
        assertEquals(0x7F, opaque.scaleAlpha(0.5f).alpha)
        assertEquals(0, opaque.scaleAlpha(0f).alpha)
        // Out-of-range opacity is clamped rather than wrapping round.
        assertEquals(0xFF, opaque.scaleAlpha(5f).alpha)
    }

    @Test
    fun highlighterDrawsBeneathInk() {
        assertTrue(BrushSpec.DEFAULT_HIGHLIGHTER.drawsBeneathInk)
        assertTrue(!BrushSpec.DEFAULT_BALLPOINT.drawsBeneathInk)
    }
}
