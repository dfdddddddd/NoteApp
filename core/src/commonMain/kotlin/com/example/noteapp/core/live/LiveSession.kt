package com.example.noteapp.core.live

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.doc.keepOverwrittenTexts
import com.example.noteapp.core.doc.referencedAssetNames
import com.example.noteapp.core.doc.textsOverwrittenBy
import com.example.noteapp.core.format.AssetNames
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokeCodec
import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.VersionVector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.use

/** What comes from the server. */
sealed interface LiveEvent {
    class Frame(val from: Int, val bytes: ByteArray) : LiveEvent
    data class Left(val number: Int) : LiveEvent
}

/** The way to the others. Closed when [incoming] is. */
interface LiveConnection {
    val incoming: ReceiveChannel<LiveEvent>

    /** To the one with number [to], or to everyone with 0. */
    suspend fun send(to: Int, bytes: ByteArray)
    suspend fun close()
}

/** It was not let in, or did not get there. */
class LiveRefused(val trouble: LiveTrouble) : Exception(trouble.name)

fun interface LiveConnector {
    /** Goes to where [url] is, to the meeting [room]. Throws [LiveRefused]. */
    suspend fun connect(url: String, room: String): LiveConnection
}

/**
 * One device's part in writing a note together with others.
 *
 * Every change is sent as soon as it is made, and merged into the note where it arrives, exactly as a change that
 * comes by way of a cloud is. So it does not matter in what order things arrive, nothing one person writes takes away
 * what another does, and what was written without a connection is caught up on when there is one again.
 *
 * Changes say what they follow on from. One that follows on from something that is not here is not taken in - the note
 * would claim to have what it does not, also to the cloud - but answered by asking for all that is missing.
 */
