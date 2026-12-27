package com.example.noteapp.core.format

import com.example.noteapp.core.stats.TimeStats
import kotlin.test.Test
import kotlin.test.assertEquals

class VersionThinningTest {
    private val utc = TimeStats.ZoneOffset { 0 }
    private val hour = 3_600_000L
    private val day = 24 * hour

    /** Midnight before a Monday. */
    private val monday = 1_700_438_400_000L

    private fun at(millis: Long, name: String? = null) = NoteVersion("$millis", millis, millis, "n", 1, 0, "$millis", name)

    private fun kept(versions: List<NoteVersion>, now: Long, zone: TimeStats.ZoneOffset = utc): List<Long> {
        val newestFirst = versions.sortedByDescending { it.keptAtMillis }
        return (newestFirst - VersionThinning.toDrop(newestFirst, now, zone).toSet()).map { it.editedAtMillis }
    }

    @Test
    fun allOfTodayStays() {
        val today = (0..9).map { at(monday + it * hour) }
        assertEquals(10, kept(today, monday + 10 * hour).size)
    }

    @Test
    fun ofAnEarlierDayTheLastOneStays() {
        val versions = listOf(at(monday - 3 * hour), at(monday - 2 * hour), at(monday - 1), at(monday), at(monday + hour))
        assertEquals(listOf(monday + hour, monday, monday - 1), kept(versions, monday + 2 * hour))
    }

    @Test
    fun aDayIsAsTheClockOnTheWallSaysIt() {
        // One o'clock at night here is still the day before in UTC.
        val here = TimeStats.ZoneOffset { 2 * hour }
        val versions = listOf(at(monday - hour), at(monday + hour))
        assertEquals(2, kept(versions, monday + 3 * hour, here).size)
        assertEquals(2, kept(versions, monday + 3 * hour, utc).size)
        assertEquals(1, kept(versions, monday + day + 3 * hour, here).size)
        assertEquals(2, kept(versions, monday + day + 3 * hour, utc).size)
    }

    @Test
    fun afterThirtyDaysTheLastOfEachWeekStays() {
        val now = monday + 70 * day
        // Monday to Sunday, and the Monday after.
        val versions = (0..7).map { at(monday + it * day) } + at(now)
        assertEquals(listOf(now, monday + 7 * day, monday + 6 * day), kept(versions, now))
        val lately = (0..29).map { at(now - it * day) }
        assertEquals(30, kept(lately, now).size)
    }

    @Test
    fun aNamedOneStaysAndSoDoesTheNewestHoweverOld() {
        val now = monday + 400 * day
        val versions = listOf(at(monday, "Before the exam"), at(monday + 1), at(monday + 2, "After"), at(monday + 3))
        assertEquals(listOf(monday + 3, monday + 2, monday), kept(versions, now))
    }

    @Test
    fun thinningDailyEndsLikeThinningOnce() {
        val all = (0 until 100 * 4).map { at(monday + it * 6 * hour) }
        val end = all.last().editedAtMillis
        var daily = emptyList<NoteVersion>()
        for (version in all) {
            daily = listOf(version) + daily
            daily = daily - VersionThinning.toDrop(daily, version.keptAtMillis, utc).toSet()
        }
        assertEquals(kept(all, end), daily.map { it.editedAtMillis })
    }
}
