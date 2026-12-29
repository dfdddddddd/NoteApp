package com.example.noteapp.core.office

import kotlin.test.Test
import kotlin.test.assertEquals

/** Against what Excel shows for the same number and pattern. */
class CellNumbersTest {
    private val numbers = CellNumbers()
    private fun all(vararg cases: Triple<Double, String, String>) {
        for ((value, pattern, shown) in cases) assertEquals(shown, numbers.format(value, pattern), "$value as $pattern")
    }

    @Test
    fun aNumberWithoutAPatternIsAsShortAsItCanBe() = all(
        Triple(12.0, "General", "12"),
        Triple(-3.5, "General", "-3.5"),
        Triple(0.30000000000000004, "General", "0.3"),
        Triple(1234567890123.0, "General", "1234567890123"),
        Triple(0.0, "General", "0"),
        Triple(1.0 / 3, "General", "0.3333333333"),
        Triple(6.02214076e23, "General", "6.02214E+23"),
        Triple(0.00000123, "General", "1.23E-06"),
    )

    @Test
    fun decimalsAndThousands() = all(
        Triple(1234.5, "#,##0.00", "1,234.50"),
        Triple(1234567.0, "#,##0", "1,234,567"),
        Triple(999.999, "#,##0.00", "1,000.00"),
        Triple(1.005, "0.00", "1.01"),
        Triple(0.5, "0", "1"),
        Triple(0.4, "0", "0"),
        Triple(0.25, "#.##", ".25"),
        Triple(2.0, "0.0#", "2.0"),
        Triple(7.0, "000", "007"),
        Triple(1234567.0, "#,##0,", "1,235"),
        Triple(-1234.0, "#,##0", "-1,234"),
        Triple(-0.001, "0.00", "0.00"),
    )

    @Test
    fun percentPowersAndWords() = all(
        Triple(0.256, "0.0%", "25.6%"),
        Triple(1.0, "0%", "100%"),
        Triple(12345.0, "0.00E+00", "1.23E+04"),
        Triple(1250.0, "#,##0.00\\ \"Kč\"", "1,250.00 Kč"),
        Triple(99.5, "[$€-2] #,##0.00", "€ 99.50"),
        Triple(-5.0, "#,##0;[Red](#,##0)", "(5)"),
        Triple(-5.0, "#,##0;[Red]-#,##0", "-5"),
        Triple(0.0, "#,##0;-#,##0;\"-\"", "-"),
        Triple(420123456.0, "000\\-000\\-000", "420-123-456"),
        Triple(5.0, ";;;", ""),
    )

    @Test
    fun datesAndTimes() = all(
        Triple(46385.0, "d.m.yyyy", "29.12.2026"),
        Triple(46385.0, "yyyy\\-mm\\-dd", "2026-12-29"),
        Triple(46385.0, "dddd d mmmm yy", "Tuesday 29 December 26"),
        Triple(46385.75, "dd/mm/yyyy hh:mm", "29/12/2026 18:00"),
        Triple(0.5, "h:mm AM/PM", "12:00 PM"),
        Triple(0.0, "h:mm AM/PM", "12:00 AM"),
        Triple(1.5, "[h]:mm", "36:00"),
        Triple(0.000725694444444444, "mm:ss.0", "01:02.7"),
        Triple(60.0, "d.m.yyyy", "29.2.1900"),
        Triple(59.0, "d.m.yyyy", "28.2.1900"),
        Triple(61.0, "d.m.yyyy", "1.3.1900"),
        Triple(1.0, "d.m.yyyy", "1.1.1900"),
        // The last second of a day may not turn into 60 seconds.
        Triple(46385.999999, "d.m. h:mm:ss", "30.12. 0:00:00"),
    )

    @Test
    fun aSheetMayCountItsDaysFrom1904() {
        assertEquals("29.12.2026", CellNumbers(from1904 = true).format(46385.0 - 1462, "d.m.yyyy"))
    }

    @Test
    fun inCzechAsCzechExcelShowsIt() {
        val czech = CellNumbers(NumberLook.CZECH)
        assertEquals("1\u00A0234,50", czech.format(1234.5, "#,##0.00"))
        assertEquals("3,14", czech.format(3.14, "General"))
        assertEquals("29.12.2026", czech.format(46385.0, CellNumbers.builtIn(14, NumberLook.CZECH)!!))
    }
}
