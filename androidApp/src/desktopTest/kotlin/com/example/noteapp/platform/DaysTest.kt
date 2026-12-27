package com.example.noteapp.platform

import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Days are worked out here, because not every system has Java's calendar. Java's calendar says whether they are right. */
class DaysTest {
    private val before = TimeZone.getDefault()

    @AfterTest fun back() = TimeZone.setDefault(before)

    @Test
    fun daysAndYearsAreThoseOfTheCalendar() {
        val random = Random(4)
        for (zone in listOf("Europe/Prague", "America/New_York", "Asia/Kolkata", "Pacific/Auckland", "UTC")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            val id = ZoneId.of(zone)
            // Clock changes in Prague are among them: the night of 28/29 March and 24/25 October 2026.
            val moments = (0 until 400).map { Instant.parse("2026-03-27T00:00:00Z").toEpochMilli() + it * 1_800_000L } +
                (0 until 400).map { Instant.parse("2026-10-23T00:00:00Z").toEpochMilli() + it * 1_800_000L } +
                (0 until 2_000).map { random.nextLong(Instant.parse("1971-01-01T00:00:00Z").toEpochMilli(), Instant.parse("2101-01-01T00:00:00Z").toEpochMilli()) }
            for (at in moments) {
                val moment = Instant.ofEpochMilli(at).atZone(id)
                assertEquals(moment.toLocalDate().atStartOfDay(id).toInstant().toEpochMilli(), startOfDay(at), "$moment")
                assertEquals(moment.year, yearOf(at), "$moment")
            }
        }
    }
}
