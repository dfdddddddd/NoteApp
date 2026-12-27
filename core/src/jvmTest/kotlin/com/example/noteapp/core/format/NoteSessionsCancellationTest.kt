package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.newFakeFileSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real threads, because a release only waits - and can only be cancelled - behind another caller. */
class NoteSessionsCancellationTest {

    @Test
    fun aReleaseCancelledWhileItWaitsStillReleases() = runBlocking {
        val clock = FakeClock()
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock)
        val held = NoteId("note000000000001")
        val slow = NoteId("note000000000002")
        store.create(held, ACTOR_A, "held").close()
        store.create(slow, ACTOR_A, "slow").close()

        val opening = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        var block = false
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sessions = NoteSessions(
            store,
            clock,
            actorProvider = {
                if (block) { opening.countDown(); proceed.await(10, TimeUnit.SECONDS) }
                ACTOR_A
            },
            scope = scope,
        )
        sessions.acquire(held)

        block = true
        val opener = launch(Dispatchers.IO) { sessions.acquire(slow) }
        assertTrue(opening.await(10, TimeUnit.SECONDS))
        // Started in place, so it is queued behind the opener before the next line runs.
        val release = launch(Dispatchers.Unconfined) { sessions.release(held) }
        release.cancel()
        proceed.countDown()
        opener.join()
        release.join()

        assertEquals(setOf(slow), sessions.openNoteIds())
        sessions.closeAll()
        scope.cancel()
    }
}
