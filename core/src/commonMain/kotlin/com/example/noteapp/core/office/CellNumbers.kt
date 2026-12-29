package com.example.noteapp.core.office

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** How numbers and dates are written where the person is. A sheet leaves these to the computer it is opened on. */
data class NumberLook(
    val decimal: Char = '.',
    val group: Char = ',',
    /** For cells that are "a date" and no more. */
    val shortDate: String = "yyyy\\-mm\\-dd",
) {
    companion object {
        val INTERNATIONAL = NumberLook()
        val CZECH = NumberLook(decimal = ',', group = '\u00A0', shortDate = "d\\.m\\.yyyy")
    }
}

/**
 * Turns the number in a cell into what the sheet shows: `45292` into a date, `0.256` into `25.6%`.
 *
 * A sheet stores every number, date and time as the same kind of number, with a pattern beside it such as
 * `#,##0.00` or `d.m.yyyy`. Colours and conditions in square brackets are not acted on.
 */
class CellNumbers(private val look: NumberLook = NumberLook.INTERNATIONAL, private val from1904: Boolean = false) {

    fun format(value: Double, pattern: String): String {
        if (value.isNaN() || value.isInfinite()) return value.toString()
        val sections = sectionsOf(pattern)
        val section = when {
            value < 0 && sections.size > 1 -> sections[1]
            value == 0.0 && sections.size > 2 -> sections[2]
            else -> sections[0]
        }
        // A section of their own already says how negative numbers look: in brackets, with a minus, in red.
        val shown = if (value < 0 && sections.size > 1) -value else value
        val signs = signsOf(section)
        return when {
            signs.isEmpty() -> if (pattern.isBlank()) general(value) else ""
            signs.any { it is Sign.Time } -> date(shown, signs) ?: general(value)
            signs.any { it is Sign.General } -> signs.joinToString("") { if (it is Sign.General) general(shown) else (it as? Sign.Words)?.text.orEmpty() }
            signs.none { it is Sign.Digit } -> signs.joinToString("") { (it as? Sign.Words)?.text.orEmpty() }
            signs.any { it is Sign.Fraction } -> general(value)
            else -> number(shown, signs)
        }
    }

    /** A number with no pattern: as short as it can be said, as Excel does. */
    fun general(value: Double): String {
        if (value == 0.0) return "0"
        val size = abs(value)
        if (size >= 1e15 || size < 1e-5) return scientific(value, decimals = 5, trimmed = true, powerDigits = 2)
        val whole = floor(size).let { if (it == 0.0) 0 else Decimal.of(it).whole }
        val text = Decimal.of(size).rounded((10 - whole).coerceIn(0, 10)).text(0)
        return (if (value < 0) "-" else "") + text.replace('.', look.decimal)
    }

    private sealed interface Sign {
        class Words(val text: String) : Sign
        class Digit(val kind: Char) : Sign
        class Time(val kind: Char, val length: Int, val elapsed: Boolean = false) : Sign
        class Power(val plus: Boolean) : Sign
        data object Point : Sign
        data object Comma : Sign
        data object Percent : Sign
        data object Fraction : Sign
        data object General : Sign
        data object HalfDay : Sign
    }

    private fun sectionsOf(pattern: String): List<String> {
        val sections = ArrayList<String>()
        var from = 0
        var quoted = false
        var i = 0
        while (i < pattern.length) {
            when (pattern[i]) {
                '"' -> quoted = !quoted
                '\\' -> if (!quoted) i++
                ';' -> if (!quoted) { sections += pattern.substring(from, i); from = i + 1 }
            }
            i++
        }
        return sections + pattern.substring(minOf(from, pattern.length))
    }

