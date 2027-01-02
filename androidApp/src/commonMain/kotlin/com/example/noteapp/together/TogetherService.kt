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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** Null where this device cannot be the meeting place. */
    private val host: HostPlace? = null,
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

    /** Returns when [id] is here, which it may have become already. */
    suspend fun awaitArrival(id: NoteId) { came.onSubscription { if (store.exists(id)) emit(id) }.first { it == id } }

    /** Has a note that is here already shown like one that has come. */
    fun show(id: NoteId) { came.tryEmit(id) }

    val canHost: Boolean get() = host != null
    private val hosted = MutableStateFlow<Map<NoteId, Hosting>>(emptyMap())
    /** The notes others can meet in on this device, whether or not they are being looked at. */
    val hosting: StateFlow<Map<NoteId, Hosting>> = hosted.asStateFlow()

    private val awake = MutableStateFlow(false)
    /** While a note is on the screen that others reach by this device. It has to stay on, or they are cut off. */
    val keepsAwake: StateFlow<Boolean> = awake.asStateFlow()

    /** Where others reach this device, when there is more than one way to. */
    val hostAddresses: List<String> get() = host?.state?.value?.addresses.orEmpty()
    private val hostSwitch = Mutex()

    init {
        if (host != null) scope.launch { host.state.collect { guard.hold { for (id in hosted.value.keys) hostAt(id) } } }
    }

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
        guard.hold { notHosted(id); settle(id) }
        return invite
    }

    /**
     * Makes this device the place to write [id] together at. The invitation keeps its secret if there is one: whoever
     * has the note already meets in the same one, and needs only the new address.
     */
    fun host(id: NoteId, name: String) {
        if (host == null || store.locks.isLocked(id)) return
        book.update { it.copy(name = name.trim()) }
        guard.hold {
            hosted.update { it + (id to Hosting.STARTING) }
            settle(id)
        }
        scope.launch {
            val isOn = switchHost()
            guard.hold {
                if (id in hosted.value) { if (isOn) hostAt(id) else hosted.update { it + (id to Hosting.FAILED) } }
            }
        }
    }

    /** Has the others come by [address], one of [hostAddresses]. */
    fun hostAt(id: NoteId, address: String) = guard.hold { if (id in hosted.value && address in hostAddresses) invited(id, address) }

    /** Others cannot meet here any more. The note stays as it is, and [host] goes on with it. */
    fun stopHosting(id: NoteId) {
        guard.hold { hosted.update { it - id }; settle(id) }
        scope.launch { switchHost() }
    }

    fun stopHosting() { for (id in hosted.value.keys) stopHosting(id) }

    /** On when a note wants it, whatever was asked for in between. */
    private suspend fun switchHost(): Boolean = hostSwitch.withLock {
        if (hosted.value.isEmpty() && !isForDevices) { host?.stop(); false } else host?.start() == true
    }

    private var isForDevices = false
    /** Others can come to this device apart from any note: to be paired with it, or to be asked into a note. */
    suspend fun hostForDevices(isOn: Boolean) { isForDevices = isOn; switchHost() }

    /** Null while nobody could come: this device is to be the meeting place and is not. */
    internal fun invitationToSend(id: NoteId): LiveInvite? = book.inviteFor(id)?.takeIf { !store.locks.isLocked(id) && (!book.isHosted(id) || hosted.value[id] == Hosting.ON) }
    internal fun titleOf(id: NoteId): String = runCatching { store.readManifest(id).title }.getOrDefault("")

    /** Holding [guard]. */
    private fun hostAt(id: NoteId) {
        val place = host?.state?.value?.takeIf { it.isOn } ?: return
        val now = book.inviteFor(id)?.server
        val address = place.addresses.firstOrNull { it == now } ?: place.addresses.firstOrNull()
        if (address == null) { hosted.update { it + (id to Hosting.NO_NETWORK) }; settle(id) } else invited(id, address)
    }

    private fun invited(id: NoteId, address: String) {
        val invite = book.inviteFor(id)?.copy(server = address) ?: LiveInvite.new(address, id, crypto)
        book.update { it.copy(invites = it.invites + (id.value to invite.text()), hosted = it.hosted + id.value) }
        hosted.update { it + (id to Hosting.ON) }
        settle(id)
    }

    /** They meet somewhere else now. Holding [guard]. */
    private fun notHosted(id: NoteId) {
        book.setHosted(id, false)
        if (id in hosted.value) { hosted.update { it - id }; scope.launch { switchHost() } }
    }

    /** No longer. The others keep what they have, and can go on without this device. */
    fun end(id: NoteId) = guard.hold {
        notHosted(id)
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
        return guard.hold {
            // One's own invitation does not send one anywhere else.
            if (book.inviteFor(id) != invite) notHosted(id)
            book.keep(invite)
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
        awake.value = hosted.value.keys.any { it in shown }
        // Nobody is to be met at this device while it is not the meeting place.
        val isReachable = !book.isHosted(id) || hosted.value[id] == Hosting.ON
        val invite = book.inviteFor(id)?.takeIf { (id in shown || awaited == id) && isReachable && !store.locks.isLocked(id) }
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

/** How far this device is with being the meeting place of a note. */
enum class Hosting { STARTING, ON, NO_NETWORK, FAILED }

/** This device as the meeting place, only while somebody at it wants it to be. */
interface HostPlace {
    data class State(val isOn: Boolean = false, /** As an invitation has them, the likeliest first. */ val addresses: List<String> = emptyList())
    val state: StateFlow<State>
    /** False when it cannot be. */
    suspend fun start(): Boolean
    suspend fun stop()
    /** The app is back on the screen: an iPad takes the connections of one that is not. */
    suspend fun again() = Unit
    /** What this device itself begins a meeting with, when [url] is its own. */
    fun passwordOf(url: String): String?
    /** Where this device would be the meeting place, if it is not just now. */
    fun reachedAt(): List<String> = state.value.addresses
}

/** This computer as the meeting place, whenever the app runs. */
interface MeetingPlace {
    data class State(val isOn: Boolean = false, val addresses: List<String> = emptyList(), val isPortTaken: Boolean = false)
    val state: StateFlow<State>
    val password: String
    fun set(on: Boolean)
}
