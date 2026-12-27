package com.example.noteapp.core.stats

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One stretch of a note being open in the foreground, and how much of it was spent writing.
 *
 * Sessions are the record; every total is computed from them. That is what lets two devices' logs
 * merge without counting a minute twice - a session is identified by who wrote it and when it
 * began, so the same session arriving by two routes is one session.
 */
@Serializable
data class TimeSession(
    val startMillis: Long,
    val endMillis: Long,
    /** Of the time open, the part that had writing activity in it. Never more than it. */
    val activeMillis: Long,
    /** The device that recorded it. */
    val actor: String = "",
) {
    val openMillis: Long get() = (endMillis - startMillis).coerceAtLeast(0L)
    val key: String get() = "$actor@$startMillis"
}

/** Time open and time writing, added up. */
data class TimeTotals(val openMillis: Long = 0L, val activeMillis: Long = 0L, val sessions: Int = 0) {
    operator fun plus(other: TimeTotals) = TimeTotals(
        openMillis + other.openMillis,
        activeMillis + other.activeMillis,
        sessions + other.sessions,
    )

    companion object {
        fun of(sessions: Collection<TimeSession>) = TimeTotals(
            sessions.sumOf { it.openMillis },
            sessions.sumOf { it.activeMillis },
            sessions.size,
        )
    }
}

/**
 * The sessions of one note, as the lines of a file (`sessions.jsonl`) kept with the note.
 *
 * One JSON object per line, appended as sessions end. A line cut short by a crash or a half-synced
 * file is skipped rather than failing the whole log: the log is a record of time, and losing one
 * line costs one session, never the note.
 */
object SessionLog {
    const val FILE_NAME: String = "sessions.jsonl"

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(session: TimeSession): String = json.encodeToString(TimeSession.serializer(), session)

    fun decode(text: String): List<TimeSession> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { line -> runCatching { json.decodeFromString(TimeSession.serializer(), line) }.getOrNull() }
        .filter { it.endMillis >= it.startMillis && it.activeMillis in 0..(it.endMillis - it.startMillis) }
        .toList()

    /** Two logs as one: a session in both is counted once. */
    fun merge(a: List<TimeSession>, b: List<TimeSession>): List<TimeSession> =
        (a + b).distinctBy { it.key }.sortedBy { it.startMillis }
}

/**
 * Turns "the note was opened", "something was written" and "the note was left" into a session.
 *
 * **Active** time is the time that *had writing in it*, not the time the pen was down: each piece
 * of activity is credited with the time since the one before it, but at most [idleMillis]. Thirty
 * seconds of thinking between two lines of an equation is still working on the note; a coffee is
 * not. The first activity is measured from the moment the note was opened, so reading what you
 * wrote last time before adding to it counts, up to the same limit.
 *
 * Pure: it is told the time, and never asks. The caller decides what is an activity (a stroke
 * committed, text typed) and what ends a session (the note closed, the app sent to the background).
 */
class SessionRecorder(
    private val startMillis: Long,
    private val actor: String,
    private val idleMillis: Long = DEFAULT_IDLE_MILLIS,
) {
    private var lastActivity = startMillis
    private var active = 0L
    private var finished = false

    fun activity(nowMillis: Long) {
        if (finished) return
        // A clock that went backwards (a manual change, a time zone fix) is ignored, not negative.
        val gap = (nowMillis - lastActivity).coerceAtLeast(0L)
        active += minOf(gap, idleMillis)
        lastActivity = maxOf(lastActivity, nowMillis)
    }

    /** Ends the session. Null for one too short to mean anything. */
    fun finish(nowMillis: Long): TimeSession? {
        if (finished) return null
        finished = true
        val end = maxOf(nowMillis, startMillis)
        val open = end - startMillis
        if (open < MIN_SESSION_MILLIS) return null
        return TimeSession(startMillis, end, active.coerceAtMost(open), actor)
    }

    companion object {
        const val DEFAULT_IDLE_MILLIS: Long = 30_000L

        /** A note opened and closed in under two seconds was a mis-tap, not a session. */
        const val MIN_SESSION_MILLIS: Long = 2_000L
    }
}

/**
 * Sessions cut into days, for a statistics screen that says "Tuesday: 1 h 20 min".
 *
 * A session that runs past midnight is split there, so the time lands on the day it happened.
 * The day boundary is the person's own, which is why the zone is passed in rather than assumed.
 */
object TimeStats {
    private const val DAY_MILLIS = 86_400_000L

    /** Time zone offset at an instant, in milliseconds; `{ 0 }` for UTC. */
    fun interface ZoneOffset {
        fun at(epochMillis: Long): Long
    }

    /** The day number (days since 1970-01-01 in the person's zone) of an instant. */
    fun dayOf(epochMillis: Long, zone: ZoneOffset): Long =
        (epochMillis + zone.at(epochMillis)).floorDiv(DAY_MILLIS)

    /**
     * Totals per day. Active time is shared across the days of a session in proportion to the open
     * time on each, since the log does not say *when* in a session the writing was.
     */
    fun perDay(sessions: Collection<TimeSession>, zone: ZoneOffset): Map<Long, TimeTotals> {
        val days = mutableMapOf<Long, TimeTotals>()
        for (session in sessions) {
            val open = session.openMillis
            if (open == 0L) continue
            var cursor = session.startMillis
            var remainingActive = session.activeMillis
            var remainingOpen = open
            while (cursor < session.endMillis) {
                val day = dayOf(cursor, zone)
                val dayEnd = (day + 1) * DAY_MILLIS - zone.at(cursor)
                val sliceEnd = minOf(session.endMillis, maxOf(dayEnd, cursor + 1))
                val slice = sliceEnd - cursor
                val active = if (sliceEnd == session.endMillis) {
                    remainingActive
                } else {
                    (session.activeMillis.toDouble() * slice / open).toLong().coerceAtMost(remainingActive)
                }
                val isFirst = cursor == session.startMillis
                days[day] = (days[day] ?: TimeTotals()) +
                    TimeTotals(slice, active, if (isFirst) 1 else 0)
                remainingActive -= active
                remainingOpen -= slice
                cursor = sliceEnd
            }
        }
        return days.entries.sortedBy { it.key }.associate { it.key to it.value }
    }

    /** Sessions that began on or after [fromDay] (inclusive) in the person's zone. */
    fun since(sessions: Collection<TimeSession>, fromDay: Long, zone: ZoneOffset): List<TimeSession> =
        sessions.filter { dayOf(it.startMillis, zone) >= fromDay }
}
