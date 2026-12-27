package com.example.noteapp.core.format

import com.example.noteapp.core.stats.TimeStats

/**
 * Which versions are worth keeping: all of today, then the last of each day, then the last of each week.
 *
 * The last of a week is also the last of its day, so what is kept as a day grows old is never
 * something already thrown away, and thinning often or seldom ends the same.
 */
object VersionThinning {
    const val DAYS: Long = 30

    /** The ones of [versions], newest first, that can go. */
    fun toDrop(versions: List<NoteVersion>, nowMillis: Long, zone: TimeStats.ZoneOffset): List<NoteVersion> {
        val today = TimeStats.dayOf(nowMillis, zone)
        val covered = mutableSetOf<Pair<String, Long>>()
        return versions.filter { version ->
            val day = TimeStats.dayOf(version.editedAtMillis, zone)
            val first = when {
                day >= today -> true
                today - day <= DAYS -> covered.add("day" to day)
                // Day 0 was a Thursday; weeks begin on Monday.
                else -> covered.add("week" to (day + 3).floorDiv(7L))
            }
            // The newest is the first of its day or week, whichever that is, so it always stays.
            version.name == null && !first
        }
    }
}
