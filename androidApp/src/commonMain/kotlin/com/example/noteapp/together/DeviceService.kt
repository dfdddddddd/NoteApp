package com.example.noteapp.together

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.Beacon
import com.example.noteapp.core.live.DeviceLine
import com.example.noteapp.core.live.DeviceMessage
import com.example.noteapp.core.live.KnownDevice
import com.example.noteapp.core.live.LiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LiveRefused
import com.example.noteapp.core.live.LiveTrouble
import com.example.noteapp.core.live.MeetingKey
import com.example.noteapp.core.live.NoteAccess
import com.example.noteapp.core.live.PairLink
import com.example.noteapp.core.live.ShortCode
import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Finds devices on the same network that let themselves be found. Knows nothing of who they are: see [Beacon]. */
interface DeviceFinder {
    data class Found(val server: String, val beacon: Beacon)
    val found: StateFlow<List<Found>>
    fun look(on: Boolean)
    /** Lets this one be found at [port]. Not any more with null. */
    fun announce(port: Int?, beacon: Beacon?)
}

/** One remembered device, as long as it is reached. */
interface DeviceTalk {
    val deviceId: String
    /** Where the two are talking, as this device writes it. */
    val server: String
    /** Nothing happens when the connection is over. */
    suspend fun say(message: DeviceMessage)
}

/** Takes part in what remembered devices say to each other. */
interface DeviceTalks {
    suspend fun met(talk: DeviceTalk) = Unit
    fun over(talk: DeviceTalk) = Unit
    suspend fun said(talk: DeviceTalk, message: DeviceMessage) = Unit
}

/** An invitation that a remembered device has sent, waiting for a yes or no. */
data class DeviceInvitation(val device: KnownDevice, val invite: LiveInvite, val title: String)

enum class Invited { /** It is not on this network, or NoteApp is not open on it. */ NOT_HERE, ASKED, COMING, DECLINED }

/** Letters somebody can type at this moment. */
data class ShownCode(val text: String = "", val state: State) { enum class State { MAKING, ON, USED, OVER, FAILED } }

sealed interface Pairing {
    data class With(val device: KnownDevice) : Pairing
    data class Failed(val why: LiveTrouble) : Pairing
}

/**
 * The devices this one was paired with, and which of them are near.
 *
 * Two of them talk in a meeting of their own, on whichever of them others can come to just now. That one is the
 * host: it sits in a meeting for each device it knows. The other looks for it for as long as the app is on its
 * screen. Being near lets neither of them see anything of the other's notes.
 */