    private fun signsOf(section: String): List<Sign> {
        val signs = ArrayList<Sign>()
        var i = 0
        while (i < section.length) {
            val c = section[i]
            when {
                c == '"' -> {
                    val end = section.indexOf('"', i + 1).let { if (it < 0) section.length else it }
                    signs += Sign.Words(section.substring(i + 1, end))
                    i = end + 1
                }
                c == '\\' -> { section.getOrNull(i + 1)?.let { signs += Sign.Words(it.toString()) }; i += 2 }
                // As wide as the next character: a space will do.
                c == '_' -> { signs += Sign.Words(" "); i += 2 }
                // Fill the rest of the cell with the next character.
                c == '*' -> i += 2
                c == '[' -> {
                    val end = section.indexOf(']', i).let { if (it < 0) section.length else it }
                    val inside = section.substring(i + 1, end)
                    when {
                        inside.startsWith("$") -> inside.drop(1).substringBefore('-').let { if (it.isNotEmpty()) signs += Sign.Words(it) }
                        inside.isNotEmpty() && inside.lowercase().all { it == inside[0].lowercaseChar() } && inside[0].lowercaseChar() in "hms" ->
                            signs += Sign.Time(inside[0].lowercaseChar(), inside.length, elapsed = true)
                    }
                    i = end + 1
                }
                section.startsWith("General", i, ignoreCase = true) -> { signs += Sign.General; i += 7 }
                section.startsWith("AM/PM", i, ignoreCase = true) -> { signs += Sign.HalfDay; i += 5 }
                section.startsWith("A/P", i, ignoreCase = true) -> { signs += Sign.HalfDay; i += 3 }
                (c == 'E' || c == 'e') && section.getOrNull(i + 1).let { it == '+' || it == '-' } -> { signs += Sign.Power(section[i + 1] == '+'); i += 2 }
                c.lowercaseChar() in "ymdhs" -> {
                    var end = i
                    while (end < section.length && section[end].lowercaseChar() == c.lowercaseChar()) end++
                    signs += Sign.Time(c.lowercaseChar(), end - i)
                    i = end
                }
                c == '0' || c == '#' || c == '?' -> { signs += Sign.Digit(c); i++ }
                c == '.' -> { signs += Sign.Point; i++ }
                c == ',' -> { signs += Sign.Comma; i++ }
                c == '%' -> { signs += Sign.Percent; i++ }
                c == '/' -> { signs += if (signs.any { it is Sign.Digit }) Sign.Fraction else Sign.Words("/"); i++ }
                c == '@' -> { signs += Sign.General; i++ }
                else -> { signs += Sign.Words(c.toString()); i++ }
            }
        }
        return signs
    }

    private fun number(value: Double, signs: List<Sign>): String {
        val power = signs.indexOfFirst { it is Sign.Power }
        val body = if (power < 0) signs else signs.subList(0, power)
        val point = body.indexOf(Sign.Point).let { if (it < 0) body.size else it }
        val decimals = body.drop(point).count { it is Sign.Digit }
        val least = body.drop(point).count { it is Sign.Digit && it.kind == '0' }
        val lastDigit = body.subList(0, point).indexOfLast { it is Sign.Digit }
        // A comma between digits groups them; one after the last divides by a thousand.
        val thousands = body.subList(lastDigit + 1, point).count { it is Sign.Comma }
        val grouped = lastDigit >= 0 && body.subList(0, lastDigit).let { before -> before.indexOf(Sign.Comma) > before.indexOfFirst { it is Sign.Digit } && Sign.Comma in before }

        if (power >= 0) {
            val after = signs.drop(power + 1)
            val before = body.take(body.indexOfFirst { it is Sign.Digit }.coerceAtLeast(0)).words()
            val digits = after.count { it is Sign.Digit }
            return before + scientific(value, decimals, trimmed = false, powerDigits = digits, plus = (signs[power] as Sign.Power).plus) + after.words()
        }
        var size = Decimal.of(abs(value)).shifted(-3 * thousands)
        if (Sign.Percent in signs) size = size.shifted(2)
        val rounded = size.rounded(decimals)
        val text = rounded.text(least)
        val whole = text.substringBefore('.').let { if (it == "0") "" else it }
        val fraction = text.substringAfter('.', "")

        // From the right, so that the digits left over all end up before the first sign that stands for one.
        val places = body.subList(0, point)
        val firstDigit = places.indexOfFirst { it is Sign.Digit }
        val out = StringBuilder()
        var left = whole.length
        var written = 0
        fun digit(c: Char) { if (grouped && written > 0 && written % 3 == 0) out.append(look.group); out.append(c); written++ }
        for (index in places.indices.reversed()) when (val sign = places[index]) {
            is Sign.Digit -> {
                if (left > 0) digit(whole[--left]) else if (sign.kind == '0') digit('0')
                if (index == firstDigit) while (left > 0) digit(whole[--left])
            }
            is Sign.Words -> out.append(sign.text.reversed())
            Sign.Percent -> out.append('%')
            else -> Unit
        }
        val before = out.reverse().toString()
        val after = buildString {
            if (firstDigit < 0 && whole.isNotEmpty()) append(whole)
            if (fraction.isNotEmpty() || least > 0) append(look.decimal).append(fraction)
            append(body.drop(point).words())
        }
        val minus = if (value < 0 && (whole.isNotEmpty() || fraction.any { it != '0' })) "-" else ""
        return (minus + before + after).trim()
    }

