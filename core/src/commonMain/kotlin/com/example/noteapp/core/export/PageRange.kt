package com.example.noteapp.core.export

/**
 * Which pages of a note to export, as a person types it: `1-3, 5, 8-`.
 *
 * Pages are numbered from 1, as they are on screen. An open end (`8-`) runs to the last page and
 * an open start (`-3`) from the first. Pages outside the note are not silently dropped - a range
 * that names page 12 of a ten-page note is a mistake worth saying so about - but a range that
 * merely *reaches* past the end (`8-99`) is clamped, which is what people mean by it.
 */
object PageRange {

    sealed interface Result {
        /** Zero-based page indices, ascending, without repeats. Never empty. */
        data class Pages(val indices: List<Int>) : Result

        /** [part] is the piece of the text, or the page, that [problem] is about. */
        data class Invalid(val problem: Problem, val part: String = "") : Result
    }

    /** What can be wrong. The words for it are the app's, which knows the person's language. */
    enum class Problem { NO_PAGES, EMPTY, NOT_A_PAGE, NO_SUCH_PAGE, NOT_A_RANGE, BACKWARDS }

    fun parse(text: String, pageCount: Int): Result {
        if (pageCount <= 0) return Result.Invalid(Problem.NO_PAGES)
        val parts = text.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return Result.Invalid(Problem.EMPTY)

        val chosen = mutableSetOf<Int>()
        for (part in parts) {
            val dash = part.indexOf('-')
            if (dash < 0) {
                val page = part.toIntOrNull() ?: return Result.Invalid(Problem.NOT_A_PAGE, part)
                if (page !in 1..pageCount) return Result.Invalid(Problem.NO_SUCH_PAGE, "$page")
                chosen += page - 1
                continue
            }
            val startText = part.substring(0, dash).trim()
            val endText = part.substring(dash + 1).trim()
            val start = if (startText.isEmpty()) 1 else startText.toIntOrNull()
                ?: return Result.Invalid(Problem.NOT_A_RANGE, part)
            val end = if (endText.isEmpty()) pageCount else endText.toIntOrNull()
                ?: return Result.Invalid(Problem.NOT_A_RANGE, part)
            if (start < 1) return Result.Invalid(Problem.NO_SUCH_PAGE, "$start")
            if (start > pageCount) return Result.Invalid(Problem.NO_SUCH_PAGE, "$start")
            if (end < start) return Result.Invalid(Problem.BACKWARDS, part)
            for (page in start..minOf(end, pageCount)) chosen += page - 1
        }
        return Result.Pages(chosen.sorted())
    }

    /** `[0, 1, 2, 4]` as `1-3, 5` - how a chosen set reads back to the person. */
    fun describe(indices: List<Int>): String {
        val pages = indices.map { it + 1 }.distinct().sorted()
        if (pages.isEmpty()) return ""
        val out = mutableListOf<String>()
        var start = pages.first()
        var previous = start
        for (page in pages.drop(1) + (Int.MAX_VALUE)) {
            if (page == previous + 1) {
                previous = page
                continue
            }
            out += if (start == previous) "$start" else "$start-$previous"
            start = page
            previous = page
        }
        return out.joinToString(", ")
    }
}
