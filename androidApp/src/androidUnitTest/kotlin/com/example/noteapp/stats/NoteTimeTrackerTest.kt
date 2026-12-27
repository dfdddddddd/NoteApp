package com.example.noteapp.stats

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.stats.TimeSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoteTimeTrackerTest {
    private var now = 1_000_000L
    private val clock = object : Clock { override fun nowMillis() = now }
    private val written = mutableListOf<Pair<NoteId, TimeSession>>()
    private var failWrites = false
    private val a = NoteId("note00000000000a")
    private val b = NoteId("note00000000000b")

    private fun tracker() = NoteTimeTracker(
        clock, { "tablet" }, CoroutineScope(Dispatchers.Unconfined),
        write = { id, s -> if (failWrites) error("disk full"); written += id to s },
        io = Dispatchers.Unconfined,
    )

    @Test
    fun aSessionIsWrittenWhenTheNoteIsClosed() {
        val t = tracker()
        t.opened(a)
        now += 5_000; t.activity(a)
        now += 60_000
        t.closed(a)
        val s = written.single().second
        assertEquals(65_000, s.openMillis)
        assertEquals(5_000, s.activeMillis)
        assertEquals("tablet", s.actor)
    }

    @Test
    fun aNoteOpenInTwoPanesIsOneSessionEndedByTheLastToLeave() {
        val t = tracker()
        t.opened(a); t.opened(a)
        now += 10_000
        t.closed(a)
        assertTrue(written.isEmpty(), "ended while still open in another pane")
        now += 10_000
        t.closed(a)
        assertEquals(20_000, written.single().second.openMillis)
    }

    @Test
    fun goingToTheBackgroundEndsTheSessionAndComingBackStartsANewOne() {
        val t = tracker()
        t.opened(a)
        now += 30_000
        t.pauseAll()
        assertEquals(30_000, written.single().second.openMillis)
        now += 8 * 3_600_000 // the tablet sits in a drawer
        t.resumeAll()
        now += 20_000
        t.closed(a)
        assertEquals(listOf(30_000L, 20_000L), written.map { it.second.openMillis })
    }

    @Test
    fun closingWhileInTheBackgroundDoesNotWriteTheDrawerTimeOrAnythingTwice() {
        val t = tracker()
        t.opened(a)
        now += 30_000
        t.pauseAll()
        now += 3_600_000
        t.closed(a)
        assertEquals(1, written.size)
    }

    @Test
    fun pausingTwiceDoesNotWriteTwice() {
        val t = tracker()
        t.opened(a)
        now += 30_000
        t.pauseAll(); t.pauseAll()
        assertEquals(1, written.size)
    }

    @Test
    fun activityForANoteThatIsNotOpenIsIgnoredAndClosingItIsHarmless() {
        val t = tracker()
        t.activity(b)
        t.closed(b)
        assertTrue(written.isEmpty())
    }

    @Test
    fun aMisTapIsNotWritten() {
        val t = tracker()
        t.opened(a)
        now += 500
        t.closed(a)
        assertTrue(written.isEmpty())
    }

    @Test
    fun aFailingWriteIsNotSeenByWhoeverIsWriting() {
        failWrites = true
        val t = tracker()
        t.opened(a)
        now += 30_000
        t.closed(a) // must not throw
        failWrites = false
        t.opened(b)
        now += 10_000
        t.closed(b)
        assertEquals(listOf(b), written.map { it.first })
    }

    @Test
    fun twoNotesAreTrackedSeparately() {
        val t = tracker()
        t.opened(a)
        now += 10_000
        t.opened(b)
        now += 10_000
        t.closed(a)
        now += 10_000
        t.closed(b)
        assertEquals(mapOf(a to 20_000L, b to 20_000L), written.associate { it.first to it.second.openMillis })
    }
}
