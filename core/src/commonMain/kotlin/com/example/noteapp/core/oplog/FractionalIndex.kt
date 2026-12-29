package com.example.noteapp.core.oplog

import com.example.noteapp.core.common.Base62
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/**
 * A position key that supports inserting between two neighbours without renumbering anything.
 *
 * ## Why this exists
 *
 * Page order, z-order and list order all have to survive two devices inserting at the same spot
 * while offline. An integer index cannot: both devices would pick index 3, and merging would have
 * to shift one of them, which is exactly the kind of edit that loses data. A fractional key can
 * always subdivide, so an insert is a *single assignment to one object* and never touches its
 * neighbours. That makes ordering expressible as an ordinary last-writer-wins field, which is why
 * the whole document model needs only one CRDT primitive (see [DocumentState]).
 *
 * ## Representation
 *
 * The key is a non-empty string of base62 digits read as the fraction `0.<digits>`, so plain
 * string comparison is numeric comparison. Canonical keys never end in `'0'`, which keeps the
 * representation of a value unique.
 *
 * ## Concurrency
 *
 * ## One scheme per sibling set
 *
 * There are two ways to get a key: [ofOrdinal]/[append] for appending, and [between] for inserting
 * at a position. Ordinal keys begin with a digit-count prefix in `'1'..'B'`; [between] with no left
 * neighbour produces a `'0'`-prefixed key, which is *below* every ordinal, and that is what makes
 * prepending work. Mixing in some third convention - a bare `"V"`, say - would sort above every
 * ordinal key and silently reverse a list, so there is deliberately no "first key" constant to
 * reach for: append with [append] and let the ordinal decide.
 *
 * [com.example.noteapp.core.common.ObjectId], so both devices still agree on the final order. The
 * alternative - mixing actor identity into the key - would make keys longer for no benefit.
 */
