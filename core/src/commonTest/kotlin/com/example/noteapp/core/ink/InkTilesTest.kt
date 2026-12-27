package com.example.noteapp.core.ink

import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.CoroutineScope

/**
 * When ink is drawn from pictures and what those pictures are, with a "picture" that only remembers
 * which strokes are in it. What they look like is tested where they are painted.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InkTilesTest {

    private class Pic(val strokes: List<LoadedStroke>, val region: InkRegion)

    private var made = 0
    private fun stroke(x: Float, y: Float, long: Float = 6f, brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT) = LoadedStroke(
        id = ObjectId("stroke" + (made++).toString().padStart(10, '0')),
        dataId = "data",
        points = StrokePoints(FloatArray(3) { x + it * long / 2 }, FloatArray(3) { y }),
        storedBrush = brush,
    )

    private inner class Screen(limits: InkTiles.Limits = LIMITS) {
        val time = TestCoroutineScheduler()
        val painted = ArrayList<InkRegion>()
        var ready = 0
        var fails = false
        /** Painting takes a while, and the screen is not still meanwhile. */
        var whilePainting: () -> Unit = {}
        val page = ObjectId("page000000000001")
        val tiles = InkTiles(
            scope = CoroutineScope(StandardTestDispatcher(time)),
            lock = NoOpNoteLock,
            limits = limits,
            onReady = { ready += 1 },
            paint = { strokes, region -> painted += region; whilePainting(); if (fails) null else Pic(strokes, region) },
        )
        var strokes: List<LoadedStroke> = emptyList()
        var without: Set<ObjectId> = emptySet()
        var scale = 1f
        var visible = RectPt(0f, 0f, 300f, 200f)

        fun view() = InkTiles.View(page, strokes, without, scale, visible)
        fun frame(): List<InkPart<Pic>>? = tiles.frame(listOf(view()))[page]

        /** Frames until nothing is being painted any more. */
        fun rest(): List<InkPart<Pic>>? {
            var parts = frame()
            repeat(20) { time.advanceUntilIdle(); parts = frame() }
            return parts
        }

        /** What is seen where [stroke] begins: how often each stroke there is drawn. */
        fun seenAt(parts: List<InkPart<Pic>>, x: Float, y: Float): List<LoadedStroke> = parts.flatMap { part ->
            val clip = part.clip
            if (clip != null && !clip.has(x, y)) return@flatMap emptyList()
            when (part) {
                is InkPart.Picture -> if (part.region.has(x, y)) part.picture.strokes else emptyList()
                is InkPart.Strokes -> part.strokes
            }.filter { it.bounds.contains(x, y) }
        }

        private fun InkRegion.has(x: Float, y: Float) = x * scale >= left && x * scale < left + width && y * scale >= top && y * scale < top + height
    }

    private fun RectPt.contains(x: Float, y: Float) = x in left..right && y in top..bottom

    private fun crowd(count: Int, random: Random = Random(3), wide: Float = 300f, high: Float = 200f) =
        List(count) { stroke(random.nextFloat() * wide, random.nextFloat() * high) }

    private val List<InkPart<Pic>>.pictures get() = filterIsInstance<InkPart.Picture<Pic>>()
    private val List<InkPart<Pic>>.direct get() = filterIsInstance<InkPart.Strokes>()

    @Test
    fun anOrdinaryPageIsNeverDrawnFromPictures() {
        val screen = Screen()
        screen.strokes = crowd(DENSE - 1)
        assertNull(screen.rest())
        assertEquals(0, screen.painted.size, "work done for nothing")
    }

    /** Zoomed in on a corner of a crowded page there is no crowd on the screen. */
    @Test
    fun onlyWhatIsOnTheScreenMakesACrowd() {
        val screen = Screen()
        screen.strokes = crowd(DENSE * 4)
        screen.visible = RectPt(0f, 0f, 30f, 20f)
        assertNull(screen.rest())
    }

    @Test
    fun aCrowdIsDrawnFromItsStrokesUntilThereArePictures() {
        val screen = Screen()
        screen.strokes = crowd(500)
        assertNull(screen.frame(), "there is nothing to show yet, so all of it is drawn")
        val parts = assertNotNull(screen.rest())
        assertEquals(0, parts.direct.size)
        assertTrue(parts.pictures.all { it.region.scale == 1f && it.clip == null })
    }

    /** Few enough to draw in every frame: no blurred ink for them, at any moment of a pinch. */
    @Test
    fun aPageOfWritingStaysSharpWhileItIsZoomed() {
        val screen = Screen(LIMITS.copy(smooth = 500))
        screen.strokes = crowd(450)
        assertEquals(1f, assertNotNull(screen.rest()).pictures.first().region.scale)
        repeat(5) {
            screen.scale *= 0.97f
            assertNull(screen.frame(), "drawn from something else than its strokes")
        }
        assertTrue(assertNotNull(screen.rest()).pictures.all { it.region.scale == screen.scale })
    }

    /** More than a frame has time for, though far from a huge note. */
    @Test
    fun aFullerOneIsZoomedAsPictures() {
        val screen = Screen(LIMITS.copy(smooth = 500))
        screen.strokes = crowd(700)
        screen.rest()
        repeat(5) {
            screen.scale *= 0.97f
            assertEquals(0, assertNotNull(screen.frame(), "every stroke is drawn in every frame").direct.size)
        }
    }

    /** The picture of the whole page is there first, and is not sharp. */
    @Test
    fun aNoteJustOpenedIsNotShownBlurred() {
        val screen = Screen()
        screen.scale = 8f
        screen.visible = RectPt(0f, 0f, 300f, 200f)
        screen.strokes = crowd(700)
        repeat(300) {
            screen.time.advanceTimeBy(1); screen.time.runCurrent()
            assertTrue(screen.frame().orEmpty().pictures.all { it.region.scale == screen.scale }, "frame $it")
        }
        assertNotNull(screen.frame())
    }

    /** Zoomed where there is little, then moved to where there is much: the zoom came to rest long ago. */
    @Test
    fun aCrowdMovedToIsNotShownBlurred() {
        val screen = Screen()
        screen.strokes = crowd(700)
        screen.rest()
        screen.visible = RectPt(1_000f, 0f, 1_300f, 200f)
        screen.frame()
        screen.scale = 8f
        assertNull(screen.rest())
        screen.visible = RectPt(0f, 0f, 300f, 200f)
        assertTrue(screen.frame().orEmpty().pictures.all { it.region.scale == 8f }, "blurred")
        assertNotNull(screen.rest())
    }

    /** Sharp, blurred and sharp again is a flicker; and strokes in between make the fingers wait. */
    @Test
    fun afterAPinchThePicturesStayUntilTheSharpOnesAreThere() {
        val screen = Screen()
        screen.strokes = crowd(700)
        screen.rest()
        screen.scale = 0.9f
        assertNotNull(screen.frame())
        screen.whilePainting = { assertEquals(0, assertNotNull(screen.frame()).direct.size) }
        screen.rest()
        assertEquals(0.9f, assertNotNull(screen.frame()).pictures.first().region.scale)
    }

    /** One frame after the zoom has come to rest, not one at each step of the pinch. */
    @Test
    fun nothingIsPaintedForAZoomThatIsPassingBy() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.painted.clear()
        for (step in 1..10) {
            screen.scale = 1f + step / 3 * 0.05f // held for a moment now and then
            val parts = assertNotNull(screen.frame())
            assertTrue(parts.pictures.all { it.region.scale == 1f }, "the pictures there are, made larger")
            screen.time.advanceTimeBy(16)
        }
        assertEquals(0, screen.painted.size)
        val parts = assertNotNull(screen.rest())
        assertTrue(parts.pictures.isNotEmpty() && parts.pictures.all { it.region.scale == screen.scale })
        assertTrue(screen.painted.all { it.scale == screen.scale })
    }

    /** Half of the screen sharp and half of it not would look like a fault. */
    @Test
    fun aNewZoomIsShownWhenAllOfItIsThere() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.scale = 1.2f
        screen.frame()
        val shown = ArrayList<Float>()
        screen.whilePainting = { screen.frame()?.pictures?.mapTo(shown) { it.region.scale } }
        screen.time.advanceTimeBy(LIMITS.settleMillis + 1)
        var parts = assertNotNull(screen.frame())
        var steps = 0
        while (parts.pictures.none { it.region.scale == 1.2f }) {
            assertTrue(parts.pictures.all { it.region.scale == 1f })
            screen.time.advanceTimeBy(1); screen.time.runCurrent()
            parts = assertNotNull(screen.frame())
            assertTrue(++steps < 50, "it never came")
        }
        assertTrue(parts.pictures.all { it.region.scale == 1.2f })
        assertEquals(setOf(1f), shown.toSet(), "only some of the new ones were there yet")
    }

    @Test
    fun aNewStrokeIsDrawnOverThePictureAndPaintedIntoItOnlyAfterARest() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.painted.clear()

        val new = stroke(50f, 50f)
        screen.strokes = screen.strokes + new
        val parts = assertNotNull(screen.frame())
        assertEquals(listOf(new), parts.direct.flatMap { it.strokes }.distinct())
        assertTrue(new in screen.seenAt(parts, 52f, 50f))
        screen.time.advanceTimeBy(LIMITS.restMillis - 10)
        screen.frame()
        assertEquals(0, screen.painted.size, "painted while the pen may still be writing")

        val rested = assertNotNull(screen.rest())
        assertEquals(0, rested.direct.size)
        assertTrue(screen.painted.isNotEmpty() && screen.painted.size <= 3, "${screen.painted.size} pictures painted for one stroke")
    }

    /** Drawing the screen again for each of them would be for nothing: they are not shown yet. */
    @Test
    fun theScreenIsToldOfANewZoomOnce() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.scale = 1.2f
        screen.frame()
        screen.time.advanceTimeBy(LIMITS.settleMillis + 1)
        screen.painted.clear(); screen.ready = 0
        screen.frame()
        screen.time.runCurrent()
        assertTrue(screen.painted.size > 5, "${screen.painted.size}")
        assertEquals(1, screen.ready)
    }

    /** Hundreds of pictures the size of a stamp cost more than the one of the whole page. */
    @Test
    fun zoomedFarOutThePictureOfThePageStandsIn() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.scale = 0.3f
        assertEquals(1, assertNotNull(screen.frame()).pictures.size)
        screen.scale = 0.5f
        assertTrue(assertNotNull(screen.frame()).pictures.size > 1)
    }

    /** Or it would push out what is on the screen, or be pushed out itself and painted over and over. */
    @Test
    fun whatIsAroundTheScreenIsNotPaintedWithoutRoomForIt() {
        val tile = 64L * 64 * 4
        val screen = Screen(LIMITS.copy(bytes = tile * 45))
        screen.strokes = crowd(4_000, wide = 900f, high = 600f)
        screen.visible = RectPt(300f, 200f, 600f, 400f)
        screen.rest()
        assertTrue(screen.tiles.bytes <= tile * 45, "${screen.tiles.bytes / tile} pictures")
        screen.painted.clear()
        screen.rest()
        assertEquals(0, screen.painted.size)
    }

    /** Written and taken back again: the pictures never had it, so nothing about them is wrong. */
    @Test
    fun aStrokeTakenBackAtOnceNeedsNoPainting() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.painted.clear()
        screen.strokes = screen.strokes + stroke(100f, 100f)
        assertEquals(1, assertNotNull(screen.frame()).direct.sumOf { it.strokes.size })
        screen.strokes = screen.strokes.dropLast(1)
        assertEquals(0, assertNotNull(screen.frame()).direct.size)
        screen.rest()
        assertEquals(0, screen.painted.size)
    }

    @Test
    fun whatIsWrittenAndErasedWhileAPictureIsPaintedIsNotLost() {
        val screen = Screen()
        screen.strokes = crowd(500)
        val erased = screen.strokes[7]
        val written = stroke(100f, 100f)
        var isDone = false
        screen.whilePainting = {
            if (!isDone) { isDone = true; screen.strokes = screen.strokes - erased + written; screen.frame() }
        }
        screen.frame()
        screen.time.runCurrent()
        val parts = assertNotNull(screen.frame())
        assertEquals(0, screen.seenAt(parts, erased.points.x[1], erased.points.y[1]).count { it === erased })
        assertEquals(1, screen.seenAt(parts, written.points.x[1], written.points.y[1]).count { it === written })
    }

    /** Otherwise one frame after a big change would take as long as every frame used to. */
    @Test
    fun aFrameDrawsNoMoreStrokesItselfThanItMay() {
        val screen = Screen(LIMITS.copy(direct = 100))
        screen.strokes = crowd(500)
        screen.rest()
        screen.strokes = screen.strokes.filterIndexed { i, _ -> i % 5 != 0 }
        val drawn = assertNotNull(screen.frame()).direct.sumOf { it.strokes.size }
        assertTrue(drawn in 1..100, "$drawn")
        assertEquals(0, assertNotNull(screen.rest()).direct.size)

        screen.scale = 0.3f
        screen.frame()
        screen.strokes = screen.strokes.filterIndexed { i, _ -> i % 5 != 0 }
        val drawnFarOut = assertNotNull(screen.frame()).direct.sumOf { it.strokes.size }
        assertTrue(drawnFarOut <= 100, "$drawnFarOut zoomed far out")
    }

    @Test
    fun manyNewStrokesDoNotWaitForARest() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.painted.clear()
        screen.strokes = screen.strokes + List(LIMITS.mostOverPicture) { stroke(20f + it / 10f, 20f) }
        screen.frame()
        screen.time.advanceTimeBy(5)
        assertTrue(screen.painted.isNotEmpty())
    }

    /** Drawn over the picture, a highlighter would lie on the writing, and writing on a cover tape. */
    @Test
    fun aStrokeThatGoesUnderOthersIsNotLeftOnTopOfThem() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        val under = stroke(50f, 50f)
        screen.strokes = listOf(under) + screen.strokes
        val parts = assertNotNull(screen.frame())
        val there = parts.direct.first { under in it.strokes }
        assertEquals(under, there.strokes.first())
        assertTrue(there.strokes.size > 1, "it has to be drawn with what lies over it")
    }

    @Test
    fun anErasedStrokeIsGoneInTheSameFrame() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        screen.painted.clear()
        val gone = screen.strokes[250]
        screen.strokes = screen.strokes - gone
        val at = gone.points
        assertTrue(gone !in screen.seenAt(assertNotNull(screen.frame()), at.x[1], at.y[1]))
        assertEquals(0, assertNotNull(screen.rest()).direct.size)
        // The place it was in, and the whole page's after the rest: not the ones it never touched.
        assertTrue(screen.painted.count { it.scale == 1f } <= 2, "${screen.painted}")
    }

    @Test
    fun anErasedStrokeStaysGoneWhenAPinchBegins() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        val erased = screen.strokes[7]
        screen.strokes = screen.strokes - erased
        screen.frame()
        screen.scale = 0.9f
        val parts = assertNotNull(screen.frame())
        assertEquals(0, screen.seenAt(parts, erased.points.x[1], erased.points.y[1]).count { it === erased })
        assertTrue(parts.pictures.isNotEmpty())
    }

    /** Zoomed far out it is the picture of the whole page that is seen, and that takes a while to paint. */
    @Test
    fun anErasedStrokeIsGoneInTheSameFrameZoomedFarOutToo() {
        val screen = Screen()
        screen.strokes = crowd(900)
        screen.rest()
        screen.scale = 0.3f
        assertEquals(1, assertNotNull(screen.frame()).pictures.size)
        val erased = screen.strokes[7]
        screen.strokes = screen.strokes - erased
        val parts = assertNotNull(screen.frame())
        assertEquals(0, screen.seenAt(parts, erased.points.x[1], erased.points.y[1]).count { it === erased })
        assertTrue(parts.direct.sumOf { it.strokes.size } < 900 && parts.pictures.isNotEmpty(), "only what is around it is drawn")
    }

    @Test
    fun whatIsLeftOutIsNotInThePicturesAndComesBack() {
        val screen = Screen()
        screen.strokes = crowd(500)
        val some = screen.strokes[100]
        screen.without = setOf(some.id)
        fun seen(parts: List<InkPart<Pic>>?) = screen.seenAt(assertNotNull(parts), some.points.x[1], some.points.y[1])
        assertTrue(some !in seen(screen.rest()))
        screen.without = emptySet()
        assertTrue(some in seen(screen.frame()))
        assertTrue(some in seen(screen.rest()))
    }

    /** The overlap of the two shows it: one now covers the other, though both were there before. */
    @Test
    fun aStrokeBroughtToTheFrontChangesThePictures() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        val first = screen.strokes.first()
        screen.strokes = screen.strokes.drop(1) + first
        val parts = assertNotNull(screen.rest())
        val picture = parts.pictures.first { first in it.picture.strokes }
        assertEquals(first, picture.picture.strokes.last())
    }

    @Test
    fun aPictureThatCannotBePaintedIsDrawnFromItsStrokes() {
        val screen = Screen()
        screen.fails = true
        screen.strokes = crowd(500)
        val some = screen.strokes[100]
        assertEquals(listOf(some), screen.seenAt(assertNotNull(screen.rest()), some.points.x[1], some.points.y[1]).filter { it === some })
        val tries = screen.painted.size
        screen.rest()
        assertEquals(tries, screen.painted.size, "tried over and over")
    }

    @Test
    fun picturesOutOfSightMakeRoomAndThoseInSightStay() {
        val tile = 64L * 64 * 4
        val screen = Screen(LIMITS.copy(bytes = tile * 40))
        screen.strokes = crowd(6_000, wide = 3_000f)
        for (x in 0..9) {
            screen.visible = RectPt(x * 250f, 0f, x * 250f + 300f, 200f)
            val parts = assertNotNull(screen.rest())
            assertEquals(0, parts.direct.size, "what is on the screen was dropped")
            assertTrue(screen.tiles.bytes <= tile * 40, "${screen.tiles.bytes / tile} pictures held")
        }
    }

    @Test
    fun aSmallPanFindsItsPicturesPainted() {
        val screen = Screen()
        screen.strokes = crowd(3_000, wide = 1_500f)
        screen.rest()
        screen.visible = RectPt(50f, 0f, 350f, 200f)
        assertEquals(0, assertNotNull(screen.frame()).direct.size)
    }

    /** Many pages side by side, each of them ordinary, are as much work as one crowded one. */
    @Test
    fun severalPagesMakeACrowdTogether() {
        val screen = Screen()
        val pages = List(4) { ObjectId("page00000000001$it") }
        val ink = pages.associateWith { crowd(DENSE / 3) }
        val views = pages.map { InkTiles.View(it, ink.getValue(it), emptySet(), 1f, screen.visible) }
        repeat(20) { screen.tiles.frame(views); screen.time.advanceUntilIdle() }
        assertEquals(pages.toSet(), screen.tiles.frame(views).keys)
        assertEquals(emptySet(), screen.tiles.frame(views.take(2)).keys)
    }

    @Test
    fun afterClearingThereIsNothingHeldAndItStartsAgain() {
        val screen = Screen()
        screen.strokes = crowd(500)
        screen.rest()
        assertTrue(screen.tiles.bytes > 0)
        screen.tiles.clear()
        assertEquals(0, screen.tiles.bytes)
        assertNotNull(screen.rest())
    }

    /**
     * Someone writes, erases, pans and zooms while pictures are being painted. In every frame each
     * stroke has to be there once, and after a rest no stroke that is gone may be left anywhere.
     */
    @Test
    fun nothingIsEverMissingOrDrawnTwice() {
        for (seed in 1..12) {
            val random = Random(seed)
            val screen = Screen(LIMITS.copy(bytes = 64L * 64 * 4 * 60, direct = if (seed % 2 == 0) 200 else 5_000))
            screen.strokes = crowd(900, random, wide = 900f, high = 600f)
            val waiting = ArrayDeque(listOf<LoadedStroke>())
            repeat(250) { step ->
                when (random.nextInt(12)) {
                    in 0..3 -> screen.strokes = screen.strokes + stroke(random.nextFloat() * 900, random.nextFloat() * 600, long = 40f)
                    4 -> screen.strokes = listOf(stroke(random.nextFloat() * 900, random.nextFloat() * 600)) + screen.strokes
                    5 -> screen.strokes.random(random).let { screen.strokes = screen.strokes - it; waiting += it }
                    6 -> waiting.removeFirstOrNull()?.let { back -> screen.strokes = screen.strokes.toMutableList().apply { add(random.nextInt(size), back) } }
                    7 -> screen.without = if (screen.without.isEmpty()) screen.strokes.filter { random.nextInt(5) == 0 }.map { it.id }.toSet() else emptySet()
                    8 -> screen.scale = listOf(0.3f, 0.5f, 0.77f, 1f, 1.3f).random(random)
                }
                val left = random.nextFloat() * 500; val top = random.nextFloat() * 300
                if (random.nextInt(3) == 0) screen.visible = RectPt(left, top, left + 300 / screen.scale, top + 200 / screen.scale)
                fun check(parts: List<InkPart<Pic>>, isAtRest: Boolean) {
                    val expected = screen.strokes.filter { it.id !in screen.without }
                    val there = expected.toHashSet()
                    for (stroke in expected.shuffled(random).take(60)) {
                        val x = stroke.points.x[1]; val y = stroke.points.y[1]
                        if (!screen.visible.contains(x, y)) continue
                        val seen = screen.seenAt(parts, x, y)
                        assertEquals(1, seen.count { it === stroke }, "seed $seed, step $step: a stroke drawn so many times")
                        // Where there is no limit to what a frame may draw, what is gone is gone at once.
                        if (seed % 2 == 1) assertTrue(seen.all { it in there }, "seed $seed, step $step: one that is gone is still there")
                        if (isAtRest) assertEquals(expected.filter { it.bounds.contains(x, y) }, seen, "seed $seed, step $step")
                    }
                }
                screen.frame()?.let { check(it, isAtRest = false) }
                when (random.nextInt(6)) {
                    0 -> screen.rest()?.let { check(it, isAtRest = true); assertEquals(0, it.direct.size) }
                    1, 2 -> screen.time.advanceTimeBy(random.nextLong(200))
                    // One picture at a time.
                    else -> screen.time.runCurrent()
                }
                screen.whilePainting = {
                    if (random.nextInt(4) == 0) {
                        if (random.nextBoolean()) screen.strokes += stroke(random.nextFloat() * 900, random.nextFloat() * 600, long = 40f)
                        else screen.strokes = screen.strokes - screen.strokes.random(random)
                        screen.frame()
                    }
                }
            }
        }
    }

    /** A thin line is drawn a pixel wide, however thin, and so reaches beyond where it says it ends. */
    @Test
    fun aPictureTakesInWhatOnlyTouchesItsEdge() {
        val screen = Screen()
        // Just left of the second column of pictures, and seen in its first pixel all the same.
        val edge = stroke(57f, 32f)
        screen.strokes = crowd(500).filter { it.bounds.right < 40f || it.bounds.left > 90f } + edge
        val holds = assertNotNull(screen.rest()).pictures.filter { edge in it.picture.strokes }.map { it.region.left }
        assertTrue(edge.bounds.right > 62f && edge.bounds.right < 64f, "${edge.bounds}")
        assertTrue(64 in holds && 0 in holds, "$holds")
    }

    @Test
    fun picturesFitTogetherOnTheScreen() {
        val random = Random(5)
        repeat(200) {
            val viewport = Viewport(0.2f + random.nextFloat() * 3, random.nextFloat() * 9_000 - 4_500, random.nextFloat() * 900 - 450)
            val scale = if (it % 2 == 0) viewport.scale else 0.2f + random.nextFloat() * 2
            val one = InkRegion(scale, 512 * 3, -512, 512, 512).on(viewport)
            val next = InkRegion(scale, 512 * 4, -512, 512, 512).on(viewport)
            val below = InkRegion(scale, 512 * 3, 0, 512, 512).on(viewport)
            assertEquals(one[2], next[0]); assertEquals(one[3], below[1])
            if (scale == viewport.scale) assertEquals(listOf(512, 512), listOf(one[2] - one[0], one[3] - one[1]), "not at its own size")
        }
        assertContentEquals(intArrayOf(110, 21, 120, 41), InkRegion(1f, 50, 10, 5, 10).on(Viewport(2f, 10.4f, 0.6f)))
    }

    private companion object {
        const val DENSE = 300
        val LIMITS = InkTiles.Limits(dense = DENSE, smooth = DENSE - 1, few = 30, direct = 2_000, tilePixels = 64, largestOverview = 256, smallestOverview = 64, mostOverPicture = 8)
    }
}
