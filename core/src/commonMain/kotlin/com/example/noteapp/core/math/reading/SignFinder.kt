package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.recognition.InkStroke
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Tells which strokes of a line belong together as one sign. All strokes near each other are tried
 * together, up to four at a time, and the division is taken that the classifier finds likeliest as a whole.
 */
internal class SignFinder(private val classifier: SymbolClassifier) {

    /** With what a person said of some of the strokes. [step] is called now and then, for whoever wants to stop it. */
    fun find(line: List<InkStroke>, corrections: List<SignCorrection> = emptyList(), step: () -> Unit = {}): List<WrittenSign> {
        val written = line.filter { it.x.isNotEmpty() }
        if (written.isEmpty()) return emptyList()
        val size = sizeOfWriting(written)
        val again = drawnAgain(written, corrections, size)
        val strokes = written.filter { it.id !in again }
        val boxes = strokes.map { it.box }
        val points = strokes.map { spaced(it, size * 0.08f) }
        val apart = Array(strokes.size) { a -> FloatArray(strokes.size) { b -> if (a < b) distance(boxes[a], points[a], boxes[b], points[b], size) else 0f } }
        for (a in strokes.indices) for (b in 0 until a) apart[a][b] = apart[b][a]
        // What is said to be one sign is no question any more, and nothing else can be a part of it.
        val said = LinkedHashMap<Set<Int>, SignCorrection>()
        val several = HashSet<Set<Int>>()
        for (correction in corrections) {
            val members = correction.strokeIds.map { id -> strokes.indexOfFirst { it.id == id } }.toSet()
            if (members.isEmpty() || -1 in members) continue
            if (correction.apart) several += members else if (said.keys.none { it.any(members::contains) }) said[members] = correction
        }
        val settled = said.keys.flatten().toSet()
        val near = Array(strokes.size) { a -> BooleanArray(strokes.size) { b -> a != b && a !in settled && b !in settled && (areNear(boxes[a], boxes[b], apart[a][b], size) || PlainLines.of(listOf(strokes[min(a, b)], strokes[max(a, b)]), size) != null || PlainLines.isRingBy(strokes[a], strokes[b]) || PlainLines.isRingBy(strokes[b], strokes[a])) } }
        val bars = strokes.indices.filterTo(HashSet()) { isBetween(it, boxes, size) }
        val known = said.map { (members, correction) ->
            val guesses = correction.sign?.let { listOf(SymbolGuess(SignMeaning.shapeOf(it), 1f)) }
                ?: classifier.classify(members.map(strokes::get)).filter { it.label != SymbolClassifier.JUNK }.take(GUESSES)
            WrittenSign(members.map { strokes[it].id }, members.map(boxes::get).together(), guesses, correction.sign)
        }
        val found = groups(near).filter { it[0] !in settled }.flatMap { divide(it, strokes, boxes, near, bars, several, size, step) }
        val whole = (known + found).filter { it.guesses.isNotEmpty() }.map { sign ->
            val more = again.filterValues { it in sign.strokeIds }.keys
            val hook = if (sign.label == "\\sqrt") strokes.filter { it.id in sign.strokeIds }.maxBy { it.box.width }.let { it.x[it.y.indices.maxBy { i -> it.y[i] }] } else null
            if (more.isEmpty() && hook == null) sign else WrittenSign(sign.strokeIds + more, sign.box, sign.guesses, sign.said, hook)
        }
        return SignsInContext.weigh(whole, size)
    }