@Serializable
@JvmInline
value class FractionalIndex(val key: String) : Comparable<FractionalIndex> {

    override fun compareTo(other: FractionalIndex): Int = key.compareTo(other.key)

    override fun toString(): String = key

    /** True when the key is a canonical base62 fraction: non-empty and not ending in `'0'`. */
    fun isCanonical(): Boolean =
        key.isNotEmpty() && key.last() != '0' && key.all { Base62.DIGITS.indexOf(it) >= 0 }

    companion object {
        /** Digit index 31, roughly halfway through the alphabet. */
        private const val MIDDLE_INDEX = Base62.RADIX / 2

        private val MIDDLE_DIGIT: Char = Base62.digitAt(MIDDLE_INDEX)

        /**
         * Returns a key strictly between [before] and [after].
         *
         * `null` means "no neighbour on that side", so `between(null, null)` is the first key in
         * an empty list, `between(last, null)` appends and `between(null, first)` prepends.
         *
         * @throws IllegalArgumentException if `before >= after`.
         */
        fun between(before: FractionalIndex?, after: FractionalIndex?): FractionalIndex {
            val a = before?.key
            val b = after?.key
            require(a == null || b == null || a < b) {
                "cannot insert between '$a' and '$b': left key must sort before right key"
            }
            val key = when {
                a == null && b == null -> MIDDLE_DIGIT.toString()
                a == null -> keyBelow(b!!)
                b == null -> keyAbove(a)
                else -> midpoint(a, b)
            }
            return FractionalIndex(key)
        }

        /** Convenience for appending to an existing ordered list. */
        fun after(before: FractionalIndex?): FractionalIndex = between(before, null)

        /**
         * Compact key for the [ordinal]-th item, used when appending.
         *
         * [keyAbove] grows a key by one character roughly every 60 appends, which is fine for the
         * few hundred pages of a notebook and ruinous for the 10 000 strokes of a lecture: the
         * order keys alone would run to megabytes. This encodes the ordinal as a base62 integer
         * behind a digit-count prefix instead, so the key grows *logarithmically* - eight
         * characters covers more appends than a person could make in a lifetime.
         *
         * The prefix is what keeps plain string comparison correct: a longer integer gets a larger
         * prefix character, so `"1z"` (61) sorts before `"210V"` (62) even though `"2..." < "1..."`
         * would be wrong digit-by-digit. The trailing-`'0'` guard matters too - `"21"` and `"210"`
         * are lexicographic neighbours with nothing between them, so a key ending in `'0'` could
         * never be subdivided.
         *
         * In practice the ordinal is the operation's Lamport counter, so a key doubles as a record
         * of creation order and two devices appending concurrently still agree on the result.
         */
        fun ofOrdinal(ordinal: Long): FractionalIndex {
            require(ordinal >= 0) { "ordinal cannot be negative: $ordinal" }
            val digits = Base62.encode(ordinal)
            check(digits.length < Base62.RADIX) { "ordinal $ordinal is too large to encode" }
            val key = Base62.digitAt(digits.length).toString() + digits
            return FractionalIndex(if (key.last() == '0') key + MIDDLE_DIGIT else key)
        }

        /**
         * Key that appends after [last], preferring the compact [ofOrdinal] form.
         *
         * Falls back to [keyAbove] in the one case the ordinal is not already greater than the
         * last sibling - which happens after a user has explicitly dragged something to the end,
         * since a midpoint key can sit above the ordinals around it. Correctness never depends on
         * which branch is taken; only key length does.
         */
        fun append(last: FractionalIndex?, ordinal: Long): FractionalIndex {
            val candidate = ofOrdinal(ordinal)
            if (last == null || candidate > last) return candidate
            return FractionalIndex(keyAbove(last.key))
        }

        /** Convenience for prepending to an existing ordered list. */
        fun before(after: FractionalIndex?): FractionalIndex = between(null, after)

        /**
         * [count] keys in ascending order, all below [after].
         *
         * Halved again and again, not each put between the last one and [after]: that adds a character
         * for every key, and a drawing of a thousand strokes had keys a thousand characters long.
         */
        fun severalBefore(after: FractionalIndex, count: Int): List<FractionalIndex> {
            if (count <= 0) return emptyList()
            val keys = MutableList(count) { after }
            keys[0] = between(null, after)
            fun fill(from: Int, until: Int, low: FractionalIndex, high: FractionalIndex) {
                if (from >= until) return
                val middle = (from + until) / 2
                keys[middle] = between(low, high)
                fill(from, middle, low, keys[middle])
                fill(middle + 1, until, keys[middle], high)
            }
            fill(1, count, keys[0], after)
            return keys
        }

        /**
         * Smallest-growth key greater than [a].
         *
         * Increments the right-most digit that is not the maximum and drops everything after it,
         * so repeatedly appending keeps keys short: 62 appends cost one extra character, not 62.
         * A plain midpoint-against-1.0 would instead add a character every few appends, which
         * matters for the 200-page notes in the acceptance criteria.
         */
        private fun keyAbove(a: String): String {
            for (i in a.indices.reversed()) {
                val digit = Base62.indexOf(a[i])
                if (digit < Base62.RADIX - 1) {
                    return a.substring(0, i) + Base62.digitAt(digit + 1)
                }
            }
            // Every digit is already the maximum ('zzz...'); extend instead.
            return a + MIDDLE_DIGIT
        }

        /**
         * Smallest-growth key less than [b]. Mirror image of [keyAbove], but it must also keep
         * the "no trailing zero" invariant, so a leading `'1'` becomes `"0" + middle` rather than
         * the non-canonical `"0"`.
         */
        private fun keyBelow(b: String): String {
            val first = Base62.indexOf(b[0])
            return when {
                first >= 2 -> Base62.digitAt(first - 1).toString()
                first == 1 -> "0" + MIDDLE_DIGIT
                // b starts with '0': keep the zero and recurse on the rest. b cannot be just "0",
                // because a canonical key never ends in '0'.
                else -> "0" + keyBelow(b.substring(1))
            }
        }

        /**
         * Digit-wise average of the two fractions, computed with one digit more precision than
         * the longer input.
         *
         * That extra digit is what makes this total: if `a` and `b` are adjacent at their own
         * precision they differ by 62 at the next digit, so the average lands strictly between
         * them. The result therefore always satisfies `a < result < b`.
         */
        private fun midpoint(a: String, b: String): String {
            val digits = maxOf(a.length, b.length) + 1

            // Index 0 of `sum`/`mid` is the integer part; 1..digits are fraction digits.
            val sum = IntArray(digits + 1)
            var carry = 0
            for (i in digits - 1 downTo 0) {
                val da = if (i < a.length) Base62.indexOf(a[i]) else 0
                val db = if (i < b.length) Base62.indexOf(b[i]) else 0
                val total = da + db + carry
                sum[i + 1] = total % Base62.RADIX
                carry = total / Base62.RADIX
            }
            sum[0] = carry

            val mid = IntArray(digits + 1)
            var remainder = 0
            for (i in 0..digits) {
                val current = remainder * Base62.RADIX + sum[i]
                mid[i] = current / 2
                remainder = current % 2
            }
            check(mid[0] == 0) { "average of two fractions below 1 cannot carry into the integer part" }

            var end = digits
            while (end >= 1 && mid[end] == 0) end--
            check(end >= 1) { "midpoint of '$a' and '$b' collapsed to zero" }

            val out = StringBuilder(end)
            for (i in 1..end) out.append(Base62.digitAt(mid[i]))
            return out.toString()
        }
    }
}
