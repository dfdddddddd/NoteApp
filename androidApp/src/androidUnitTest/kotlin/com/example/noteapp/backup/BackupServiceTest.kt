package com.example.noteapp.backup

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.sync.FakeCloudProvider
import com.example.noteapp.sync.MapStorage
import com.example.noteapp.sync.SyncService
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.SyncWaiting
import com.example.noteapp.ui.library.LibraryFixture
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo

/** The second place beside the one that is synced with, and that neither spoils the other. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class BackupServiceTest {
    private val first = MapStorage()
    private val second = MapStorage()
    private val syncCloud = FakeCloudProvider(first)
    private val backupCloud = FakeCloudProvider(second, signedInAs = "second")
    private val devices = mutableListOf<LibraryFixture>()
    private val tablet by lazy { device(syncCloud, backupCloud) }
    private val backup: BackupService get() = tablet.koin.get()
    private val sync: SyncService get() = tablet.koin.get()
    private val status get() = backup.status.value

    private fun device(sync: FakeCloudProvider, backup: FakeCloudProvider): LibraryFixture {
        val device = LibraryFixture(clouds = listOf(sync), backups = listOf(backup)).also { devices += it }
        device.settings.load()
        device.settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE, backup = CloudService.GOOGLE_DRIVE)) }
        return device
    }

    @Before
    fun setUp() = connect(wifi = true)

    @After
    fun tearDown() = devices.forEach { it.close() }

    private fun connect(wifi: Boolean) {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val type = if (wifi) ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE
        shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, NetworkInfo.State.CONNECTED))
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out waiting for: $what; $status" }
            devices.forEach { it.idle() }
            Thread.sleep(5)
        }
    }

    private fun finish(job: Job?) = assertNotNull(job).let { until("a run") { it.isCompleted } }
    private fun backUp() = finish(backup.request(all = true, byPerson = true))
    private fun sync() = finish(sync.request(byPerson = true))
    private fun <T> waitFor(block: suspend () -> T): T {
        val answer = CoroutineScope(Dispatchers.IO).async { block() }
        until("an answer") { answer.isCompleted }
        return runBlocking { answer.await() }
    }

    @Test
    fun aFaultOfTheBackupLeavesSyncAloneAndTheOtherWayRound() {
        tablet.note(1, "Physics")
        second.onWrite = { throw SyncProblem.StorageFull() }
        backUp()
        sync()
        assertEquals(SyncTrouble.StorageFull to null, status.trouble to status.lastGoodMillis)
        assertNull(sync.status.value.trouble)
        assertNotNull(sync.status.value.lastGoodMillis)
        assertTrue(first.paths.isNotEmpty() && second.paths.isEmpty())

        second.onWrite = {}
        first.onRun = { throw SyncProblem.StorageFull() }
        sync()
        backUp()
        assertNotNull(sync.status.value.trouble)
        assertNull(status.trouble)
        assertNotNull(status.lastGoodMillis)
        assertTrue(second.paths.isNotEmpty() && second.paths.all { it.startsWith("b/") })
    }

    @Test
    fun aNoteThatIsDeletedEverywhereComesBackFromTheBackup() {
        val id = tablet.note(1, "Physics", tablet.folder("School"))
        sync()
        backUp()
        until("the library") { tablet.viewModel.state.value.notes.any { it.id == id } }
        tablet.viewModel.trash(tablet.repository.note(id)!!)
        until("the trash") { tablet.repository.note(id)?.isTrashed == true }
        tablet.viewModel.deleteForever(tablet.repository.note(id)!!)
        until("the note gone") { tablet.repository.note(id) == null }
        sync()
        backUp()

        val kept = waitFor { backup.notes() }.single()
        assertEquals(Triple(id, false, "Physics"), Triple(kept.id, kept.isHere, kept.entry?.title))
        assertEquals(id, waitFor { backup.bringBack(kept, kept.copies.first()) { "$it (backup)" } }.id)
        until("the note in the list") { tablet.viewModel.state.value.notes.any { it.id == id } }
        assertEquals("School", tablet.repository.folder(assertNotNull(tablet.repository.note(id)?.folderId))?.name)
        sync()
        assertNotNull(tablet.repository.note(id), "sync does not take it away again")
    }

    @Test
    fun thePlaceThatIsSyncedWithIsNoBackup() {
        tablet.settings.update { it.copy(sync = it.sync.copy(backup = CloudService.NONE)) }
        backupCloud.user.value = null
        finish(backup.signIn(CloudService.GOOGLE_DRIVE) {})
        assertEquals(SyncTrouble.SamePlace to false, status.signInTrouble to status.isOn)
        assertNull(backupCloud.user.value)
        assertEquals("me", syncCloud.user.value?.id, "sync is still signed in")

        // And when it is sync that moves there later.
        backupCloud.next = { backupCloud.user.value = com.example.noteapp.core.sync.cloud.CloudUser("second", "second@example.com"); com.example.noteapp.sync.SignInStep.Done }
        finish(backup.signIn(CloudService.GOOGLE_DRIVE) {})
        assertTrue(status.isOn)
        syncCloud.user.value = backupCloud.user.value
        sync()
        val before = second.paths
        backUp()
        assertEquals(SyncTrouble.SamePlace, status.trouble)
        assertEquals(before, second.paths)
    }

    @Test
    fun itWorksWithoutSyncAndStopsWhenTold() {
        tablet.settings.update { it.copy(sync = it.sync.copy(service = CloudService.NONE)) }
        tablet.note(1, "Physics")
        backUp()
        val there = second.paths
        assertTrue(there.isNotEmpty())
        assertTrue(first.paths.isEmpty())
        waitFor { backup.stop() }
        assertFalse(status.isOn)
        assertNull(backup.request())
        assertEquals(there, second.paths, "what is there stays there")
        assertNull(backupCloud.user.value)
    }

    @Test
    fun itWaitsForWiFiAsSyncDoes() {
        tablet.note(1, "Physics")
        tablet.settings.update { it.copy(sync = it.sync.copy(network = SyncNetwork.WIFI_ONLY)) }
        connect(wifi = false)
        backUp()
        assertEquals(SyncWaiting.WIFI to null, status.waiting to status.lastGoodMillis)
        assertTrue(second.paths.isEmpty())
        connect(wifi = true)
        backup.connectionChanged()
        until("the copy") { status.lastGoodMillis != null }
    }

    @Test
    fun withoutASignInItSaysSo() {
        backupCloud.user.value = null
        tablet.note(1, "Physics")
        backUp()
        assertEquals(SyncTrouble.SignIn, status.trouble)
        sync()
        assertNull(sync.status.value.trouble)
    }
}
