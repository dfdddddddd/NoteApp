package com.example.noteapp.server

import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.ByteString.Companion.encodeUtf8

/** What is on its way to one of them. */
sealed interface Outgoing {
    class Frame(val bytes: ByteArray) : Outgoing
    class Text(val text: String) : Outgoing
}

/** How much one server puts up with, so that nobody can fill its memory. */
data class RelayLimits(
    val rooms: Int = 200,
    val seatsPerRoom: Int = 12,
    val frameBytes: Int = 4 * 1024 * 1024,
    /** Somebody sending to one who is slow waits from here on. */
    val waitAbove: Long = 8L * 1024 * 1024,
    /** Somebody this far behind is asked to come again, and then catches up. */
    val dropAbove: Long = 64L * 1024 * 1024,
)

/** Decides who may begin a room. Those who come into one that is there need only the invitation. */
interface Doorkeeper {
    /** Whoever shows nothing may begin one too. */
    val isOpenToAll: Boolean

    /** Null when [proof] is not good enough. It was made for this [room] and this [challenge], and is worth nothing another time. */
    suspend fun begins(room: String, challenge: String, proof: String): Entry?

    sealed interface Entry {
        /** [seats] when this room is to have fewer than the server allows. [ended] is told when the last one has gone. */
        class Welcome(val seats: Int? = null, val ended: () -> Unit = {}) : Entry
        /** Known, but not now. [why] is a word the apps know. */
        class NotNow(val why: String) : Entry
    }
}

/** One password for everybody, or none. */
class PasswordDoor(private val password: String?) : Doorkeeper {
    override val isOpenToAll: Boolean get() = password == null
    override suspend fun begins(room: String, challenge: String, proof: String): Doorkeeper.Entry? =
        Doorkeeper.Entry.Welcome().takeIf { password == null || sameText(proof, Relay.proofOf(password, room, challenge)) }
}

/** Takes as long however much of it is right. */
fun sameText(a: String, b: String): Boolean {
    val one = a.encodeToByteArray(); val other = b.encodeToByteArray()
    if (one.size != other.size) return false
    var different = 0
    for (i in one.indices) different = different or (one[i].toInt() xor other[i].toInt())
    return different == 0
}

/**
 * Passes messages on between those in one room.
 *
 * It keeps nothing and understands nothing: what it passes on is sealed, and a room is known by a name that the
 * invitation's secret was made into. A room begins with somebody who knows the server's password, and ends when the
 * last one has gone; the others need only the invitation.
 */
@OptIn(ExperimentalAtomicApi::class)
class Relay(private val door: Doorkeeper, private val limits: RelayLimits = RelayLimits()) {
    constructor(password: String?, limits: RelayLimits = RelayLimits()) : this(PasswordDoor(password), limits)

    inner class Seat internal constructor(val number: Int, internal val room: Room) {
        val outgoing = Channel<Outgoing>(Channel.UNLIMITED)
        private val waiting = AtomicLong(0)

        /** To be called when something from [outgoing] has gone out. */
        fun sent(what: Outgoing) { if (what is Outgoing.Frame) waiting.addAndFetch(-what.bytes.size.toLong()) }

        internal val isSlow get() = waiting.load() > limits.waitAbove
        internal fun give(what: Outgoing) {
            if (what is Outgoing.Frame && waiting.addAndFetch(what.bytes.size.toLong()) > limits.dropAbove) outgoing.close()
            outgoing.trySend(what)
        }
    }

    internal class Room(val name: String, val most: Int, val ended: () -> Unit) { val seats = LinkedHashMap<Int, Seat>(); val lock = Mutex() }

    private val rooms = HashMap<String, Room>()
    private val lock = Mutex()
    /** Of the last one who came. Holding [lock]. */
    private var number = 0

    val isOpenToAll: Boolean get() = door.isOpenToAll

    /** Answers null and says why with [refuse], or takes a seat in [name]. */
    suspend fun enter(name: String, challenge: String, proof: String, refuse: suspend (String) -> Unit): Seat? {
        if (!ROOM.matches(name)) { refuse("malformed"); return null }
        val seat: Any = lock.withLock {
            val room = rooms[name]
            if (room != null) {
                if (room.seats.size >= room.most) "full" else room.sit()
            } else if (!isOpenToAll && proof == NO_PROOF) {
                "nobody"
            } else {
                // Somebody who has a proof is told when it is wrong, even where none is needed.
                when (val entry = door.begins(name, challenge, proof)) {
                    null -> "password"
                    is Doorkeeper.Entry.NotNow -> entry.why
                    is Doorkeeper.Entry.Welcome ->
                        if (rooms.size >= limits.rooms) { entry.ended(); "full" } else Room(name, minOf(entry.seats ?: limits.seatsPerRoom, limits.seatsPerRoom), entry.ended).also { rooms[name] = it }.sit()
                }
            }
        }
        if (seat is Seat) return seat
        // Guessing is to take long.
        if (seat == "password") delay(WRONG_PASSWORD_COSTS)
        refuse(seat as String)
        return null
    }

    private suspend fun Room.sit(): Seat = this.lock.withLock { Seat(++number, this).also { seats[it.number] = it } }

    /** Whoever sees two things in some order sees them in the order they were passed on in, from whomever. */
    suspend fun pass(from: Seat, to: Int, bytes: ByteArray) {
        val framed = Outgoing.Frame(framed(from.number, bytes))
        if (to == 0) {
            from.room.lock.withLock { for (seat in from.room.seats.values) if (seat !== from) seat.give(framed) }
            return
        }
        val one = from.room.lock.withLock { from.room.seats[to] } ?: return
        var waited = 0L
        while (one.isSlow && waited < SLOW_FOR) { delay(SLOW_STEP); waited += SLOW_STEP }
        from.room.lock.withLock { if (from.room.seats[to] === one) one.give(framed) }
    }

    suspend fun leave(seat: Seat) = lock.withLock {
        val room = seat.room
        room.lock.withLock {
            if (room.seats.remove(seat.number) != null) for (other in room.seats.values) other.give(Outgoing.Text("left ${seat.number}"))
            if (room.seats.isEmpty() && rooms[room.name] === room) { rooms -= room.name; room.ended() }
        }
        seat.outgoing.close()
        Unit
    }

    suspend fun roomCount(): Int = lock.withLock { rooms.size }

    companion object {
        const val NO_PROOF = "-"
        private const val WRONG_PASSWORD_COSTS = 1_000L
        private const val SLOW_STEP = 20L
        private const val SLOW_FOR = 60_000L
        private val ROOM = Regex("[0-9a-f]{32}")

        /** Shows that the password is known without saying it: the connection may not be encrypted. */
        fun proofOf(password: String, room: String, challenge: String): String =
            "$challenge $room".encodeUtf8().hmacSha256(password.encodeUtf8()).hex()

        internal fun framed(number: Int, bytes: ByteArray): ByteArray = bytesOf(number) + bytes
        private fun bytesOf(number: Int) = ByteArray(Int.SIZE_BYTES) { (number ushr (24 - 8 * it)).toByte() }
        internal fun numberIn(bytes: ByteArray): Int = (0 until Int.SIZE_BYTES).fold(0) { all, i -> (all shl 8) or (bytes[i].toInt() and 0xFF) }
    }
}
