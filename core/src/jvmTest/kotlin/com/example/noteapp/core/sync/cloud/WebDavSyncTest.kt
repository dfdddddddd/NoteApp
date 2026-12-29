package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.ACTOR_C
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.sync.Device
import com.example.noteapp.core.sync.FakeCloud
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.SyncProblem
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest

/** Whole devices that share a NAS, on which all that can go wrong does. */
class WebDavSyncTest {
    private val nas = FakeWebDav().apply { folders += "/dav/home/NoteApp" }
    private val clock = FakeClock()

    private fun CoroutineScope.device(actor: ActorId, name: String) = Device(actor, FakeCloud(), this, clock, otherStorage = { files ->
        WebDavStorage(nas.client, WebDavPlace.of("http://nas/dav", "home/NoteApp"), WebDavUser("me", "secret"), files, name, { nas.nowMillis })
    })

    private suspend fun Device.strokes(id: NoteId) = look(id) { state.strokesOn(state.pages().first()).size }

    @Test
    fun writingOnTwoDevicesWhileTheNasIsAwayIsAllKept() = runTest {
        val (a, b) = device(ACTOR_A, "a") to device(ACTOR_B, "b")
        val note = a.newNote("Physics")
        a.draw(note); a.sync(); b.sync()
        assertEquals(1, b.strokes(note))
        nas.fault = { broken() }
        repeat(3) { a.draw(note) }
        repeat(2) { b.draw(note) }
        val alone = b.newNote("Written alone"); b.draw(alone)
        assertTrue(a.sync().stoppedBy is SyncProblem.Offline)
        assertTrue(b.sync().stoppedBy is SyncProblem.Offline)
        nas.fault = { null }
        a.sync(); b.sync(); a.sync()
        assertEquals(6, a.strokes(note)); assertEquals(6, b.strokes(note)); assertEquals(1, a.strokes(alone))
        assertEquals(a.contentHash(note), b.contentHash(note))
    }

    /** Another disk, an emptied folder, or no folder at all: the notes here stay, and go there again. */
    @Test
    fun anEmptyNasRemovesNothing() = runTest {
        val (a, b) = device(ACTOR_A, "a") to device(ACTOR_B, "b")
        val note = a.newNote("Physics")
        a.draw(note); a.sync(); b.sync(); b.draw(note); b.sync()
        nas.folders -= "/dav/home/NoteApp"
        val kept = nas.files.toMap(); nas.files.clear()
        assertEquals(ServerFault.NO_FOLDER, (a.sync().stoppedBy as SyncProblem.ServerNotReady).fault)
        nas.folders += "/dav/home/NoteApp"
        nas.nowMillis += 60_000
        for (device in listOf(a, b, a)) { device.sync(); assertTrue(device.store.exists(note)) }
        assertTrue(nas.files.isNotEmpty() && kept.isNotEmpty())
        assertEquals(2, a.strokes(note)); assertEquals(2, b.strokes(note))
        val c = device(ACTOR_C, "c")
        c.sync()
        assertEquals(2, c.strokes(note), "somebody new gets everything from what was sent again")
    }

    /** Breaks at random, before and after what was asked, and starts the app anew now and then. */
    @Test
    fun nothingIsLostHoweverOftenTheConnectionBreaks() = runTest {
        for (seed in 1..12) {
            nas.files.clear(); nas.fault = { null }; nas.after = {}; nas.nowMillis += 600_000
            val chance = Random(seed)
            val devices = listOf(device(ACTOR_A, "a"), device(ACTOR_B, "b"))
            val note = devices[0].newNote("Physics")
            var drawn = 0
            devices[0].draw(note); drawn++
            devices[0].sync(); devices[1].sync()
            nas.fault = { when (chance.nextInt(20)) { 0, 1 -> broken(); 2 -> respond("", HttpStatusCode.ServiceUnavailable); 3 -> respond("", HttpStatusCode.InternalServerError); else -> null } }
            nas.after = { if (chance.nextInt(12) == 0) broken() }
            repeat(40) {
                val device = devices[chance.nextInt(2)]
                nas.nowMillis += 1_000L * chance.nextInt(30)
                if (device.store.exists(note)) { device.draw(note); drawn++ }
                device.sync()
                if (chance.nextInt(6) == 0) device.restart()
                if (chance.nextInt(15) == 0) device.loseMemory()
            }
            nas.fault = { null }; nas.after = {}
            repeat(3) { devices.forEach { nas.nowMillis += 60_000; val report = it.sync(); assertEquals(emptyList(), report.troubles.map { t -> t.cause }, "seed $seed") } }
            for (device in devices) assertEquals(drawn, device.strokes(note), "seed $seed")
            assertEquals(devices[0].contentHash(note), devices[1].contentHash(note))
            assertTrue(nas.files.keys.none { "arriving~" in it }, "seed $seed: ${nas.files.keys}")
        }
    }
}
