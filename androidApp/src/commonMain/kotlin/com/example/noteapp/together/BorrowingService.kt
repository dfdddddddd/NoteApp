package com.example.noteapp.together

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.live.DeviceMessage
import com.example.noteapp.core.live.LiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LiveSession
import com.example.noteapp.core.live.NoteAccess
import com.example.noteapp.core.live.contiguousVersions
import com.example.noteapp.core.lock.NoCrypto
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.oplog.VersionVector
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path

/** A note of another device, here for as long as it is looked at. Kept apart from the library, and in none of its lists. */
class BorrowedNote internal constructor(
    val deviceId: String, val id: NoteId, internal val directory: Path, val store: NoteStore, val sessions: NoteSessions,
    /** All that have written in it here. A new one each time: numbers that were used once must not be used again. */
    internal val actors: Set<ActorId>,
) {
    data class State(
        val isHere: Boolean = false, val mayEdit: Boolean = false, val isConnected: Boolean = false,
        /** The owner does not lend it, or not any more. */
        val isWithheld: Boolean = false,
        /** Something was written that the owner did not take. */
        val isRefused: Boolean = false,
    )
    internal val current = MutableStateFlow(State())
    val state: StateFlow<State> = current.asStateFlow()
    internal var secret: String? = null
    internal var job: Job? = null
    @kotlin.concurrent.Volatile internal var delivered = VersionVector.NOTHING
    /** Not only sending what was left. */
    internal var isOnScreen = false
    internal val ending = Mutex()
}

/** Changes made to somebody else's note that have not reached them. */
data class Undelivered(val deviceId: String, val note: NoteId, val title: String)

/**
 * Looks at the notes of remembered devices that allow it.
 *
 * Nothing of them stays here once they are closed, except what was written and has not reached the owner: that is kept
 * until it has, or until it is thrown away on purpose.
 */
