package com.example.noteapp.sync

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkInfo
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.ui.library.LibraryFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** When sync runs, what it says about it, and what the library makes of that. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class SyncServiceTest {
    private val cloud = MapStorage()
    private val provider = FakeCloudProvider(cloud)
    private val devices = mutableListOf<LibraryFixture>()
    private val tablet by lazy { device(provider) }
    private val service: SyncService get() = tablet.koin.get()
    private val status get() = service.status.value

    private fun device(provider: FakeCloudProvider, on: Boolean = true): LibraryFixture {
        val device = LibraryFixture(clouds = listOf(provider)).also { devices += it }
        device.settings.load()
        if (on) device.settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE)) }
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

    private fun LibraryFixture.sync() {
        val service: SyncService = koin.get()
        val before = service.status.value.runs
        val job = assertNotNull(service.request(byPerson = true))
        until("a run") { job.isCompleted }
        assertTrue(service.status.value.runs > before)
        assertNull(service.status.value.trouble)
    }

    private fun LibraryFixture.lists(id: NoteId) = viewModel.state.value.notes.any { it.id == id }

    @Test
    fun aNoteTurnsUpOnTheOtherDeviceAndGoesWhenItIsDeletedThere() {
        val id = tablet.note(1, "Physics")
        val phone = device(FakeCloudProvider(cloud.alsoFor()))
        until("the phone's library") { !phone.viewModel.state.value.loading }
        assertFalse(phone.lists(id))
        assertEquals(NoteMark.WAITING, service.markOf(tablet.repository.note(id)!!))
        tablet.sync()
        assertNull(service.markOf(tablet.repository.note(id)!!))
        assertNotNull(status.lastGoodMillis)
        phone.sync()
        until("the note in the phone's list") { phone.lists(id) }

        until("the tablet's library") { tablet.lists(id) }
        phone.viewModel.trash(phone.repository.note(id)!!)
        until("the note in the trash") { phone.repository.note(id)?.isTrashed == true }
        phone.viewModel.deleteForever(phone.repository.note(id)!!)
        until("the note gone") { phone.repository.note(id) == null }
        phone.sync()
        tablet.sync()
        until("the note gone from the tablet") { tablet.repository.note(id) == null && !tablet.lists(id) }
        assertFalse(tablet.store.exists(id))
    }

    @Test
    fun askingDuringARunMeansOneMoreAfterIt() {
        val hold = CompletableDeferred<Unit>()
        cloud.onRun = { if (cloud.runs.get() == 1) hold.await() }
        val first = assertNotNull(service.request())
        until("the first run") { cloud.runs.get() == 1 }
        repeat(5) { service.request() }
        hold.complete(Unit)
        until("the runs") { first.isCompleted }
        assertEquals(2, cloud.runs.get())
        assertFalse(cloud.overlapped)
        assertFalse(status.running)
        tablet.sync()
        assertEquals(3, cloud.runs.get(), "it can be asked again afterwards")
    }

    /** Asks as a button does, and waits for the answer. */
    private fun ask(only: NoteId? = null): SyncStatus {
        val answer = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async { service.now(only) }
        until("an answer") { answer.isCompleted }
        return assertNotNull(kotlinx.coroutines.runBlocking { answer.await() })
    }

    private fun marked(id: NoteId) = service.markOf(tablet.repository.note(id)!!)

    @Test
    fun oneNoteIsSyncedByItself() {
        val (one, two) = tablet.note(1, "Physics") to tablet.note(2, "Maths")
        val answer = ask(one)
        assertEquals("This note is up to date", answer.wordsForNote())
        assertNull(marked(one))
        assertEquals(NoteMark.WAITING, marked(two))
        assertTrue(cloud.paths.none { two.value in it })
        assertNull(status.lastGoodMillis, "not everything is in step")
        assertEquals("Up to date", ask().words())
        assertNull(marked(two))
    }

    @Test
    fun whoeverAsksForANoteDuringAWholeRunIsAnsweredAfterItsOwn() {
        val id = tablet.note(1, "Physics")
        val hold = CompletableDeferred<Unit>()
        cloud.onRun = { if (cloud.runs.get() == 1) hold.await() }
        service.request()
        until("the first run") { cloud.runs.get() == 1 }
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
        val answers = List(3) { scope.async { service.now(id) } }
        Thread.sleep(50)
        assertTrue(answers.none { it.isCompleted })
        hold.complete(Unit)
        until("the answers") { answers.all { it.isCompleted } }
        assertEquals(2, cloud.runs.get(), "asked three times, run once")
        assertFalse(cloud.overlapped)
    }

    /** What is wrong with another note is neither this one's answer nor forgotten. */
    @Test
    fun oneNotesRunLeavesTheOthersTroubleAlone() {
        val (good, bad) = tablet.note(1, "Physics") to tablet.note(2, "Maths")
        cloud.onWrite = { if (bad.value in it) throw SyncProblem.Refused("no") }
        assertEquals<SyncTrouble?>(SyncTrouble.SomeNotes(1), ask().trouble)
        assertEquals(setOf(bad), status.troubledNotes)
        assertNull(ask(good).trouble)
        assertEquals<SyncTrouble?>(SyncTrouble.SomeNotes(1), status.trouble)
        assertEquals(NoteMark.TROUBLE, marked(bad))
        assertEquals<SyncTrouble?>(SyncTrouble.SomeNotes(1), ask(bad).trouble)

        tablet.settings.update { it.copy(sync = it.sync.copy(network = SyncNetwork.WIFI_ONLY)) }
        connect(wifi = false)
        assertEquals("Waiting for Wi-Fi", ask(good).wordsForNote())
        connect(wifi = true)
        cloud.onWrite = {}
        assertNull(ask(bad).trouble)
        assertNull(status.trouble)
        assertNull(marked(bad))
    }

    @Test
    fun stoppingAnswersWhoeverWasWaiting() {
        val id = tablet.note(1, "Physics")
        val hold = CompletableDeferred<Unit>()
        cloud.onRun = { hold.await() }
        service.request()
        until("the first run") { cloud.runs.get() == 1 }
        val answer = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async { service.now(id) }
        Thread.sleep(50)
        kotlinx.coroutines.runBlocking { service.signOut() }
        until("the answer") { answer.isCompleted }
        assertNull(kotlinx.coroutines.runBlocking { service.now(id) }, "off is no answer at all")
        assertEquals(1, cloud.runs.get())
    }

    @Test
    fun nothingIsSentOverMobileDataWhenItIsWiFiOnly() {
        connect(wifi = false)
        tablet.settings.update { it.copy(sync = it.sync.copy(network = SyncNetwork.WIFI_ONLY)) }
        val job = assertNotNull(service.request())
        until("the run") { job.isCompleted }
        assertEquals(0, cloud.runs.get())
        assertEquals(SyncWaiting.WIFI, status.waiting)
        connect(wifi = true)
        service.connectionChanged()
        until("Wi-Fi to be used") { cloud.runs.get() == 1 && !status.running }
        assertNull(status.waiting)
    }

    @Test
    fun aServiceThatWantsAPauseGetsItUnlessThePersonAsks() {
        cloud.onRun = { if (cloud.runs.get() == 1) throw SyncProblem.TryLater(600) }
        service.request()
        until("the pause") { status.waiting == SyncWaiting.SERVICE && !status.running }
        assertNull(status.trouble)
        val again = assertNotNull(service.request())
        until("nothing") { again.isCompleted }
        assertEquals(1, cloud.runs.get())
        tablet.sync()
        assertEquals(2, cloud.runs.get())
    }

    @Test
    fun whatGoesWrongIsSaidAndGoesAwayWhenItIsRight() {
        for ((problem, trouble) in listOf(
            SyncProblem.SignInNeeded() to SyncTrouble.SignIn,
            SyncProblem.StorageFull() to SyncTrouble.StorageFull,
            AppNotRegistered() to SyncTrouble.NotRegistered,
            SyncProblem.Refused("no") to SyncTrouble.Said("no"),
        )) {
            cloud.onRun = { throw problem }
            val job = assertNotNull(service.request(byPerson = true))
            until("the failure") { job.isCompleted }
            assertEquals<SyncTrouble?>(trouble, status.trouble)
            assertFalse(status.running)
        }
        cloud.onRun = {}
        tablet.sync()
    }

    @Test
    fun signedOutItAsksForSigningInAndDoesNotTouchTheCloud() {
        provider.user.value = null
        val job = assertNotNull(service.request())
        until("the run") { job.isCompleted }
        assertEquals<SyncTrouble?>(SyncTrouble.SignIn, status.trouble)
        assertEquals(0, cloud.runs.get())
    }

    /** On a computer the browser can be closed, and then no answer ever comes. */
    @Test
    fun signingInCanBeGivenUp() {
        val fresh = FakeCloudProvider(cloud, signedInAs = null)
        val service: SyncService = device(fresh, on = false).koin.get()
        fresh.next = { kotlinx.coroutines.awaitCancellation() }
        service.signIn(CloudService.GOOGLE_DRIVE) {}
        until("asked") { service.status.value.signingIn }
        service.cancelSignIn()
        until("given up") { !service.status.value.signingIn }
        assertNull(service.status.value.signInTrouble)
        fresh.next = { SignInStep.Cancelled }
        kotlinx.coroutines.runBlocking { service.signIn(CloudService.GOOGLE_DRIVE) {}.join() }
        assertFalse(service.status.value.isOn)
    }

    @Test
    fun signingInTurnsItOnAndStoppingLeavesTheNotes() {
        val fresh = FakeCloudProvider(cloud, signedInAs = null)
        val phone = device(fresh, on = false)
        val service: SyncService = phone.koin.get()
        val id = phone.note(1, "Physics")
        assertNull(service.request(), "off until somebody signs in")
        assertNull(service.markOf(phone.repository.note(id)!!))

        // Google's sheet is shown, first dismissed, then answered.
        val sheet = SignInStep.Ask(SignInQuestion(intent = Intent("sheet")))
        fresh.next = { sheet }
        var asked: SignInStep.Ask? = null
        service.signIn(CloudService.GOOGLE_DRIVE) { asked = it }
        until("the sheet") { asked == sheet }
        val yes = fresh.answer
        fresh.answer = { false }
        val dismissed = service.finishSignIn(CloudService.GOOGLE_DRIVE, null)
        until("the dismissal") { dismissed.isCompleted }
        assertFalse(service.status.value.isOn)
        assertNull(service.status.value.signInTrouble)
        fresh.answer = { throw SyncProblem.Offline() }
        val failed = service.finishSignIn(CloudService.GOOGLE_DRIVE, Intent())
        until("the failure") { failed.isCompleted }
        assertEquals<SyncTrouble?>(SyncTrouble.Offline, service.status.value.signInTrouble)
        fresh.answer = yes
        service.finishSignIn(CloudService.GOOGLE_DRIVE, Intent())
        until("a run") { service.status.value.lastGoodMillis != null && !service.status.value.running }
        assertEquals("me@example.com", service.status.value.user?.label)
        assertNull(service.status.value.signInTrouble)
        assertNull(service.markOf(phone.repository.note(id)!!))

        val runs = cloud.runs.get()
        kotlinx.coroutines.runBlocking { service.signOut() }
        assertFalse(service.status.value.isOn)
        assertNull(fresh.user.value)
        assertNull(service.request())
        assertTrue(phone.store.exists(id))
        assertEquals(runs, cloud.runs.get())
    }

    /** Somebody else's cloud has none of what the first one had. */
    @Test
    fun anotherAccountGetsEverything() {
        val id = tablet.note(1, "Physics")
        tablet.sync()
        assertTrue(cloud.paths.any { id.value in it })
        kotlinx.coroutines.runBlocking { service.signOut() }
        // The same install, signed in elsewhere: only the memory says what was sent.
        val other = MapStorage().apply { trustsCursors = true }
        provider.cloud = other
        provider.next = { provider.user.value = com.example.noteapp.core.sync.cloud.CloudUser("you", "you"); SignInStep.Done }
        service.signIn(CloudService.GOOGLE_DRIVE) {}
        until("a run") { other.runs.get() > 0 && !status.running && status.lastGoodMillis != null }
        assertEquals("you", status.user?.id)
        assertTrue(other.paths.any { id.value in it }, "the note went to the new account")
        assertNull(service.markOf(tablet.repository.note(id)!!))
    }

    /** What goes wrong before the engine has even started must not end the app. */
    @Test
    fun aFailureAroundTheRunIsSaidToo() {
        tablet.note(1, "Physics")
        provider.broken = java.io.IOException("no room")
        val job = assertNotNull(service.request(byPerson = true))
        until("the run") { job.isCompleted }
        assertNotNull(status.trouble)
        assertFalse(status.running)
        provider.broken = null
        tablet.sync()
    }
}