    /** Strokes that lie on another one: a line that was gone over, or where the pen touched twice. With what they lie on. */
    private fun drawnAgain(strokes: List<InkStroke>, corrections: List<SignCorrection>, size: Float): Map<String, String> {
        val told = corrections.flatMapTo(HashSet()) { it.strokeIds }
        val points = strokes.map { spaced(it, size * 0.03f) }
        val found = LinkedHashMap<String, String>()
        for ((i, stroke) in strokes.withIndex()) {
            val box = stroke.box
            if (stroke.id in told) continue
            val isDot = max(box.width, box.height) < size * 0.09f
            // A dot that was made twice.
            val twin = if (isDot) strokes.indices.firstOrNull { o -> o != i && strokes[o].id !in found && strokes[o].box.let { max(it.width, it.height) < size * 0.09f && abs(it.x - box.x) < size * 0.07f && abs(it.y - box.y) < size * 0.07f } } else null
            if (twin != null) { found[stroke.id] = strokes[twin].id; continue }
            // One of a colon or of three dots is meant to be there.
            if (isDot && strokes.any { it !== stroke && it.box.let { other -> max(other.width, other.height) < size * 0.09f && abs(other.x - box.x) < size && abs(other.y - box.y) < size } }) continue
            val under = strokes.indices.firstOrNull { o ->
                val other = strokes[o].box
                if (o == i || strokes[o].id in found) return@firstOrNull false
                if (!isDot) return@firstOrNull PlainLines.isOnLine(stroke, strokes[o], size)
                // A decimal point may be close to the digit before it, but not in it.
                if (max(other.width, other.height) < size * 0.2f || box.x !in other.left..other.right - other.width * (if (abs(box.y - other.bottom) < size * 0.1f) 0.2f else 0.05f) || box.y !in other.top - size * 0.04f..other.bottom + size * 0.04f) return@firstOrNull false
                (points[o].indices step 2).any { q -> abs(box.x - points[o][q]) < size * 0.045f && abs(box.y - points[o][q + 1]) < size * 0.045f }
            } ?: continue
            found[stroke.id] = strokes[under].id
        }
        return found
    }

    private class Way(val covered: Set<Int>, val cost: Double, val signs: List<WrittenSign>)

    /** The likeliest division of strokes that are all linked to each other in some way. */
    private fun divide(group: List<Int>, strokes: List<InkStroke>, boxes: List<Box>, near: Array<BooleanArray>, bars: Set<Int>, several: Set<Set<Int>>, size: Float, step: () -> Unit): List<WrittenSign> {
        val known = HashMap<List<Int>, WrittenSign>()
        val asked = HashMap<List<InkStroke>, List<SymbolGuess>>()
        val between = bars.mapTo(HashSet(), strokes::get)
        fun seen(some: List<InkStroke>) = asked.getOrPut(some) { classifier.classify(some) }
        fun sign(members: List<Int>) = known.getOrPut(members) {
            WrittenSign(members.map { strokes[it].id }, members.map(boxes::get).together(), guess(members.map(strokes::get), size, between, ::seen))
        }
        // Strokes that cross are one sign, unless one of them takes others in.
        val held = group.associateWith { a ->
            group.filter { b ->
                a != b && near[a][b] && !isWide(boxes[a], size) && !isWide(boxes[b], size) && a !in bars && b !in bars && !areBackToBack(boxes[a], boxes[b], size) &&
                    (PlainLines.cross(strokes[a], strokes[b], size) || PlainLines.isDotOf(strokes[a], strokes[b], size) || PlainLines.isDotOf(strokes[b], strokes[a], size))
            }
        }
        // Tried before all others that are near, or a root would never come to what makes its roof longer.
        val first = group.associateWith { a -> held.getValue(a) + group.filter { b -> b > a && near[a][b] && isWide(boxes[a], size) && PlainLines.isMoreRoof(strokes[a], strokes[b], size) } }
        var ways = listOf(Way(emptySet(), 0.0, emptyList()))
        for (next in group) {
            step()
            val found = HashMap<Set<Int>, Way>()
            fun offer(way: Way) { val best = found[way.covered]; if (best == null || way.cost < best.cost) found[way.covered] = way }
            for (way in ways) {
                if (next in way.covered) { offer(way); continue }
                for (members in together(next, group.filter { it > next && it !in way.covered }.let { rest -> rest.filter { it in first.getValue(next) } + rest.filter { it !in first.getValue(next) } }, near)) {
                    val box = members.map(boxes::get).together()
                    if (members.size > 1 && members.toSet() in several) continue
                    if (members.size > 1 && !mayBeOne(members, box, boxes, size)) continue
                    val seen = sign(members)
                    val real = seen.guesses.firstOrNull { it.label != SymbolClassifier.JUNK } ?: continue
                    // As much for each stroke, or few large groups would always be cheaper than many small ones.
                    var cost = members.size * -ln(max(real.chance, 1e-5f).toDouble()) + PER_SIGN + SignsInContext.strangeness(real.label) + SignsInContext.tooLarge(real.label, box, size)
                    for (member in members) cost += held.getValue(member).count { it !in members } * TORN / 2
                    if (members.size > 1) {
                        if (members.any { it in bars && members.none { other -> other != it && touches(boxes[it], boxes[other], size) } }) cost += BAR
                        // An integral or a sum is whole by itself, and what touches its end is a limit.
                        val big = members.maxBy { boxes[it].height }
                        if (members.all { it == big || boxes[it].height < boxes[big].height * 0.55f && !PlainLines.cross(strokes[it], strokes[big], size) } && seen(listOf(strokes[big]))[0].let { it.label in LIMITED && it.chance > 0.8f }) cost += BAR
                        // )( between two factors: an x that large has strokes that cross.
                        if (real.label == "x" && members.size == 2 && areBackToBack(boxes[members[0]], boxes[members[1]], size)) cost += BAR
                    }
                    offer(Way(way.covered + members, way.cost + cost, way.signs + seen))
                }
            }
            ways = found.values.sortedBy { it.cost - it.covered.size * EXPECTED }.take(if (group.size > TANGLE) FEW_WAYS else WAYS)
        }
        return ways.minBy { it.cost }.signs.map { found ->
            // Whatever it is, it is something: strokes are never left out without a word.
            WrittenSign(found.strokeIds, found.box, found.guesses.filter { it.label != SymbolClassifier.JUNK }.take(GUESSES))
        }
    }

