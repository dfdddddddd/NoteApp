package com.example.noteapp.ui.note.ink

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.format.StrokePoints
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The stroke under the pen is drawn from pieces that are built once. It has to look like the stroke
 * it is, and it has to really be cheaper - both are checked here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveInkBandsTest {

    private val black = ArgbColor(0xFF000000.toInt())

    private fun brush(pen: PenKind, smoothing: Float = 0.35f) =
        BrushSpec(pen = pen, color = black, sizePoints = 5f, smoothing = smoothing)

    /** Joined-up loops with changing pressure, and a sharp corner now and then. */
    private fun writing(count: Int): StrokePoints {
        fun angle(i: Int) = 2 * PI * i / 45.0
        return StrokePoints(
            x = FloatArray(count) { 30f + it * 0.55f + 14f * cos(angle(it)).toFloat() },
            y = FloatArray(count) {
                60f + 26f * sin(angle(it)).toFloat() + if ((it / 60) % 2 == 0) 0f else 12f
            },
            pressure = FloatArray(count) { 0.5f + 0.4f * sin(it / 17.0).toFloat() },
            timeOffsetsMillis = IntArray(count) { it * 4 },
        )
    }

    private fun StrokePoints.first(count: Int) = StrokePoints(
        x = x.copyOf(count),
        y = y.copyOf(count),
        pressure = pressure?.copyOf(count),
        timeOffsetsMillis = timeOffsetsMillis?.copyOf(count),
    )

    private fun picture(bands: List<InkBand>, brush: BrushSpec = BrushSpec(color = black)): FloatArray {
        val bitmap = ImageBitmap(WIDTH, HEIGHT)
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(WIDTH.toFloat(), HEIGHT.toFloat()),
        ) {
            drawRect(Color.White)
            for (band in bands) drawBand(band, brush, 1f)
        }
        val pixels = bitmap.toPixelMap()
        return FloatArray(WIDTH * HEIGHT) { pixels[it % WIDTH, it / WIDTH].red }
    }

    @Test
    fun theStrokeInPiecesLooksLikeTheStrokeWhole() {
        val points = writing(400)
        for (pen in PenKind.entries) for (smoothing in listOf(0f, 0.35f, 1f)) {
            val brush = brush(pen, smoothing)
            val bands = LiveInkBands()
            // Fed as a pen feeds it, a few samples at a time, so that pieces are cut along the way.
            var last = emptyList<InkBand>()
            for (count in 3..400 step 5) last = bands.bandsFor("a", points.first(count), brush, false, 0f)
            val shown = points.first(398)
            val whole = picture(InkPathCache.buildBands(shown, brush), brush)
            val pieces = picture(last, brush)
            val worst = whole.indices.maxOf { abs(whole[it] - pieces[it]) }
            // Where two pieces overlap an edge pixel is laid down twice, and is a shade darker.
            assertTrue(worst < if (brush.textured) 0.5f else 0.35f, "$pen at $smoothing: a pixel differs by $worst")
            val differing = whole.indices.count { abs(whole[it] - pieces[it]) > 0.1f }
            assertTrue(differing <= if (brush.textured) 80 else 40, "$pen at $smoothing: $differing pixels differ")
        }
    }

    @Test
    fun aDashedStrokeInPiecesHasItsDashesWhereTheWholeOneHasThem() {
        val points = writing(400)
        for (kind in LineKind.entries) {
            val brush = brush(PenKind.BALLPOINT).copy(sizePoints = 3f, line = LinePattern(kind, 12f, 6f))
            val bands = LiveInkBands()
            var last = emptyList<InkBand>()
            for (count in 3..400 step 5) last = bands.bandsFor("a", points.first(count), brush, false, 0f)
            val whole = picture(InkPathCache.buildBands(points.first(398), brush), brush)
            val pieces = picture(last, brush)
            assertTrue(whole.count { it < 0.2f } > 150, "$kind: ${whole.count { it < 0.2f }} dark pixels")
            val differing = whole.indices.count { abs(whole[it] - pieces[it]) > 0.35f }
            assertTrue(differing <= 6, "$kind: $differing pixels differ")
        }
    }

    @Test
    fun aPencilLineIsRoughAndThinnerAtItsEdges() {
        val line = StrokePoints(FloatArray(40) { 20f + it * 4f }, FloatArray(40) { 60f })
        val pencil = brush(PenKind.PENCIL).copy(sizePoints = 20f, opacity = 1f)
        val drawn = picture(InkPathCache.buildBands(line, pencil), pencil)
        fun row(y: Int) = (40 until 160).map { drawn[y * WIDTH + it] }
        val middle = row(60)
        val edge = row(69)
        assertTrue(middle.average() < 0.25, "the middle is ${middle.average()}")
        assertTrue(edge.average() > middle.average() + 0.3, "the edge is ${edge.average()}")
        assertTrue(edge.max() - edge.min() > 0.5f, "the edge has no grain")
        // And another pen has none.
        val pen = brush(PenKind.BALLPOINT).copy(sizePoints = 20f)
        val even = picture(InkPathCache.buildBands(line, pen), pen)
        assertEquals(1, (40 until 160).map { even[60 * WIDTH + it] }.distinct().size)
    }

    @Test
    fun aLongStrokeCostsNoMoreThanAShortOne() {
        val points = writing(1_200)
        for (pen in listOf(PenKind.BALLPOINT, PenKind.PENCIL)) {
            val bands = LiveInkBands()
            var worst = 0
            for (count in 4..1_200 step 4) {
                bands.bandsFor("a", points.first(count), brush(pen), false, 25f)
                worst = maxOf(worst, bands.samplesBuilt)
            }
            assertTrue(worst < 3 * LiveInkBands.PIECE_SAMPLES, "$pen: $worst samples built in one frame")
        }
    }

    @Test
    fun aFinishedPieceIsTheSamePathEveryFrame() {
        val points = writing(300)
        val bands = LiveInkBands()
        val brush = brush(PenKind.BALLPOINT)
        val earlier = bands.bandsFor("a", points.first(200), brush, false, 25f).first().path
        assertSame(earlier, bands.bandsFor("a", points.first(300), brush, false, 25f).first().path)
        // And another stroke starts with none of it.
        val other = bands.bandsFor("b", points.first(300), brush, false, 25f).first().path
        assertNotSame(earlier, other)
    }

    /** Drawn whole, or every place two pieces meet would be a dark spot. */
    @Test
    fun translucentInkIsNotCutUp() {
        val points = writing(300)
        val highlighter = brush(PenKind.HIGHLIGHTER).copy(opacity = 0.4f)
        assertEquals(1, LiveInkBands().bandsFor("a", points, highlighter, false, 0f).size)
        val seeThrough = brush(PenKind.BALLPOINT).copy(color = ArgbColor(0x80000000.toInt()))
        assertEquals(1, LiveInkBands().bandsFor("a", points, seeThrough, false, 0f).size)
    }

    @Test
    fun aShapeIsDrawnAsItIsAndTheStrokeCarriesOnAfterIt() {
        val points = writing(300)
        val brush = brush(PenKind.BALLPOINT)
        val square = StrokePoints(floatArrayOf(10f, 90f, 90f, 10f, 10f), floatArrayOf(10f, 10f, 90f, 90f, 10f))
        val bands = LiveInkBands()
        bands.bandsFor("a", points.first(200), brush, false, 25f)
        val shape = picture(bands.bandsFor("a", square, brush, true, 25f))
        assertTrue(shape.contentEquals(picture(InkPathCache.buildBands(square, brush))))
        // The pen moved on: the shape goes and the stroke is all there again.
        val after = picture(bands.bandsFor("a", points, brush, false, 0f))
        val whole = picture(InkPathCache.buildBands(points, brush))
        assertTrue(whole.indices.count { abs(whole[it] - after[it]) > 0.1f } <= 40)
    }

    private companion object {
        const val WIDTH = 300
        const val HEIGHT = 130
    }
}
