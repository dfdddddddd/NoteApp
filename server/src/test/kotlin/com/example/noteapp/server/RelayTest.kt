package com.example.noteapp.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class RelayTest {
    private val room = "0123456789abcdef".repeat(2)
    private val other = "fedcba9876543210".repeat(2)
    private var why = ""

    private suspend fun Relay.come(name: String = room, password: String? = "open sesame", challenge: String = "c1"): Relay.Seat? {
        why = ""
        return enter(name, challenge, password?.let { Relay.proofOf(it, name, challenge) } ?: Relay.NO_PROOF) { why = it }
    }

    private fun Relay.Seat.heard(): List<String> = generateSequence { outgoing.tryReceive().getOrNull() }.map { what ->
        sent(what)
        when (what) {
            is Outgoing.Text -> what.text
            is Outgoing.Frame -> "${what.bytes[3]}:" + what.bytes.drop(4).toByteArray().decodeToString()
        }
    }.toList()

    @Test
    fun onlyThoseInTheRoomHearAndNotTheSpeaker() = runTest {
        val relay = Relay(null)
        val a = relay.come()!!; val b = relay.come()!!; val c = relay.come()!!; val d = relay.come(other)!!
        relay.pass(a, 0, "all".toByteArray())
        relay.pass(a, c.number, "you".toByteArray())
        relay.pass(a, d.number, "not in here".toByteArray())
        assertEquals(emptyList(), a.heard())
        assertEquals(listOf("1:all"), b.heard())
        assertEquals(listOf("1:all", "1:you"), c.heard())
        assertEquals(emptyList(), d.heard())
        relay.leave(a)
        assertEquals(listOf("left 1"), b.heard())
        listOf(b, c, d).forEach { relay.leave(it) }
        assertEquals(0, relay.roomCount())
    }

    @Test
    fun whoBeginsNeedsThePasswordAndWhoJoinsDoesNot() = runTest {
        val relay = Relay("open sesame")
        assertEquals(null, relay.come(password = null)); assertEquals("nobody", why)
        val before = currentTime
        assertEquals(null, relay.come(password = "guess")); assertEquals("password", why)
        assertTrue(currentTime - before >= 1_000, "guessing is quick")
        // What was overheard once is worth nothing the next time.
        assertEquals(null, relay.enter(room, "c2", Relay.proofOf("open sesame", room, "c1")) { why = it }); assertEquals("password", why)
        val host = assertNotNull(relay.come())
        assertNotNull(relay.come(password = null))
        assertEquals(null, relay.come(other, password = null)); assertEquals("nobody", why)
        assertEquals(null, relay.come("../x")); assertEquals("malformed", why)
        assertEquals(1, host.number)
    }

    @Test
    fun aServerIsNotFilledUp() = runTest {
        val relay = Relay(null, RelayLimits(rooms = 1, seatsPerRoom = 2, waitAbove = 10, dropAbove = 100))
        val a = relay.come()!!; val b = relay.come()!!
        assertEquals(null, relay.come()); assertEquals("full", why)
        assertEquals(null, relay.come(other)); assertEquals("full", why)
        // Whoever sends to somebody slow waits for them.
        relay.pass(a, b.number, ByteArray(20))
        val second = async { relay.pass(a, b.number, ByteArray(20)) }
        advanceTimeBy(500); assertTrue(second.isActive)
        assertEquals(1, b.heard().size)
        advanceTimeBy(50); assertTrue(second.isCompleted)
        // Somebody hopelessly behind is let go.
        repeat(6) { relay.pass(a, 0, ByteArray(20)) }
        runCurrent()
        assertTrue(b.outgoing.isClosedForSend)
    }
}
