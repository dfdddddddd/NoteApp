package com.example.noteapp.server

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LivePasswords
import com.example.noteapp.core.live.LiveSession
import com.example.noteapp.core.live.LiveTrouble
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.platform.JvmNoteLock
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** The app's part, the server and a real connection between them. */
class WritingTogetherTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = RelayServer(0, "open sesame", host = "127.0.0.1").also { it.start() }
    private val directory = Files.createTempDirectory("live")

    @AfterTest
    fun stop() { scope.cancel(); server.stop(); directory.toFile().deleteRecursively() }

    private inner class Person(val name: String, private val password: String?) {
        val root = (directory.toOkioPath() / name).also(FileSystem.SYSTEM::createDirectories)
        val store = NoteStore(FileSystem.SYSTEM, root, Clock { System.currentTimeMillis() }, JavaDeflate, noteLockFactory = ::JvmNoteLock)
        /** Another server's too, which must not get in the way here. */
        val passwords = LivePasswords().with("192.168.1.20", "for another").let { if (password == null) it else it.with("127.0.0.1:${server.boundPort()}", password) }
        val actor = ActorId("actor$name".padEnd(12, 'x'))
        val sessions = NoteSessions(store, Clock { System.currentTimeMillis() }, { actor }, scope)
        fun join(invite: LiveInvite, silentFor: Long = 50_000) = LiveSession(
            invite, name, store, sessions, JavaCrypto, KtorLiveConnector(HttpClient(OkHttp), JavaCrypto, silentFor, passwords::of), FileSystem.SYSTEM, root / "scratch",
        ).also { live -> scope.launch { live.run() } }
        suspend fun draw(id: NoteId) = sessions.withNote(id) { note ->
            val points = StrokePoints(FloatArray(300) { it * 1f }, FloatArray(300) { it * 2f })
            note.document.addStroke(note.state.pages().first(), note.writeStrokeData(points), BrushSpec(), points.bounds()); Unit
        }
        suspend fun lines(id: NoteId) = if (!store.exists(id)) 0 else sessions.withNote(id) { it.state.strokesOn(it.state.pages().first()).size }
    }

    private suspend fun waitFor(what: String, condition: suspend () -> Boolean) = try {
        withTimeout(15_000) { while (!condition()) delay(10) }
    } catch (_: kotlinx.coroutines.TimeoutCancellationException) { throw AssertionError("never happened: $what") }

    @Test
    fun twoPeopleWriteInOneNoteOverARealConnection() = runBlocking {
        val anna = Person("Anna", "open sesame"); val ben = Person("Ben", null)
        val id = NoteId("note00000001")
        anna.store.create(id, anna.actor, "Kinematics").close()
        repeat(100) { anna.draw(id) }
        val invite = LiveInvite.new("127.0.0.1:${server.boundPort()}", id, JavaCrypto)

        val b = ben.join(invite)
        waitFor("nobody there yet") { b.status.value.trouble == LiveTrouble.NOBODY_THERE }
        val a = anna.join(invite)
        waitFor("Ben has it") { ben.lines(id) == 100 }
        waitFor("they see each other") { a.status.value.peers.map { it.name } == listOf("Ben") && b.status.value.peers.map { it.name } == listOf("Anna") }
        val from = System.nanoTime()
        ben.draw(id)
        waitFor("Anna sees it") { anna.lines(id) == 101 }
        println("a line took ${(System.nanoTime() - from) / 1_000_000} ms to get to the other")
        anna.draw(id)
        waitFor("Ben sees it") { ben.lines(id) == 102 }
        assertEquals(1, server.relay.roomCount())
    }

    @Test
    fun aWrongPasswordAndAnAddressWhereNothingIsAreSaid() = runBlocking {
        val anna = Person("Anna", "guess")
        val id = NoteId("note00000001")
        anna.store.create(id, anna.actor, "Kinematics").close()
        val wrong = anna.join(LiveInvite.new("127.0.0.1:${server.boundPort()}", id, JavaCrypto))
        waitFor("it says so") { wrong.status.value.trouble == LiveTrouble.PASSWORD }
        val nowhere = anna.join(LiveInvite.new("127.0.0.1:1", id, JavaCrypto))
        waitFor("it says so") { nowhere.status.value.trouble == LiveTrouble.NOT_REACHED }
    }

    @Test
    fun aNetworkThatGoesWithoutAWordIsNoticed() = runBlocking {
        val anna = Person("Anna", "open sesame")
        val id = NoteId("note00000001")
        anna.store.create(id, anna.actor, "Kinematics").close()
        val a = anna.join(LiveInvite.new("127.0.0.1:${server.boundPort()}", id, JavaCrypto), silentFor = 300)
        waitFor("she is in") { a.status.value.connected }
        waitFor("she notices") { a.status.value.trouble == LiveTrouble.NOT_REACHED }
        waitFor("she is in again") { a.status.value.connected }
    }
}
