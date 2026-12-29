package com.example.noteapp.watch

import android.content.Intent
import android.net.Uri
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.ui.library.LibraryFixture
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** When the watch is brought up to date. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class WatchLookoutTest {
    private val library = LibraryFixture()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var runs = 0

    @After
    fun tearDown() { scope.cancel(); library.close() }

    private fun assertRuns(expected: Int, why: String) {
        Thread.sleep(WatchLookout.CALM_MILLIS * 3)
        assertEquals(expected, runs, why)
    }

    @Test
    fun itRunsWhenSomethingForTheWatchChangedAndNotForAnythingElse() {
        val (one, two) = library.note(1, "One") to library.note(2, "Two")
        WatchLookout(library.repository, library.koin.get<NoteLocks>(), scope) { runs++ }.start()
        assertRuns(1, "once at the start, for what was cut short the last time")
        library.repository.setOnWatch(one, true)
        assertRuns(2, "chosen")
        library.repository.renameNote(two, "Not on the watch")
        library.repository.markOpened(one)
        library.repository.setFavourite(one, true)
        assertRuns(2, "nothing the watch would show")
        library.repository.renameNote(one, "Uno")
        assertRuns(3, "another title")
        library.repository.trashNote(one)
        assertRuns(4, "thrown away")
    }

    @Test
    fun manyChangesAtOnceAreOneRun() {
        val notes = (1..20).map { library.note(it, "Note $it") }
        WatchLookout(library.repository, library.koin.get<NoteLocks>(), scope) { runs++ }.start()
        assertRuns(1, "at the start")
        notes.forEach { library.repository.setOnWatch(it, true) }
        assertRuns(2, "all of them together")
    }

    @Test
    fun theLastWordCounts() {
        val context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        repeat(3) { WatchWorker.enqueue(context) }
        assertEquals(1, WorkManager.getInstance(context).getWorkInfosForUniqueWork(WatchWorker.NAME).get().size)
        assertEquals(WorkInfo.State.SUCCEEDED, WorkManager.getInstance(context).getWorkInfosForUniqueWork(WatchWorker.NAME).get().single().state, "with no library open there is nothing to do")
    }

    @Test
    fun theWatchCanAsk() {
        val context = RuntimeEnvironment.getApplication()
        val asking = Intent("com.google.android.gms.wearable.MESSAGE_RECEIVED", Uri.parse("wear://some-watch" + WatchPlace.PLEASE)).setPackage(context.packageName)
        assertEquals(listOf(WatchAsksService::class.java.name), context.packageManager.queryIntentServices(asking, 0).map { it.serviceInfo.name })
    }
}
