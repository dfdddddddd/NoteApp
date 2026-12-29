package com.example.noteapp.lock

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.insertText
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.text.TextPosition
import com.example.noteapp.core.format.NoteMirror
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.lock.LockState
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.previews.NotePreviews
import com.example.noteapp.previews.PreviewSpec
import com.example.noteapp.search.LibrarySearch
import com.example.noteapp.sync.FakeCloudProvider
import com.example.noteapp.sync.MapStorage
import com.example.noteapp.sync.SyncService
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.note.NoteEditorViewModel.Barrier
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the app does with locked notes when it is left, and what else in it knows of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteLockingTest {
    private val cloud = MapStorage()
    private val library = LibraryFixture(clouds = listOf(FakeCloudProvider(cloud)))
    private val locking: NoteLocking = library.koin.get()
    private val locks: NoteLocks = library.koin.get()
    private val search: LibrarySearch = library.koin.get()

    @After
    fun tearDown() = library.close()

    private fun waitFor(what: String, now: () -> Any? = { "" }, condition: () -> Boolean) {
        val until = System.nanoTime() + 15_000_000_000
        while (!condition()) {
            library.idle()
            check(System.nanoTime() < until) { "never happened: $what ${now()}" }
            Thread.sleep(10)
        }
    }

    private fun NoteStore.OpenNote.write(text: String) {
        val box = document.addTextBox(state.pages().first(), RectPt(10f, 10f, 200f, 60f))
        document.insertText(box, TextPosition(0, 0), text)
    }

    private fun choosePassword() = locking.keep(locking.preparePassword("password", RecoveryWords.Language.ENGLISH))

    private fun lock(id: NoteId) = runBlocking { locking.lock(id) }

    private fun NoteEditorViewModel.shows() = state.value.barrier == null && state.value.pages.isNotEmpty()

    @Test
    fun aLockedNoteClosesWhenTheAppIsLeftAndOpensWithThePassword() {
        val id = library.note(1, "Diary")
        val other = library.note(2, "Shopping")
        locking.start()
        choosePassword()
        val editor = library.editor(id)
        val plain = library.editor(other)
        waitFor("both open") { editor.shows() && plain.shows() }
        lock(id)
        assertTrue(editor.shows(), "it stays open until the app is left")
        editor.addPage(after = null)
        waitFor("page added") { editor.state.value.pages.size == 2 }

        locking.appLeft()
        assertFalse(locking.canOpen(id), "between leaving and the key being dropped")
        waitFor("closed") { editor.state.value.barrier == Barrier.PASSWORD && !locks.isUnlocked }
        assertNull(editor.inkController)
        assertTrue(editor.state.value.pages.isEmpty())
        assertEquals("Diary", editor.state.value.title)
        assertTrue(plain.shows())
        locking.appReturned()
        editor.open(id)
        waitFor("still closed") { editor.state.value.barrier == Barrier.PASSWORD }

        assertFalse(locking.unlock("wrong", id))
        assertTrue(locking.unlock("password", id))
        // The page that asked for the password opens by itself.
        waitFor("open again") { editor.shows() }
        assertEquals(2, editor.state.value.pages.size)
    }

    @Test
    fun aNoteThatIsLockedIsNoLongerForTheWatch() {
        val id = library.note(1, "Diary")
        val other = library.note(2, "Shopping")
        listOf(id, other).forEach { library.repository.setOnWatch(it, true) }
        choosePassword()
        lock(id)
        assertFalse(library.repository.note(id)!!.onWatch)
        assertTrue(library.repository.note(other)!!.onWatch)
        runBlocking { locking.removeLock(id) }
        assertFalse(library.repository.note(id)!!.onWatch)
    }

    @Test
    fun choosingAFileIsNotLeaving() {
        val id = library.note(1, "Diary")
        locking.start()
        choosePassword()
        lock(id)
        val editor = library.editor(id)
        waitFor("open") { editor.shows() }
        locking.expectBack()
        locking.appLeft()
        locking.appReturned()
        Thread.sleep(100); library.idle()
        assertTrue(editor.shows() && locks.isUnlocked)
        // That was once. The next time it is left for good.
        locking.appLeft()
        waitFor("closed") { editor.state.value.barrier == Barrier.PASSWORD && !locks.isUnlocked }
    }

    @Test
    fun backBeforeEverythingWasSentItIsLockedAllTheSame() {
        library.settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE)) }
        val id = library.note(1, "Diary")
        locking.start()
        choosePassword()
        lock(id)
        val sync: SyncService = library.koin.get()
        waitFor("sent once") { cloud.paths.any { id.value in it } && !sync.status.value.running }
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        cloud.onRun = { hold.await() }
        locking.appLeft()
        Thread.sleep(200); library.idle()
        assertTrue(locks.isUnlocked, "the key is kept while what was written is being sent")
        assertFalse(locking.isUnlocked || locking.canOpen(id))
        locking.appReturned()
        assertFalse(locks.isUnlocked || locking.canOpen(id))
        hold.complete(Unit)
    }

    @Test
    fun thePasswordOpensNotesEvenWhileTheLastLockingIsStillSending() {
        library.settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE)) }
        val id = library.note(1, "Diary")
        locking.start()
        choosePassword()
        lock(id)
        val sync: SyncService = library.koin.get()
        waitFor("sent once") { cloud.paths.any { id.value in it } && !sync.status.value.running }
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        cloud.onRun = { hold.await() }
        locking.lockNow()
        Thread.sleep(200); library.idle()
        assertFalse(locking.canOpen(id))
        assertTrue(locking.unlock("password", id))
        assertTrue(locking.isUnlocked && locking.canOpen(id))
        hold.complete(Unit)
        Thread.sleep(300); library.idle()
        assertTrue(locking.canOpen(id), "what was left of the last locking took the new key away")
    }

    @Test
    fun whatWasWrittenLastIsStillSentAfterLeaving() {
        library.settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE)) }
        val id = library.note(1, "Diary")
        locking.start()
        choosePassword()
        lock(id)
        val editor = library.editor(id)
        val sync: SyncService = library.koin.get()
        waitFor("open and sent") { editor.shows() && cloud.paths.any { id.value in it } && !sync.status.value.running }
        val before = cloud.paths
        editor.addPage(after = null)
        waitFor("page added") { editor.state.value.pages.size == 2 }
        locking.appLeft()
        waitFor("forgotten") { !locks.isUnlocked }
        assertTrue((cloud.paths - before).any { id.value in it }, "the last page stayed behind")
    }

    @Test
    fun aLockedNoteIsFoundByItsTitleOnlyAndHasNoPicture() {
        val id = library.note(1, "Diary") { it.write("xylophone") }
        val previews: NotePreviews = library.koin.get()
        val spec = PreviewSpec(com.example.noteapp.core.settings.PreviewPage.FIRST)
        fun entry() = library.repository.note(id)!!
        search.start()
        waitFor("found") { search.search("xylophone").isNotEmpty() }
        assertNotNull(runBlocking { previews.current(entry(), spec) })
        val pictures = File(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "previews")
        assertTrue(pictures.list().orEmpty().any { it.startsWith(id.value) })

        locking.start()
        choosePassword()
        lock(id)
        waitFor("not found any more") { search.search("xylophone").isEmpty() }
        assertEquals(1, search.search("diary").size)
        assertTrue(pictures.list().orEmpty().none { it.startsWith(id.value) })
        assertNull(previews.atHand(entry(), spec))
        // Even while it is open: the library is on screen for whoever looks.
        assertNull(runBlocking { previews.current(entry(), spec) })
        // Nor after a start of the app, which reads what is stored.
        search.start()
        Thread.sleep(300); library.idle()
        assertTrue(search.search("xylophone").isEmpty())

        runBlocking { locking.removeLock(id) }
        waitFor("found again") { search.search("xylophone").isNotEmpty() }
        assertNotNull(runBlocking { previews.current(entry(), spec) })
    }

    @Test
    fun aLockThatComesFromAnotherDeviceTakesThePictureAway() {
        val id = library.note(1, "Diary")
        locking.start()
        choosePassword()
        val previews: NotePreviews = library.koin.get()
        assertNotNull(runBlocking { previews.current(library.repository.note(id)!!, PreviewSpec(com.example.noteapp.core.settings.PreviewPage.FIRST)) })
        val pictures = File(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "previews")
        fun kept() = pictures.list().orEmpty().any { it.startsWith(id.value) }
        assertTrue(kept())
        locks.lock(id, locks.newKey()!!)
        waitFor("picture gone") { !kept() }
    }

    @Test
    fun theCopyBesideTheNoteIsLockedToo() {
        library.settings.update { it.copy(keepInknoteCopies = true) }
        val id = library.note(1, "Diary") { it.write("xylophone") }
        val mirror: NoteMirror = library.koin.get()
        mirrorNow(mirror, id)
        val copy = library.store.root.toFile().walk().single { it.extension == "inknote" }
        locking.start()
        choosePassword()
        lock(id)
        waitFor("copy locked") {
            val now = library.store.root.toFile().walk().singleOrNull { it.extension == "inknote" } ?: return@waitFor false
            runCatching { java.util.zip.ZipFile(now).use { zip -> zip.getEntry("lock.json") != null } }.getOrDefault(false)
        }
        assertTrue(copy.exists())
    }

    private fun mirrorNow(mirror: NoteMirror, id: NoteId) = runBlocking { mirror.refresh(id); Unit }

    @Test
    fun whatWasCutShortIsFinishedOnceThePasswordIsGiven() {
        val id = library.note(1, "Diary")
        locking.start()
        choosePassword()
        // As a lock that came from another device, or an app ended in the middle of it.
        locks.lock(id, locks.newKey()!!)
        locks.forget()
        assertEquals(LockState.SEALING, locks.recordOf(id)?.state)
        assertTrue(locking.unlock("password"))
        waitFor("sealed") { locks.recordOf(id)?.state == LockState.SEALED }
        assertEquals("NOTESEAL", FileSystem.SYSTEM.read(library.store.noteDirectory(id) / "document.json") { readUtf8(8) })
    }

    @Test
    fun aNoteThatIsNotHereYetIsFetchedOnceThePasswordIsGiven() {
        val id = library.note(1, "Diary")
        fun LibraryFixture.syncOn() = settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE)) }
        library.syncOn()
        locking.start()
        choosePassword()
        lock(id)
        waitFor("sent") { cloud.paths.count { id.value in it } == 1 && !library.koin.get<SyncService>().status.value.running }
        library.close()

        val phone = LibraryFixture(clouds = listOf(FakeCloudProvider(cloud.alsoFor())))
        try {
            phone.syncOn()
            val there: NoteLocking = phone.koin.get()
            there.start()
            phone.koin.get<SyncService>().request()
            fun wait(what: String, condition: () -> Boolean) = waitFor(what) { phone.idle(); condition() }
            wait("title there") { phone.repository.note(id)?.title == "Diary" }
            val editor = phone.editor(id)
            // Once in many hundred runs this did not come in time; should it happen again, this says how far it had got.
            waitFor("asks", { "${phone.koin.get<NoteLocks>().recordOf(id)?.state} ${phone.koin.get<SyncService>().status.value} ${editor.state.value}" }) {
                phone.idle(); editor.state.value.barrier == Barrier.PASSWORD
            }
            assertTrue(there.unlock("password", id))
            wait("fetched and open") { editor.shows() }
            assertTrue(runBlocking { id in phone.koin.get<NoteSessions>().openNoteIds() })
        } finally {
            phone.close()
        }
    }
}
