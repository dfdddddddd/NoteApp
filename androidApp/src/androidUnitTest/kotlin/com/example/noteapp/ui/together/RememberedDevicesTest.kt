package com.example.noteapp.ui.together

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.live.PairLink
import com.example.noteapp.core.live.ShortCode
import com.example.noteapp.together.Invited
import com.example.noteapp.together.Pairing
import com.example.noteapp.together.ShownCode
import kotlin.test.assertIs
import kotlinx.coroutines.flow.update
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.together.Joining
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Apps that were paired, each with a library of its own, over real connections. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RememberedDevicesTest : PairedApps() {
    @Test
    fun pairedOnceAndInvitedByName() {
        anna.pairs(ben)
        assertEquals(anna.known.single().secret, ben.known.single().secret)
        assertTrue(ben.library.store.listNoteIds().isEmpty())
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        until("Ben is near") { anna.isNear(ben) && ben.isNear(anna) }
        // Being near gives nothing away.
        assertNull(ben.devices.invitation.value)
        anna.devices.invite(anna.known.single().id, id)
        until("Ben is asked") { ben.devices.invitation.value != null }
        assertEquals("Kinematics", ben.devices.invitation.value?.title)
        assertFalse(ben.library.store.exists(id) || ben.together.isShared(id))
        assertIs<Joining.Waiting>(ben.devices.answer(true))
        until("they write together") { ben.library.store.exists(id) && anna.others(id) == listOf("Ben") }
        until("Anna is told") { anna.devices.invited.value.values.toList() == listOf(Invited.COMING) }
    }

    @Test
    fun aNoIsANo() {
        anna.pairs(ben)
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        anna.devices.invite(anna.known.single().id, id)
        until("Ben is asked") { ben.devices.invitation.value != null }
        assertNull(ben.devices.answer(false))
        until("Anna is told") { anna.devices.invited.value.values.toList() == listOf(Invited.DECLINED) }
        assertNull(ben.devices.invitation.value)
        assertFalse(ben.together.isShared(id))
        assertTrue(anna.others(id).isEmpty())
    }

    @Test
    fun whoeverIsNotThereYetIsAskedWhenTheyCome() {
        anna.pairs(ben)
        ben.devices.shown(false)
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        anna.devices.invite(anna.known.single().id, id)
        Thread.sleep(500)
        assertNull(ben.devices.invitation.value)
        assertEquals(listOf(Invited.NOT_HERE), anna.devices.invited.value.values.toList())
        ben.devices.shown(true)
        until("Ben is asked") { ben.devices.invitation.value != null }
        // Gone before saying anything, and asked again on coming back.
        ben.devices.shown(false)
        until("Ben is gone") { !anna.isNear(ben) && anna.devices.invited.value.values.toList() == listOf(Invited.NOT_HERE) }
    }

    @Test
    fun withoutAnAnnouncementTheLastAddressIsTried() {
        hasFinders = false
        anna.pairs(ben)
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        until("Ben is near") { anna.isNear(ben) }
        anna.together.stopHosting(id)
        until("not any more") { !ben.isNear(anna) }
        // Anna knows where Ben is as well, who has never hosted.
        val own = ben.library.note(2, "Own")
        ben.hosts(own)
        until("Anna is near") { ben.isNear(anna) }
    }

    @Test
    fun aForgottenDeviceIsGoneOnBothSidesAndDoesNotComeBack() {
        anna.pairs(ben)
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        until("Ben is near") { anna.isNear(ben) && ben.isNear(anna) }
        val kept = ben.known.single()
        anna.devices.forget(anna.known.single().id)
        until("both have forgotten") { anna.known.isEmpty() && ben.known.isEmpty() }
        // An app that keeps the other all the same is not let in.
        ben.book.update { it.copy(devices = listOf(kept)) }
        Thread.sleep(700)
        assertFalse(ben.isNear(anna) || anna.devices.near.value.isNotEmpty())
    }

    @Test
    fun oneCodeBringsTheNoteAndIsRemembered() {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        assertEquals(anna.book.inviteFor(id)?.text(), anna.devices.codeText(id))
        anna.devices.openDoor()
        until("a code") { anna.devices.door.value != null }
        val both = assertNotNull(anna.devices.codeText(id))
        assertEquals(anna.book.inviteFor(id), LiveInvite.parse(both))
        assertNotNull(PairLink.parse(both))
        anna.book.update { it.copy(remembersOthers = false) }
        assertNull(PairLink.parse(assertNotNull(anna.devices.codeText(id))))
    }

    @Test
    fun lettersStandForTheInvitationOnce() {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        anna.devices.openDoor()
        anna.devices.showCode(id)
        until("letters") { anna.devices.code.value?.state == ShownCode.State.ON }
        val short = assertNotNull(ShortCode.read(anna.devices.code.value!!.text.lowercase()))
        val text = runBlocking { ben.devices.redeem(short) }.getOrThrow()
        assertEquals(anna.devices.codeText(id), text)
        until("used up") { anna.devices.code.value?.state == ShownCode.State.USED }
        assertTrue(runBlocking { ben.devices.redeem(short) }.isFailure)
    }

    @Test
    fun lettersPairTooAndRunOut() {
        anna.devices.openDoor()
        anna.devices.showCode(null)
        until("letters") { anna.devices.code.value?.state == ShownCode.State.ON }
        val short = assertNotNull(ShortCode.read(anna.devices.code.value!!.text))
        val link = assertNotNull(PairLink.parse(runBlocking { ben.devices.redeem(short) }.getOrThrow()))
        assertIs<Pairing.With>(runBlocking { ben.devices.pair(link) })
        anna.devices.closeDoor()
        // Both would say whether the one host is needed, and the last word of the first came after the second's.
        until("the first is done") { !anna.host.state.value.isOn }
        val quick = anna.service(codeLasts = 300)
        quick.openDoor()
        quick.showCode(null)
        until("over") { quick.code.value?.state == ShownCode.State.OVER }
    }

    @Test
    fun aSecondAppDoesNotGetIntoTheTalkOfTwo() {
        anna.pairs(ben)
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        until("Ben is near") { anna.isNear(ben) }
        val eva = device("Eva")
        // She has the secret from somewhere, and is not who she would have to be.
        eva.book.update { it.copy(devices = ben.known) }
        Thread.sleep(500)
        anna.devices.invite(anna.known.single().id, id)
        until("Ben is asked") { ben.devices.invitation.value != null }
        assertNull(eva.devices.invitation.value)
    }

    @Test
    fun onePressOnTheNameHostsAndInvites() {
        anna.pairs(ben)
        val id = anna.library.note(1, "Kinematics")
        anna.together.opened(id)
        show(anna) { TogetherSheet(anna.together, id) {} }
        compose.onNodeWithTag(DEVICE_INVITE_TAG + "Ben").performScrollTo().performClick()
        waitFor { ben.devices.invitation.value != null }
        compose.onNodeWithText("Invited").assertExists()
        ben.devices.answer(true)
        waitFor { anna.others(id) == listOf("Ben") }
        waitFor { compose.onAllNodesWithText("Joined").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun typedLettersBringTheNoteAndTheDeviceIsRemembered() {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        anna.devices.openDoor()
        anna.devices.showCode(id)
        until("letters") { anna.devices.code.value?.state == ShownCode.State.ON }
        var isDone = false
        show(ben) { JoinDialog(ben.together) { isDone = true } }
        compose.onNodeWithTag(TOGETHER_JOIN_FIELD_TAG).performTextReplacement(anna.devices.code.value!!.text)
        compose.onNodeWithTag(TOGETHER_JOIN_TAG).performClick()
        waitFor { isDone && ben.library.store.exists(id) }
        waitFor { anna.knows(ben) != null && ben.knows(anna) != null }
    }

    @Test
    fun aDeviceIsAddedAndForgottenInTheSettings() {
        show(anna) { Column(Modifier.verticalScroll(rememberScrollState())) { TogetherSettings() } }
        compose.onNodeWithTag(DEVICE_ADD_TAG).performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTag(TOGETHER_CODE_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(DEVICE_SHOW_LETTERS_TAG).performScrollTo().performClick()
        waitFor { anna.devices.code.value?.state == ShownCode.State.ON }
        runBlocking { assertIs<Pairing.With>(ben.devices.pair(PairLink.parse(anna.devices.codeText(null)!!)!!)) }
        waitFor { compose.onAllNodesWithTag(DEVICE_PAIRED_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Done").performClick()
        waitFor { anna.devices.door.value == null && anna.devices.code.value == null }
        compose.onNodeWithTag(DEVICE_FORGET_TAG + "Ben").performScrollTo().performClick()
        compose.onNodeWithText("Forget Ben?").assertExists()
        compose.onAllNodesWithText("Forget").onLast().performClick()
        waitFor { anna.known.isEmpty() }
    }

    @Test
    fun anInvitationFromADeviceAsksFirst() {
        anna.pairs(ben)
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        show(ben) { InvitedByDevice() }
        anna.devices.invite(anna.known.single().id, id)
        waitFor { compose.onAllNodesWithText("Anna invites you to write together").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Kinematics").assertExists()
        assertFalse(ben.together.isShared(id))
        compose.onNodeWithTag(DEVICE_COME_TAG).performClick()
        waitFor { ben.library.store.exists(id) }
        waitFor { compose.onAllNodesWithText("Anna invites you to write together").fetchSemanticsNodes().isEmpty() }
    }
}
