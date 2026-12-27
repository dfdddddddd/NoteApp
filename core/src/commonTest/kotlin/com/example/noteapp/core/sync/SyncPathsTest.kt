package com.example.noteapp.core.sync

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.common.NoteId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncPathsTest {
    private val note = NoteId("note000000000001")

    @Test
    fun namesReadBackAsWhatTheyWere() {
        for (name in listOf(SegmentName(note, ACTOR_A, 3), SegmentName(note, ACTOR_A, 1, 12), SegmentName(null, ACTOR_A, 7))) {
            assertEquals(name, SegmentName.parse(name.path))
        }
        val asset = AssetPath(note, "${"ab".repeat(32)}.png")
        assertEquals(asset, AssetPath.parse(asset.path))
        assertEquals(IconPath("x1Y"), IconPath.parse("i/x1Y.png"))
        assertEquals(note, noteOfPath(asset.path))
        assertNull(noteOfPath("l/${ACTOR_A.value}.1-1.seg"))
    }

    @Test
    fun nothingThatWouldLeaveItsFolderIsAName() {
        val a = ACTOR_A.value
        for (path in listOf(
            "n/../$a.1-1.seg", "n/${note.value}/../../$a.1-1.seg", "n/${note.value}/$a.1-1", "n/${note.value}/$a.0-1.seg",
            "n/${note.value}/$a.2-1.seg", "n/${note.value}/$a.01-1.seg", "n/${note.value}/$a.1.seg", "n//$a.1-1.seg", "$a.1-1.seg",
            "l/x/$a.1-1.seg", "photo.jpg", "",
        )) assertNull(SegmentName.parse(path), path)
        for (path in listOf("a/${note.value}/../x.png", "a/../${"ab".repeat(32)}.png", "a/${note.value}/x.png")) assertNull(AssetPath.parse(path), path)
        for (path in listOf("i/../x.png", "i/.png", "i/a b.png")) assertNull(IconPath.parse(path), path)
    }
}
