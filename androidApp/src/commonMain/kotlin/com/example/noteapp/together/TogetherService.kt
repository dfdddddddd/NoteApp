package com.example.noteapp.together

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.live.LiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LivePen
import com.example.noteapp.core.live.LiveSession
import com.example.noteapp.core.live.LiveStatus
import com.example.noteapp.core.live.LiveTrouble
import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path

/** What came of an invitation somebody was given. */
sealed interface Joining {
    /** It is on its way, or waits for somebody who has it. */
    data class Waiting(val id: NoteId) : Joining
    data class Here(val id: NoteId) : Joining
    data object NotAnInvitation : Joining
    data object Locked : Joining
}

/**
 * Notes written together with others: which ones, and with whom just now.
 *
 * A note is only shared while it is being looked at. Then the others are met without being asked again, for as long
 * as this has not been ended, and what was written alone meanwhile is caught up on.
 */
class TogetherService(
    val book: TogetherBook,
    private val store: NoteStore,
    private val sessions: NoteSessions,
    private val repository: LibraryRepository,
    private val crypto: Crypto,
    private val connector: LiveConnector,
    private val fileSystem: FileSystem,
    private val scratch: Path,
    private val scope: CoroutineScope,
    private val quiet: suspend () -> Unit = {},
    private val now: () -> Long = ::nowMillis,
    /** How long a note that has come is still shared without being looked at: its pictures may be on their way. */
    private val afterArrival: Long = 60_000L,
) {
    private class Meeting(val invite: LiveInvite, val live: LiveSession, val job: Job)

    private val guard = Guard()
    private val shown = HashMap<NoteId, Int>()
    private val meetings = HashMap<NoteId, Meeting>()
    /** The last one of each note, which may still be putting things away. */
    private val lastJobs = HashMap<NoteId, Job>()
    /** One that is not here yet, and so is not shown either. */
    private var awaited: NoteId? = null
    private var lastPen = 0L

    private val running = MutableStateFlow<Map<NoteId, LiveSession>>(emptyMap())
    /** The notes that are being written together at this moment. */
    val live: StateFlow<Map<NoteId, LiveSession>> = running.asStateFlow()

    private val came = MutableSharedFlow<NoteId>(extraBufferCapacity = 8)
    /** Notes that came here for the first time. */
    val arrivals: SharedFlow<NoteId> = came.asSharedFlow()

    fun isShared(id: NoteId): Boolean = book.inviteFor(id) != null

    fun opened(id: NoteId) = guard.hold { shown[id] = (shown[id] ?: 0) + 1; settle(id) }
    fun closed(id: NoteId) = guard.hold { shown[id]?.let { if (it > 1) shown[id] = it - 1 else shown -= id }; settle(id) }

    /** Begins writing [id] together. Null when [server] is not an address, or the note is locked. */
    fun begin(id: NoteId, server: String, name: String, password: String): LiveInvite? {
        if (store.locks.isLocked(id)) return null
        val invite = runCatching { LiveInvite.new(server, id, crypto) }.getOrNull() ?: return null
        book.keepPassword(server, password)
        book.update { it.copy(server = server.trim(), name = name.trim()) }
        book.keep(invite)
        guard.hold { settle(id) }
        return invite
    }

    /** No longer. The others keep what they have, and can go on without this device. */
    fun end(id: NoteId) = guard.hold {
        book.forget(id)
        if (awaited == id) awaited = null
        settle(id)
    }

    /** Tries again at once, with what may have been changed. */
    fun again(id: NoteId) = guard.hold { meetings.remove(id)?.job?.cancel(); settle(id) }

    fun join(text: String, name: String): Joining {
        val invite = LiveInvite.parse(text) ?: return Joining.NotAnInvitation
        val id = invite.noteId
        if (store.locks.isLocked(id)) return Joining.Locked
        book.update { it.copy(name = name.trim()) }
        book.keep(invite)
        return guard.hold {
            val isHere = store.exists(id)
            awaited = id.takeUnless { isHere }
            settle(id)
            if (isHere) Joining.Here(id) else Joining.Waiting(id)
        }
    }

    /** Where this one's pen is. Said often enough to be followed and no more. */
    fun penAt(id: NoteId, pen: LivePen?) {
        val live = running.value[id] ?: return
        val at = now()
        if (pen != null && at - lastPen < PEN_EVERY_MILLIS) return
        lastPen = at
        live.penAt(pen)
    }

    /** Runs what should run for [id] and nothing else. Holding [guard]. */
    private fun settle(id: NoteId) {
        val invite = book.inviteFor(id)?.takeIf { (id in shown || awaited == id) && !store.locks.isLocked(id) }
        val current = meetings[id]
        if (current != null && current.invite == invite && current.job.isActive) return
        current?.job?.cancel()
        meetings -= id
        if (invite != null) {
            val live = LiveSession(
                invite, book.content.value.name.ifBlank { "?" }, store, sessions, crypto, connector, fileSystem, scratch / id.value,
                onArrived = { note ->
                    repository.registerNote(note.manifest())
                    came.emit(id)
                    scope.launch {
                        delay(afterArrival)
                        guard.hold { if (awaited == id) { awaited = null; settle(id) } }
                    }
                },
                quiet = quiet,
            )
            val before = lastJobs[id]
            meetings[id] = Meeting(invite, live, scope.launch {
                // The one before listens to the same note, and has files in the same place.
                before?.join()
                try { live.run() } catch (cancelled: CancellationException) { throw cancelled } catch (_: NoteLockedException) { end(id) } catch (_: Exception) { }
            }.also { lastJobs[id] = it })
        }
        running.update { if (invite == null) it - id else it + (id to meetings.getValue(id).live) }
    }

    private companion object { const val PEN_EVERY_MILLIS = 60L }
}

/** What to say first: whether others are there, or why not. */
enum class TogetherState { ALONE, WITH_OTHERS, CONNECTING, NOT_REACHED, NOT_A_SERVER, PASSWORD, NOBODY_THERE, FULL }

fun LiveStatus.summary(): TogetherState = when {
    connected && peers.isNotEmpty() -> TogetherState.WITH_OTHERS
    connected -> TogetherState.ALONE
    else -> when (trouble) {
        LiveTrouble.NOT_REACHED -> TogetherState.NOT_REACHED
        LiveTrouble.NOT_A_SERVER -> TogetherState.NOT_A_SERVER
        LiveTrouble.PASSWORD -> TogetherState.PASSWORD
        LiveTrouble.NOBODY_THERE -> TogetherState.NOBODY_THERE
        LiveTrouble.FULL -> TogetherState.FULL
        null -> TogetherState.CONNECTING
    }
}

/** This computer as the meeting place. Phones and tablets are asleep too often to be one. */
interface MeetingPlace {
    data class State(val isOn: Boolean = false, val addresses: List<String> = emptyList(), val isPortTaken: Boolean = false)
    val state: StateFlow<State>
    val password: String
    fun set(on: Boolean)
}
