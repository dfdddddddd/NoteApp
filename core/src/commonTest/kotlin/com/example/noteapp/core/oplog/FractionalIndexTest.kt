package com.example.noteapp.core.oplog

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The ordering primitive the whole document model leans on. If [FractionalIndex.between] can ever
 * return a key that is not strictly between its neighbours, page order and z-order become
 * non-deterministic across devices, so these tests are deliberately paranoid.
 */
class FractionalIndexTest {

    @Test
    fun firstKeyInEmptyListIsCanonical() {
        val first = FractionalIndex.between(null, null)
        assertTrue(first.isCanonical(), "first key '${first.key}' is not canonical")
    }

    @Test
    fun appendProducesIncreasingKeys() {
        var previous: FractionalIndex? = null
        val keys = mutableListOf<FractionalIndex>()
        repeat(500) {
            val next = FractionalIndex.after(previous)
            if (previous != null) {
                assertTrue(previous!! < next, "append produced '${next.key}' after '${previous!!.key}'")
            }
            assertTrue(next.isCanonical(), "'${next.key}' is not canonical")
            keys += next
            previous = next
        }
        assertEquals(keys.sorted(), keys, "appended keys are not in sorted order")
    }

    @Test
    fun prependProducesDecreasingKeys() {
        var next: FractionalIndex? = null
        repeat(500) {
            val previous = FractionalIndex.before(next)
            if (next != null) {
                assertTrue(previous < next!!, "prepend produced '${previous.key}' before '${next!!.key}'")
            }
            assertTrue(previous.isCanonical(), "'${previous.key}' is not canonical")
            next = previous
        }
    }

    /**
     * Appending stays short.
     *
     * This is the property that matters for a lecture note with 10 000 strokes: every order key is
     * stored in the document and synced, so keys that grow linearly with the number of appends
     * would cost megabytes. The ordinal scheme must grow logarithmically instead.
     */
    @Test
    fun ordinalAppendsStayShort() {
        var previous: FractionalIndex? = null
        var longest = 0
        for (ordinal in 1L..20_000L) {
            val next = FractionalIndex.append(previous, ordinal)
            assertTrue(
                previous == null || previous!! < next,
                "append produced '${next.key}' after '${previous?.key}'",
            )
            assertTrue(next.isCanonical(), "'${next.key}' is not canonical")
            longest = maxOf(longest, next.key.length)
            previous = next
        }
        assertTrue(longest <= 6, "20 000 appends grew keys to $longest characters")
    }

    @Test
    fun ordinalKeysSortNumerically() {
        val ordinals = listOf(0L, 1L, 2L, 61L, 62L, 63L, 3_842L, 3_843L, 3_844L, 1_000_000L, 1_700_000_000_000L)
        val keys = ordinals.map { FractionalIndex.ofOrdinal(it) }
        assertEquals(keys.sorted(), keys, "ordinal keys must sort in numeric order: $keys")
        keys.forEach { assertTrue(it.isCanonical(), "'${it.key}' is not canonical") }
    }

    /**
     * An ordinal key must always be subdividable. A key ending in '0' would not be: `"21"` and
     * `"210"` are lexicographic neighbours with nothing between them.
     */
    @Test
    fun ordinalKeysNeverEndInZero() {
        for (ordinal in 0L..5_000L) {
            val key = FractionalIndex.ofOrdinal(ordinal).key
            assertTrue(key.last() != '0', "ofOrdinal($ordinal) produced '$key'")
        }
    }

    @Test
    fun midpointsFitBetweenConsecutiveOrdinals() {
        for (ordinal in 1L..500L) {
            val low = FractionalIndex.ofOrdinal(ordinal)
            val high = FractionalIndex.ofOrdinal(ordinal + 1)
            val middle = FractionalIndex.between(low, high)
            assertTrue(low < middle && middle < high, "'${middle.key}' not between $low and $high")
        }
    }

    /** Prepending must land below every ordinal key, which is what the '0' prefix is for. */
    @Test
    fun prependingSortsBelowOrdinalKeys() {
        val first = FractionalIndex.ofOrdinal(1)
        val prepended = FractionalIndex.before(first)
        assertTrue(prepended < first, "'${prepended.key}' should sort below '${first.key}'")
        assertTrue(prepended.key.startsWith("0"))
    }

    @Test
    fun repeatedMidpointInsertionAlwaysLandsBetween() {
        var low = FractionalIndex.between(null, null)
        var high = FractionalIndex.after(low)
        repeat(200) {
            val middle = FractionalIndex.between(low, high)
            assertTrue(low < middle, "'${middle.key}' is not above '${low.key}'")
            assertTrue(middle < high, "'${middle.key}' is not below '${high.key}'")
            assertTrue(middle.isCanonical(), "'${middle.key}' is not canonical")
            // Alternate which side we subdivide, to exercise both directions of growth.
            if (it % 2 == 0) low = middle else high = middle
        }
    }

    @Test
    fun rejectsReversedNeighbours() {
        val low = FractionalIndex("5")
        val high = FractionalIndex("7")
        assertFailsWith<IllegalArgumentException> { FractionalIndex.between(high, low) }
        assertFailsWith<IllegalArgumentException> { FractionalIndex.between(low, low) }
    }

    /**
     * Fuzz: build a list by inserting at random positions, exactly as reordering pages does, and
     * assert the key order always matches the intended order.
     */
    @Test
    fun fuzzRandomInsertionsPreserveOrder() {
        val random = Random(20260105)
        repeat(40) { iteration ->
            val keys = mutableListOf<FractionalIndex>()
            repeat(120) {
                val position = if (keys.isEmpty()) 0 else random.nextInt(keys.size + 1)
                val before = keys.getOrNull(position - 1)
                val after = keys.getOrNull(position)
                val key = FractionalIndex.between(before, after)
                assertTrue(
                    key.isCanonical(),
                    "iteration $iteration produced non-canonical '${key.key}'",
                )
                keys.add(position, key)
            }
            assertEquals(
                keys.sorted(),
                keys.toList(),
                "iteration $iteration: key order diverged from insertion order",
            )
            assertEquals(
                keys.size,
                keys.distinct().size,
                "iteration $iteration produced duplicate keys",
            )
        }
    }

    /**
     * Two devices inserting at the same position offline get the *same* key. That is expected and
     * safe - DocumentState breaks the tie on object id - but it must be documented behaviour
     * rather than an accident, so it is pinned here.
     */
    @Test
    fun concurrentInsertAtSamePositionYieldsSameKey() {
        val left = FractionalIndex("4")
        val right = FractionalIndex("5")
        assertEquals(
            FractionalIndex.between(left, right),
            FractionalIndex.between(left, right),
        )
    }

    /** A drawing sent to the back is a thousand strokes, and every key is written into the note. */
    @Test
    fun manyKeysBelowOneAreInOrderAndShort() {
        for (first in listOf("11", "0V", "3100V", "V", "01")) {
            val after = FractionalIndex(first)
            val keys = FractionalIndex.severalBefore(after, 1_000)
            assertEquals(1_000, keys.toSet().size)
            assertEquals(keys.sorted(), keys)
            assertTrue(keys.last() < after && keys.all { it.isCanonical() })
            assertTrue(keys.maxOf { it.key.length } <= 16, "the longest is ${keys.maxOf { it.key.length }}")
        }
        assertEquals(emptyList(), FractionalIndex.severalBefore(FractionalIndex("11"), 0))
    }
}
