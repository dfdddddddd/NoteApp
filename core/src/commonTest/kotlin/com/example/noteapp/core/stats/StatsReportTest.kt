package com.example.noteapp.core.stats

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StatsReportTest {
    private val utc = TimeStats.ZoneOffset { 0L }
    private val day = 86_400_000L
    private fun s(dayNo: Long, openMin: Long, activeMin: Long = openMin / 2) =
        TimeSession(day * dayNo + 3_600_000, day * dayNo + 3_600_000 + openMin * 60_000, activeMin * 60_000)

    // Deliberately not in order of time spent, so a ranking that forgets to sort is seen.
    private val notes = listOf(
        NoteTime("3", "Shopping", null, listOf(s(2, 5))),
        NoteTime("2", "Physics", "School", listOf(s(10, 20))),
        NoteTime("1", "Maths", "School", listOf(s(10, 60), s(11, 30))),
    )

    @Test
    fun totalsAndRankingsOverEverything() {
        val r = StatsBuilder.build(notes, null, utc)
        assertEquals(115 * 60_000L, r.totals.openMillis)
        assertEquals(listOf("Maths", "Physics", "Shopping"), r.notes.map { it.name })
        assertEquals(listOf("School", "No folder"), r.folders.map { it.name })
        assertEquals(listOf("School", "No folder"), StatsBuilder.build(notes.reversed(), null, utc).folders.map { it.name })
        assertEquals(110 * 60_000L, r.folders.first().totals.openMillis)
    }

    @Test
    fun aPeriodLeavesOutOlderSessionsAndNotesWithNone() {
        val r = StatsBuilder.build(notes, 9, utc)
        assertEquals(110 * 60_000L, r.totals.openMillis)
        assertEquals(listOf("Maths", "Physics"), r.notes.map { it.name })
        assertEquals(listOf("School"), r.folders.map { it.name })
    }

    @Test
    fun daysAreOldestFirstAndSumToTheTotal() {
        val r = StatsBuilder.build(notes, null, utc)
        assertEquals(listOf(2L, 10L, 11L), r.days.map { it.first })
        assertEquals(r.totals.openMillis, r.days.sumOf { it.second.openMillis })
    }

    @Test
    fun noSessionsIsAnEmptyReport() {
        assertTrue(StatsBuilder.build(emptyList(), null, utc).isEmpty)
        assertTrue(StatsBuilder.build(notes, 999, utc).isEmpty)
    }

    @Test
    fun timeIsSaidTheWayPeopleSayIt() {
        assertEquals("1 h 20 min", StatsBuilder.describe(80 * 60_000L))
        assertEquals("2 h", StatsBuilder.describe(120 * 60_000L))
        assertEquals("1 h 5 min", StatsBuilder.describe(65 * 60_000L))
        assertEquals("45 min", StatsBuilder.describe(45 * 60_000L))
        assertEquals("30 s", StatsBuilder.describe(30_000L))
        assertEquals("0 s", StatsBuilder.describe(-5L))
    }
}
