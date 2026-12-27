package com.example.noteapp.stats

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.stats.SessionRecorder
import com.example.noteapp.core.stats.TimeTotals
import com.example.noteapp.core.stats.TimeSession
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.ioDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Records how long each note is open and how long it is written on, and keeps the log.
 *
 * A note that is open in two panes is one note open once: opens are counted, and the session ends
 * when the last holder lets go. The app going to the background ends every session and coming back
 * starts new ones for what is still open, so the time the tablet sits in a drawer with a note on
 * screen is not "time spent".
 *
 * Writing the log is best-effort and off the main thread: the time record is the least important
 * thing in the app, and a failure to write it must never be seen by someone who is writing.
 */
class NoteTimeTracker(
    private val clock: Clock,
    private val actor: () -> String,
    private val scope: CoroutineScope,
    /** Writes a finished session. Runs off the main thread; failures are swallowed. */
    private val write: (NoteId, TimeSession) -> Unit,
    private val io: CoroutineDispatcher = ioDispatcher,
) {
    private val guard = Guard()

    /** The production sink: the note's own log, then the library's totals recomputed from it. */
    constructor(
        store: NoteStore,
        repository: LibraryRepository,
        clock: Clock,
        actor: () -> String,
        scope: CoroutineScope,
    ) : this(clock, actor, scope, { id, session ->
        store.appendSession(id, session)
        val totals = TimeTotals.of(store.readSessions(id))
        repository.updateTimeTotals(id, totals.openMillis, totals.activeMillis, totals.sessions)
    })

    private class Live(var holders: Int, var recorder: SessionRecorder)

    private val live = HashMap<NoteId, Live>()
    private var paused = false

    fun opened(id: NoteId) {
        guard.hold {
            val existing = live[id]
            if (existing != null) {
                existing.holders += 1
                return
            }
            live[id] = Live(1, SessionRecorder(clock.nowMillis(), actor()))
        }
    }

    /** Something was written - a stroke committed, text typed. */
    fun activity(id: NoteId) {
        guard.hold {
            live[id]?.recorder?.activity(clock.nowMillis())
        }
    }

    fun closed(id: NoteId) {
        guard.hold {
            val entry = live[id] ?: return
            entry.holders -= 1
            if (entry.holders > 0) return
            live.remove(id)
            if (!paused) persist(id, entry.recorder)
        }
    }

    /** The app left the foreground: every session ends here. */
    fun pauseAll() {
        guard.hold {
            if (paused) return
            paused = true
            for ((id, entry) in live) persist(id, entry.recorder)
        }
    }

    /** The app came back: what is still open starts a new session. */
    fun resumeAll() {
        guard.hold {
            if (!paused) return
            paused = false
            val now = clock.nowMillis()
            for (entry in live.values) entry.recorder = SessionRecorder(now, actor())
        }
    }

    private fun persist(id: NoteId, recorder: SessionRecorder) {
        val session = recorder.finish(clock.nowMillis()) ?: return
        scope.launch(io) { runCatching { write(id, session) } }
    }
}
