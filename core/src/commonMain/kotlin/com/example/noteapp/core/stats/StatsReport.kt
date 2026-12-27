package com.example.noteapp.core.stats

/** A note and the sessions recorded for it, as the statistics screen is built from. */
data class NoteTime(
    val noteId: String,
    val title: String,
    /** The folder it is in (its name), or null at the library root. */
    val folder: String?,
    val sessions: List<TimeSession>,
)

/** One line of a ranking: a name and the time spent on it. */
data class TimeRow(val name: String, val totals: TimeTotals)

/** What the statistics screen shows for a period. */
data class StatsReport(
    val totals: TimeTotals,
    /** Oldest day first; days with no time are absent. Keys are day numbers, see [TimeStats.dayOf]. */
    val days: List<Pair<Long, TimeTotals>>,
    /** Most time first. */
    val notes: List<TimeRow>,
    val folders: List<TimeRow>,
) {
    val isEmpty: Boolean get() = totals.openMillis == 0L
}

object StatsBuilder {

    /** Name used for notes that are not in any folder. */
    const val ROOT_FOLDER: String = "No folder"

    /**
     * Statistics over sessions that began on or after [fromDay], or over everything when null.
     *
     * By *start day*, so a session is wholly in or wholly out of a period; the per-day bars still
     * split it at midnight.
     */
    fun build(notes: List<NoteTime>, fromDay: Long?, zone: TimeStats.ZoneOffset): StatsReport {
        val inPeriod = notes.map { note ->
            note to if (fromDay == null) note.sessions else TimeStats.since(note.sessions, fromDay, zone)
        }.filter { it.second.isNotEmpty() }

        val everySession = inPeriod.flatMap { it.second }
        val days = TimeStats.perDay(everySession, zone).toList()

        val noteRows = inPeriod
            .map { (note, sessions) -> TimeRow(note.title, TimeTotals.of(sessions)) }
            .sortedByDescending { it.totals.openMillis }
        val folderRows = inPeriod
            .groupBy { it.first.folder ?: ROOT_FOLDER }
            .map { (folder, group) -> TimeRow(folder, TimeTotals.of(group.flatMap { it.second })) }
            .sortedByDescending { it.totals.openMillis }
        return StatsReport(TimeTotals.of(everySession), days, noteRows, folderRows)
    }

    /** "1 h 20 min", "45 min", "30 s": time as a person says it. */
    fun describe(millis: Long): String {
        val seconds = (millis / 1000).coerceAtLeast(0)
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return when {
            hours > 0 && minutes > 0 -> "$hours h $minutes min"
            hours > 0 -> "$hours h"
            minutes > 0 -> "$minutes min"
            else -> "$seconds s"
        }
    }
}