    /** What the network says, and what straight lines plainly are. */
    private fun guess(strokes: List<InkStroke>, size: Float, between: Set<InkStroke>, ask: (List<InkStroke>) -> List<SymbolGuess>): List<SymbolGuess> {
        val seen = ask(strokes)
        val plain = PlainLines.of(strokes, size)?.takeIf { if (it.label == "x") seen[0].label in LIKE_X else it.label != "+" || seen[0].label != "f" || seen[0].chance < 0.6f }
            ?: parts(strokes, size, between, ask)
            ?: return if (strokes.size == 1 && PlainLines.isStraight(strokes[0])) straight(seen, strokes[0]) else seen
        val before = seen.firstOrNull { it.label == plain.label }?.chance ?: 0f
        return (listOf(SymbolGuess(plain.label, before * (1 - plain.chance) + plain.chance)) + seen.filter { it.label != plain.label }.map { SymbolGuess(it.label, it.chance * (1 - plain.chance)) }).sortedByDescending { it.chance }
    }

    /** Signs of which the network knows a part when it sees it, and the rest is a line in its place. */
    private fun parts(strokes: List<InkStroke>, size: Float, between: Set<InkStroke>, ask: (List<InkStroke>) -> List<SymbolGuess>): PlainLines.Plain? {
        if (strokes.size !in 2..3) return null
        for (cap in strokes) {
            val body = strokes.filter { it !== cap }
            // Many a 5 without its line is a sure b, but one with something above the line as well is the b of a fraction.
            if (PlainLines.isCapOf(cap, body, size) && ask(body)[0].let { it.label in LIKE_FIVE && (it.label != "b" || cap !in between) }) return PlainLines.Plain("5", 0.85f)
        }
        if (strokes.size == 3) return null
        val (first, second) = strokes
        if (PlainLines.isStemOfFour(first, second, size) && ask(listOf(first))[0].label in LIKE_FOUR) return PlainLines.Plain("4", 0.8f)
        for ((curve, bar) in listOf(first to second, second to first)) if (PlainLines.isInsideOf(curve, bar, size) && ask(listOf(curve))[0].label in LIKE_IN) return PlainLines.Plain("\\epsilon", 0.85f)
        if (PlainLines.isMoreRoof(first, second, size) && ask(listOf(first))[0].label == "\\sqrt") return PlainLines.Plain("\\sqrt", 0.95f)
        return null
    }

