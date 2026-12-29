package com.example.noteapp.core.live

import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.doc.textConflicts
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.referencedAssetNames
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.sync.Device
import com.example.noteapp.core.sync.FakeCloud
import com.example.noteapp.core.sync.drawStroke
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath

/** Passes on what it is given, as the real one does, and can lose people and messages. */
class FakeServer : LiveConnector {
    private class Seat(val number: Int, val room: String) : LiveConnection {
        override val incoming = Channel<LiveEvent>(Channel.UNLIMITED)
        lateinit var server: FakeServer
        override suspend fun send(to: Int, bytes: ByteArray) = server.pass(this, to, bytes)
        override suspend fun close() = server.leave(this)
    }

    private val seats = ArrayList<Seat>()
    private var next = 1
    var refuses: LiveTrouble? = null
    var drops: (from: Int, to: Int) -> Boolean = { _, _ -> false }
    val seen = ArrayList<ByteArray>()
    val rooms = HashSet<String>()

    override suspend fun connect(url: String, room: String): LiveConnection {
        refuses?.let { throw LiveRefused(it) }
        rooms += room
        return Seat(next++, room).also { it.server = this; seats += it }
    }

    private fun pass(from: Seat, to: Int, bytes: ByteArray) {
        if (from !in seats) return
        seen += bytes
        for (seat in seats) if (seat !== from && seat.room == from.room && (to == 0 || to == seat.number) && !drops(from.number, seat.number)) {
            seat.incoming.trySend(LiveEvent.Frame(from.number, bytes))
        }
    }

    private fun leave(seat: Seat) {
        if (!seats.remove(seat)) return
        seat.incoming.close()
        for (other in seats) if (other.room == seat.room) other.incoming.trySend(LiveEvent.Left(seat.number))
    }

    fun cutEverybodyOff() = seats.toList().forEach(::leave)
}

@OptIn(ExperimentalCoroutinesApi::class)
class LiveSessionTest {
    private val clock = FakeClock()
    private val server = FakeServer()
    private val random = Random(5)

    private class Person(val device: Device, val live: LiveSession, val job: Job)

    private fun TestScope.device(name: String, cloud: FakeCloud = FakeCloud()) = Device(ActorId("actor$name".padEnd(12, 'x')), cloud, backgroundScope, clock)

    private fun TestScope.join(device: Device, invite: LiveInvite, name: String, onArrived: suspend (NoteStore.OpenNote) -> Unit = {}): Person {
        val live = LiveSession(invite, name, device.store, device.sessions, JavaCrypto, server, device.files, "/scratch".toPath(), onArrived)
        return Person(device, live, backgroundScope.launch { live.run() }).also { runCurrent() }
    }

    private fun invite(id: NoteId) = LiveInvite.new("192.168.1.5", id, JavaCrypto)

    private suspend fun TestScope.assertSame(id: NoteId, vararg people: Person) {
        runCurrent()
        val hashes = people.map { it.device.contentHash(id) }
        assertEquals(1, hashes.toSet().size, "they do not have the same: $hashes")
        for (person in people) person.device.look(id) {
            for (page in state.pages()) for (stroke in state.strokesOn(page)) assertTrue(strokeDataExists(state.strokeDataIdOf(stroke)!!), "a line without its points")
        }
    }

    private suspend fun Device.lines(id: NoteId) = look(id) { state.pages().sumOf { state.strokesOn(it).size } }

    @Test
    fun whoeverIsInvitedGetsTheNoteAndThenEveryLineAsItIsDrawn() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Kinematics")
        repeat(3) { anna.draw(id) }
        val invite = invite(id)
        val a = join(anna, invite, "Anna")
        assertEquals(emptyList(), a.live.status.value.peers)
        var arrived = ""
        val b = join(ben, invite, "Ben") { arrived = it.manifest().title }
        assertEquals("Kinematics", arrived)
        assertSame(id, a, b)
        assertEquals(listOf("Ben"), a.live.status.value.peers.map { it.name })
        assertEquals(listOf("Anna"), b.live.status.value.peers.map { it.name })
        assertFalse(b.live.status.value.catchingUp)

