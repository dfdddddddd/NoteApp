package com.example.noteapp.watch

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.library.NoteEntry
import kotlinx.coroutines.CancellationException

/** What of the notes is on its way to the watch, or there. In the app it is the Wearable Data Layer. */
interface WatchLine {
    /** Whether a watch with the app on it has been paired, near or not. */
    suspend fun hasWatch(): Boolean

    suspend fun there(): There

    suspend fun put(note: WatchNote)

    suspend fun put(note: String, page: WatchPage, picture: ByteArray)

    /** Takes a note away with all its pages, or one page. */
    suspend fun remove(place: WatchPlace)

    class There(val notes: Map<String, WatchNote>, /** Each page's mark. */ val pages: Map<WatchPlace.Page, String>)
}

/** Makes what the watch has the same as what was chosen for it. */
class WatchSender(
    private val repository: LibraryRepository,
    private val line: WatchLine,
    private val drawing: WatchDrawing,
    private val isLocked: (NoteId) -> Boolean,
) {
    /**
     * Takes away what is no longer to be there, and sends what is new.
     *
     * What was sent is asked of the line itself, which keeps it while the watch is away. So this can be cut
     * short anywhere, and the next time goes on from there.
     *
     * [isAsked]: a watch has just asked, so there is one. False when something is left to be tried again.
     */
    suspend fun run(isAsked: Boolean = false): Boolean {
        val chosen = repository.allNotes().filter { it.onWatch && !isLocked(it.id) }
        val there = line.there()
        val ids = chosen.mapTo(HashSet()) { it.id.value }
        for (gone in (there.notes.keys + there.pages.keys.map { it.note }) - ids) line.remove(WatchPlace.Note(gone))
        if (chosen.isEmpty() || !(isAsked || line.hasWatch())) return true
        var isDone = true
        for (note in chosen) {
            try {
                send(note, there.notes[note.id.value], there.pages.filterKeys { it.note == note.id.value }.mapKeys { it.key.page })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The others are not kept waiting for one that cannot be read, or that is only on its way here.
                isDone = false
            }
        }
        return isDone
    }

    private suspend fun send(note: NoteEntry, sent: WatchNote?, marks: Map<String, String>) {
        if (sent != null && sent.isWhole && sent.title == note.title && sent.modifiedAtMillis == note.modifiedAtMillis && sent.pages.all { marks[it.id] == it.mark }) return
        val pages = drawing.open(note.id) { pages ->
            pages.map { page ->
                val about = if (page.lacksSomething) page.about.copy(mark = page.about.mark + UNFINISHED) else page.about
                if (marks[about.id] != about.mark) {
                    val picture = page.draw()
                    if (isLocked(note.id)) return@open null
                    line.put(note.id.value, about, picture)
                }
                about
            }
        }
        // It may have been locked while it was being drawn or was on its way.
        if (pages == null || isLocked(note.id)) return line.remove(WatchPlace.Note(note.id.value))
        val now = WatchNote(note.id.value, note.title, note.modifiedAtMillis, pages, isWhole = pages.none { it.mark.endsWith(UNFINISHED) })
        if (now != sent) line.put(now)
        for (gone in marks.keys - pages.mapTo(HashSet()) { it.id }) line.remove(WatchPlace.Page(note.id.value, gone))
    }

    private companion object {
        /** On the mark of a page that was drawn without something that is not here yet, so that it is drawn again when it is. */
        const val UNFINISHED = "-unfinished"
    }
}