    private fun List<Sign>.words(): String = joinToString("") { if (it is Sign.Words) it.text else if (it is Sign.Percent) "%" else "" }

    private fun scientific(value: Double, decimals: Int, trimmed: Boolean, powerDigits: Int, plus: Boolean = true): String {
        val size = Decimal.of(abs(value))
        var power = if (value == 0.0) 0 else size.whole - 1
        var digits = size.shifted(-power).rounded(decimals)
        if (digits.whole > 1) { power++; digits = digits.shifted(-1) }
        val text = digits.text(if (trimmed) 0 else decimals).replace('.', look.decimal)
        return (if (value < 0) "-" else "") + text + "E" + (if (power < 0) "-" else if (plus) "+" else "") + abs(power).toString().padStart(powerDigits, '0')
    }

    /** Null for a number no calendar has a day for. */
    private fun date(value: Double, signs: List<Sign>): String? {
        if (value < 0 || value >= 2_958_466) return null
        val pointAt = signs.indexOf(Sign.Point)
        val parts = if (pointAt > 0 && signs[pointAt - 1].let { it is Sign.Time && it.kind == 's' }) signs.drop(pointAt).count { it is Sign.Digit }.coerceAtMost(3) else 0
        var unit = 1L
        repeat(parts) { unit *= 10 }
        val ticks = (value * 86_400 * unit).roundToLong()
        val seconds = ticks / unit
        val day = seconds / 86_400
        val time = (seconds % 86_400).toInt()
        val calendar = Day.of(day, from1904)
        val halves = Sign.HalfDay in signs
        val times = signs.filterIsInstance<Sign.Time>()

        val out = StringBuilder()
        var i = 0
        while (i < signs.size) {
            when (val sign = signs[i]) {
                is Sign.Words -> out.append(sign.text)
                Sign.HalfDay -> out.append(if (time < 43_200) "AM" else "PM")
                Sign.Comma -> out.append(',')
                Sign.Fraction -> out.append('/')
                Sign.Point -> if (parts > 0 && i == pointAt) {
                    out.append(look.decimal).append((ticks % unit).toString().padStart(parts, '0'))
                    while (signs.getOrNull(i + 1) is Sign.Digit) i++
                } else out.append('.')
                is Sign.Time -> {
                    val at = times.indexOf(sign)
                    // An m is a minute beside an hour or a second, and a month otherwise.
                    val minutes = sign.kind == 'm' && (sign.elapsed || times.getOrNull(at - 1)?.kind == 'h' || times.getOrNull(at + 1)?.kind == 's')
                    out.append(
                        when {
                            sign.elapsed -> when (sign.kind) { 'h' -> seconds / 3600; 'm' -> seconds / 60; else -> seconds }.toString().padStart(sign.length, '0')
                            minutes -> two(time / 60 % 60, sign.length)
                            sign.kind == 'h' -> two((time / 3600).let { if (halves) (it + 11) % 12 + 1 else it }, sign.length)
                            sign.kind == 's' -> two(time % 60, sign.length)
                            sign.kind == 'y' -> if (sign.length <= 2) two(calendar.year % 100, 2) else calendar.year.toString()
                            sign.kind == 'm' -> when (sign.length) {
                                1, 2 -> two(calendar.month, sign.length)
                                3 -> MONTHS[calendar.month - 1].take(3)
                                5 -> MONTHS[calendar.month - 1].take(1)
                                else -> MONTHS[calendar.month - 1]
                            }
                            else -> when (sign.length) {
                                1, 2 -> two(calendar.day, sign.length)
                                3 -> DAYS[calendar.weekday].take(3)
                                else -> DAYS[calendar.weekday]
                            }
                        },
                    )
                }
                else -> Unit
            }
            i++
        }
        return out.toString().trim()
    }

    private fun two(number: Int, length: Int) = number.toString().padStart(length.coerceAtMost(2), '0')