    /** A bracket bends, and what stands upright is no slash. */
    private fun straight(seen: List<SymbolGuess>, stroke: InkStroke): List<SymbolGuess> {
        val upright = PlainLines.isUpright(stroke)
        val chances = seen.map { it.chance * if (it.label in BENT || upright && it.label in LEANING) 0.08f else 1f }
        val sum = chances.sum()
        return seen.mapIndexed { i, it -> SymbolGuess(it.label, chances[i] / sum) }.sortedByDescending { it.chance }
    }

    /** The )( between two factors. */
    private fun areBackToBack(a: Box, b: Box, size: Float) = min(a.height, b.height) > size * 0.6f && a.sharesWidth(b) < 0.4f && min(a.height, b.height) > max(a.height, b.height) * 0.8f

    private fun isWide(box: Box, size: Float) = box.width > size * 1.2f

    /** [first] alone and with every few of [others] that hang together with it. */
    private fun together(first: Int, others: List<Int>, near: Array<BooleanArray>): Set<List<Int>> {
        val found = linkedSetOf(listOf(first))
        var last: Collection<List<Int>> = found.toList()
        for (next in NEXT) {
            val more = LinkedHashSet<List<Int>>()
            for (members in last) {
                // The next ones that were written: in a scribble, everything is near everything.
                for (other in others.asSequence().filter { other -> other !in members && members.any { near[it][other] } }.take(next)) more += (members + other).sorted()
            }
            found += more
            last = more
        }
        return found
    }

    private fun mayBeOne(members: List<Int>, box: Box, boxes: List<Box>, size: Float): Boolean {
        // The hook and the bar of a root, or the two parts of a tall brace, may be as large as they like.
        if (members.any { bar -> isLongBar(bar, members, boxes, size) }) return false
        if (hasPointBeside(members, boxes, size)) return false
        if (members.size == 2) return true
        return box.width < size * 2.2f && box.height < size * 2.2f
    }

    /** A dot at the foot of something and at its side belongs to no sign: it is a decimal point that came close to a digit. */
    private fun hasPointBeside(members: List<Int>, boxes: List<Box>, size: Float): Boolean {
        val (dots, rest) = members.map(boxes::get).partition { max(it.width, it.height) < size * 0.15f }
        if (dots.isEmpty() || rest.isEmpty()) return false
        val to = rest.together()
        if (to.height < size * 0.4f || to.width < size * 0.2f) return false
        return dots.any { abs(it.y - to.bottom) < size * 0.15f && (it.x > to.right - to.width * 0.15f || it.x < to.left + to.width * 0.15f) }
    }

    private fun isFlat(box: Box) = box.height < box.width * 0.25f

    /** Longer than any sign's own line, with all the rest above it or all below: what stands on a fraction bar. */
    private fun isLongBar(bar: Int, members: List<Int>, boxes: List<Box>, size: Float): Boolean {
        val box = boxes[bar]
        val others = members.filter { it != bar }.map(boxes::get)
        if (box.height > box.width * 0.33f || box.width < size * 0.85f || others.all { it.height < it.width * 0.4f }) return false
        return others.all { it.bottom < box.y + size * 0.08f } || others.all { it.top > box.y - size * 0.08f }
    }

    /** A flat stroke with something above and something below it is likely a fraction bar, and a sign of its own. */
    private fun isBetween(bar: Int, boxes: List<Box>, size: Float): Boolean {
        val box = boxes[bar]
        if (!isFlat(box) || box.width < size * 0.25f) return false
        val beside = boxes.filterIndexed { i, it -> i != bar && !isFlat(it) && it.x > box.left && it.x < box.right }
        // The line on top of a 5 that is itself below a fraction bar is none.
        if (boxes.any { isFlat(it) && it.width > box.width * 1.5f && it.sharesWidth(box) > 0.6f && it.y < box.y && box.y - it.y < size * 0.7f }) return false
        return beside.any { it.y < box.y && box.y - it.bottom in -size * 0.1f..size * 0.5f } && beside.any { it.y > box.y && it.top - box.y in -size * 0.1f..size * 0.5f }
    }

    private fun touches(bar: Box, other: Box, size: Float) = other.top < bar.y + size * 0.08f && other.bottom > bar.y - size * 0.08f

