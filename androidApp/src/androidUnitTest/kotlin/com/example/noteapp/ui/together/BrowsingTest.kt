package com.example.noteapp.ui.together

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.noteapp.core.common.NoteId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.live.NoteAccess
import com.example.noteapp.core.live.NoteRule
import com.example.noteapp.together.BorrowedNote

/** Looking through the notes of another device, and what its owner allows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowsingTest : PairedApps() {
    private fun NoteSessions.draw(id: NoteId) = runBlocking {
        withNote(id) { note ->
            val points = StrokePoints(FloatArray(20) { 50f + it }, FloatArray(20) { 50f + it })
            note.document.addStroke(note.state.pages().first(), note.writeStrokeData(points), BrushSpec(), points.bounds()); Unit
        }
    }
    private fun NoteSessions.lines(id: NoteId) = runBlocking { withNote(id) { it.state.strokesOn(it.state.pages().first()).size } }
    private val Device.sessions: NoteSessions get() = library.koin.get()
    private fun Device.lets(other: Device, access: NoteAccess) = devices.allow(assertNotNull(knows(other)).id, access)
    private fun Device.accessTo(other: Device) = borrowing.access.value[knows(other)?.id]
    private fun Device.titles() = borrowing.shelf.value?.notes?.map { it.title }?.toSet()
    private fun Device.opens(other: Device, id: NoteId): BorrowedNote = assertNotNull(borrowing.open(assertNotNull(knows(other)).id, id.value))
    private fun Device.keeps() = FileSystem.SYSTEM.listOrNull(borrowedRoot)?.flatMap { FileSystem.SYSTEM.list(it) }.orEmpty()

    @Test
    fun nothingIsSeenUntilItIsAllowed() {
        anna.library.note(1, "Kinematics")
        anna.pairs(ben)
        assertEquals(NoteAccess.NOTHING, anna.known.single().access)
        // Asked all the same, by an app that does not mind.
        val id = anna.library.note(2, "Optics")
        anna.hosts(id)
        until("they meet") { anna.isNear(ben) && ben.accessTo(anna) == NoteAccess.NOTHING }
        ben.borrowing.lookAt(ben.known.single().id)
        val note = ben.opens(anna, id)
        until("refused") { note.state.value.isWithheld }
        Thread.sleep(300)
        assertNull(ben.borrowing.shelf.value)
        assertTrue(anna.lending.visits.value.isEmpty() && !ben.library.store.exists(id) && !note.state.value.isHere)
    }

    @Test
    fun readingIsFollowedAndLeavesNothingBehind() {
        val id = anna.library.note(1, "Kinematics")
        anna.sessions.draw(id)
        anna.pairs(ben)
        assertFalse(anna.host.state.value.isOn)
        anna.lets(ben, NoteAccess.READ)
        until("allowed") { ben.accessTo(anna) == NoteAccess.READ }
        assertTrue(anna.lending.visits.value.isEmpty())
        ben.borrowing.lookAt(ben.known.single().id)
        until("the list") { ben.titles() == setOf("Kinematics") && anna.lending.visits.value.map { it.name to it.notes.size } == listOf("Ben" to 0) }
        val note = ben.opens(anna, id)
        until("the note") { note.state.value.isHere && note.sessions.lines(id) == 1 }
        assertFalse(note.state.value.mayEdit)
        assertEquals(listOf("Kinematics"), anna.lending.visits.value.single().notes.map { it.title })
        anna.sessions.draw(id)
        until("what is written goes on coming") { note.sessions.lines(id) == 2 }
        // An app that writes all the same.
        note.sessions.draw(id)
        until("turned away") { note.state.value.isRefused }
        assertEquals(2, anna.sessions.lines(id))
        assertFalse(ben.library.store.exists(id))
        assertTrue(ben.library.repository.allNotes().isEmpty())
        ben.borrowing.stopLooking()
        runBlocking { ben.borrowing.close(note).join() }
        until("Anna sees that nobody is there") { anna.lending.visits.value.isEmpty() }
        // What was turned away is not lost either, until it is thrown away.
        val left = ben.borrowing.undelivered.value.single()
        assertEquals("Kinematics", left.title)
        ben.borrowing.discard(left)
        assertTrue(ben.keeps().isEmpty() && ben.borrowing.undelivered.value.isEmpty())
    }

    @Test
    fun editingReachesTheOwnerAndIsPutAway() {
        val id = anna.library.note(1, "Kinematics")
        anna.pairs(ben)
        anna.lets(ben, NoteAccess.EDIT)
        until("allowed") { ben.accessTo(anna) == NoteAccess.EDIT }
        val note = ben.opens(anna, id)
        until("the note") { note.state.value.let { it.isHere && it.mayEdit && it.isConnected } }
        assertEquals(listOf(id), anna.befores.toList())
        anna.sessions.draw(id); note.sessions.draw(id)
        until("both have both") { anna.sessions.lines(id) == 2 && note.sessions.lines(id) == 2 }
        note.sessions.draw(id)
        // Closed at once: it is sent first.
        runBlocking { ben.borrowing.close(note).join() }
        assertEquals(3, anna.sessions.lines(id))
        until("told that it was changed") { id in anna.afters }
        assertTrue(ben.keeps().isEmpty() && ben.borrowing.undelivered.value.isEmpty())
    }

    @Test
    fun whatWasWrittenWithoutAConnectionIsBroughtLater() {
        val id = anna.library.note(1, "Kinematics")
        anna.pairs(ben)
        anna.lets(ben, NoteAccess.EDIT)
        until("allowed") { ben.accessTo(anna) == NoteAccess.EDIT }
        val note = ben.opens(anna, id)
        until("the note") { note.state.value.let { it.isHere && it.isConnected } }
        anna.devices.shown(false)
        until("cut off") { !note.state.value.isConnected && ben.accessTo(anna) == null }
        note.sessions.draw(id)
        runBlocking { ben.borrowing.close(note).join() }
        assertEquals(listOf(id), ben.borrowing.undelivered.value.map { it.note })
        // The app is ended and begun again in between.
        ben.devices.shown(false)
        ben.borrowing = ben.borrowingService()
        ben.devices = ben.service()
        until("it is still known") { ben.borrowing.undelivered.value.size == 1 }
        assertEquals(0, anna.sessions.lines(id))
        anna.devices.shown(true)
        until("Anna has it") { anna.sessions.lines(id) == 1 }
        until("and Ben nothing") { ben.keeps().isEmpty() && ben.borrowing.undelivered.value.isEmpty() }
    }

    @Test
    fun theOwnerEndsItAtOnce() {
        val id = anna.library.note(1, "Kinematics")
        anna.pairs(ben)
        anna.lets(ben, NoteAccess.EDIT)
        until("allowed") { ben.accessTo(anna) == NoteAccess.EDIT }
        ben.borrowing.lookAt(ben.known.single().id)
        val note = ben.opens(anna, id)
        until("the note") { note.state.value.let { it.isHere && it.mayEdit && it.isConnected } }
        anna.lets(ben, NoteAccess.READ)
        until("only to be read") { !note.state.value.mayEdit && ben.accessTo(anna) == NoteAccess.READ }
        assertTrue(note.state.value.isConnected)
        anna.lets(ben, NoteAccess.NOTHING)
        until("it is over") { note.state.value.isWithheld && anna.lending.visits.value.isEmpty() && ben.borrowing.shelf.value == null }
        anna.sessions.draw(id)
        Thread.sleep(300)
        assertEquals(0, note.sessions.lines(id))
    }

    @Test
    fun theStricterOfTheTwoSettingsDecides() {
        val id = anna.library.note(1, "Kinematics")
        anna.pairs(ben)
        val benId = anna.known.single().id
        fun may() = anna.book.ruleFor(id).allows(anna.known.single())
        val expected = mapOf(
            NoteAccess.NOTHING to listOf(false, false, false, false), NoteAccess.READ to listOf(false, false, false, false), NoteAccess.EDIT to listOf(false, false, true, true),
        )
        for ((access, answers) in expected) {
            anna.devices.allow(benId, access)
            val rules = listOf(NoteRule(NoteRule.Who.NOBODY), NoteRule(NoteRule.Who.CHOSEN), NoteRule(NoteRule.Who.CHOSEN, setOf(benId)), NoteRule())
            assertEquals(answers, rules.map { anna.book.setRule(id, it); may() }, "$access")
        }
        // While it is open.
        val note = run { until("allowed") { ben.accessTo(anna) == NoteAccess.EDIT }; ben.opens(anna, id) }
        until("may edit") { note.state.value.let { it.mayEdit && it.isHere && it.isConnected } }
        anna.book.setRule(id, NoteRule(NoteRule.Who.NOBODY))
        until("may not") { !note.state.value.mayEdit }
        note.sessions.draw(id)
        until("turned away") { note.state.value.isRefused }
        assertEquals(0, anna.sessions.lines(id))
        // It can still be read.
        anna.sessions.draw(id)
        until("Ben sees it") { note.sessions.lines(id) == 2 }
        anna.book.setRule(id, NoteRule(NoteRule.Who.CHOSEN, setOf(benId)))
        until("may again") { note.state.value.mayEdit }
    }

    @Test
    fun lockedAndDeletedNotesAreNotThereAtAll() {
        val open = anna.library.note(1, "Kinematics")
        val secret = anna.library.note(2, "Diary")
        val gone = anna.library.note(3, "Old")
        anna.library.repository.trashNote(gone)
        anna.library.repository.setLocked(secret, true)
        anna.pairs(ben)
        anna.lets(ben, NoteAccess.EDIT)
        until("allowed") { ben.accessTo(anna) == NoteAccess.EDIT }
        ben.borrowing.lookAt(ben.known.single().id)
        until("the list") { ben.titles() != null }
        assertEquals(setOf("Kinematics"), ben.titles())
        for (hidden in listOf(secret, gone, NoteId("nosuchnote0001"))) {
            val note = ben.opens(anna, hidden)
            until("not lent") { note.state.value.isWithheld }
        }
        assertNull(ben.borrowing.open(ben.known.single().id, "../../etc"))
        assertTrue(anna.library.store.exists(open))
    }

    @Test
    fun aNoteWrittenTogetherAndLentAtTheSameTime() {
        val id = anna.library.note(1, "Kinematics")
        val eva = device("Eva")
        anna.pairs(ben)
        anna.lets(ben, NoteAccess.EDIT)
        anna.hosts(id)
        eva.together.join(assertNotNull(anna.book.inviteFor(id)).text(), "Eva"); eva.together.opened(id)
        until("Eva has it") { eva.library.store.exists(id) }
        until("allowed") { ben.accessTo(anna) == NoteAccess.EDIT }
        val note = ben.opens(anna, id)
        until("Ben has it") { note.state.value.let { it.isHere && it.isConnected } }
        note.sessions.draw(id); eva.sessions.draw(id); anna.sessions.draw(id)
        until("everything is everywhere") { listOf(anna.sessions, eva.sessions, note.sessions).all { it.lines(id) == 3 } }
    }

    @Test
    fun oneThatCannotBeTheMeetingPlaceLetsOthersLookToo() {
        val pad = device("Pad", canHost = false)
        val id = pad.library.note(1, "Kinematics")
        ben.pairs(pad)
        pad.lets(ben, NoteAccess.EDIT)
        until("allowed") { ben.accessTo(pad) == NoteAccess.EDIT }
        // Ben's own notes stay closed to it.
        until("told so") { pad.accessTo(ben) == NoteAccess.NOTHING }
        val note = ben.opens(pad, id)
        until("the note") { note.state.value.let { it.isHere && it.mayEdit && it.isConnected } }
        note.sessions.draw(id); pad.sessions.draw(id)
        until("both have both") { pad.sessions.lines(id) == 2 && note.sessions.lines(id) == 2 }
    }

    // ---- on the screen

    private fun showBrowsing(device: Device) = show(device) {
        val at = device.borrowing.lookingAt.collectAsState().value
        if (at != null) BrowseScreen(device.borrowing, at, { device.library.koin.get<com.example.noteapp.export.NoteExportRunner>() to device.library.koin.get<com.example.noteapp.export.NoteExportService>() }) { note ->
            device.library.lentEditor(note.sessions, note.store)
        }
        else Column { TogetherSettings() }
    }

    private fun words(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString().orEmpty()

    @Test
    fun aNoteIsReadThenEditedOnTheScreen() {
        val id = anna.library.note(1, "Kinematics")
        anna.sessions.draw(id)
        anna.pairs(ben)
        anna.lets(ben, NoteAccess.READ)
        showBrowsing(ben)
        waitFor { compose.onAllNodesWithTag(BROWSE_TAG + "Anna").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(BROWSE_TAG + "Anna").performClick()
        waitFor { compose.onAllNodesWithTag(BROWSE_NOTE_TAG + "Kinematics").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(BROWSE_NOTE_TAG + "Kinematics").performClick()
        waitFor { "read only" in words(BROWSE_STATE_TAG) && compose.onAllNodesWithTag(com.example.noteapp.ui.history.HISTORY_PAGES_TAG).fetchSemanticsNodes().isNotEmpty() }
        anna.lets(ben, NoteAccess.EDIT)
        waitFor { "editing" in words(BROWSE_STATE_TAG) && compose.onAllNodesWithTag(com.example.noteapp.ui.note.INSERT_BUTTON_TAG).fetchSemanticsNodes().isNotEmpty() }
        anna.book.setRule(id, NoteRule(NoteRule.Who.NOBODY))
        waitFor { "switched off" in words(BROWSE_STATE_TAG) && compose.onAllNodesWithTag(com.example.noteapp.ui.note.INSERT_BUTTON_TAG).fetchSemanticsNodes().isEmpty() }
        repeat(2) { compose.onAllNodesWithContentDescription("Back").onFirst().performClick(); compose.waitForIdle() }
        waitFor { ben.keeps().isEmpty() && anna.lending.visits.value.isEmpty() }
        assertTrue(ben.library.repository.allNotes().isEmpty())
    }

    @Test
    fun theOwnerSeesWhoIsThereAndSendsThemAway() {
        val id = anna.library.note(1, "Kinematics")
        anna.pairs(ben)
        show(anna) { Column { VisitorsButton(); TogetherSettings() } }
        compose.onNodeWithTag(VISITORS_BUTTON_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ACCESS_TAG + "Ben-READ").performClick()
        waitFor { ben.accessTo(anna) == NoteAccess.READ }
        ben.opens(anna, id)
        waitFor { compose.onAllNodesWithTag(VISITORS_BUTTON_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(VISITORS_BUTTON_TAG).performClick()
        waitFor { compose.onAllNodesWithText("Has open: Kinematics").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(VISITOR_STOP_TAG + "Ben").performClick()
        waitFor { anna.lending.visits.value.isEmpty() }
        assertEquals(NoteAccess.NOTHING, anna.known.single().access)
    }

    @Test
    fun theRuleOfANoteIsChosen() {
        val id = anna.library.note(1, "Kinematics")
        anna.pairs(ben)
        show(anna) { RuleDialog(anna.together, id) {} }
        compose.onNodeWithTag(RULE_TAG + "CHOSEN").performClick()
        compose.onNodeWithTag(RULE_TAG + "Ben").performClick()
        assertEquals(NoteRule(NoteRule.Who.CHOSEN, setOf(anna.known.single().id)), anna.book.ruleFor(id))
        compose.onNodeWithTag(RULE_TAG + "ALL").performClick()
        assertTrue(anna.book.content.value.rules.isEmpty())
    }
}
