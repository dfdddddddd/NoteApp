package com.example.noteapp.ui.together

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.live.LiveConnection
import com.example.noteapp.core.live.LiveConnector
import com.example.noteapp.core.live.LiveEvent
import com.example.noteapp.core.live.LivePen
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.together.Joining
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.canvas.NOTE_CANVAS_TAG
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.tools.noteActionTag
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Passes on what it is given between two libraries. */
private class Meetings : LiveConnector {
    private inner class Seat(val number: Int, val room: String) : LiveConnection {
        override val incoming = Channel<LiveEvent>(Channel.UNLIMITED)
        override suspend fun send(to: Int, bytes: ByteArray) = synchronized(seats) {
            for (seat in seats) if (seat !== this && seat.room == room && (to == 0 || to == seat.number)) seat.incoming.trySend(LiveEvent.Frame(number, bytes))
        }
        override suspend fun close() = synchronized(seats) {
            if (seats.remove(this)) { incoming.close(); for (seat in seats) if (seat.room == room) seat.incoming.trySend(LiveEvent.Left(number)) }
        }
    }
    private val seats = ArrayList<Seat>()
    private var next = 1
    override suspend fun connect(url: String, room: String): LiveConnection = synchronized(seats) { Seat(next++, room).also { seats += it } }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WriteTogetherTest {
    @get:Rule val compose = createComposeRule()

    private val meetings = Meetings()
    private val anna = LibraryFixture(meetings = meetings)
    private val ben = LibraryFixture(meetings = meetings)

    @After fun close() { anna.close(); ben.close() }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { anna.idle(); condition() }
    private fun patiently(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) { check(System.currentTimeMillis() < until) { "never happened: $what" }; anna.idle(); Thread.sleep(10) }
    }

    private fun LibraryFixture.draw(id: NoteId) = runBlocking {
        koin.get<NoteSessions>().withNote(id) { note ->
            val points = StrokePoints(FloatArray(20) { 50f + it }, FloatArray(20) { 50f + it })
            note.document.addStroke(note.state.pages().first(), note.writeStrokeData(points), BrushSpec(), points.bounds()); Unit
        }
    }
    private fun LibraryFixture.lines(id: NoteId) = runBlocking { koin.get<NoteSessions>().withNote(id) { it.state.strokesOn(it.state.pages().first()).size } }

