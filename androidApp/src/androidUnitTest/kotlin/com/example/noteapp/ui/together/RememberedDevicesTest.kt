package com.example.noteapp.ui.together

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.Beacon
import com.example.noteapp.core.live.PairLink
import com.example.noteapp.core.live.ShortCode
import com.example.noteapp.together.DeviceFinder
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.Invited
import com.example.noteapp.together.Pairing
import com.example.noteapp.together.ShownCode
import kotlin.test.assertIs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.di.AppTeardownScope
import com.example.noteapp.together.DeviceHost
import com.example.noteapp.together.Hosting
import com.example.noteapp.together.Joining
import com.example.noteapp.together.TogetherService
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.theme.NoteAppTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Apps that were paired, each with a library of its own, over real connections. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RememberedDevicesTest {
    // What comes from other threads is taken in on the main one, as in the app.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @get:Rule val compose = createComposeRule(kotlinx.coroutines.test.StandardTestDispatcher())

    /** A network on which everybody sees what the others announce. */
    private val network = MutableStateFlow<Map<String, DeviceFinder.Found>>(emptyMap())
    private var hasFinders = true

    private inner class Finder(val device: String) : DeviceFinder {
        override val found = MutableStateFlow<List<DeviceFinder.Found>>(emptyList())
        private var job: Job? = null
        val scope = CoroutineScope(Dispatchers.Default)
        override fun look(on: Boolean) { job?.cancel(); job = if (on) scope.launch { network.collect { found.value = it.values.toList() } } else null }
        override fun announce(port: Int?, beacon: Beacon?) = network.update { if (beacon == null) it - device else it + (device to DeviceFinder.Found("127.0.0.1:$port", beacon)) }
    }

    private inner class Device(val name: String) {
        val library = LibraryFixture()
        @Volatile var addresses = listOf("127.0.0.1")
        val scope = library.koin.get<AppTeardownScope>().scope
        val finder = if (hasFinders) Finder(name) else null
        val host = DeviceHost(scope, ServerSocket(0).use { it.localPort }, lookEvery = 50) { addresses }
        val book = library.together.book.apply { update { it.copy(name = this@Device.name) } }
        val connector = KtorLiveConnector(HttpClient(OkHttp), JavaCrypto) { url -> host.passwordOf(url) ?: book.passwordOf(url) }
        val together = TogetherService(
            book, library.store, library.koin.get(), library.repository, JavaCrypto, connector, FileSystem.SYSTEM, library.directory.toOkioPath() / "scratch", scope, host,
        )
        var devices = service()
        fun service(codeLasts: Long = 60_000) = DeviceService(book, JavaCrypto, connector, scope, together, host, finder, visitEvery = 200, codeLasts = codeLasts).also { it.shown(true) }
        val known get() = book.content.value.devices
        fun knows(other: Device) = known.firstOrNull { it.name == other.name }
        fun isNear(other: Device) = knows(other)?.id in devices.near.value
        fun hosts(id: NoteId) { together.opened(id); together.host(id, name); until("$name hosts") { together.hosting.value[id] == Hosting.ON } }
        fun others(id: NoteId) = together.live.value[id]?.status?.value?.peers?.map { it.name }.orEmpty()
        fun close() { finder?.scope?.cancel(); runBlocking { host.stop() }; library.close() }
    }

    private val all = ArrayList<Device>()
    private fun device(name: String) = Device(name).also { all += it }
    private val anna by lazy { device("Anna") }
    private val ben by lazy { device("Ben") }

    @After fun close() = all.forEach { it.close() }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) { check(System.currentTimeMillis() < end) { "never happened: $what" }; all[0].library.idle(); Thread.sleep(10) }
    }

    /** By the code that [this] shows. */
    private fun Device.pairs(other: Device) {
        devices.openDoor()
        until("a code to scan") { devices.door.value != null }
        val answer = runBlocking { other.devices.pair(assertNotNull(PairLink.parse(assertNotNull(devices.codeText(null))))) }
        assertEquals(name, (answer as Pairing.With).device.name)
        until("both know") { knows(other) != null && other.knows(this) != null }
        devices.closeDoor()
        until("it is off") { !host.state.value.isOn }
    }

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

    private fun show(device: Device, content: @Composable () -> Unit) = compose.setContent {
        NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { CompositionLocalProvider(LocalTogether provides device.together, LocalDevices provides device.devices, content = content) }
    }
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { all[0].library.idle(); condition() }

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