    private fun groups(near: Array<BooleanArray>): List<List<Int>> {
        val seen = BooleanArray(near.size)
        return near.indices.mapNotNull { start ->
            if (seen[start]) return@mapNotNull null
            seen[start] = true
            val group = arrayListOf(start)
            var at = 0
            while (at < group.size) { for (b in near.indices) if (near[group[at]][b] && !seen[b]) { seen[b] = true; group += b }; at++ }
            group.sorted()
        }
    }

    /** Between their nearest points. Far ones are only said to be far. */
    private fun distance(a: Box, pa: FloatArray, b: Box, pb: FloatArray, size: Float): Float {
        if (a.left - b.right > size || b.left - a.right > size || a.top - b.bottom > size || b.top - a.bottom > size) return size * 9
        var least = Float.MAX_VALUE
        for (i in pa.indices step 2) for (j in pb.indices step 2) {
            val (dx, dy) = pa[i] - pb[j] to pa[i + 1] - pb[j + 1]
            least = min(least, dx * dx + dy * dy)
        }
        return sqrt(least)
    }

    private fun areNear(a: Box, b: Box, apart: Float, size: Float): Boolean {
        if (apart > size * 1.5f) return false
        val between = max(a.top, b.top) - min(a.bottom, b.bottom)
        // The dot of an i, the two of a colon: small, and right above or below.
        val small = min(max(a.width, a.height), max(b.width, b.height)) < size * 0.2f
        if (small && abs(a.x - b.x) < size * 0.3f && between < size * 0.6f) return true
        // The bars of an equals sign.
        val flat = a.height < a.width * 0.35f && b.height < b.width * 0.35f
        if (flat && a.sharesWidth(b) > 0.6f && min(a.width, b.width) > max(a.width, b.width) * 0.5f && between < size * 0.5f) return true
        return apart < size * 0.24f
    }

    /** Points along [stroke] about [step] apart, x and y in turn. A quick pen leaves large gaps. */
    private fun spaced(stroke: InkStroke, step: Float): FloatArray {
        val out = ArrayList<Float>()
        out += stroke.x[0]; out += stroke.y[0]
        for (i in 1 until stroke.x.size) {
            val (dx, dy) = stroke.x[i] - stroke.x[i - 1] to stroke.y[i] - stroke.y[i - 1]
            val pieces = ceil(sqrt(dx * dx + dy * dy) / step).toInt().coerceIn(1, 1000)
            for (p in 1..pieces) { out += stroke.x[i - 1] + dx * p / pieces; out += stroke.y[i - 1] + dy * p / pieces }
        }
        return out.toFloatArray()
    }

    private companion object {
        val LIMITED = setOf("\\int", "\\Sigma")
        val LIKE_X = setOf("x", "Y", "y", "\\gamma", "k", SymbolClassifier.JUNK)
        val LIKE_FIVE = setOf("5", "s", "b", "\\zeta", "3", ">", ",", "4", "6", "9")
        val LIKE_FOUR = setOf("c", "\\subset", "\\angle", "<", "(", "[", "\\epsilon", "I", "l", "4", "G", "1")
        val LIKE_IN = setOf("c", "\\subset", "(", "<")
        val BENT = setOf("(", ")", "[", "]", "\\{", "\\}", "\\int")
        val LEANING = setOf("/", ",", "\\setminus")
        /** How many are tried as the second, third and fourth stroke. Few signs have a fourth. */
        val NEXT = listOf(5, 3, 2)
        const val WAYS = 40
        /** What a stroke costs in a usual division: one that is ahead of the others must not lose for it. */
        const val EXPECTED = 0.4
        /** So many strokes that touch are a drawing, and not worth minutes. */
        const val TANGLE = 24
        const val FEW_WAYS = 4
        const val GUESSES = 6
        /** A plus sign is also a perfectly good minus and one: of two likely divisions, the one with fewer signs. */
        const val PER_SIGN = 0.4
        /** What it costs to make a likely fraction bar a part of the sign above or below it. */
        const val BAR = 3.0
        /** What it costs to take two strokes apart that cross. */
        const val TORN = 3.0
    }
}