    @Test
    fun aNoteIsSharedFromItsMenuAndTheOtherIsSeenWritingInIt() {
        val id = anna.note(1, "Kinematics")
        val editor = anna.editor(id)
        var isShown by mutableStateOf(true)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                CompositionLocalProvider(LocalTogether provides anna.together) {
                    if (isShown) Box(Modifier.fillMaxSize()) { NoteEditorScreen(editor, onBack = {}, showToolbar = false) }
                }
            }
        }
        waitFor { editor.state.value.pages.size == 1 }
        compose.onNodeWithTag(TOGETHER_BUTTON_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.TOGETHER)).performClick()
        compose.onNodeWithTag(TOGETHER_USE_SERVER_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(TOGETHER_NAME_TAG).performScrollTo().performTextReplacement("Anna")
        compose.onNodeWithTag(TOGETHER_SERVER_TAG).performScrollTo().performTextReplacement("not an address")
        compose.onNodeWithTag(TOGETHER_BEGIN_TAG).performScrollTo().performClick()
        compose.onNodeWithText("This is not an address", substring = true).assertExists()
        compose.onNodeWithTag(TOGETHER_SERVER_TAG).performScrollTo().performTextReplacement("192.168.1.20")
        compose.onNodeWithTag(TOGETHER_PASSWORD_TAG).performScrollTo().performTextReplacement("open sesame")
        compose.onNodeWithTag(TOGETHER_BEGIN_TAG).performScrollTo().performClick()
        val invite = assertNotNull(anna.together.book.inviteFor(id))
        compose.onNodeWithTag(TOGETHER_INVITE_TAG).performScrollTo().assertTextContains(invite.text())
        assertEquals("open sesame", anna.together.book.passwordOf("192.168.1.20"))
        assertEquals("", anna.together.book.passwordOf("192.168.1.21"))
        waitFor { anna.together.live.value[id]?.status?.value?.connected == true }
        compose.onNodeWithTag(TOGETHER_STATUS_TAG).assertTextContains("Nobody else is here yet.")

        assertEquals(Joining.Waiting(id), ben.together.join("Come! " + invite.text(), "Ben"))
        waitFor { ben.store.exists(id) && anna.together.live.value[id]?.status?.value?.peers?.map { it.name } == listOf("Ben") }
        ben.together.opened(id)
        waitFor { compose.onAllNodesWithTag(TOGETHER_STATUS_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(TOGETHER_STATUS_TAG).assertTextContains("With Ben")

        // What Ben draws is in the open editor.
        assertEquals(0, editor.state.value.strokeCount)
        ben.draw(id)
        waitFor { editor.state.value.strokeCount == 1 }

        // Each sees the other's pen.
        ben.together.penAt(id, LivePen(editor.state.value.pages.first().id, 100f, 100f))
        waitFor { compose.onAllNodesWithTag(OTHER_PEN_TAG).fetchSemanticsNodes().size == 1 }

        // Not shown any more: not there any more. Shown again: there again, without being asked.
        compose.runOnIdle { isShown = false }
        waitFor { anna.together.live.value.isEmpty() && ben.together.live.value[id]?.status?.value?.peers?.isEmpty() == true }
        ben.draw(id)
        compose.runOnIdle { isShown = true }
        waitFor { editor.state.value.strokeCount == 2 }

        compose.onNodeWithTag(TOGETHER_BUTTON_TAG).performClick()
        compose.onNodeWithTag(TOGETHER_END_TAG).performScrollTo().performClick()
        waitFor { anna.together.live.value.isEmpty() }
        assertNull(anna.together.book.inviteFor(id))
        compose.onNodeWithTag(TOGETHER_BUTTON_TAG).assertDoesNotExist()
        assertTrue(anna.store.exists(id))
    }

    @Test
    fun thePenIsFollowedWhileSomebodyIsThere() {
        val id = anna.note(1, "Kinematics")
        val editor = anna.editor(id)
        val invite = assertNotNull(anna.together.begin(id, "pc", "Anna", ""))
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                CompositionLocalProvider(LocalTogether provides anna.together) { NoteEditorScreen(editor, onBack = {}, showToolbar = false) }
            }
        }
        waitFor { editor.state.value.pages.size == 1 }
        ben.together.join(invite.text(), "Ben")
        waitFor { ben.store.exists(id) && anna.together.live.value[id]?.status?.value?.peers?.size == 1 }
        ben.together.opened(id)
        compose.waitForIdle()
        fun seen() = ben.together.live.value[id]?.pens?.value.orEmpty()
        compose.onNodeWithTag(NOTE_CANVAS_TAG).performTouchInput { down(center); moveBy(Offset(10f, 10f)) }
        waitFor { seen().size == 1 }
        assertEquals(editor.state.value.pages.first().id, seen().values.single().page)
        compose.onNodeWithTag(NOTE_CANVAS_TAG).performTouchInput { up() }
        waitFor { seen().isEmpty() }
    }

    @Test
    fun anInvitationIsTakenUpInTheLibrary() {
        val id = anna.note(1, "Kinematics")
        val invite = assertNotNull(anna.together.begin(id, "pc", "Anna", ""))
        var isDone by mutableStateOf(false)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { if (!isDone) JoinDialog(ben.together, onDone = { isDone = true }) }
        }
        compose.onNodeWithTag(TOGETHER_NAME_TAG).performTextReplacement("Ben")
        compose.onNodeWithTag(TOGETHER_JOIN_FIELD_TAG).performTextReplacement("hello")
        compose.onNodeWithTag(TOGETHER_JOIN_TAG).performClick()
        compose.onNodeWithText("There is no invitation in this", substring = true).assertExists()
        compose.onNodeWithTag(TOGETHER_JOIN_FIELD_TAG).performTextReplacement(invite.text())
        compose.onNodeWithTag(TOGETHER_JOIN_TAG).performClick()
        compose.onNodeWithText("Waiting for the note", substring = true).assertExists()
        assertFalse(isDone)
        anna.together.opened(id)
        waitFor { isDone }
        assertEquals("Kinematics", ben.repository.note(id)?.title)
    }

    @Test
    fun aNoteThatHasComeIsNotSharedForeverWithoutBeingLookedAt() {
        val id = anna.note(1, "Kinematics")
        val invite = assertNotNull(anna.together.begin(id, "pc", "Anna", ""))
        anna.together.opened(id)
        val koin = ben.koin
        val quick = com.example.noteapp.together.TogetherService(
            koin.get(), koin.get(), koin.get(), koin.get(), com.example.noteapp.core.platform.JavaCrypto, koin.get(), koin.get(),
            ben.directory.toOkioPath() / "scratch", koin.get<com.example.noteapp.di.AppTeardownScope>().scope, afterArrival = 300,
        )
        quick.join(invite.text(), "Ben")
        fun others() = anna.together.live.value[id]?.status?.value?.peers?.size
        patiently("Ben is there") { others() == 1 }
        patiently("Ben has left") { others() == 0 }
        assertTrue(ben.store.exists(id) && quick.isShared(id))
        quick.opened(id)
        patiently("Ben is there again") { others() == 1 }
    }

    @Test
    fun aLockedNoteIsNeitherSharedNorJoined() {
        val id = anna.note(1, "Diary")
        val locks = anna.koin.get<NoteLocks>()
        val invite = assertNotNull(anna.together.begin(id, "pc", "Anna", ""))
        anna.koin.get<NoteLocking>().run { keep(preparePassword("password", RecoveryWords.Language.ENGLISH)) }
        anna.together.opened(id)
        patiently("it is shared") { anna.together.live.value[id]?.status?.value?.connected == true }
        runBlocking { anna.koin.get<NoteSessions>().withNote(id) { it.lockWith(locks.newKey()!!); it.settleLock() } }
        anna.draw(id)
        patiently("it is not shared any more") { anna.together.live.value.isEmpty() }
        assertNull(anna.together.book.inviteFor(id))
        assertNull(anna.together.begin(id, "pc", "Anna", ""))
        assertEquals(Joining.Locked, anna.together.join(invite.text(), "Anna"))
        assertEquals(0, ben.repository.let { if (ben.store.exists(id)) ben.lines(id) else 0 })
    }
}