        val before = server.seen.size
        anna.draw(id); runCurrent()
        assertEquals(4, ben.lines(id))
        assertEquals(before + 1, server.seen.size, "one line is one message, and what came is not sent back")
        ben.draw(id); ben.edit(id) { document.addPage() }; runCurrent()
        assertEquals(5, anna.lines(id))
        assertSame(id, a, b)
    }

    @Test
    fun undoTakesBackWhatWasDoneHereAndNotWhatTheOtherDid() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Note"); val invite = invite(id)
        val a = join(anna, invite, "Anna"); val b = join(ben, invite, "Ben")
        val mine = anna.look(id) { drawStroke(random) }; runCurrent()
        val theirs = ben.look(id) { drawStroke(random) }; runCurrent()
        assertTrue(anna.look(id) { document.undo() })
        assertSame(id, a, b)
        assertEquals(listOf(false, true), ben.look(id) { listOf(mine, theirs).map { !state.isDeleted(it) } })
    }

    @Test
    fun whatIsWrittenWithoutAConnectionIsCaughtUpOnByAll() = runTest {
        val anna = device("Anna"); val ben = device("Ben"); val cleo = device("Cleo")
        val id = anna.newNote("Note"); val invite = invite(id)
        val a = join(anna, invite, "Anna"); val b = join(ben, invite, "Ben"); val c = join(cleo, invite, "Cleo")
        assertEquals(2, a.live.status.value.peers.size)
        server.refuses = LiveTrouble.NOT_REACHED
        server.cutEverybodyOff(); runCurrent()
        assertEquals(LiveTrouble.NOT_REACHED, a.live.status.value.trouble)
        assertTrue(a.live.status.value.peers.isEmpty())
        anna.draw(id); repeat(2) { ben.draw(id) }; repeat(3) { cleo.draw(id) }
        advanceTimeBy(40_000)
        assertEquals(1, anna.lines(id))
        server.refuses = null
        advanceTimeBy(40_000)
        assertEquals(6, anna.lines(id))
        assertSame(id, a, b, c)
        assertEquals(2, c.live.status.value.peers.size)
    }

    /** Otherwise it would say to have what it has not, and nobody would ever send it again. */
    @Test
    fun aChangeThatIsLostIsNoticedByTheNextOne() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Note"); val invite = invite(id)
        val a = join(anna, invite, "Anna"); val b = join(ben, invite, "Ben")
        server.drops = { from, _ -> from == 1 }
        anna.draw(id); runCurrent()
        server.drops = { _, _ -> false }
        assertEquals(0, ben.lines(id))
        anna.draw(id); runCurrent()
        assertEquals(2, ben.lines(id))
        assertSame(id, a, b)
    }

    @Test
    fun aLongNoteComesInPartsAndIsShownWhenAllOfItIsThere() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Note"); val invite = invite(id)
        repeat(450) { anna.look(id) { drawStroke(random) } }
        val a = join(anna, invite, "Anna")
        val arrivals = mutableListOf<Int>()
        val b = join(ben, invite, "Ben") { note -> arrivals += note.state.strokesOn(note.state.pages().first()).size }
        assertEquals(listOf(450), arrivals)
        assertTrue(server.seen.size > 5, "it came in one piece")
        assertSame(id, a, b)
    }

    @Test
    fun picturesComeAfterTheChangeThatShowsThem() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Note"); val invite = invite(id)
        fun picture(size: Int) = random.nextBytes(size)
        val first = picture(700_000); val second = picture(10)
        lateinit var names: List<String>
        anna.edit(id) { names = listOf(writeAsset(first, "png")); document.addImage(state.pages().first(), names[0], com.example.noteapp.core.doc.RectPt(0f, 0f, 9f, 9f)) }
        val a = join(anna, invite, "Anna"); val b = join(ben, invite, "Ben")
        assertContentEquals(first, ben.look(id) { readAsset(names[0]) })
        anna.edit(id) { names += writeAsset(second, "png"); document.addImage(state.pages().first(), names[1], com.example.noteapp.core.doc.RectPt(0f, 0f, 9f, 9f)) }
        runCurrent()
        assertContentEquals(second, ben.look(id) { readAsset(names[1]) })
        assertEquals(names.toSet(), ben.look(id) { state.referencedAssetNames() })
        assertSame(id, a, b)
    }

    @Test
    fun theOthersPensAreSeenUntilTheyLeave() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Note"); val invite = invite(id)
        val a = join(anna, invite, "Anna"); val b = join(ben, invite, "Ben")
        val page = anna.look(id) { state.pages().first() }
        b.live.penAt(LivePen(page, 10f, 20f)); runCurrent()
        assertEquals(listOf(LivePen(page, 10f, 20f)), a.live.pens.value.values.toList())
        b.live.penAt(null); runCurrent()
        assertTrue(a.live.pens.value.isEmpty())
        b.live.penAt(LivePen(page, 10f, 20f)); runCurrent()
        b.job.cancel(); runCurrent()
        assertTrue(a.live.pens.value.isEmpty())
        assertTrue(a.live.status.value.peers.isEmpty())
        assertTrue(id !in ben.sessions.openNoteIds(), "it is still held open")
    }

    /** What a friend wrote goes to this person's own other devices by way of their cloud, and the reverse. */
    @Test
    fun itGoesTogetherWithSyncingToOnesOwnDevices() = runTest {
        val cloud = FakeCloud()
        val anna = device("Anna", cloud); val annasPhone = device("Phone", cloud); val ben = device("Ben")
        val id = anna.newNote("Note"); val invite = invite(id)
        anna.sync(); annasPhone.sync()
        val a = join(anna, invite, "Anna"); val b = join(ben, invite, "Ben")
        ben.draw(id); runCurrent()
        anna.sync(); annasPhone.sync()
        assertEquals(1, annasPhone.lines(id), "what Ben wrote is not on the phone")
        annasPhone.draw(id); annasPhone.sync(); anna.sync(); runCurrent()
        assertEquals(2, ben.lines(id), "what was written on the phone did not get to Ben")
        assertSame(id, a, b)
    }

    /** A paragraph holds one text. The other must not be gone without a word. */
    @Test
    fun aParagraphBothWriteInAtOnceKeepsBothTexts() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Note"); val invite = invite(id)
        val paragraph = anna.look(id) { state.paragraphIdsOf(document.addTextBlock(state.pages().first())).first() }
        val a = join(anna, invite, "Anna"); val b = join(ben, invite, "Ben")
        suspend fun Device.type(text: String) = look(id) { document.setParagraph(paragraph, RichParagraph(text)) }
        // One after the other is no conflict.
        anna.type("Force"); runCurrent()
        ben.type("Force is mass"); runCurrent()
        assertEquals(emptyList(), anna.look(id) { state.textConflicts() })
        // At once: neither has heard of the other yet.
        anna.type("written by Anna"); ben.type("written by Ben"); runCurrent()
        assertSame(id, a, b)
        for (one in listOf(anna, ben)) {
            val conflict = one.look(id) { state.textConflicts() }.single()
            assertEquals(setOf("written by Anna", "written by Ben"), setOf(conflict.text, conflict.otherText))
        }
    }

    @Test
    fun whoeverComesToANoteThatWasLockedMeanwhileGetsNothing() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Diary"); val invite = invite(id)
        var end: Throwable? = null
        val live = LiveSession(invite, "Anna", anna.store, anna.sessions, JavaCrypto, server, anna.files, "/scratch".toPath())
        backgroundScope.launch { end = runCatching { live.run() }.exceptionOrNull() }
        runCurrent()
        anna.lock(id)
        val b = join(ben, invite, "Ben")
        assertTrue(end is NoteLockedException)
        assertFalse(ben.store.exists(id))
        assertTrue(b.live.status.value.peers.isEmpty())
    }

    @Test
    fun theServerSeesNothingAndWithoutTheInvitationNothingIsUnderstood() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Very secret title"); val invite = invite(id)
        val a = join(anna, invite, "Anna"); join(ben, invite, "Ben")
        assertTrue(server.seen.isNotEmpty())
        assertTrue(server.seen.none { "secret" in it.decodeToString() || id.value in it.decodeToString() })
        assertTrue(server.rooms.single() !in invite.text() && invite.secret !in server.rooms.single())
        val stranger = LiveSeal(JavaCrypto, invite.copy(secret = "a".repeat(26)).meeting(JavaCrypto))
        assertTrue(server.seen.all { stranger.open(it) == null })
        assertTrue(server.seen.all { LiveSeal(JavaCrypto, invite.meeting(JavaCrypto)).open(it) != null })
        assertTrue(a.live.status.value.connected)
    }

    @Test
    fun aLockedNoteIsNotSharedAndAWrongPasswordIsNotTriedAgain() = runTest {
        val anna = device("Anna")
        val id = anna.newNote("Diary"); anna.lock(id)
        val live = LiveSession(invite(id), "Anna", anna.store, anna.sessions, JavaCrypto, server, anna.files, "/scratch".toPath())
        assertFailsWith<NoteLockedException> { live.run() }
        assertTrue(server.seen.isEmpty())
        val other = anna.newNote("Other")
        server.refuses = LiveTrouble.PASSWORD
        val a = join(anna, invite(other), "Anna")
        assertTrue(a.job.isCompleted)
        assertEquals(LiveTrouble.PASSWORD, a.live.status.value.trouble)
        assertTrue(other !in anna.sessions.openNoteIds())

        // Locked while it is shared.
        server.refuses = null
        var end: Throwable? = null
        val invite = invite(other)
        val b = join(device("Ben"), invite, "Ben")
        val shared = LiveSession(invite, "Anna", anna.store, anna.sessions, JavaCrypto, server, anna.files, "/scratch".toPath())
        val job = backgroundScope.launch { end = runCatching { shared.run() }.exceptionOrNull() }
        runCurrent()
        assertEquals(1, b.live.status.value.peers.size)
        anna.lock(other); anna.draw(other); runCurrent()
        assertTrue(end is NoteLockedException && job.isCompleted)
        assertEquals(0, b.device.lines(other))
    }

    @Test
    fun nonsenseFromSomebodyWithTheInvitationDoesNoHarm() = runTest {
        val anna = device("Anna")
        val id = anna.newNote("Note"); val invite = invite(id)
        val a = join(anna, invite, "Anna")
        val before = anna.contentHash(id)
        val seal = LiveSeal(JavaCrypto, invite.meeting(JavaCrypto))
        val connection = server.connect(invite.url, invite.meeting(JavaCrypto).room)
        val nothing = com.example.noteapp.core.oplog.VersionVector.NOTHING
        val bad = kotlinx.serialization.json.JsonPrimitive("no change")
        for (envelope in listOf(
            LiveEnvelope(LiveMessage.Changes(nothing, nothing, 0, listOf(bad))),
            LiveEnvelope(LiveMessage.Changes(nothing, com.example.noteapp.core.oplog.VersionVector(mapOf(ActorId("actorEvilxxx") to 9L)), 0, listOf(bad), listOf("../../x"), more = false), listOf(byteArrayOf(1))),
            LiveEnvelope(LiveMessage.Need(listOf("../document.json", "x"))),
            LiveEnvelope(LiveMessage.FilePart("../../evil.png", 0, 1), listOf(byteArrayOf(1))),
        )) connection.send(0, seal.seal(envelope))
        connection.send(0, byteArrayOf(1, 2, 3))
        connection.send(0, ByteArray(200))
        runCurrent()
        assertTrue(a.job.isActive)
        assertEquals(before, anna.contentHash(id))
        anna.draw(id); runCurrent()
        assertTrue(a.job.isActive)
    }

    // ---- a note that is lent

    private fun TestScope.lend(owner: Device, invite: LiveInvite, mayChange: () -> Boolean): Person {
        val live = LiveSession(invite, "Anna", owner.store, owner.sessions, JavaCrypto, server, owner.files, "/lent".toPath(), mayChange = mayChange)
        return Person(owner, live, backgroundScope.launch { live.run() }).also { runCurrent() }
    }

    private suspend fun Device.holdsMoreThan(id: NoteId, person: Person) = look(id) { !person.live.delivered.value.covers(store.contiguousVersions(this)) }

    @Test
    fun aLentNoteIsNotChangedByAnAppThatTriesItAllTheSame() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Kinematics")
        anna.draw(id)
        val invite = invite(id)
        val before = anna.contentHash(id)
        val a = lend(anna, invite) { false }
        val b = join(ben, invite, "Ben")
        assertSame(id, a, b)
        assertFalse(ben.holdsMoreThan(id, b))
        ben.draw(id)
        runCurrent()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(before, anna.contentHash(id))
        assertTrue(b.live.status.value.isRefused)
        assertTrue(ben.holdsMoreThan(id, b))
        // What Anna goes on to write still comes.
        anna.draw(id); runCurrent()
        assertEquals(2, anna.lines(id)); assertEquals(3, ben.lines(id))
    }

    @Test
    fun whoeverBorrowsKnowsWhenTheOwnerHasIt() = runTest {
        val anna = device("Anna"); val ben = device("Ben")
        val id = anna.newNote("Kinematics")
        val invite = invite(id)
        var may = true
        val a = lend(anna, invite) { may }
        val b = join(ben, invite, "Ben")
        ben.draw(id); runCurrent()
        assertSame(id, a, b)
        assertFalse(ben.holdsMoreThan(id, b))
        // Written while the connection is lost, it is still to come.
        server.refuses = LiveTrouble.NOT_REACHED
        server.cutEverybodyOff(); runCurrent()
        ben.draw(id); runCurrent()
        assertTrue(ben.holdsMoreThan(id, b))
        server.refuses = null
        advanceTimeBy(60_000); runCurrent()
        assertSame(id, a, b)
        assertFalse(ben.holdsMoreThan(id, b))
        // Not allowed any more, from one moment to the next.
        may = false
        ben.draw(id); runCurrent()
        assertEquals(2, anna.lines(id))
        assertTrue(ben.holdsMoreThan(id, b))
    }

    @Test
    fun twoGroupsInOneNoteSeeEachOthersLines() = runTest {
        val anna = device("Anna"); val ben = device("Ben"); val eva = device("Eva")
        val id = anna.newNote("Kinematics")
        val first = invite(id); val second = invite(id)
        val a = lend(anna, first) { true }
        val other = lend(anna, second) { true }
        val b = join(ben, first, "Ben"); val e = join(eva, second, "Eva")
        ben.draw(id); runCurrent(); eva.draw(id); runCurrent(); anna.draw(id); runCurrent()
        assertSame(id, a, b, e)
        assertEquals(3, eva.lines(id))
        a.job.cancel(); runCurrent()
        anna.draw(id); runCurrent()
        assertSame(id, other, e)
    }
}

