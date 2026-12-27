package com.example.noteapp.ui.note.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.render.PageFrame
import com.example.noteapp.core.render.PagePainter
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dotted paper, which the canvas draws as one piece laid side by side. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DottedPaperTest {

    private class Counting(bitmap: Bitmap) : Canvas(bitmap) {
        var circles = 0
        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
            circles += 1
            super.drawCircle(cx, cy, radius, paint)
        }
    }

    private val black = ArgbColor(0xFF000000.toInt())

    private fun blank() = Bitmap.createBitmap(900, 1_300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

    /** The dots as they were before: one by one. */
    private fun oneByOne(radius: Float, stepX: Float, stepY: Float, columns: Int, rows: Int): Bitmap = blank().also { bitmap ->
        val target = CanvasPaintTarget(Canvas(bitmap))
        for (row in 0 until rows) for (column in 0 until columns) target.fillCircle(21.3f + column * stepX, 17.8f + row * stepY, radius, black)
    }

    private fun Bitmap.darkness(x: Int, y: Int, reach: Int): Int {
        var sum = 0
        for (dy in -reach..reach) for (dx in -reach..reach) sum += 255 - Color.red(getPixel(x + dx, y + dy))
        return sum
    }

    @Test
    fun theDotsAreWhereTheyWereDrawnOneByOne() {
        for ((stepX, stepY) in listOf(9.53f to 9.53f, 14.17f to 24.54f, 23.9f to 23.9f)) {
            val columns = (850 / stepX).toInt()
            val rows = (1_250 / stepY).toInt()
            val canvas = Counting(blank().also { shown = it })
            CanvasPaintTarget(canvas).fillDots(21.3f, 17.8f, stepX, stepY, columns, rows, 1.6f, black)
            assertEquals(0, canvas.circles, "drawn one by one")

            val before = oneByOne(1.6f, stepX, stepY, columns, rows)
            for (row in 0 until rows) for (column in 0 until columns) {
                val x = (21.3f + column * stepX).toInt()
                val y = (17.8f + row * stepY).toInt()
                val was = before.darkness(x, y, 3)
                assertTrue(abs(shown.darkness(x, y, 3) - was) < was / 4, "$stepX, dot $column, $row: ${shown.darkness(x, y, 3)} and it was $was")
            }
            // And none beyond the last of them.
            val right = (21.3f + (columns - 0.5f) * stepX).toInt() + 2
            assertTrue((0 until 1_300).all { y -> (right until 900).all { x -> shown.getPixel(x, y) == Color.WHITE } })
        }
    }

    private lateinit var shown: Bitmap

    /** The whole screen of it seen from as far as it is still drawn: 280 000 dots, once in every frame. */
    @Test
    fun paperSeenFromAfarIsNotDrawnDotByDot() {
        for (pattern in listOf(BackgroundPattern.DOTTED, BackgroundPattern.ISOMETRIC_DOTS)) {
            val background = BackgroundSpec(pattern, spacingMm = 5f)
            val canvas = Counting(blank())
            val frame = PageFrame(0.17f, 3f, 5f, 5_000f, 5_000f, RectPt(0f, 0f, 900f, 1_300f))
            PagePainter.paint(CanvasPaintTarget(canvas), background, background.resolveColors(darkTheme = false), frame)
            assertEquals(0, canvas.circles)
        }
    }

    /** A pinch gives the dots another distance in every frame, and a change of paper another colour. */
    @Test
    fun aPieceIsNotUsedForOtherDots() {
        val target = CanvasPaintTarget()
        fun drawn(with: CanvasPaintTarget, step: Float, radius: Float, color: ArgbColor) = blank().also {
            with.on(Canvas(it)).fillDots(20f, 20f, step, step, 60, 60, radius, color)
        }
        drawn(target, 10f, 1f, black)
        for ((step, radius, color) in listOf(Triple(12f, 1f, black), Triple(12f, 2f, black), Triple(12f, 2f, ArgbColor(0xFFCC0000.toInt())))) {
            assertTrue(drawn(target, step, radius, color).sameAs(drawn(CanvasPaintTarget(), step, radius, color)), "$step $radius")
        }
    }
}
