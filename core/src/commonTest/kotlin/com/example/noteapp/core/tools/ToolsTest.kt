package com.example.noteapp.core.tools

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.ColorMath
import com.example.noteapp.core.doc.PenKind
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ToolPaletteTest {

    @Test
    fun aNewInstallHasUsablePens() {
        val palette = ToolPalette()
        assertTrue(palette.favourites.isNotEmpty())
        assertTrue(palette.favourites.size <= ToolPalette.MAX_FAVOURITES)
        assertEquals(PenKind.BALLPOINT, palette.activePen.pen)
        assertTrue(
            palette.favourites.any { it.brush.pen == PenKind.HIGHLIGHTER },
            "a highlighter should be one tap away",
        )
    }

    @Test
    fun editingTheActivePenUpdatesThatSlotOnly() {
        val palette = ToolPalette()
        val before = palette.favourites[1].brush
        val updated = palette.withActiveBrush(
            palette.activePen.copy(sizePoints = 9f, color = ArgbColor.WHITE),
        )

        assertEquals(9f, updated.activePen.sizePoints)
        assertEquals(before, updated.favourites[1].brush, "a different slot was changed")
    }

    /** Ten is a product decision: a bar you have to scroll is no longer one-tap. */
    @Test
    fun favouritesAreCappedAtTen() {
        var palette = ToolPalette(favourites = emptyList())
        repeat(15) { palette = palette.withFavouriteAdded(BrushSpec.of(PenKind.BRUSH)) }
        assertEquals(ToolPalette.MAX_FAVOURITES, palette.favourites.size)
    }

    @Test
    fun reorderingKeepsTheSamePenActive() {
        val palette = ToolPalette().copy(activeFavouriteIndex = 3)
        val activeId = palette.favourites[3].id

        val moved = palette.withFavouriteMoved(from = 3, to = 0)
        assertEquals(activeId, moved.favourites[moved.activeFavouriteIndex].id)
        assertEquals(0, moved.activeFavouriteIndex)
    }

    @Test
    fun removingAFavouriteKeepsTheIndexInRange() {
        val palette = ToolPalette().copy(activeFavouriteIndex = 4)
        val removed = palette.withFavouriteRemoved(palette.favourites[4].id)

        assertEquals(4, removed.favourites.size)
        assertTrue(removed.activeFavouriteIndex in removed.favourites.indices)
    }

    @Test
    fun removingTheLastFavouriteRestoresDefaults() {
        var palette = ToolPalette(favourites = listOf(ToolPalette.defaultFavourites().first()))
        palette = palette.withFavouriteRemoved(palette.favourites.first().id)
        assertTrue(palette.favourites.isNotEmpty(), "the bar must never be empty")
    }

    @Test
    fun recentColoursAreOrderedByUseAndDeduplicated() {
        var palette = ToolPalette()
        val red = ArgbColor.parse("#FFD32F2F")
        val blue = ArgbColor.parse("#FF1976D2")

        palette = palette.withRecentColor(red).withRecentColor(blue).withRecentColor(red)

        assertEquals(listOf(red.packed, blue.packed), palette.recentColors.map { it.packed })
    }

    @Test
    fun recentColoursAreCapped() {
        var palette = ToolPalette()
        repeat(40) { index ->
            palette = palette.withRecentColor(ArgbColor.of(255, index, index, index))
        }
        assertEquals(ToolPalette.MAX_RECENT_COLORS, palette.recentColors.size)
    }

    @Test
    fun anEmptyPaletteStillOffersAPen() {
        assertEquals(BrushSpec.DEFAULT_BALLPOINT, ToolPalette(favourites = emptyList()).activePen)
    }

    @Test
    fun theWholePaletteRoundTripsThroughJson() {
        val palette = ToolPalette()
            .withRecentColor(ArgbColor.parse("#8012AB34"))
            .withFavouriteAdded(BrushSpec.of(PenKind.CALLIGRAPHY), Random(1))
            .copy(
                eraser = EraserSettings(
                    mode = EraserMode.PARTIAL,
                    sizePoints = 40f,
                    highlighterOnly = true,
                ),
                savedPalettes = listOf(ColorPalette("Mine", listOf(ArgbColor.BLACK))),
            )

        val encoded = NoteJson.encodeToString(ToolPalette.serializer(), palette)
        assertEquals(palette, NoteJson.decodeFromString(ToolPalette.serializer(), encoded))
    }

    @Test
    fun toolsRoundTripThroughJson() {
        val tools = listOf(
            Tool.Pen(BrushSpec.of(PenKind.FOUNTAIN)),
            Tool.Eraser(EraserSettings(mode = EraserMode.PARTIAL)),
            Tool.Lasso,
            Tool.Text,
            Tool.Pan,
        )
        for (tool in tools) {
            val encoded = NoteJson.encodeToString(Tool.serializer(), tool)
            assertEquals(tool, NoteJson.decodeFromString(Tool.serializer(), encoded), "for $tool")
        }
    }

    @Test
    fun onlyPenAndEraserMarkThePage() {
        assertTrue(Tool.Pen(BrushSpec.DEFAULT_BALLPOINT).marksThePage)
        assertTrue(Tool.Eraser(EraserSettings()).marksThePage)
        assertTrue(!Tool.Pan.marksThePage)
        assertTrue(!Tool.Lasso.marksThePage)
    }

    @Test
    fun eraserRadiusIsHalfItsSize() {
        assertEquals(12f, EraserSettings(sizePoints = 24f).radiusPoints)
    }

    @Test
    fun everyPenKindHasSaneDefaults() {
        for (kind in PenKind.entries) {
            val brush = BrushSpec.of(kind)
            assertTrue(brush.sizePoints > 0f, "$kind has no width")
            assertTrue(brush.opacity in 0f..1f, "$kind opacity out of range")
            assertTrue(brush.pressureResponse in 0f..1f, "$kind pressure response out of range")
            assertTrue(brush.tiltResponse in 0f..1f, "$kind tilt response out of range")
            assertTrue(brush.smoothing in 0f..1f, "$kind smoothing out of range")
        }
        assertTrue(BrushSpec.of(PenKind.HIGHLIGHTER).drawsBeneathInk)
        assertTrue(BrushSpec.of(PenKind.PENCIL).textured)
        assertTrue(!BrushSpec.of(PenKind.BALLPOINT).drawsBeneathInk)
    }
}

