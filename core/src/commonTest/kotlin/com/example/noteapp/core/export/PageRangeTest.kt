package com.example.noteapp.core.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PageRangeTest {

    private fun pages(text: String, count: Int = 10): List<Int> =
        (PageRange.parse(text, count) as PageRange.Result.Pages).indices

    private fun invalid(text: String, count: Int = 10): Pair<PageRange.Problem, String> =
        (PageRange.parse(text, count) as PageRange.Result.Invalid).let { it.problem to it.part }

    @Test
    fun `single pages and ranges are one based on screen and zero based in the result`() {
        assertEquals(listOf(0, 1, 2, 4), pages("1-3, 5"))
    }

    @Test
    fun `an open end runs to the last page and an open start from the first`() {
        assertEquals(listOf(7, 8, 9), pages("8-"))
        assertEquals(listOf(0, 1, 2), pages("-3"))
    }

    @Test
    fun `order and repeats do not matter`() {
        assertEquals(listOf(1, 2, 4), pages("5, 3, 2"))
        assertEquals(listOf(0, 2, 4), pages("5, 1, 3, 3, 1-1"))
    }

    @Test
    fun `a range reaching past the end is clamped but a page past the end is a mistake`() {
        assertEquals(listOf(7, 8, 9), pages("8-99"))
        assertEquals(PageRange.Problem.NO_SUCH_PAGE to "12", invalid("12"))
        assertEquals(PageRange.Problem.NO_SUCH_PAGE to "11", invalid("11-12"))
    }

    @Test
    fun `nonsense is refused with a reason that names it`() {
        assertEquals(PageRange.Problem.NOT_A_PAGE to "abc", invalid("abc"))
        assertEquals(PageRange.Problem.NO_SUCH_PAGE to "0", invalid("0"))
        assertEquals(PageRange.Problem.BACKWARDS to "5-2", invalid("5-2"))
        assertEquals(PageRange.Problem.NOT_A_RANGE to "1-x", invalid("1-x"))
        assertEquals(PageRange.Problem.EMPTY, invalid("").first)
        assertEquals(PageRange.Problem.EMPTY, invalid("   ").first)
        assertEquals(PageRange.Problem.NO_PAGES, invalid("1", count = 0).first)
    }

    @Test
    fun `separators of every ordinary kind work`() {
        assertEquals(listOf(0, 2, 4), pages("1;3 5"))
        assertEquals(listOf(0, 1, 4), pages("1-2,5"))
    }

    @Test
    fun `a chosen set reads back the way it was typed`() {
        assertEquals("1-3, 5", PageRange.describe(listOf(0, 1, 2, 4)))
        assertEquals("1, 3, 5", PageRange.describe(listOf(4, 0, 2)))
        assertEquals("2-3", PageRange.describe(listOf(1, 2, 2)))
        assertEquals("", PageRange.describe(emptyList()))
        assertEquals(listOf(0, 1, 2, 4), pages(PageRange.describe(listOf(0, 1, 2, 4))))
    }
}
