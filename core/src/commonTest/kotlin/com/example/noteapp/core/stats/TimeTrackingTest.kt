package com.example.noteapp.core.stats

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimeTrackingTest {

    private val utc = TimeStats.ZoneOffset { 0L }
    private val minute = 60_000L

    // ---- the recorder ------------------------------------------------------------------------

    @Test
    fun aSessionIsTheTimeOpenAndOnlyTheTimeWithWritingInItIsActive() {
        val r = SessionRecorder(startMillis = 0, actor = "tab")
        r.activity(10_000)
        r.activity(20_000)
        val s = r.finish(10 * minute)!!
        assertEquals(10 * minute, s.openMillis)
        assertEquals(20_000, s.activeMillis)
    }

    @Test
    fun aLongPauseCountsAtMostTheIdleLimit() {
        val r = SessionRecorder(0, "tab", idleMillis = 30_000)
        r.activity(5_000)
        r.activity(5_000 + 10 * minute) // a coffee
        r.activity(5_000 + 10 * minute + 4_000)
        val s = r.finish(20 * minute)!!
        assertEquals(5_000 + 30_000 + 4_000, s.activeMillis)
    }

    @Test
    fun readingBeforeTheFirstStrokeCountsUpToTheLimitToo() {
        val r = SessionRecorder(0, "tab", idleMillis = 30_000)
        r.activity(5 * minute)
        assertEquals(30_000, r.finish(6 * minute)!!.activeMillis)
    }

    @Test
    fun activeTimeNeverExceedsOpenTime() {
        val r = SessionRecorder(0, "tab", idleMillis = 30_000)
        r.activity(1_000)
        r.activity(2_000)
        r.activity(3_000)
        val s = r.finish(3_500)!!
        assertTrue(s.activeMillis <= s.openMillis)
    }

    @Test
    fun writingStampedAfterTheEndOfTheSessionCannotMakeActiveExceedOpen() {
        val r = SessionRecorder(0, "tab", idleMillis = 30_000)
        r.activity(20_000)
        val s = r.finish(5_000)!!
        assertEquals(5_000, s.openMillis)
        assertTrue(s.activeMillis <= s.openMillis, "active ${s.activeMillis} > open ${s.openMillis}")
    }

    @Test
    fun aClockThatGoesBackwardsAddsNothingAndNeverSubtracts() {
        val r = SessionRecorder(100_000, "tab")
        r.activity(105_000)
        r.activity(50_000)
        r.activity(110_000)
        assertEquals(10_000, r.finish(120_000)!!.activeMillis)
    }

    @Test
    fun aMisTapIsNotASession() {
        assertNull(SessionRecorder(0, "tab").finish(1_500))
    }

    @Test
    fun finishingTwiceGivesOneSessionAndLateActivityIsIgnored() {
        val r = SessionRecorder(0, "tab")
        r.activity(1_000)
        val first = r.finish(10_000)
        r.activity(20_000)
        assertNull(r.finish(30_000))
        assertEquals(1_000, first!!.activeMillis)
    }

    // ---- the log -----------------------------------------------------------------------------

    @Test
    fun aLogRoundTripsAndATornLastLineCostsOnlyThatLine() {
        val a = TimeSession(0, 10_000, 5_000, "x")
        val b = TimeSession(20_000, 40_000, 8_000, "x")
        val text = SessionLog.encode(a) + "\n" + SessionLog.encode(b) + "\n" + SessionLog.encode(a).take(20)
        assertEquals(listOf(a, b), SessionLog.decode(text))
    }

    @Test
    fun nonsenseSessionsAreDropped() {
        val bad = listOf(
            """{"startMillis":10,"endMillis":5,"activeMillis":0}""",
            """{"startMillis":0,"endMillis":10,"activeMillis":99}""",
            """{"startMillis":0,"endMillis":10,"activeMillis":-1}""",
            "not json at all",
        ).joinToString("\n")
        assertEquals(emptyList(), SessionLog.decode(bad))
    }

    @Test
    fun theSameSessionArrivingTwiceIsCountedOnce() {
        val a = TimeSession(0, 10_000, 5_000, "tablet")
        val phone = TimeSession(0, 10_000, 5_000, "phone")
        val merged = SessionLog.merge(listOf(a), listOf(a, phone))
        assertEquals(2, merged.size, "same start on two devices are two sessions; the same one twice is one")
        assertEquals(20_000, TimeTotals.of(merged).openMillis)
    }

    @Test
    fun totalsAddUp() {
        val t = TimeTotals.of(listOf(TimeSession(0, 10_000, 4_000), TimeSession(50_000, 60_000, 6_000)))
        assertEquals(TimeTotals(20_000, 10_000, 2), t)
    }

    // ---- days --------------------------------------------------------------------------------

    private val day = 86_400_000L

    @Test
    fun aSessionLandsOnItsDay() {
        val s = TimeSession(day * 5 + 3_600_000, day * 5 + 7_200_000, 1_000_000)
        val days = TimeStats.perDay(listOf(s), utc)
        assertEquals(listOf(5L), days.keys.toList())
        assertEquals(TimeTotals(3_600_000, 1_000_000, 1), days.getValue(5))
    }

    @Test
    fun aSessionAcrossMidnightIsSplitThereAndNothingIsLost() {
        val s = TimeSession(day * 5 + day - 600_000, day * 6 + 1_800_000, 1_200_000)
        val days = TimeStats.perDay(listOf(s), utc)
        assertEquals(600_000, days.getValue(5).openMillis)
        assertEquals(1_800_000, days.getValue(6).openMillis)
        assertEquals(1_200_000, days.values.sumOf { it.activeMillis }, "active time is shared, not lost")
        assertEquals(1, days.values.sumOf { it.sessions }, "a session is counted once, on the day it began")
    }

    @Test
    fun splittingAcrossMidnightKeepsEveryMillisecondOfActiveTime() {
        val s = TimeSession(day * 5 + day - 333_333, day * 6 + 777_777, 1_000_001)
        assertEquals(1_000_001, TimeStats.perDay(listOf(s), utc).values.sumOf { it.activeMillis })
    }

    @Test
    fun theDayIsThePersonsOwnNotUtc() {
        // 23:30 UTC on day 5 is already day 6 in UTC+2.
        val plusTwo = TimeStats.ZoneOffset { 2 * 3_600_000L }
        val s = TimeSession(day * 5 + 23 * 3_600_000 + 1_800_000, day * 5 + 23 * 3_600_000 + 2_400_000, 0)
        assertEquals(listOf(6L), TimeStats.perDay(listOf(s), plusTwo).keys.toList())
        assertEquals(listOf(5L), TimeStats.perDay(listOf(s), utc).keys.toList())
    }

    @Test
    fun aSessionBeforeTheEpochStillLandsOnADay() {
        assertEquals(-1L, TimeStats.dayOf(-1, utc))
    }

    @Test
    fun sinceKeepsSessionsFromThatDayOn() {
        val old = TimeSession(day * 1, day * 1 + 10_000, 0)
        val recent = TimeSession(day * 9, day * 9 + 10_000, 0)
        assertEquals(listOf(recent), TimeStats.since(listOf(old, recent), 5, utc))
    }
}