class ColorMathTest {

    @Test
    fun hsvRoundTripsForEveryHue() {
        val random = Random(99)
        repeat(2_000) {
            val original = ArgbColor.of(
                255,
                random.nextInt(256),
                random.nextInt(256),
                random.nextInt(256),
            )
            val hsv = ColorMath.toHsv(original)
            val back = ColorMath.fromHsv(hsv.hue, hsv.saturation, hsv.value, original.alpha)
            // One step of rounding per channel is the most that can be lost.
            assertTrue(abs(back.red - original.red) <= 1, "red drifted: $original -> $back")
            assertTrue(abs(back.green - original.green) <= 1, "green drifted: $original -> $back")
            assertTrue(abs(back.blue - original.blue) <= 1, "blue drifted: $original -> $back")
            assertEquals(original.alpha, back.alpha)
        }
    }

    @Test
    fun greysHaveNoSaturation() {
        for (level in listOf(0, 64, 128, 255)) {
            val hsv = ColorMath.toHsv(ArgbColor.of(255, level, level, level))
            assertEquals(0f, hsv.saturation, absoluteTolerance = 1e-5f)
            assertEquals(level / 255f, hsv.value, absoluteTolerance = 1e-2f)
        }
    }

    @Test
    fun primariesLandOnTheExpectedHues() {
        assertEquals(0f, ColorMath.toHsv(ArgbColor.of(255, 255, 0, 0)).hue, absoluteTolerance = 0.5f)
        assertEquals(120f, ColorMath.toHsv(ArgbColor.of(255, 0, 255, 0)).hue, absoluteTolerance = 0.5f)
        assertEquals(240f, ColorMath.toHsv(ArgbColor.of(255, 0, 0, 255)).hue, absoluteTolerance = 0.5f)
    }