    /** A day of the calendar from the number a sheet has for it. */
    private class Day(val year: Int, val month: Int, val day: Int, val weekday: Int) {
        companion object {
            fun of(serial: Long, from1904: Boolean): Day {
                // Excel believes that 1900 had a 29th of February, as the program it once replaced did.
                if (!from1904 && serial == 60L) return Day(1900, 2, 29, 3)
                val sinceEpoch = if (from1904) serial - 24_107 else serial - 25_569 + if (serial < 60) 1 else 0
                val z = sinceEpoch + 719_468
                val era = floorDiv(z, 146_097)
                val ofEra = z - era * 146_097
                val yearOfEra = (ofEra - ofEra / 1460 + ofEra / 36_524 - ofEra / 146_096) / 365
                val ofYear = ofEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
                val shifted = (5 * ofYear + 2) / 153
                val month = if (shifted < 10) shifted + 3 else shifted - 9
                val year = yearOfEra + era * 400 + if (month <= 2) 1 else 0
                val weekday = ((sinceEpoch % 7) + 7 + 4) % 7
                return Day(year.toInt(), month.toInt(), (ofYear - (153 * shifted + 2) / 5 + 1).toInt(), weekday.toInt())
            }

            private fun floorDiv(a: Long, b: Long) = if (a >= 0) a / b else (a - b + 1) / b
        }
    }

    /** A positive number by its decimal digits, so that 1.005 rounds as it is written and not as it is stored. */
    private class Decimal(private val digits: String, /** How many of them stand before the point; can be negative. */ val whole: Int) {
        fun shifted(by: Int) = if (digits == "0") this else Decimal(digits, whole + by)

        fun rounded(decimals: Int): Decimal {
            val keep = whole + decimals
            if (keep >= digits.length) return this
            if (keep < 0) return ZERO
            val up = digits[keep] >= '5'
            val kept = digits.take(keep).toCharArray()
            if (up) {
                var i = keep - 1
                while (i >= 0 && kept[i] == '9') kept[i--] = '0'
                if (i < 0) return Decimal("1" + kept.concatToString(), whole + 1)
                kept[i]++
            }
            return if (kept.all { it == '0' }) ZERO else Decimal(kept.concatToString(), whole)
        }

        /** With at least [least] digits after the point and no other zeros at the end. */
        fun text(least: Int): String {
            val before = if (digits == "0" || whole <= 0) "0" else digits.take(whole).padEnd(whole, '0')
            val after = when {
                digits == "0" -> ""
                whole < 0 -> "0".repeat(-whole) + digits
                else -> digits.drop(whole)
            }.trimEnd('0').padEnd(least, '0')
            return if (after.isEmpty()) before else "$before.$after"
        }

        companion object {
            val ZERO = Decimal("0", 1)

            fun of(value: Double): Decimal {
                if (value == 0.0) return ZERO
                val text = value.toString().uppercase()
                val power = text.substringAfter('E', "0").toInt()
                val plain = text.substringBefore('E')
                val before = plain.substringBefore('.')
                val all = before + plain.substringAfter('.', "")
                val leading = all.indexOfFirst { it != '0' }
                return Decimal(all.drop(leading).trimEnd('0').ifEmpty { "0" }, before.length - leading + power)
            }
        }
    }

    companion object {
        /** What the numbers for patterns mean that every sheet may use without writing them down. */
        fun builtIn(id: Int, look: NumberLook): String? = when (id) {
            0 -> "General"
            1 -> "0"
            2 -> "0.00"
            3 -> "#,##0"
            4 -> "#,##0.00"
            5, 6 -> "#,##0"
            7, 8 -> "#,##0.00"
            9 -> "0%"
            10 -> "0.00%"
            11 -> "0.00E+00"
            12 -> "# ?/?"
            13 -> "# ??/??"
            14 -> look.shortDate
            15 -> "d\\-mmm\\-yy"
            16 -> "d\\-mmm"
            17 -> "mmm\\-yy"
            18 -> "h:mm AM/PM"
            19 -> "h:mm:ss AM/PM"
            20 -> "h:mm"
            21 -> "h:mm:ss"
            22 -> look.shortDate + " h:mm"
            37, 38 -> "#,##0;(#,##0)"
            39, 40 -> "#,##0.00;(#,##0.00)"
            41, 42 -> "#,##0;-#,##0;\"-\""
            43, 44 -> "#,##0.00;-#,##0.00;\"-\""
            45 -> "mm:ss"
            46 -> "[h]:mm:ss"
            47 -> "mm:ss.0"
            48 -> "##0.0E+0"
            49 -> "@"
            else -> null
        }

        private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        private val DAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
    }
}
