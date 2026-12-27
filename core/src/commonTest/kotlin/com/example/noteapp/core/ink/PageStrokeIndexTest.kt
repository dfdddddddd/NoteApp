package com.example.noteapp.core.ink

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageStrokeIndexTest {

    private fun id(name: String) = ObjectId(name.padEnd(16, '0'))

    @Test
    fun findsObjectsOverlappingTheQuery() {
        val index = PageStrokeIndex(cellSizePoints = 50f)
        index.put(id("a"), RectPt(0f, 0f, 10f, 10f))
        index.put(id("b"), RectPt(200f, 200f, 210f, 210f))

        assertEquals(setOf(id("a")), index.candidates(RectPt(5f, 5f, 6f, 6f)))
        assertEquals(setOf(id("b")), index.candidates(RectPt(205f, 205f, 206f, 206f)))
        assertTrue(index.candidates(RectPt(1000f, 1000f, 1001f, 1001f)).isEmpty())
    }

    @Test
    fun putReplacesAnExistingEntry() {
        val index = PageStrokeIndex(cellSizePoints = 50f)
        index.put(id("a"), RectPt(0f, 0f, 10f, 10f))
        index.put(id("a"), RectPt(500f, 500f, 510f, 510f))

        assertEquals(1, index.size)
        assertTrue(index.candidates(RectPt(0f, 0f, 20f, 20f)).isEmpty(), "stale entry left behind")
        assertEquals(setOf(id("a")), index.candidates(RectPt(500f, 500f, 520f, 520f)))
    }

    @Test
    fun removeForgetsTheObjectAndItsCells() {
        val index = PageStrokeIndex(cellSizePoints = 20f)
        // Spans many cells, so a sloppy removal would leave entries behind.
        index.put(id("a"), RectPt(0f, 0f, 200f, 200f))
        index.remove(id("a"))

        assertEquals(0, index.size)
        assertFalse(index.contains(id("a")))
        assertTrue(index.candidates(RectPt(100f, 100f, 101f, 101f)).isEmpty())
    }

    @Test
    fun objectsSpanningManyCellsAreStillFound() {
        val index = PageStrokeIndex(cellSizePoints = 10f)
        // Far beyond MAX_CELLS_PER_OBJECT, so this goes to the overflow bucket.
        index.put(id("huge"), RectPt(0f, 0f, 10_000f, 10_000f))
        index.put(id("small"), RectPt(5f, 5f, 6f, 6f))

        assertEquals(setOf(id("huge"), id("small")), index.candidates(RectPt(5f, 5f, 6f, 6f)))
        assertEquals(setOf(id("huge")), index.candidates(RectPt(9_000f, 9_000f, 9_001f, 9_001f)))

        index.remove(id("huge"))
        assertEquals(setOf(id("small")), index.candidates(RectPt(5f, 5f, 6f, 6f)))
    }

    @Test
    fun negativeCoordinatesWork() {
        val index = PageStrokeIndex(cellSizePoints = 32f)
        index.put(id("a"), RectPt(-100f, -100f, -90f, -90f))
        assertEquals(setOf(id("a")), index.candidates(RectPt(-95f, -95f, -94f, -94f)))
        assertTrue(index.candidates(RectPt(95f, 95f, 96f, 96f)).isEmpty())
    }

    @Test
    fun candidatesAlongAnEraserPathCoverTheWholeSweep() {
        val index = PageStrokeIndex(cellSizePoints = 20f)
        index.put(id("start"), RectPt(0f, 0f, 5f, 5f))
        index.put(id("middle"), RectPt(100f, 0f, 105f, 5f))
        index.put(id("end"), RectPt(200f, 0f, 205f, 5f))
        index.put(id("elsewhere"), RectPt(0f, 500f, 5f, 505f))

        val sweep = EraserPath(
            x = floatArrayOf(2f, 202f),
            y = floatArrayOf(2f, 2f),
            radiusPoints = 6f,
        )
        val found = index.candidatesAlong(sweep)
        assertTrue(id("start") in found && id("middle") in found && id("end") in found)
        assertFalse(id("elsewhere") in found)
    }

    /**
     * The index must never disagree with a brute-force scan. It is an optimisation, so a false
     * negative is a stroke the eraser silently fails to touch.
     */
    @Test
    fun fuzzMatchesBruteForce() {
        val random = Random(4242)
        repeat(30) { iteration ->
            val index = PageStrokeIndex(cellSizePoints = listOf(8f, 32f, 64f).random(random))
            val truth = mutableMapOf<ObjectId, RectPt>()

            repeat(300) {
                val objectId = ObjectId(Base62.random(16, random))
                val left = random.nextFloat() * 1200f - 200f
                val top = random.nextFloat() * 1200f - 200f
                val rect = RectPt(
                    left,
                    top,
                    left + random.nextFloat() * 80f,
                    top + random.nextFloat() * 80f,
                )
                index.put(objectId, rect)
                truth[objectId] = rect
            }

            // Remove a third of them, to exercise cell cleanup.
            for (objectId in truth.keys.toList().take(100)) {
                index.remove(objectId)
                truth.remove(objectId)
            }
            assertEquals(truth.size, index.size)

            repeat(40) {
                val left = random.nextFloat() * 1200f - 200f
                val top = random.nextFloat() * 1200f - 200f
                val query = RectPt(left, top, left + random.nextFloat() * 150f, top + random.nextFloat() * 150f)

                val expected = truth.filterValues { it.intersects(query) }.keys
                assertEquals(
                    expected,
                    index.candidates(query),
                    "iteration $iteration disagreed with a brute-force scan for $query",
                )
            }
        }
    }

    @Test
    fun clearEmptiesEverything() {
        val index = PageStrokeIndex()
        index.put(id("a"), RectPt(0f, 0f, 1f, 1f))
        index.clear()
        assertEquals(0, index.size)
        assertTrue(index.candidates(RectPt(0f, 0f, 10f, 10f)).isEmpty())
    }
}
