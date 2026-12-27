package com.example.noteapp.core.recognition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokeGrouperTest {

    /** A stroke whose bounds are exactly the given box. */
    private fun box(id: String, x: Float, y: Float, w: Float = 10f, h: Float = 14f) =
        InkStroke(id, floatArrayOf(x, x + w), floatArrayOf(y, y + h), longArrayOf(0, 10))

    private fun ids(groups: List<StrokeGroup>) = groups.map { it.strokeIds.sorted() }.sortedBy { it.first() }

    @Test
    fun lettersOfAWordAreOneGroup() {
        val word = (0 until 5).map { box("l$it", 100f + it * 12f, 100f) }
        assertEquals(listOf(listOf("l0", "l1", "l2", "l3", "l4")), ids(StrokeGrouper.group(word)))
    }

    @Test
    fun wordsOnALineAreJoinedByASmallGapButNotByALargeOne() {
        val a = box("a", 100f, 100f)
        val b = box("b", 125f, 100f) // a word gap
        val far = box("far", 500f, 100f)
        assertEquals(listOf(listOf("a", "b"), listOf("far")), ids(StrokeGrouper.group(listOf(a, b, far))))
    }

    @Test
    fun everyLineOfAParagraphIsReadOnItsOwn() {
        // 6 pt apart, half a letter: as close as lines get, and still two lines to a reader of one.
        val line1 = (0 until 3).map { box("p1_$it", 100f + it * 12f, 100f) }
        val line2 = (0 until 3).map { box("p2_$it", 100f + it * 12f, 120f) }
        assertEquals(
            listOf(listOf("p1_0", "p1_1", "p1_2"), listOf("p2_0", "p2_1", "p2_2")),
            ids(StrokeGrouper.group(line1 + line2)),
        )
    }

    /** Four *Hi*s, the first three one above another, as they were written at 800% - all of it tiny. */
    private fun his(): List<InkStroke> {
        fun line(id: String, vararg xy: Float) = InkStroke(
            id,
            FloatArray(xy.size / 2) { xy[it * 2] / 8f }, FloatArray(xy.size / 2) { xy[it * 2 + 1] / 8f },
            LongArray(xy.size / 2) { it * 10L },
        )
        return listOf(
            line("a1", 1015f, 955f, 999f, 1101f), line("a2", 1061f, 948f, 1050f, 950f, 1033f, 1110f), line("a3", 1012f, 1027f, 1061f, 1018f),
            line("a4", 1099f, 1043f, 1086f, 1090f), line("a5", 1105f, 1003f, 1106f, 1009f),
            line("b1", 1021f, 1326f, 1015f, 1431f), line("b2", 1060f, 1331f, 1048f, 1409f), line("b3", 1015f, 1382f, 1055f, 1372f),
            line("b4", 1101f, 1384f, 1099f, 1395f), line("b5", 1106f, 1364f, 1106f, 1365f),
            line("c1", 995f, 1633f, 975f, 1796f), line("c2", 1051f, 1628f, 1046f, 1615f, 1026f, 1790f), line("c3", 986f, 1732f, 1044f, 1707f),
            line("c4", 1079f, 1737f, 1074f, 1779f), line("c5", 1083f, 1711f, 1086f, 1714f),
            line("d1", 1313f, 1576f, 1285f, 1746f), line("d2", 1360f, 1556f, 1329f, 1750f), line("d3", 1291f, 1668f, 1351f, 1658f),
            line("d4", 1389f, 1690f, 1377f, 1723f), line("d5", 1389f, 1663f, 1393f, 1667f),
        )
    }

    @Test
    fun smallWordsStackedAboveOneAnotherAreEachAWordOfTheirOwn() {
        val groups = ids(StrokeGrouper.group(his()))
        assertEquals(listOf("a1", "a2", "a3", "a4", "a5"), groups.first())
        assertTrue(listOf("b1", "b2", "b3", "b4", "b5") in groups, "$groups")
        assertTrue(groups.none { g -> g.map { it.first() }.toSet().let { 'c' in it && 'b' in it } })
        // The last two are level with each other, so they may be one line - but nothing is cut up.
        assertTrue(groups.all { it.size % 5 == 0 }, "a letter was torn from its word: $groups")
    }

    @Test
    fun scribblesBesideTheWritingDoNotChangeHowItIsRead() {
        val scribble = (0 until 3).map {
            InkStroke("s$it", floatArrayOf(200f, 420f), floatArrayOf(300f + it * 20, 360f + it * 20), longArrayOf(0, 10))
        }
        val groups = ids(StrokeGrouper.group(his() + scribble))
        assertTrue(listOf("b1", "b2", "b3", "b4", "b5") in groups, "$groups")
    }

    @Test
    fun aDotOrAnAccentBelongsToTheLineItIsOn() {
        // A dot over the second line, with the first line close above: it is the second line's.
        val above = (0 until 3).map { box("p1_$it", 100f + it * 12f, 100f) } // to y = 114
        val below = (0 until 3).map { box("p2_$it", 100f + it * 12f, 124f) } // to y = 138
        val dot = box("p2_dot", 113f, 120f, 1f, 1f)
        val comma = box("p2_comma", 137f, 138.5f, 1f, 3f)
        val groups = ids(StrokeGrouper.group(above + below + dot + comma))
        assertEquals(2, groups.size, "$groups")
        assertEquals(5, groups.last().size, "$groups")
    }

    @Test
    fun anUnderlineIsNotAnAccentOnTheLineBelow() {
        val word = (0 until 5).map { box("w$it", 100f + it * 12f, 100f) }
        val rule = box("rule", 98f, 120f, 66f, 1f)
        val groups = StrokeGrouper.group(word + rule)
        assertTrue(groups.any { it.strokeIds.size == 5 && "rule" !in it.strokeIds })
    }

    @Test
    fun aWordWrittenBigOnAPageOfSmallWritingIsNotTakenApart() {
        val small = (0 until 40).map { box("s$it", 100f + (it % 10) * 11f, 100f + (it / 10) * 20f, 8f, 9f) }
        val big = (0 until 4).map { box("big$it", 100f + it * 75f, 400f, 45f, 60f) } // 30 pt between letters
        assertTrue(ids(StrokeGrouper.group(small + big)).any { it == listOf("big0", "big1", "big2", "big3") })
    }

    @Test
    fun aGroupIsHandedOverOnOneClockFromItsOwnCorner() {
        val group = StrokeGrouper.group(listOf(box("a", 100f, 200f), box("b", 112f, 200f))).single()
        val (a, b) = group.onOneClock()
        assertEquals(0f, a.x.first())
        assertEquals(0f, a.y.first())
        assertEquals(12f, b.x.first())
        assertTrue(b.timeMillis.first() > a.timeMillis.last(), "the second stroke starts after the first ends")
        assertEquals(10L, b.timeMillis.last() - b.timeMillis.first(), "and keeps its own pace")
    }

    @Test
    fun theSameWordsWrittenLargeAreStillOneGroup() {
        val big = (0 until 4).map { box("b$it", 100f + it * 48f, 100f, 40f, 56f) }
        assertEquals(1, StrokeGrouper.group(big).size)
    }

    @Test
    fun aLongDrawnLineIsLeftOutOfTheWritingBesideIt() {
        val words = (0 until 4).map { box("w$it", 100f + it * 12f, 100f) }
        val frame = InkStroke("frame", floatArrayOf(90f, 900f), floatArrayOf(110f, 110f), longArrayOf(0, 10))
        val groups = StrokeGrouper.group(words + frame)
        assertEquals(1, groups.size)
        assertTrue("frame" !in groups.single().strokeIds)
    }

    @Test
    fun groupsKeepTheOrderTheStrokesWereWrittenIn() {
        val written = listOf(box("z", 160f, 100f), box("y", 100f, 100f), box("x", 130f, 100f))
        assertEquals(listOf("z", "y", "x"), StrokeGrouper.group(written).single().strokeIds,
            "recognisers read in writing order, not left to right")
    }

    @Test
    fun groupsComeOutTopToBottomThenLeftToRight() {
        val low = box("low", 100f, 500f)
        val high = box("high", 100f, 100f)
        val right = box("right", 600f, 100f)
        assertEquals(listOf("high", "right", "low"), StrokeGrouper.group(listOf(low, right, high)).map { it.strokeIds.single() })
    }

    @Test
    fun theGroupsBoundsCoverEveryStroke() {
        val g = StrokeGrouper.group(listOf(box("a", 100f, 100f), box("b", 120f, 106f))).single()
        assertEquals(100f, g.bounds.left)
        assertEquals(130f, g.bounds.right)
        assertEquals(120f, g.bounds.bottom)
    }

    @Test
    fun aLetterThatHangsBelowTheLineIsOnItAndNotOnTheNext() {
        val l = box("l1", 100f, 90f, 2f, 18f)
        val g = box("g1", 106f, 100f, 8f, 18f)
        val next = box("l2", 107f, 113f, 2f, 18f) // the line below reaches up past the tail of the g
        assertEquals(listOf(listOf("g1", "l1"), listOf("l2")), ids(StrokeGrouper.group(listOf(l, g, next))))
    }

    @Test
    fun nothingGivesNothingAndASingleStrokeIsItsOwnGroup() {
        assertEquals(emptyList(), StrokeGrouper.group(emptyList()))
        assertEquals(1, StrokeGrouper.group(listOf(box("a", 0f, 0f))).size)
    }

    @Test
    fun aPageWhereEverythingIsHugeIsTreatedAsHugeWritingNotAsDrawings() {
        // "Large" is relative to the page's own strokes. When every stroke is the same size the
        // median is that size, nothing is a drawing against it.
        val lines = (0 until 3).map { InkStroke("l$it", floatArrayOf(0f, 800f), floatArrayOf(it * 200f, it * 200f), longArrayOf(0, 10)) }
        assertEquals(3, StrokeGrouper.group(lines).flatMap { it.strokeIds }.size, "nothing left out")
    }

    @Test
    fun dotsAreGroupedByAMinimumScaleNotByAPinhead() {
        val dots = (0 until 4).map { InkStroke("d$it", floatArrayOf(100f + it * 7f), floatArrayOf(100f), longArrayOf(0)) }
        assertEquals(1, StrokeGrouper.group(dots).size)
    }
}
