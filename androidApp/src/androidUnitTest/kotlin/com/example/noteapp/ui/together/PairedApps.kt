package com.example.noteapp.ui.together

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.Beacon
import com.example.noteapp.core.live.PairLink
import com.example.noteapp.together.DeviceFinder
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.Pairing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.di.AppTeardownScope
import com.example.noteapp.together.DeviceHost
import com.example.noteapp.together.Hosting
import com.example.noteapp.together.TogetherService
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.theme.NoteAppTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Rule
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.together.BorrowingService
import com.example.noteapp.together.LendingService

/** Apps with a library of their own each, which find each other and talk over real connections. */
abstract class PairedApps {
    // What comes from other threads is taken in on the main one, as in the app.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @get:Rule val compose = createComposeRule(kotlinx.coroutines.test.StandardTestDispatcher())

    /** A network on which everybody sees what the others announce. */
    protected val network = MutableStateFlow<Map<String, DeviceFinder.Found>>(emptyMap())
    protected var hasFinders = true

    protected inner class Finder(val device: String) : DeviceFinder {
        override val found = MutableStateFlow<List<DeviceFinder.Found>>(emptyList())
        private var job: Job? = null
        val scope = CoroutineScope(Dispatchers.Default)
        override fun look(on: Boolean) { job?.cancel(); job = if (on) scope.launch { network.collect { found.value = it.values.toList() } } else null }
        override fun announce(port: Int?, beacon: Beacon?) = network.update { if (beacon == null) it - device else it + (device to DeviceFinder.Found("127.0.0.1:$port", beacon)) }
    }

    protected inner class Device(val name: String, val canHost: Boolean = true) {
        val library = LibraryFixture()
        @Volatile var addresses = listOf("127.0.0.1")
        val scope = library.koin.get<AppTeardownScope>().scope
        val finder = if (hasFinders) Finder(name) else null
        val host = DeviceHost(scope, ServerSocket(0).use { it.localPort }, lookEvery = 50) { addresses }
        val book = library.together.book.apply { update { it.copy(name = this@Device.name) } }
        val connector = KtorLiveConnector(HttpClient(OkHttp), JavaCrypto) { url -> host.passwordOf(url) ?: book.passwordOf(url) }
        val together = TogetherService(
            book, library.store, library.koin.get(), library.repository, JavaCrypto, connector, FileSystem.SYSTEM, library.directory.toOkioPath() / "scratch", scope, host.takeIf { canHost },
        )
        val befores = java.util.concurrent.CopyOnWriteArrayList<NoteId>()
        val afters = java.util.concurrent.CopyOnWriteArrayList<NoteId>()
        val lending = LendingService(
            book, library.store, library.koin.get(), library.repository, JavaCrypto, connector, FileSystem.SYSTEM, library.directory.toOkioPath() / "scratch", scope,
            before = { befores += it }, after = { afters += it },
        )
        val borrowedRoot = library.directory.toOkioPath() / "borrowed"
        var borrowing = borrowingService()
        fun borrowingService() = BorrowingService(book, library.koin.get<CoreConfig>(), connector, borrowedRoot, library.directory.toOkioPath() / "scratch", scope, askEvery = 200)
        var devices = service()
        fun service(codeLasts: Long = 60_000) = DeviceService(book, JavaCrypto, connector, scope, together, host.takeIf { canHost }, finder, visitEvery = 200, codeLasts = codeLasts).also { it.others = listOf(lending, borrowing); it.shown(true) }
        val known get() = book.content.value.devices
        fun knows(other: Device) = known.firstOrNull { it.name == other.name }
        fun isNear(other: Device) = knows(other)?.id in devices.near.value
        fun hosts(id: NoteId) { together.opened(id); together.host(id, name); until("$name hosts") { together.hosting.value[id] == Hosting.ON } }
        fun others(id: NoteId) = together.live.value[id]?.status?.value?.peers?.map { it.name }.orEmpty()
        fun close() { finder?.scope?.cancel(); runBlocking { host.stop() }; library.close() }
    }

    protected val all = ArrayList<Device>()
    protected fun device(name: String, canHost: Boolean = true) = Device(name, canHost).also { all += it }
    protected val anna by lazy { device("Anna") }
    protected val ben by lazy { device("Ben") }

    @After fun close() = all.forEach { it.close() }

    protected fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) { check(System.currentTimeMillis() < end) { "never happened: $what" }; all[0].library.idle(); Thread.sleep(10) }
    }

    /** By the code that [this] shows. */
    protected fun Device.pairs(other: Device) {
        devices.openDoor()
        until("a code to scan") { devices.door.value != null }
        val answer = runBlocking { other.devices.pair(assertNotNull(PairLink.parse(assertNotNull(devices.codeText(null))))) }
        assertEquals(name, (answer as Pairing.With).device.name)
        until("both know") { knows(other) != null && other.knows(this) != null }
        devices.closeDoor()
        until("it is off") { !other.canHost || !host.state.value.isOn }
    }

    protected fun show(device: Device, content: @Composable () -> Unit) = compose.setContent {
        NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { CompositionLocalProvider(LocalTogether provides device.together, LocalDevices provides device.devices, LocalLending provides device.lending, LocalBorrowing provides device.borrowing, content = content) }
    }
    protected fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { all[0].library.idle(); condition() }
}