class DeviceService(
    private val book: TogetherBook,
    private val crypto: Crypto,
    private val connector: LiveConnector,
    private val scope: CoroutineScope,
    private val together: TogetherService,
    private val host: HostPlace? = null,
    private val finder: DeviceFinder? = null,
    private val visitEvery: Long = 10_000L,
    private val codeLasts: Long = 5 * 60_000L,
) {
    private data class Way(val deviceId: String, val secret: String, /** Null for going to them. */ val at: String?)
    private class Talk(override val deviceId: String, override val server: String, val line: DeviceLine, val number: Int) : DeviceTalk {
        override suspend fun say(message: DeviceMessage) {
            try { line.say(message, number) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
        }
    }

    private val guard = Guard()
    private val ways = HashMap<Way, Job>()
    private val talks = MutableStateFlow<List<Talk>>(emptyList())
    private val isShown = MutableStateFlow(false)
    /** What the host is needed for apart from notes. */
    private val doors = MutableStateFlow(0)
    private val codeWanted = MutableStateFlow(false)
    private val asked = MutableStateFlow<Map<Pair<String, NoteId>, Invited>>(emptyMap())
    private var beacon: Beacon? = null

    /** Set before anybody is met. */
    var others: List<DeviceTalks> = emptyList()

    val canHost: Boolean get() = host != null
    val known: Flow<List<KnownDevice>> = book.content.map { it.devices }.distinctUntilChanged()

    private val here = MutableStateFlow<Set<String>>(emptySet())
    /** Those that can be asked right now, by their ids. */
    val near: StateFlow<Set<String>> = here.asStateFlow()

    /** What came of inviting a device to a note. */
    val invited: StateFlow<Map<Pair<String, NoteId>, Invited>> = asked.asStateFlow()

    private val incoming = MutableStateFlow<DeviceInvitation?>(null)
    val invitation: StateFlow<DeviceInvitation?> = incoming.asStateFlow()

    private val shownDoor = MutableStateFlow<PairLink?>(null)
    /** What others scan to be paired with this device, while [openDoor] is in force and there is a network. */
    val door: StateFlow<PairLink?> = shownDoor.asStateFlow()

    private val shownCode = MutableStateFlow<ShownCode?>(null)
    val code: StateFlow<ShownCode?> = shownCode.asStateFlow()
    private var codeJob: Job? = null

    private val paired = MutableSharedFlow<KnownDevice>(extraBufferCapacity = 8)
    /** Devices that were just remembered. */
    val arrivals: SharedFlow<KnownDevice> = paired.asSharedFlow()

    private val hostedAt = (host?.state ?: MutableStateFlow(HostPlace.State())).map { state -> state.addresses.firstOrNull()?.takeIf { state.isOn } }.distinctUntilChanged()

    init {
        scope.launch {
            combine(book.content.map { plans -> plans.devices.map { it.id to it.secret } }.distinctUntilChanged(), hostedAt, isShown) { devices, at, shown ->
                devices.flatMap { (id, secret) -> listOfNotNull(at?.let { Way(id, secret, it) }, Way(id, secret, null).takeIf { shown }) }.toSet()
            }.distinctUntilChanged().collect(::settle)
        }
        scope.launch {
            // A note that is hosted here needs no more than that. One that is met in elsewhere needs a way to ask.
            val isAsking = combine(asked, isShown, together.hosting) { invited, shown, _ ->
                shown && invited.any { (key, state) -> (state == Invited.NOT_HERE || state == Invited.ASKED) && together.invitationToSend(key.second) != null }
            }
            // Whoever may look at the notes here can do so while the app is on the screen. One that cannot be the meeting
            // place itself, and may let this one look, waits for this one to be it.
            val isLending = combine(known, isShown) { devices, shown -> shown && devices.any { it.access != NoteAccess.NOTHING || !it.canHost } }
            combine(doors, codeWanted, isAsking, isLending) { open, code, asking, lending -> open > 0 || code || asking || lending }
                .distinctUntilChanged().collectLatest { isOn ->
                    // Whoever was here is told first that it is over.
                    if (!isOn && talks.value.isNotEmpty()) delay(LINGERS)
                    together.hostForDevices(isOn)
                }
        }
        // A note that others can come to now, and could not when somebody was asked into it.
        scope.launch { together.hosting.collect { for (id in asked.value.keys.map { it.first }.distinct()) deliver(id) } }
        scope.launch {
            combine(doors.map { it > 0 }.distinctUntilChanged(), hostedAt) { open, at -> at.takeIf { open } }.distinctUntilChanged().collectLatest { at ->
                if (at != null) keepDoor(at) else shownDoor.value = null
            }
        }
        if (finder != null) {
            scope.launch {
                combine(book.content.map { it.devices.map { one -> one.secret } }.distinctUntilChanged(), hostedAt) { _, at -> at }.collect { at ->
                    val devices = book.content.value.devices
                    beacon = if (at == null || devices.isEmpty()) null else Beacon.of(devices, crypto)
                    finder.announce(at?.substringAfterLast(':', "")?.toIntOrNull() ?: LiveInvite.DEFAULT_PORT, beacon)
                }
            }
            scope.launch { combine(book.content.map { it.devices.isNotEmpty() }, isShown) { any, shown -> any && shown }.distinctUntilChanged().collect(finder::look) }
        }
    }

    // ---- this device

    private val me: String get() = book.content.value.deviceId.ifEmpty { MeetingKey.newSecret(crypto, 16).also { made -> book.update { if (it.deviceId.isEmpty()) it.copy(deviceId = made) else it } }; book.content.value.deviceId }
    private val name: String get() = book.content.value.name.ifBlank { "?" }
    private val ownAddresses: List<String> get() = host?.reachedAt().orEmpty()

    /** The app has come onto the screen, or left it. */
    fun shown(isOn: Boolean) { isShown.value = isOn }

    // ---- those that are known

    private fun remember(device: KnownDevice) {
        book.update { plans -> plans.copy(devices = plans.devices.filterNot { it.id == device.id } + device) }
        paired.tryEmit(device)
    }

    /** What [id] may do with the notes of this device from now on, also with those it is looking at. */
    fun allow(id: String, access: NoteAccess) = book.update { plans -> plans.copy(devices = plans.devices.map { if (it.id == id) it.copy(access = access) else it }) }

    private fun device(id: String): KnownDevice? = book.content.value.devices.firstOrNull { it.id == id }

    /** Takes it off the list, here and there. It cannot come back without a new code. */
    fun forget(id: String) {
        val talking = talks.value.filter { it.deviceId == id }
        scope.launch {
            withTimeoutOrNull(SAID_WITHIN) { for (talk in talking) runCatching { talk.line.say(DeviceMessage.Forgotten, talk.number) } }
            drop(id)
        }
    }

    private fun drop(id: String) {
        book.update { plans -> plans.copy(devices = plans.devices.filterNot { it.id == id }) }
        asked.update { all -> all.filterKeys { it.first != id } }
        incoming.update { it?.takeIf { one -> one.device.id != id } }
    }

    /** Asks somebody at [deviceId] to write in [note], now or as soon as it is near. */
    fun invite(deviceId: String, note: NoteId) {
        asked.update { it + ((deviceId to note) to Invited.NOT_HERE) }
        scope.launch { deliver(deviceId) }
    }

    /** Does not go on asking those who have not come. */
    fun stopInviting(note: NoteId) = asked.update { all -> all.filterKeys { it.second != note } }

    private suspend fun deliver(deviceId: String) {
        val talk = talks.value.firstOrNull { it.deviceId == deviceId } ?: return
        for ((key, state) in asked.value) {
            if (key.first != deviceId || state != Invited.NOT_HERE) continue
            val note = key.second
            val invite = together.invitationToSend(note) ?: continue
            // Said first: two may be about to ask.
            var isMine = false
            asked.update { all -> isMine = all[key] == Invited.NOT_HERE; if (isMine) all + (key to Invited.ASKED) else all }
            if (!isMine) continue
            talk.line.say(DeviceMessage.Invite(invite.text(), together.titleOf(note)), talk.number)
        }
    }

    /** Null when it was not accepted, or cannot be. */
    fun answer(isComing: Boolean): Joining? {
        val one = incoming.value ?: return null
        incoming.value = null
        val joining = if (isComing) together.join(one.invite.text(), name) else null
        val comes = joining is Joining.Here || joining is Joining.Waiting
        scope.launch { for (talk in talks.value) if (talk.deviceId == one.device.id) runCatching { talk.line.say(DeviceMessage.Answer(one.invite.noteId.value, comes), talk.number) } }
        return joining
    }

    // ---- meeting them

    private fun settle(wanted: Set<Way>) = guard.hold {
        for (way in ways.keys - wanted) ways.remove(way)?.cancel()
        for (way in wanted - ways.keys) ways[way] = scope.launch { if (way.at != null) receive(way, way.at) else visit(way) }
    }

    /** Waits for [way]'s device at this one. */
    private suspend fun receive(way: Way, at: String) {
        val key = MeetingKey.of(way.secret, crypto)
        while (true) {
            talkAt(way.deviceId, at, key)
            delay(AGAIN)
        }
    }

    /** Goes to [way]'s device wherever it may be. */
    private suspend fun visit(way: Way) {
        val key = MeetingKey.of(way.secret, crypto)
        while (true) {
            val device = device(way.deviceId) ?: return
            val seen = finder?.found?.value.orEmpty()
            val announced = seen.filter { it.beacon.nonce != beacon?.nonce && it.beacon.isFor(device, crypto) }.map { it.server }
            for (server in (announced + device.addresses).distinct() - ownAddresses.toSet()) if (talkAt(device.id, server, key)) break
            // Sooner when somebody has appeared.
            withTimeoutOrNull(visitEvery) { if (finder == null) delay(visitEvery) else { finder.found.first { it != seen } } }
        }
    }

    /** Until it is over. False when it did not come to a talk. */
    private suspend fun talkAt(deviceId: String, server: String, key: MeetingKey): Boolean {
        val line = try { DeviceLine.open(connector, crypto, server, key) } catch (_: LiveRefused) { return false }
        var talk: Talk? = null
        try {
            line.say(DeviceMessage.Hello(me, name, ownAddresses, canHost = canHost))
            while (true) {
                when (val heard = line.hear() ?: break) {
                    is DeviceLine.Heard.Left -> if (heard.number == talk?.number) { over(talk); talk = null }
                    is DeviceLine.Heard.Said -> {
                        val message = heard.message
                        if (message is DeviceMessage.Hello) {
                            // This one itself, or somebody who has the secret and should not.
                            if (message.id != deviceId) continue
                            if (!message.answer) line.say(DeviceMessage.Hello(me, name, ownAddresses, answer = true, canHost = canHost), heard.from)
                            met(message, server.takeIf { it !in ownAddresses && host?.state?.value?.addresses?.contains(it) != true })
                            // Coming at the same moment, both say it twice.
                            if (talk?.number == heard.from) continue
                            over(talk)
                            val began = Talk(deviceId, server, line, heard.from).also { talk = it }
                            talks.update { it + began }
                            showNear()
                            deliver(deviceId)
                            for (one in others) one.met(began)
                        } else if (heard.from == talk?.number) {
                            said(deviceId, message)
                            for (one in others) one.said(talk ?: break, message)
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Lost. It is tried again.
        } finally {
            over(talk)
            withContext(NonCancellable) { runCatching { line.close() } }
        }
        return true
    }

    private fun over(talk: Talk?) {
        if (talk == null) return
        talks.update { it - talk }
        for (one in others) one.over(talk)
        // It is asked again when it is back.
        if (talks.value.none { it.deviceId == talk.deviceId }) asked.update { all -> all.mapValues { (key, state) -> if (key.first == talk.deviceId && state == Invited.ASKED) Invited.NOT_HERE else state } }
        showNear()
    }

    private fun showNear() = here.update { talks.value.map { it.deviceId }.toSet() }

    private fun met(hello: DeviceMessage.Hello, reachedAt: String?) = book.update { plans ->
        plans.copy(devices = plans.devices.map { one ->
            if (one.id != hello.id) one else one.copy(
                name = hello.name.take(NAME_LENGTH).ifBlank { one.name },
                addresses = (listOfNotNull(reachedAt) + hello.addresses + one.addresses).filter(LiveInvite::isServer).distinct().take(ADDRESSES),
                canHost = hello.canHost,
            )
        })
    }

    private suspend fun said(deviceId: String, message: DeviceMessage) {
        when (message) {
            is DeviceMessage.Invite -> {
                val invite = LiveInvite.parse(message.text) ?: return
                incoming.value = DeviceInvitation(device(deviceId) ?: return, invite, message.title.take(TITLE_LENGTH))
            }
            is DeviceMessage.Answer -> {
                val key = asked.value.keys.firstOrNull { it.first == deviceId && it.second.value == message.note } ?: return
                asked.update { it + (key to if (message.isComing) Invited.COMING else Invited.DECLINED) }
            }
            DeviceMessage.Forgotten -> scope.launch { drop(deviceId) }
            else -> Unit
        }
    }

    // ---- pairing

    /** Others can be paired with this device until [closeDoor], as often as this was called. */
    fun openDoor() = doors.update { it + 1 }
    fun closeDoor() = doors.update { it - 1 }

    private suspend fun keepDoor(at: String) {
        val link = PairLink(at, MeetingKey.newSecret(crypto))
        val key = MeetingKey.of(link.secret, crypto)
        try {
            while (true) {
                val line = try { DeviceLine.open(connector, crypto, at, key) } catch (_: LiveRefused) { null }
                if (line != null) try {
                    // Shown when there is somebody behind it.
                    shownDoor.value = link
                    while (true) {
                        val heard = line.hear() ?: break
                        val enter = (heard as? DeviceLine.Heard.Said)?.message as? DeviceMessage.Enter ?: continue
                        if (enter.id == me || enter.id.length !in 8..40) continue
                        val secret = MeetingKey.newSecret(crypto)
                        line.say(DeviceMessage.Welcome(me, name, secret), heard.from)
                        remember(KnownDevice(enter.id, enter.name.take(NAME_LENGTH).ifBlank { "?" }, secret, enter.addresses.filter(LiveInvite::isServer).take(ADDRESSES), canHost = enter.canHost))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                } finally {
                    withContext(NonCancellable) { runCatching { line.close() } }
                }
                delay(AGAIN)
            }
        } finally {
            shownDoor.value = null
        }
    }

    /** Beside coming to a note, which does not wait for it. */
    fun pairToo(link: PairLink) { if (book.content.value.remembersOthers) scope.launch { pair(link) } }

    /** Pairs this device with the one that shows [link]. */
    suspend fun pair(link: PairLink): Pairing {
        val welcome = askAt(link.server, MeetingKey.of(link.secret, crypto), DeviceMessage.Enter(me, name, ownAddresses, canHost = canHost)) { it as? DeviceMessage.Welcome }
        return welcome.fold(
            onSuccess = {
                if (it.id == me) return Pairing.Failed(LiveTrouble.NOBODY_THERE)
                val device = KnownDevice(it.id, it.name.take(NAME_LENGTH).ifBlank { "?" }, it.secret, listOf(link.server))
                remember(device)
                Pairing.With(device)
            },
            onFailure = { Pairing.Failed((it as LiveRefused).trouble) },
        )
    }

    // ---- letters to type

    /** What a QR code for [note] holds, or for pairing alone. Null when there is nothing to hold it yet. */
    fun codeText(note: NoteId?): String? {
        val link = shownDoor.value
        if (note == null) return link?.text()
        val invite = together.book.inviteFor(note) ?: return null
        // Only where both are at the same place: this device.
        return if (link != null && book.content.value.remembersOthers && link.server == invite.server) link.after(invite) else invite.text()
    }

    /** False for a note that is met in somewhere that no short code can say. */
    fun canShorten(note: NoteId): Boolean = book.inviteFor(note)?.let { ShortCode.new(it.server, crypto) } != null

    /** Shows letters that stand for [codeText], until they were used or their time is over. */
    fun showCode(note: NoteId?) {
        codeJob?.cancel()
        shownCode.value = ShownCode(state = ShownCode.State.MAKING)
        val before = codeJob
        codeJob = scope.launch {
            try {
                before?.cancelAndJoin()
                shownCode.value = ShownCode(state = ShownCode.State.MAKING)
                codeWanted.value = note == null || book.isHosted(note)
                val server = if (codeWanted.value) withTimeoutOrNull(HOSTS_WITHIN) { hostedAt.first { it != null } } else book.inviteFor(note!!)?.server
                // With a note it may be reached another way than the likeliest.
                val short = (note?.let(book::inviteFor)?.server ?: server)?.takeIf { server != null }?.let { ShortCode.new(it, crypto) }
                shownCode.value = if (short == null) ShownCode(state = ShownCode.State.FAILED) else {
                    val key = withContext(Dispatchers.Default) { short.key(crypto) }
                    ShownCode(state = withTimeoutOrNull(codeLasts) { handOver(short, key, note) } ?: ShownCode.State.OVER)
                }
            } finally {
                codeWanted.value = false
            }
        }
    }

    private suspend fun handOver(short: ShortCode, key: MeetingKey, note: NoteId?): ShownCode.State {
        val line = try { DeviceLine.open(connector, crypto, short.server, key) } catch (_: LiveRefused) { return ShownCode.State.FAILED }
        try {
            shownCode.value = ShownCode(short.text(), ShownCode.State.ON)
            while (true) {
                val heard = line.hear() ?: return ShownCode.State.FAILED
                if ((heard as? DeviceLine.Heard.Said)?.message != DeviceMessage.Ask) continue
                val text = withTimeoutOrNull(SAID_WITHIN) { shownDoor.map { codeText(note) }.first { it != null } } ?: return ShownCode.State.FAILED
                line.say(DeviceMessage.Handed(text), heard.from)
                // It goes when the other has it. The line is not to be cut before.
                withTimeoutOrNull(SAID_WITHIN) { while (line.hear()?.let { it is DeviceLine.Heard.Left } == false) Unit }
                return ShownCode.State.USED
            }
        } finally {
            withContext(NonCancellable) { runCatching { line.close() } }
        }
    }

    fun hideCode() { codeJob?.cancel(); shownCode.value = null }

    /** What somebody else's letters stand for. Fails with [LiveRefused]. */
    suspend fun redeem(short: ShortCode): Result<String> =
        askAt(short.server, withContext(Dispatchers.Default) { short.key(crypto) }, DeviceMessage.Ask) { (it as? DeviceMessage.Handed)?.text }

    private suspend fun <T : Any> askAt(server: String, key: MeetingKey, question: DeviceMessage, answer: (DeviceMessage) -> T?): Result<T> {
        val line = try { DeviceLine.open(connector, crypto, server, key) } catch (refused: LiveRefused) { return Result.failure(refused) }
        try {
            line.say(question)
            val said = withTimeout(ANSWERED_WITHIN) {
                var found: T? = null
                while (found == null) found = ((line.hear() ?: break) as? DeviceLine.Heard.Said)?.message?.let(answer)
                found
            }
            return said?.let { Result.success(it) } ?: Result.failure(LiveRefused(LiveTrouble.NOT_REACHED))
        } catch (_: TimeoutCancellationException) {
            return Result.failure(LiveRefused(LiveTrouble.NOBODY_THERE))
        } finally {
            withContext(NonCancellable) { runCatching { line.close() } }
        }
    }

    private companion object {
        const val AGAIN = 1_000L
        const val LINGERS = 2_000L
        const val SAID_WITHIN = 3_000L
        const val ANSWERED_WITHIN = 10_000L
        const val HOSTS_WITHIN = 5_000L
        const val NAME_LENGTH = 40
        const val TITLE_LENGTH = 200
        const val ADDRESSES = 4
    }
}
