package com.example.noteapp.core.backup

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.sync.noteOfPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupPathsTest {
    private val note = NoteId("note000000000001")

    @Test
    fun aNameSaysWhatItIsAndNothingElseIsTakenForOne() {
        val copy = BackupCopy(note, 1_700_000_000_000, "12v0123456789ab", BackupCopy.OPEN, 7)
        assertEquals(copy, BackupPaths.copy(copy.path, 7))
        val part = BackupPart(note, "ab12", isSealed = true)
        assertEquals(part, BackupPaths.part(part.path))
        val list = BackupList("actorAAAAAAA", 5)
        assertEquals(list, BackupPaths.list(list.path))
        for (path in listOf(copy.path, part.path, list.path)) { assertTrue(BackupPaths.isOurs(path)); assertNull(noteOfPath(path), "sync does not know it") }
        for (path in listOf("b/../1.2.open.inknote", "b/note/../../x.open.part", "b/note/1.2.inknote", "b/note/x.2.open.inknote", "b/note/01.2.open.inknote", "n/note/a.1-1.seg", "b/x.y.list", "b/", "")) {
            assertFalse(BackupPaths.isOurs(path), path)
        }
    }

    @Test
    fun theNewestStayAndOneOfEachDayAndMonth() {
        val day = 24 * 60 * 60 * 1000L
        val now = 20_000 * day + day / 2
        // Three a day for a hundred days.
        val all = (0L until 300L).map { BackupCopy(note, now - it * day / 3, "1v$it", BackupCopy.OPEN) }
        val kept = all - BackupThinning.toDrop(all, now).toSet()
        assertTrue(kept.containsAll(all.take(BackupThinning.NEWEST)))
        assertTrue(kept.size in 16..24, "${kept.size}")
        assertTrue(kept.any { now - it.modifiedAtMillis > 60 * day }, "something old as well")
        assertEquals(emptyList(), BackupThinning.toDrop(kept, now), "done once, there is no more to do")
        // Long afterwards, and much written in a day: what was there before is still there.
        val later = now + 2 * day
        val busy = kept + (0L until 50L).map { BackupCopy(note, later - it, "2v$it", BackupCopy.OPEN) }
        assertTrue((busy - BackupThinning.toDrop(busy, later).toSet()).count { it in kept } >= 14)
        assertEquals(emptyList(), BackupThinning.toDrop(all.takeLast(2), now + 9_000 * day))
    }
}
