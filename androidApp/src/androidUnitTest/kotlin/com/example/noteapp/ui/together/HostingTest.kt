package com.example.noteapp.ui.together

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LiveTrouble
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.di.AppTeardownScope
import com.example.noteapp.platform.qrCodeOf
import com.example.noteapp.together.DeviceHost
import com.example.noteapp.together.Hosting
import com.example.noteapp.together.Joining
import com.example.noteapp.together.TogetherService
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.theme.NoteAppTheme
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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

/** Two and three apps, each with a library of its own, over real connections to a server inside one of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostingTest {
    @get:Rule val compose = createComposeRule()

    private inner class Device(val name: String) {
        val library = LibraryFixture()
        @Volatile var addresses = listOf("127.0.0.1")
        val port = ServerSocket(0).use { it.localPort }
        val host = DeviceHost(library.koin.get<AppTeardownScope>().scope, port, lookEvery = 50) { addresses }
        val together = TogetherService(
            library.together.book, library.store, library.koin.get(), library.repository, JavaCrypto,
            KtorLiveConnector(HttpClient(OkHttp), JavaCrypto) { url -> host.passwordOf(url) ?: library.together.book.passwordOf(url) },
            FileSystem.SYSTEM, library.directory.toOkioPath() / "scratch", library.koin.get<AppTeardownScope>().scope, host,
        )
        fun invite(id: NoteId) = assertNotNull(together.book.inviteFor(id))
        fun status(id: NoteId) = together.live.value[id]?.status?.value
        fun others(id: NoteId) = status(id)?.peers?.map { it.name }.orEmpty()
        fun draw(id: NoteId) = runBlocking {
            library.koin.get<NoteSessions>().withNote(id) { note ->
                val points = StrokePoints(FloatArray(20) { 50f + it }, FloatArray(20) { 50f + it })
                note.document.addStroke(note.state.pages().first(), note.writeStrokeData(points), BrushSpec(), points.bounds()); Unit
            }
        }
        fun lines(id: NoteId) = if (!library.store.exists(id)) 0 else runBlocking { library.koin.get<NoteSessions>().withNote(id) { it.state.strokesOn(it.state.pages().first()).size } }
        fun hosts(id: NoteId) { together.opened(id); together.host(id, name); until("$name hosts") { together.hosting.value[id] == Hosting.ON && status(id)?.connected == true } }
        fun joins(invite: LiveInvite): Joining = together.join(invite.text(), name).also { together.opened(invite.noteId) }
        fun close() { runBlocking { host.stop() }; library.close() }
    }

    private val devices = ArrayList<Device>()
    private fun device(name: String) = Device(name).also { devices += it }
    private val anna = device("Anna")
    private val ben = device("Ben")

    @After fun close() = devices.forEach { it.close() }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) { check(System.currentTimeMillis() < end) { "never happened: $what" }; anna.library.idle(); Thread.sleep(10) }
    }

    @Test
    fun oneHostsAndTheOtherWritesAlongWithNothingButTheInvitation() {
        val id = anna.library.note(1, "Kinematics")
        anna.draw(id)
        anna.hosts(id)
        assertTrue(anna.together.keepsAwake.value)
        assertEquals("127.0.0.1:${anna.port}", anna.invite(id).server)
        // A password for a server at home is no hindrance.
        ben.together.book.keepPassword("192.168.1.20", "for another")
        ben.joins(anna.invite(id))
        until("Ben has it") { ben.lines(id) == 1 && anna.others(id) == listOf("Ben") }
        ben.draw(id); anna.draw(id)
        until("both have all") { anna.lines(id) == 3 && ben.lines(id) == 3 }
        // Looking at something else does not send the others away.
        anna.together.closed(id)
        until("Anna is not in it") { ben.others(id).isEmpty() }
        assertFalse(anna.together.keepsAwake.value)
        assertTrue(ben.status(id)?.connected == true)
    }

    @Test
    fun whoeverComesBeforeTheHostWaits() {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        val invite = anna.invite(id)
        anna.together.stopHosting(id)
        until("it is off") { !anna.host.state.value.isOn }
        assertNull(anna.status(id))
        // Kept for the very address, by whoever once hosted there: it is another every time.
        ben.together.book.keepPassword(invite.server, "of last week")
        ben.joins(invite)
        until("nobody is there") { ben.status(id)?.trouble == LiveTrouble.NOT_REACHED }
        ben.together.book.keepPassword(invite.server, "")
        anna.together.host(id, "Anna")
        until("Ben has it") { ben.library.store.exists(id) && anna.others(id) == listOf("Ben") }
        assertEquals(invite, anna.invite(id))
    }

    @Test
    fun whenTheHostIsGoneAnotherGoesOnWithTheSameNote() {
        val id = anna.library.note(1, "Kinematics")
        val eva = device("Eva")
        anna.hosts(id)
        ben.joins(anna.invite(id)); eva.joins(anna.invite(id))
        until("all are there") { listOf(ben, eva).all { it.library.store.exists(id) } && anna.others(id).size == 2 && ben.others(id).size == 2 }
        anna.together.stopHosting(id)
        until("they are alone") { ben.status(id)?.connected == false && eva.status(id)?.connected == false }
        anna.draw(id); ben.draw(id); eva.draw(id)
        ben.hosts(id)
        assertEquals(anna.invite(id).secret, ben.invite(id).secret)
        assertNotEquals(anna.invite(id).server, ben.invite(id).server)
        eva.joins(ben.invite(id)); assertEquals(Joining.Here(id), anna.joins(ben.invite(id)))
        until("everything is everywhere") { listOf(anna, ben, eva).all { it.lines(id) == 3 } }
        // Anna is a guest now, and starting the app anew does not make her wait for herself.
        assertFalse(anna.together.book.isHosted(id))
    }

    @Test
    fun anotherNetworkMakesAnotherInvitationOfTheSameNote() {
        val id = anna.library.note(1, "Kinematics")
        anna.addresses = emptyList()
        anna.together.opened(id)
        anna.together.host(id, "Anna")
        until("it says why") { anna.together.hosting.value[id] == Hosting.NO_NETWORK }
        assertNull(anna.status(id))
        anna.addresses = listOf("127.0.0.1")
        until("it goes on by itself") { anna.together.hosting.value[id] == Hosting.ON && anna.status(id)?.connected == true }
        val first = anna.invite(id)
        anna.addresses = listOf("127.0.0.2")
        until("the new address") { anna.invite(id).server == "127.0.0.2:${anna.port}" }
        assertEquals(first.secret, anna.invite(id).secret)
        ben.joins(anna.invite(id))
        until("Ben is there") { anna.others(id) == listOf("Ben") }
        // A second way that comes up does not take away the one that is in use.
        anna.addresses = listOf("127.0.0.1", "127.0.0.2")
        Thread.sleep(300)
        assertEquals("127.0.0.2:${anna.port}", anna.invite(id).server)
        anna.together.hostAt(id, "127.0.0.1:${anna.port}")
        assertEquals("127.0.0.1:${anna.port}", anna.invite(id).server)
    }

    @Test
    fun aStrangerCannotUseTheDeviceForMeetingsOfTheirOwn() {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        val own = ben.library.note(2, "Own")
        ben.together.opened(own)
        assertNotNull(ben.together.begin(own, anna.invite(id).server, "Ben", "guess"))
        until("refused") { ben.status(own)?.trouble == LiveTrouble.PASSWORD }
        // Without the secret there is nobody there.
        assertNotNull(ben.together.begin(own, anna.invite(id).server, "Ben", ""))
        until("nobody") { ben.status(own)?.trouble == LiveTrouble.NOBODY_THERE }
        assertTrue(anna.others(id).isEmpty())
    }

    @Test
    fun aPortThatIsTakenIsNoHindrance() = ServerSocket(anna.port).use {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        assertNotEquals("127.0.0.1:${anna.port}", anna.invite(id).server)
        ben.joins(anna.invite(id))
        until("Ben has it") { anna.others(id) == listOf("Ben") }
    }

    @Test
    fun startingTheAppAnewDoesNotHostByItself() {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        val again = TogetherService(
            anna.together.book, anna.library.store, anna.library.koin.get(), anna.library.repository, JavaCrypto,
            { _, _ -> error("not asked for") }, FileSystem.SYSTEM, anna.library.directory.toOkioPath() / "scratch2", anna.library.koin.get<AppTeardownScope>().scope, anna.host,
        )
        again.opened(id)
        assertTrue(again.live.value.isEmpty() && again.hosting.value.isEmpty() && again.isShared(id))
    }

    @Test
    fun hostingFromTheSheet() {
        val id = anna.library.note(1, "Kinematics")
        anna.addresses = listOf("127.0.0.1", "127.0.0.2")
        anna.together.opened(id)
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { TogetherSheet(anna.together, id) {} } }
        fun waitFor(condition: () -> Boolean) = compose.waitUntil(20_000) { anna.library.idle(); condition() }
        compose.onNodeWithTag(TOGETHER_NAME_TAG).performScrollTo().performTextReplacement("Anna")
        compose.onNodeWithTag(TOGETHER_HOST_TAG).performScrollTo().performClick()
        waitFor { anna.status(id)?.connected == true }
        compose.onNodeWithText("This device is hosting", substring = true).assertExists()
        compose.onNodeWithTag(TOGETHER_INVITE_TAG).assertExists()
        compose.onNodeWithTag(TOGETHER_CODE_TAG).performScrollTo().assertExists()
        compose.onNodeWithTag(TOGETHER_ADDRESS_TAG + "127.0.0.1:${anna.port}").performScrollTo().assertIsSelected()
        compose.onNodeWithTag(TOGETHER_HOST_STOP_TAG).performScrollTo().performClick()
        waitFor { !anna.host.state.value.isOn }
        compose.onNodeWithTag(TOGETHER_INVITE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(TOGETHER_HOST_TAG).performScrollTo().performClick()
        waitFor { anna.status(id)?.connected == true }
        compose.onNodeWithTag(TOGETHER_END_TAG).performScrollTo().performClick()
        waitFor { !anna.host.state.value.isOn }
        assertFalse(anna.together.isShared(id))
    }

    @Test
    fun theCodeOnTheScreenIsTheInvitation() {
        val invite = LiveInvite.new("192.168.100.200:54321", NoteId("note" + "0".repeat(22)), JavaCrypto)
        val image = ImageBitmap(280, 280)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(280f, 280f)) { drawCode(assertNotNull(qrCodeOf(invite.text()))) }
        val picture = image.asAndroidBitmap()
        val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
        val read = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(picture.width, picture.height, pixels))))
        assertEquals(invite.text(), read.text)
    }

    @Test
    fun anInvitationOpenedOutsideTheAppIsAskedAboutFirst() {
        val id = anna.library.note(1, "Kinematics")
        anna.hosts(id)
        ben.together.book.update { it.copy(name = "Ben") }
        var isDone = false
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { JoinDialog(ben.together, anna.invite(id).text()) { isDone = true } } }
        compose.waitForIdle()
        assertFalse(ben.together.isShared(id))
        compose.onNodeWithTag(TOGETHER_SCAN_TAG).assertExists()
        compose.onNodeWithTag(TOGETHER_JOIN_TAG).performClick()
        compose.waitUntil(20_000) { anna.library.idle(); isDone }
        assertTrue(ben.library.store.exists(id))
    }

    @Test
    fun theHotspotComesFirstAndMobileDataNotAtAll() {
        val all = listOf("rmnet_data1" to "10.4.5.6", "wlan0" to "192.168.1.7", "pdp9" to "10.9.9.9", "swlan0" to "192.168.43.1", "eth9" to "10.8.0.2")
        assertEquals(listOf("192.168.43.1", "192.168.1.7"), DeviceHost.inOrder(all, closed = setOf("eth9"), joined = setOf("wlan0", "eth9")))
    }
}
