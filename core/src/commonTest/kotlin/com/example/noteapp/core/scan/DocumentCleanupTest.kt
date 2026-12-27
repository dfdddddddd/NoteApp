package com.example.noteapp.core.scan

import com.example.noteapp.core.scan.SyntheticPhotos.rgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DocumentCleanupTest {

    private fun red(p: Int) = (p shr 16) and 0xFF
    private fun green(p: Int) = (p shr 8) and 0xFF
    private fun blue(p: Int) = p and 0xFF

    /** A page with ink blocks, lit by a gradient that falls from full to [darkest] across the width. */
    private fun shadowed(darkest: Float, paper: Int = rgb(240, 240, 240), ink: Int = rgb(30, 30, 30)): ArgbImage {
        val w = 200
        val h = 160
        val pixels = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val light = 1f - (1f - darkest) * x / (w - 1)
            val isInk = (y / 20) % 2 == 1 && x in 20..180 && (x / 8) % 2 == 0
            val base = if (isInk) ink else paper
            pixels[y * w + x] = rgb(
                (red(base) * light).toInt(), (green(base) * light).toInt(), (blue(base) * light).toInt(),
            )
        }
        return ArgbImage(w, h, pixels)
    }

    private fun isInkSite(x: Int, y: Int) = (y / 20) % 2 == 1 && x in 20..180 && (x / 8) % 2 == 0

    @Test
    fun aShadowAcrossThePageIsEvenedOut() {
        val before = shadowed(darkest = 0.5f)
        val after = DocumentCleanup.evenOut(before)

        // Paper at the dark end was about half as bright as at the light end; now both are white.
        val lightEnd = after.pixels[10 * 200 + 5]
        val darkEnd = after.pixels[10 * 200 + 195]
        assertTrue(red(lightEnd) >= 240 && red(darkEnd) >= 240, "paper is ${red(lightEnd)} and ${red(darkEnd)}")
        assertTrue(red(before.pixels[10 * 200 + 195]) < 150, "the test shadow was too weak to mean anything")
    }

    @Test
    fun inkStaysDarkWhereverTheLightFell() {
        val after = DocumentCleanup.evenOut(shadowed(darkest = 0.5f))
        var checked = 0
        for (y in 0 until 160) for (x in 24..176) {
            if (!isInkSite(x, y) || !isInkSite(x - 3, y) || !isInkSite(x + 3, y)) continue
            checked += 1
            assertTrue(red(after.pixels[y * 200 + x]) < 100, "ink at ($x,$y) came out ${red(after.pixels[y * 200 + x])}")
        }
        assertTrue(checked > 100)
    }

    /** Dividing by the same estimate for every channel is what keeps a red pen red. */
    @Test
    fun colouredInkKeepsItsColour() {
        val before = shadowed(darkest = 0.8f, ink = rgb(200, 30, 30))

        val after = DocumentCleanup.evenOut(before)

        var checked = 0
        for (y in 0 until 160) for (x in 24..176) {
            if (!isInkSite(x, y) || !isInkSite(x - 3, y) || !isInkSite(x + 3, y)) continue
            val p = after.pixels[y * 200 + x]
            checked += 1
            assertTrue(red(p) > green(p) + 60 && red(p) > blue(p) + 60, "ink lost its red: ($x,$y)=${red(p)},${green(p)},${blue(p)}")
        }
        assertTrue(checked > 100)
    }

    @Test
    fun aTintOnThePaperIsRemovedInEveryChannel() {
        // A strongly orange lamp: each channel is a different fraction of white, so a cast that
        // survives in any one of them shows.
        val tinted = shadowed(darkest = 1f, paper = rgb(240, 190, 150))
        val after = DocumentCleanup.evenOut(tinted)

        val p = after.pixels[10 * 200 + 100]
        assertTrue(
            red(p) >= 235 && green(p) >= 235 && blue(p) >= 235,
            "paper is still tinted: ${red(p)},${green(p)},${blue(p)}",
        )
    }

    @Test
    fun blackAndWhiteIsOnlyBlackAndWhite() {
        val after = DocumentCleanup.apply(shadowed(darkest = 0.5f), ScanFilter.BLACK_AND_WHITE)

        val values = after.pixels.toSet()
        assertEquals(setOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), values)
        assertEquals(0xFFFFFFFF.toInt(), after.pixels[10 * 200 + 195], "shaded paper should be white")
        assertEquals(0xFF000000.toInt(), after.pixels[30 * 200 + 35], "ink should be black")
    }

    @Test
    fun theOriginalFilterChangesNothing() {
        val photo = shadowed(darkest = 0.5f)
        assertSame(photo, DocumentCleanup.apply(photo, ScanFilter.ORIGINAL))
    }

    @Test
    fun theResultIsOpaque() {
        val after = DocumentCleanup.evenOut(shadowed(darkest = 0.6f))
        assertTrue(after.pixels.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun aTinyImageDoesNotCrash() {
        val tiny = ArgbImage(3, 2, IntArray(6) { rgb(200, 200, 200) })
        assertEquals(6, DocumentCleanup.evenOut(tiny).pixels.size)
        val one = ArgbImage(1, 1, intArrayOf(rgb(10, 10, 10)))
        assertEquals(1, DocumentCleanup.apply(one, ScanFilter.BLACK_AND_WHITE).pixels.size)
    }

    @Test
    fun aVeryDarkPhotoIsNotAmplifiedIntoNoise() {
        // Near-black everywhere: the estimate is floored, so nothing is multiplied by a huge number.
        val dark = ArgbImage(40, 40, IntArray(1600) { rgb(3, 3, 3) })
        val after = DocumentCleanup.evenOut(dark)
        assertTrue(after.pixels.all { red(it) < 60 }, "a black photo came out bright")
    }
}
