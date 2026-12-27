package com.example.noteapp.server

import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

/**
 * Passes messages on between those in one room.
 *
 * It keeps nothing and understands nothing: what it passes on is sealed, and a room is known by a name that the
 * invitation's secret was made into. A room begins with somebody who knows the server's password, and ends when the
 * last one has gone; the others need only the invitation.
 */
class Relay(private val password: String?, private val limits: RelayLimits = RelayLimits()) {
    inner class Seat internal constructor(val number: Int, internal val room: Room) {
        val outgoing = Channel<Outgoing>(Channel.UNLIMITED)
        private val waiting = AtomicLong()

        /** To be called when something from [outgoing] has gone out. */
        fun sent(what: Outgoing) { if (what is Outgoing.Frame) waiting.addAndGet(-what.bytes.size.toLong()) }

        internal val isSlow get() = waiting.get() > limits.waitAbove
        internal fun give(what: Outgoing) {
            if (what is Outgoing.Frame && waiting.addAndGet(what.bytes.size.toLong()) > limits.dropAbove) outgoing.close()
            outgoing.trySend(what)
        }
    }

    internal class Room(val name: String) { val seats = LinkedHashMap<Int, Seat>(); val lock = Mutex() }

    private val rooms = HashMap<String, Room>()
    private val lock = Mutex()
    private val numbers = AtomicInteger()

    val isOpenToAll: Boolean get() = password == null

    /** Answers null and says why with [refuse], or takes a seat in [name]. */
    suspend fun enter(name: String, challenge: String, proof: String, refuse: suspend (String) -> Unit): Seat? {
        if (!ROOM.matches(name)) { refuse("malformed"); return null }
        val seat: Any = lock.withLock {
            val room = rooms[name]
            when {
                room == null && proof != NO_PROOF && !knowsPassword(name, challenge, proof) -> "password"
                room == null && !isOpenToAll && proof == NO_PROOF -> "nobody"
                room == null && rooms.size >= limits.rooms -> "full"
                room != null && room.seats.size >= limits.seatsPerRoom -> "full"
                else -> {
                    val there = room ?: Room(name).also { rooms[name] = it }
                    there.lock.withLock { Seat(numbers.incrementAndGet(), there).also { there.seats[it.number] = it } }
                }
            }
        }
        if (seat is Seat) return seat
        // Guessing is to take long.
        if (seat == "password") delay(WRONG_PASSWORD_COSTS)
        refuse(seat as String)
        return null
    }

    private fun knowsPassword(name: String, challenge: String, proof: String): Boolean =
        password == null || MessageDigest.isEqual(proof.toByteArray(), proofOf(password, name, challenge).toByteArray())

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
            if (room.seats.isEmpty() && rooms[room.name] === room) rooms -= room.name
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
        fun proofOf(password: String, room: String, challenge: String): String {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password.toByteArray(), "HmacSHA256")) }
            return mac.doFinal("$challenge $room".toByteArray()).joinToString("") { "%02x".format(it) }
        }

        internal fun framed(number: Int, bytes: ByteArray): ByteArray =
            java.nio.ByteBuffer.allocate(Int.SIZE_BYTES + bytes.size).putInt(number).put(bytes).array()
    }
}