    @Test
    fun hueWrapsRatherThanClamping() {
        assertEquals(
            ColorMath.fromHsv(10f, 1f, 1f).packed,
            ColorMath.fromHsv(370f, 1f, 1f).packed,
        )
        assertEquals(
            ColorMath.fromHsv(350f, 1f, 1f).packed,
            ColorMath.fromHsv(-10f, 1f, 1f).packed,
        )
    }

    @Test
    fun contrastingInkIsReadable() {
        assertEquals(ArgbColor.BLACK, ColorMath.contrastingInk(ArgbColor.WHITE))
        assertEquals(ArgbColor.WHITE, ColorMath.contrastingInk(ArgbColor.BLACK))
        // Saturated yellow is light: it needs dark text, which naive brightness gets wrong.
        assertEquals(ArgbColor.BLACK, ColorMath.contrastingInk(ArgbColor.of(255, 255, 235, 59)))
        assertEquals(ArgbColor.WHITE, ColorMath.contrastingInk(ArgbColor.of(255, 26, 58, 107)))
    }

    @Test
    fun flatteningHonoursAlpha() {
        val halfRedOnWhite = ColorMath.flatten(
            ArgbColor.of(128, 255, 0, 0),
            ArgbColor.WHITE,
        )
        assertEquals(255, halfRedOnWhite.alpha)
        assertTrue(halfRedOnWhite.green in 120..135, "expected a pink, got $halfRedOnWhite")

        assertEquals(
            ArgbColor.WHITE.packed,
            ColorMath.flatten(ArgbColor.TRANSPARENT, ArgbColor.WHITE).packed,
        )
        assertNotEquals(
            ArgbColor.WHITE.packed,
            ColorMath.flatten(ArgbColor.BLACK, ArgbColor.WHITE).packed,
        )
    }
}

/**
 * The swatch grid a device asked to be bigger.
 *
 * Generated rather than written out, so what is worth testing is that the generator produces a
 * palette and not a list of near-identical greys: every entry distinct, opaque, and each hue's
 * five shades genuinely light to dark.
 */
class SwatchPaletteTest {

    @Test
    fun theFullPaletteIsBiggerThanThePenPaletteAndHasNoDuplicates() {
        val full = ToolPalette.fullSwatches()

        assertTrue(full.size > ToolPalette.defaultSwatches().size * 4, "only ${full.size} swatches")
        assertEquals(full.size, full.distinct().size, "the palette repeats itself")
    }

    @Test
    fun everySwatchIsOpaque() {
        // A transparent swatch in a grid is indistinguishable from the one next to it.
        assertTrue(ToolPalette.fullSwatches().all { it.alpha == 0xFF })
    }

    @Test
    fun aHuesShadesRunLightToDark() {
        val full = ToolPalette.fullSwatches()
        // The greys come first, then each hue in runs of five.
        val firstHue = full.drop(7).take(5)
        val brightness = firstHue.map { it.red + it.green + it.blue }

        assertEquals(brightness.sortedDescending(), brightness, "the shades are not in order")
    }

    @Test
    fun theGreyscaleRunsFromBlackToWhite() {
        val greys = ToolPalette.fullSwatches().take(7)

        assertEquals(ArgbColor.BLACK, greys.first())
        assertEquals(ArgbColor.WHITE, greys.last())
        assertTrue(greys.all { it.red == it.green && it.green == it.blue }, "not grey: $greys")
    }

    @Test
    fun mixingTowardsWhiteAndBlackKeepsTheAlpha() {
        val half = ArgbColor.of(0x80, 0x20, 0x40, 0x60)

        assertEquals(0x80, half.mixed(0.5f).alpha)
        assertEquals(0x80, half.mixed(-0.5f).alpha)
    }

    @Test
    fun mixingAllTheWayReachesWhiteAndBlack() {
        val colour = ArgbColor.of(0xFF, 0x20, 0x40, 0x60)

        assertEquals(ArgbColor.WHITE, colour.mixed(1f))
        assertEquals(ArgbColor.BLACK, colour.mixed(-1f))
        assertEquals(colour, colour.mixed(0f))
    }
}