class LiveInviteTest {
    private val id = NoteId("Abcdef123456")

    @Test
    fun anInvitationIsFoundInTheMessageItCameIn() {
        for (server in listOf("192.168.1.5", "home.example.org:9000", "[fe80::1]:8474", "wss://notes.example.org")) {
            val invite = LiveInvite.new(server, id, JavaCrypto)
            assertEquals(invite, LiveInvite.parse("Hi! Write with me:\n${invite.text()} see you"), server)
        }
        assertEquals(null, LiveInvite.parse("noteapp-live://server/short/abc"))
        assertEquals(null, LiveInvite.parse("noteapp-live://server/../${"a".repeat(26)}"))
        assertNotEquals(LiveInvite.new("a", id, JavaCrypto).secret, LiveInvite.new("a", id, JavaCrypto).secret)
    }

    @Test
    fun theAddressIsMadeWhole() {
        fun url(server: String) = LiveInvite.new(server, id, JavaCrypto).url
        assertEquals("ws://192.168.1.5:8474/live/1", url(" 192.168.1.5 "))
        assertEquals("ws://pc:9000/live/1", url("ws://pc:9000/"))
        assertEquals("ws://[fe80::1]:8474/live/1", url("[fe80::1]"))
        assertEquals("wss://notes.example.org/live/1", url("https://notes.example.org"))
        for (bad in listOf("", "a b", "x/y", "ws://")) assertFailsWith<IllegalArgumentException>(bad) { url(bad) }
    }
}
