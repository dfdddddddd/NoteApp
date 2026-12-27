package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.PageSize
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ViewportTest {

    @Test
    fun screenAndPageConversionsAreInverses() {
        val random = Random(11)
        repeat(2_000) {
            val viewport = Viewport(
                scale = 0.25f + random.nextFloat() * 7.75f,
                offsetXPx = random.nextFloat() * 2_000f - 1_000f,
                offsetYPx = random.nextFloat() * 2_000f - 1_000f,
            )
            val pageX = random.nextFloat() * 2_000f - 500f
            val pageY = random.nextFloat() * 2_000f - 500f

            assertTrue(
                abs(viewport.toPageX(viewport.toScreenX(pageX)) - pageX) < 0.01f,
                "x round trip failed for $viewport",
            )
            assertTrue(
                abs(viewport.toPageY(viewport.toScreenY(pageY)) - pageY) < 0.01f,
                "y round trip failed for $viewport",
            )
        }
    }

    @Test
    fun fitWidthFillsTheViewAllowingForMargins() {
        val a4 = PageSize.of(PaperFormat.A4)
        val viewport = Viewport.fitWidth(a4.widthPoints, viewWidthPx = 1_200f, marginPx = 24f)

        assertEquals(24f, viewport.offsetXPx)
        // The right edge of the page should land on the far margin.
        assertEquals(
            1_176f,
            viewport.toScreenX(a4.widthPoints),
            absoluteTolerance = 0.5f,
        )
    }

    @Test
    fun fitPageCentresTheWholePage() {
        val a4 = PageSize.of(PaperFormat.A4)
        val viewport = Viewport.fitPage(
            pageWidthPoints = a4.widthPoints,
            pageHeightPoints = a4.heightPoints,
            viewWidthPx = 1_000f,
            viewHeightPx = 1_000f,
        )
        // A4 is taller than wide, so height is the limit and there is slack left and right.
        assertTrue(viewport.offsetXPx > 0f, "page should be centred horizontally")
        assertEquals(0f, viewport.offsetYPx, absoluteTolerance = 0.5f)
        assertTrue(viewport.toScreenY(a4.heightPoints) <= 1_000.5f, "page should fit vertically")
    }

    /** Zooming must feel like moving paper: the point under the fingers stays put. */
    @Test
    fun zoomKeepsTheFocusPointStationary() {
        val viewport = Viewport(scale = 1f, offsetXPx = 30f, offsetYPx = 50f)
        val focusX = 400f
        val focusY = 600f
        val pageXBefore = viewport.toPageX(focusX)
        val pageYBefore = viewport.toPageY(focusY)

        for (factor in listOf(0.5f, 1.5f, 3f)) {
            val zoomed = viewport.zoomedAbout(focusX, focusY, factor)
            assertEquals(pageXBefore, zoomed.toPageX(focusX), absoluteTolerance = 0.01f)
            assertEquals(pageYBefore, zoomed.toPageY(focusY), absoluteTolerance = 0.01f)
        }
    }

    @Test
    fun zoomIsClampedToTheSpecLimits() {
        val viewport = Viewport(scale = 1f)
        assertEquals(Viewport.MAX_SCALE, viewport.zoomedAbout(0f, 0f, 1_000f).scale)
        assertEquals(Viewport.MIN_SCALE, viewport.zoomedAbout(0f, 0f, 0.0001f).scale)
        assertEquals(Viewport.MAX_SCALE, viewport.withScale(99f).scale)
        assertEquals(Viewport.MIN_SCALE, viewport.withScale(0.001f).scale)
    }

    @Test
    fun clampedZoomStillKeepsTheFocusStationary() {
        // At the limit the scale stops changing, and the offset must stop with it rather than
        // drifting - otherwise pinching past the limit slides the page.
        val viewport = Viewport(scale = Viewport.MAX_SCALE, offsetXPx = 10f, offsetYPx = 10f)
        val zoomed = viewport.zoomedAbout(300f, 300f, 2f)
        assertEquals(viewport.offsetXPx, zoomed.offsetXPx, absoluteTolerance = 0.01f)
        assertEquals(viewport.offsetYPx, zoomed.offsetYPx, absoluteTolerance = 0.01f)
    }

    @Test
    fun panningMovesTheOffsetOnly()
    {
        val viewport = Viewport(scale = 2f, offsetXPx = 0f, offsetYPx = 0f)
        val panned = viewport.translatedBy(-100f, -200f)
        assertEquals(2f, panned.scale)
        assertEquals(50f, panned.toPageX(0f), absoluteTolerance = 0.01f)
        assertEquals(100f, panned.toPageY(0f), absoluteTolerance = 0.01f)
    }

    @Test
    fun visibleRectDescribesWhatIsOnScreen() {
        val viewport = Viewport(scale = 2f, offsetXPx = -100f, offsetYPx = -40f)
        val rect = viewport.visiblePageRect(viewWidthPx = 800f, viewHeightPx = 600f)

        assertEquals(50f, rect.left, absoluteTolerance = 0.01f)
        assertEquals(20f, rect.top, absoluteTolerance = 0.01f)
        assertEquals(450f, rect.right, absoluteTolerance = 0.01f)
        assertEquals(320f, rect.bottom, absoluteTolerance = 0.01f)
    }

    @Test
    fun aNonPositiveScaleIsRejected() {
        assertFailsWith<IllegalArgumentException> { Viewport(scale = 0f) }
        assertFailsWith<IllegalArgumentException> { Viewport(scale = -1f) }
    }
}