class LiveSession(
    private val invite: LiveInvite,
    private val name: String,
    private val store: NoteStore,
    private val sessions: NoteSessions,
    private val crypto: Crypto,
    private val connector: LiveConnector,
    private val fileSystem: FileSystem,
    /** A directory of its own for files on their way here. */
    private val scratch: Path,
    /** The note has come here for the first time, all of it. */
    private val onArrived: suspend (NoteStore.OpenNote) -> Unit = {},
    /** Returns once the pen rests, or soon. Only for what takes long enough to be felt under it. */
    private val quiet: suspend () -> Unit = {},
    /**
     * Null among those who write together, who are all equal. Otherwise this device lends its own note, and nothing
     * that comes is taken in while this says no, whatever the app at the other end believes.
     */
    private val mayChange: (() -> Boolean)? = null,
) {
    private val noteId = invite.noteId
    private val _status = MutableStateFlow(LiveStatus(noteId))
    val status: StateFlow<LiveStatus> = _status.asStateFlow()

    private val _pens = MutableStateFlow<Map<Int, LivePen>>(emptyMap())
    /** Where the others' pens are, by their number. */
    val pens: StateFlow<Map<Int, LivePen>> = _pens.asStateFlow()

    private val meeting = invite.meeting(crypto)
    private val seal = LiveSeal(crypto, meeting)
    private val takesNothing: Boolean get() = mayChange?.invoke() == false

    private val _delivered = MutableStateFlow(VersionVector.NOTHING)
    /** For whoever borrows the note: what its owner has for certain, or has sent. */
    val delivered: StateFlow<VersionVector> = _delivered.asStateFlow()

    /** What was changed here and not sent yet. Null for a change that came another way: from the cloud. */
    private val changed = Channel<List<Operation>?>(Channel.UNLIMITED)
    private val penMoves = Channel<LivePen?>(Channel.CONFLATED)

    /** Tells the others where the pen is. Only the last place counts. */
    fun penAt(place: LivePen?) { penMoves.trySend(place) }

    /** The others would have what is in it without knowing the password. */
    private fun checkNotLocked() { if (store.locks.isLocked(noteId)) throw NoteLockedException(noteId) }

    /**
     * Takes part until it is cancelled, connecting again whenever the connection is lost. Throws [NoteLockedException]
     * for a locked note, also when it is locked meanwhile.
     */
    suspend fun run() {
        checkNotLocked()
        var note: NoteStore.OpenNote? = null
        try {
            if (store.exists(noteId)) note = open()
            var wait = FIRST_WAIT
            while (true) {
                val trouble = try {
                    val connection = connector.connect(invite.url, meeting.room)
                    wait = FIRST_WAIT
                    try {
                        Meeting(connection, note).also { meeting -> try { meeting.run() } finally { note = meeting.note } }
                    } finally {
                        withContext(NonCancellable) { runCatching { connection.close() } }
                    }
                    LiveTrouble.NOT_REACHED
                } catch (refused: LiveRefused) {
                    refused.trouble
                }
                _pens.value = emptyMap()
                _status.update { LiveStatus(noteId, trouble = trouble) }
                // Asking again would not make it the right one.
                if (trouble == LiveTrouble.PASSWORD) return
                delay(wait)
                wait = minOf(wait * 2, LAST_WAIT)
            }
        } finally {
            _pens.value = emptyMap()
            _status.update { it.copy(connected = false, peers = emptyList(), catchingUp = false) }
            withContext(NonCancellable) {
                note?.let { it.stopListening(listener); sessions.release(noteId) }
                runCatching { fileSystem.deleteRecursively(scratch) }
            }
        }
    }

    private var isTakingIn = false

    private var actor: ActorId? = null
    private val listener: (List<Operation>) -> Unit = { operations ->
        // Said holding the note, by whoever changed it: nothing may take long here.
        if (!isTakingIn) changed.trySend(operations.takeIf { all -> all.all { it.id.actor == actor } })
    }

    private suspend fun open(): NoteStore.OpenNote = sessions.acquire(noteId).also { note ->
        actor = note.document.actor
        note.listen(listener)
    }

    private inner class Meeting(private val connection: LiveConnection, var note: NoteStore.OpenNote?) {
        /** What is in the note without a gap. */
        private var has = note?.let(::versionsOf) ?: VersionVector.NOTHING
        private val peers = LinkedHashMap<Int, LiveMessage.Hello>()
        /** Whom something was asked of that has not all come. */
        private var askedOf: Int? = null
        private var arriving: Arriving? = null
        private val filesAsked = HashSet<String>()

        private fun versionsOf(note: NoteStore.OpenNote): VersionVector = store.contiguousVersions(note)

        suspend fun run() {
            _status.update { LiveStatus(noteId, connected = true) }
            tell(LiveMessage.Hello(name, has, title()))
            note?.let { needFiles(it.withDocumentLock { it.state.referencedAssetNames() }, to = 0) }
            while (true) {
                val goesOn = select {
                    connection.incoming.onReceiveCatching { event -> event.getOrNull()?.let { heard(it) } != null }
                    changed.onReceive { operations -> onChanged(operations); true }
                    penMoves.onReceive { pen -> tell(LiveMessage.Pen(pen?.page, pen?.x ?: 0f, pen?.y ?: 0f)); true }
                    if (askedOf != null) onTimeout(ANSWER_WITHIN) {
                        // Whoever was asked has gone quiet. Somebody else may have it.
                        val quietOne = askedOf
                        askedOf = null
                        askWhoeverHasMore(except = quietOne)
                        true
                    }
                }
                if (!goesOn) return
            }
        }

        private fun title() = note?.manifest()?.title.orEmpty()

        private suspend fun tell(message: LiveMessage, to: Int = 0, parts: List<ByteArray> = emptyList()) = tell(LiveEnvelope(message, parts), to)
        private suspend fun tell(envelope: LiveEnvelope, to: Int) {
            checkNotLocked()
            connection.send(to, seal.seal(envelope))
        }

        private suspend fun heard(event: LiveEvent) {
            when (event) {
                is LiveEvent.Left -> {
                    peers -= event.number
                    _pens.update { it - event.number }
                    if (askedOf == event.number) { askedOf = null; askWhoeverHasMore() }
                    if (arriving?.from == event.number) arriving = null
                    showPeers()
                }
                is LiveEvent.Frame -> {
                    val envelope = seal.open(event.bytes) ?: return
                    when (val message = envelope.message) {
                        is LiveMessage.Hello -> onHello(event.from, message)
                        is LiveMessage.Ask -> onAsk(event.from, message)
                        is LiveMessage.Changes -> onChanges(event.from, message, envelope.parts)
                        is LiveMessage.Need -> onNeed(event.from, message)
                        is LiveMessage.FilePart -> onFilePart(event.from, message, envelope.parts)
                        is LiveMessage.Got -> _delivered.update { it + message.has }
                        LiveMessage.Refused -> _status.update { it.copy(isRefused = true) }
                        is LiveMessage.Pen -> _pens.update { pens ->
                            if (message.page == null || event.from !in peers) pens - event.from else pens + (event.from to LivePen(message.page, message.x, message.y))
                        }
                    }
                }
            }
        }

        private fun showPeers() = _status.update {
            it.copy(peers = peers.map { (number, hello) -> LivePeer(number, hello.name.take(NAME_LENGTH)) }, catchingUp = askedOf != null)
        }

        private suspend fun onHello(from: Int, hello: LiveMessage.Hello) {
            peers[from] = hello
            if (!hello.answer) tell(LiveMessage.Hello(name, has, title(), answer = true), from)
            if (mayChange != null) {
                // Pictures that whoever comes back still has are asked of them again.
                if (!takesNothing) { filesAsked.clear(); note?.let { needFiles(it.withDocumentLock { it.state.referencedAssetNames() }, from) } }
                sayGot(from)
            }
            askWhoeverHasMore()
            showPeers()
        }

        /** Not before the pictures are here too: whoever hears it may throw theirs away. */
        private suspend fun sayGot(to: Int = 0) {
            val note = note ?: return
            if (mayChange != null && note.withDocumentLock { note.state.referencedAssetNames() }.all { !AssetNames.isValid(it) || note.assetExists(it) }) tell(LiveMessage.Got(has), to)
        }

        private suspend fun askWhoeverHasMore(except: Int? = null) {
            if (askedOf != null || takesNothing) return
            val one = peers.entries.firstOrNull { (number, hello) -> number != except && !has.covers(hello.has) }?.key
            if (one != null) ask(one)
            showPeers()
        }

        private suspend fun ask(of: Int) {
            askedOf = of
            tell(LiveMessage.Ask(has), of)
        }

        private suspend fun onAsk(from: Int, ask: LiveMessage.Ask) {
            val note = note ?: return
            quiet()
            val envelopes = note.withDocumentLock {
                has = versionsOf(note)
                changesMessages(note, note.state.operationsBetween(ask.since, has), ask.since, ask.since + has)
            }
            for (envelope in envelopes) tell(envelope, from)
        }

        /** Something was changed on this device. */
        private suspend fun onChanged(first: List<Operation>?) {
            val note = note ?: return
            checkNotLocked()
            var isAllOurs = first != null
            val operations = first.orEmpty().toMutableList()
            while (true) {
                val next = changed.tryReceive()
                if (next.isFailure) break
                next.getOrNull()?.let { operations += it } ?: run { isAllOurs = false }
            }
            if (!isAllOurs) {
                // Synced from the cloud meanwhile. The others ask for what they miss.
                has = has + versionsOf(note)
                tell(LiveMessage.Hello(name, has, title(), answer = true))
                return
            }
            val news = operations.filterNot { has.covers(it.id) }.sortedBy { it.id }
            if (news.isEmpty() || peers.isEmpty()) {
                has = news.fold(has) { seen, op -> seen + VersionVector(mapOf(op.id.actor to op.id.lamport)) }
                return
            }
            val before = has
            has = news.fold(has) { seen, op -> seen + VersionVector(mapOf(op.id.actor to op.id.lamport)) }
            for (envelope in changesMessages(note, news, before, has)) tell(envelope, 0)
        }

        private suspend fun onChanges(from: Int, changes: LiveMessage.Changes, parts: List<ByteArray>) {
            if (takesNothing) { askedOf = null; return tell(LiveMessage.Refused, from) }
            // What it says goes on from is what it is in this one's note too.
            peers[from]?.let { peers[from] = it.copy(has = it.has + changes.after) }
            if (!has.covers(changes.before)) {
                if (askedOf == null) ask(from)
                showPeers()
                return
            }
            if (!has.covers(changes.after)) takeIn(from, changes, parts)
            if (askedOf == from && !changes.more) {
                askedOf = null
                askWhoeverHasMore()
            }
            showPeers()
        }

        private suspend fun takeIn(from: Int, changes: LiveMessage.Changes, parts: List<ByteArray>) {
            val operations = runCatching { changes.decoded() }.getOrNull() ?: return
            if (parts.size != changes.strokes.size) return
            // Something that is not a stroke would be found out only when the page is drawn.
            val strokes = changes.strokes.zip(parts).filter { (id, bytes) ->
                NoteStore.OpenNote.isSafeStrokeId(id) && runCatching { StrokeCodec.decode(bytes) }.isSuccess
            }
            if (operations.size > FELT) quiet()
            val isNew = note == null
            fun merge(note: NoteStore.OpenNote) = note.withDocumentLock {
                for ((id, bytes) in strokes) if (!note.strokeDataExists(id)) note.storeStrokeData(id, bytes)
                val overwritten = note.state.textsOverwrittenBy(operations, has, changes.after)
                isTakingIn = true
                try { note.merge(operations, changes.modifiedAtMillis) } finally { isTakingIn = false }
                // A change of this device's own, which the others are sent like any other.
                note.document.keepOverwrittenTexts(overwritten)
            }
            if (isNew) {
                sessions.withArrival(noteId) { merge(it) }
                note = open()
            } else {
                merge(note!!)
            }
            has = has + changes.after
            _delivered.update { operations.fold(it) { all, op -> all + VersionVector(mapOf(op.id.actor to op.id.lamport)) } }
            isArriving = isNew || isArriving
            if (isArriving && !changes.more) {
                isArriving = false
                onArrived(note!!)
            }
            needFiles(DocumentState().apply { applyAll(operations) }.referencedAssetNames(), from)
            sayGot()
        }

        private var isArriving = false

        // ---- files

        private suspend fun needFiles(names: Set<String>, to: Int) {
            val note = note ?: return
            val missing = names.filter { AssetNames.isValid(it) && !note.assetExists(it) && filesAsked.add(it) }
            if (missing.isNotEmpty()) tell(LiveMessage.Need(missing), to)
        }

        private suspend fun onNeed(from: Int, need: LiveMessage.Need) {
            val note = note ?: return
            for (name in need.files) {
                if (!AssetNames.isValid(name) || !note.assetExists(name)) continue
                val path = note.assetPath(name)
                val size = fileSystem.metadataOrNull(path)?.size ?: continue
                val count = ((size + FILE_PART - 1) / FILE_PART).toInt().coerceAtLeast(1)
                fileSystem.openReadOnly(path).use { file ->
                    for (index in 0 until count) {
                        val bytes = ByteArray(minOf(FILE_PART.toLong(), size - index.toLong() * FILE_PART).toInt())
                        var at = 0
                        while (at < bytes.size) {
                            val read = file.read(index.toLong() * FILE_PART + at, bytes, at, bytes.size - at)
                            if (read <= 0) break
                            at += read
                        }
                        tell(LiveMessage.FilePart(name, index, count), from, listOf(bytes))
                    }
                }
            }
        }

        private inner class Arriving(val from: Int, val name: String) { var next = 0 }

        private suspend fun onFilePart(from: Int, part: LiveMessage.FilePart, parts: List<ByteArray>) {
            val note = note ?: return
            val bytes = parts.singleOrNull() ?: return
            if (!AssetNames.isValid(part.name) || note.assetExists(part.name) || part.name !in filesAsked) return
            val now = arriving?.takeIf { it.from == from && it.name == part.name } ?: Arriving(from, part.name)
            // With several to answer, the first to begin is listened to.
            if (part.index == 0 && (arriving == null || now.next != 0)) { now.next = 0; arriving = now }
            if (arriving !== now || part.index != now.next) return
            val file = scratch / "arriving"
            fileSystem.createDirectories(scratch)
            if (part.index == 0) fileSystem.delete(file, mustExist = false)
            fileSystem.appendingSink(file).use { sink -> okio.Buffer().write(bytes).let { sink.write(it, it.size) } }
            now.next += 1
            if (now.next == part.count) {
                arriving = null
                // Checked against its name, which is made from what is in it.
                note.storeAsset(part.name, file)
                fileSystem.delete(file, mustExist = false)
                sayGot()
            }
        }
    }

    private companion object {
        const val FIRST_WAIT = 1_000L
        const val LAST_WAIT = 30_000L
        const val ANSWER_WITHIN = 15_000L
        const val FILE_PART = 256 * 1024
        const val NAME_LENGTH = 40
        const val FELT = 60
    }
}