class BorrowingService(
    private val book: TogetherBook,
    private val config: CoreConfig,
    private val connector: LiveConnector,
    /** Of this app alone, and in no backup. */
    private val root: Path,
    private val scratch: Path,
    private val scope: CoroutineScope,
    private val askEvery: Long = 10_000L,
    private val random: Random = Random.Default,
) : DeviceTalks {
    private val fileSystem get() = config.fileSystem
    private val guard = Guard()
    private val talks = HashMap<String, List<DeviceTalk>>()
    private val borrowed = HashMap<Pair<String, NoteId>, BorrowedNote>()

    private val allowed = MutableStateFlow<Map<String, NoteAccess>>(emptyMap())
    /** What those that are near allow. */
    val access: StateFlow<Map<String, NoteAccess>> = allowed.asStateFlow()

    private val at = MutableStateFlow<String?>(null)
    /** The device whose notes are being looked at. */
    val lookingAt: StateFlow<String?> = at.asStateFlow()

    private val seen = MutableStateFlow<DeviceMessage.Shelf?>(null)
    val shelf: StateFlow<DeviceMessage.Shelf?> = seen.asStateFlow()

    private val left = MutableStateFlow<List<Undelivered>>(emptyList())
    val undelivered: StateFlow<List<Undelivered>> = left.asStateFlow()

    private var asking: Job? = null
    /** What was left from the last time is sorted before anything is lent. */
    private val sorting = scope.launch { runCatching { sortWhatIsLeft() } }

    init {
        scope.launch { book.content.collect { plans -> left.update { all -> all.filter { one -> plans.devices.any { it.id == one.deviceId } } } } }
    }

    private fun talkWith(deviceId: String): DeviceTalk? = guard.hold { talks[deviceId]?.lastOrNull() }

    // ---- looking round

    fun lookAt(deviceId: String) {
        at.value = deviceId
        seen.value = null
        asking?.cancel()
        // Again and again: notes are added and renamed there meanwhile, and the connection may be lost.
        asking = scope.launch { while (isActive) { talkWith(deviceId)?.say(DeviceMessage.Look); delay(askEvery) } }
    }

    fun stopLooking() {
        val deviceId = at.value ?: return
        at.value = null
        seen.value = null
        asking?.cancel()
        scope.launch { talkWith(deviceId)?.say(DeviceMessage.Leave) }
    }

    override suspend fun met(talk: DeviceTalk) {
        guard.hold { talks[talk.deviceId] = talks[talk.deviceId].orEmpty() + talk }
        if (at.value == talk.deviceId) talk.say(DeviceMessage.Look)
        // Lent anew: the owner has forgotten what was agreed over the lost connection.
        for (note in guard.hold { borrowed.values.filter { it.deviceId == talk.deviceId } }) talk.say(DeviceMessage.Open(note.id.value))
    }

    override fun over(talk: DeviceTalk) {
        val rest = guard.hold { (talks[talk.deviceId].orEmpty() - talk).also { if (it.isEmpty()) talks -= talk.deviceId else talks[talk.deviceId] = it } }
        if (rest.isEmpty()) allowed.update { it - talk.deviceId }
    }

    override suspend fun said(talk: DeviceTalk, message: DeviceMessage) {
        when (message) {
            is DeviceMessage.Access -> {
                allowed.update { it + (talk.deviceId to message.access) }
                if (message.access == NoteAccess.NOTHING) { if (at.value == talk.deviceId) seen.value = null } else scope.launch { deliverWhatIsLeft(talk.deviceId) }
            }
            is DeviceMessage.Shelf -> if (at.value == talk.deviceId) seen.value = message
            is DeviceMessage.Lent -> noteOf(talk, message.note)?.let { lent(it, talk, message) }
            is DeviceMessage.Withheld -> noteOf(talk, message.note)?.let { note ->
                note.job?.cancel()
                note.secret = null
                note.current.update { it.copy(isWithheld = true, mayEdit = false, isConnected = false) }
            }
            else -> Unit
        }
    }

    private fun noteOf(talk: DeviceTalk, id: String): BorrowedNote? = guard.hold { borrowed.values.firstOrNull { it.deviceId == talk.deviceId && it.id.value == id } }

    // ---- one note

    /** Null when there is no such note. */
    fun open(deviceId: String, id: String): BorrowedNote? {
        val note = runCatching { borrow(deviceId, NoteId(id)) }.getOrNull() ?: return null
        note.isOnScreen = true
        scope.launch { sorting.join(); talkWith(deviceId)?.say(DeviceMessage.Open(id)) }
        return note
    }

    private fun borrow(deviceId: String, id: NoteId): BorrowedNote = guard.hold {
        borrowed.getOrPut(deviceId to id) {
            require(Ids.isSafeNoteId(id.value) && Ids.isSafeNoteId(deviceId))
            val directory = root / deviceId / id.value
            val actor = Ids.actor(random)
            val actors = actorsIn(directory) + actor
            fileSystem.createDirectories(directory)
            fileSystem.write(directory / ACTORS) { writeUtf8(actors.joinToString("\n") { it.value }) }
            // Nothing is locked here: a locked note is not lent.
            val store = NoteStore(
                fileSystem = fileSystem, root = directory, clock = config.clock, deflate = config.deflate, noteLockFactory = config.noteLockFactory,
                locks = NoteLocks(fileSystem, directory, NoCrypto),
            )
            BorrowedNote(deviceId, id, directory, store, NoteSessions(store, config.clock, { actor }, scope), actors)
                .also { note -> note.current.update { it.copy(isHere = store.exists(id)) } }
        }
    }

    private fun lent(note: BorrowedNote, talk: DeviceTalk, message: DeviceMessage.Lent) {
        note.current.update { it.copy(mayEdit = message.mayEdit, isWithheld = false, isRefused = it.isRefused && !message.mayEdit) }
        if (note.secret == message.secret && note.job?.isActive == true) return
        val before = note.job?.also { it.cancel() }
        note.secret = message.secret
        val live = LiveSession(
            LiveInvite(talk.server, note.id, message.secret), book.content.value.name.ifBlank { "?" }, note.store, note.sessions, config.crypto, connector, fileSystem,
            scratch / "borrowed-${message.secret}", onArrived = { _ -> note.current.update { it.copy(isHere = true) } },
        )
        note.job = scope.launch {
            before?.join()
            val watching = launch { live.delivered.collect { now -> note.delivered = note.delivered + now } }
            val telling = launch { live.status.collect { now -> note.current.update { it.copy(isConnected = now.connected && now.peers.isNotEmpty(), isRefused = it.isRefused || now.isRefused) } } }
            try { live.run() } finally { watching.cancel(); telling.cancel() }
        }
    }

    /** Whether something written here has not reached the owner. */
    private suspend fun owes(note: BorrowedNote): Boolean {
        if (!note.store.exists(note.id)) return false
        val here = note.sessions.contiguousVersions(note.store, note.id)
        return note.actors.any { here[it] > note.delivered[it] }
    }

    /** Puts it away. Whoever showed it has let it go, or is about to. */
    fun close(note: BorrowedNote): Job = scope.launch {
        note.isOnScreen = false
        end(note)
    }

    private suspend fun end(note: BorrowedNote) = note.ending.withLock {
        if (guard.hold { borrowed[note.deviceId to note.id] !== note }) return@withLock
        withTimeoutOrNull(SENT_WITHIN) { while (note.state.value.isConnected && !note.state.value.isRefused && owes(note)) delay(100) }
        // Opened again in the meantime.
        if (note.isOnScreen) return@withLock
        note.job?.cancel()
        note.job?.join()
        talkWith(note.deviceId)?.say(DeviceMessage.Returned(note.id.value))
        withTimeoutOrNull(LET_GO_WITHIN) { while (note.sessions.openNoteIds().isNotEmpty()) delay(50) }
        val title = runCatching { note.store.readManifest(note.id).title }.getOrDefault("")
        val isOwing = runCatching { owes(note) }.getOrDefault(true)
        guard.hold { borrowed -= note.deviceId to note.id }
        val entry = Undelivered(note.deviceId, note.id, title)
        left.update { all -> all.filterNot { it.deviceId == note.deviceId && it.note == note.id } + listOfNotNull(entry.takeIf { isOwing }) }
        if (!isOwing) runCatching { fileSystem.deleteRecursively(note.directory) }
    }

    // ---- what has not reached the owner

    private fun actorsIn(directory: Path): Set<ActorId> =
        runCatching { fileSystem.read(directory / ACTORS) { readUtf8() }.lines().filter { it.isNotBlank() }.map(::ActorId).toSet() }.getOrDefault(emptySet())

    /** After the app was ended in the middle of it. */
    private suspend fun sortWhatIsLeft() {
        val known = book.content.value.devices.map { it.id }.toSet()
        // A device that was forgotten will never fetch it.
        for (device in fileSystem.listOrNull(root).orEmpty()) if (device.name !in known) fileSystem.deleteRecursively(device) else for (directory in fileSystem.listOrNull(device).orEmpty()) {
            val note = runCatching { borrow(device.name, NoteId(directory.name)) }.getOrNull() ?: continue
            if (!note.isOnScreen) end(note)
        }
    }

    private val delivering = Mutex()
    private suspend fun deliverWhatIsLeft(deviceId: String) {
        sorting.join()
        delivering.withLock {
            for (one in left.value.filter { it.deviceId == deviceId }) {
                val note = borrow(deviceId, one.note)
                if (note.isOnScreen) continue
                talkWith(deviceId)?.say(DeviceMessage.Open(one.note.value))
                withTimeoutOrNull(DELIVERED_WITHIN) { while (!note.isOnScreen && !note.state.value.isWithheld && !note.state.value.isRefused && owes(note)) delay(200) }
                if (!note.isOnScreen) end(note)
            }
        }
    }

    /** Throws the changes away. */
    fun discard(one: Undelivered) {
        if (guard.hold { borrowed.containsKey(one.deviceId to one.note) }) return
        left.update { it - one }
        runCatching { fileSystem.deleteRecursively(root / one.deviceId / one.note.value) }
    }

    private companion object {
        const val ACTORS = "actors"
        const val SENT_WITHIN = 3_000L
        const val LET_GO_WITHIN = 10_000L
        const val DELIVERED_WITHIN = 30_000L
    }
}
