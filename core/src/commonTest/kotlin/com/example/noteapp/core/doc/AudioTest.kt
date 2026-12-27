package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.testDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AudioTest {
    private fun doc() = testDocument().first.also { it.initialiseNewNote("N") }
    private val ballpoint = BrushSpec.DEFAULT_BALLPOINT

    // ---- tracks ------------------------------------------------------------------------------

    @Test
    fun aTrackIsNotListedUntilItsFileIsStored() {
        val d = doc()
        val track = d.beginAudioTrack(1_000)
        assertEquals(emptyList(), d.state.audioTracks(), "still recording")
        d.finishAudioTrack(track, "a".repeat(64) + ".ogg", 90_000)
        assertEquals(listOf(AudioTrack(track, "a".repeat(64) + ".ogg", 90_000, 1_000)), d.state.audioTracks())
    }

    @Test
    fun tracksAreListedOldestFirst() {
        val d = doc()
        val late = d.beginAudioTrack(9_000)
        val early = d.beginAudioTrack(1_000)
        d.finishAudioTrack(late, "b".repeat(64) + ".ogg", 5)
        d.finishAudioTrack(early, "a".repeat(64) + ".ogg", 5)
        assertEquals(listOf(early, late), d.state.audioTracks().map { it.id })
    }

    @Test
    fun aDeletedTrackIsGoneButItsFileCountsAsReferencedForUndo() {
        val d = doc()
        val track = d.beginAudioTrack(1)
        val asset = "c".repeat(64) + ".ogg"
        d.finishAudioTrack(track, asset, 10)
        d.deleteAudioTrack(track)
        assertEquals(emptyList(), d.state.audioTracks())
        assertTrue(asset in d.state.referencedAssetNames(), "garbage collection must not take a recording undo could bring back")
        d.undo()
        assertEquals(1, d.state.audioTracks().size)
    }

    @Test
    fun startingAndFinishingARecordingAreNotOnTheUndoStackButDeletingIsReversible() {
        val d = doc()
        val page = d.state.firstPage()!!
        val before = d.undoManager.undoDepth
        val track = d.beginAudioTrack(1)
        val stroke = d.addStroke(page, "d1", ballpoint, RectPt.EMPTY, audio = AudioMark(track, 100))
        d.finishAudioTrack(track, "d".repeat(64) + ".ogg", 5_000)
        assertEquals(before + 1, d.undoManager.undoDepth, "only the stroke is undoable")
        d.undo()
        assertTrue(d.state.audioTracks().size == 1, "undo after a recording undoes the stroke, not the recording")
        assertTrue(d.state.isDeleted(stroke))
        d.deleteAudioTrack(track)
        d.undo()
        assertEquals(1, d.state.audioTracks().size)
    }

    @Test
    fun anUnfinishedTrackKeepsItsFileOutOfNothingAndIsHarmless() {
        val d = doc()
        d.beginAudioTrack(1)
        assertTrue(d.state.referencedAssetNames().isEmpty())
    }

    // ---- marks on strokes --------------------------------------------------------------------

    @Test
    fun aStrokeWrittenDuringARecordingCarriesItsPlace() {
        val d = doc()
        val track = d.beginAudioTrack(1)
        val page = d.state.firstPage()!!
        val marked = d.addStroke(page, "d1", ballpoint, RectPt.EMPTY, audio = AudioMark(track, 12_345))
        val plain = d.addStroke(page, "d2", ballpoint, RectPt.EMPTY)
        assertEquals(AudioMark(track, 12_345), d.state.audioMarkOf(marked))
        assertNull(d.state.audioMarkOf(plain))
    }

    // ---- the timeline ------------------------------------------------------------------------

    private val track = ObjectId("trackAAAAAAAAAAA")
    private val other = ObjectId("trackBBBBBBBBBBB")
    private fun s(n: Int) = ObjectId("stroke${n.toString().padStart(8, '0')}")

    private val strokes = listOf(
        s(1) to AudioMark(track, 5_000),
        s(2) to null,
        s(3) to AudioMark(track, 1_000),
        s(4) to AudioMark(other, 500),
        s(5) to AudioMark(track, 9_000),
    )

    @Test
    fun theTimelineIsThisTracksStrokesInTheOrderTheyWereWritten() {
        assertEquals(listOf(s(3), s(1), s(5)), AudioSync.timeline(strokes, track).map { it.stroke })
    }

    @Test
    fun aReplayShowsWhatWasWrittenByNowAndHidesTheRest() {
        val t = AudioSync.timeline(strokes, track)
        assertEquals(listOf(s(3)), AudioSync.writtenBy(t, 4_999))
        assertEquals(listOf(s(3), s(1)), AudioSync.writtenBy(t, 5_000), "a stroke is shown from the moment it began")
        assertEquals(setOf(s(5)), AudioSync.notYetWritten(t, 5_000))
        assertEquals(emptySet(), AudioSync.notYetWritten(t, 100_000))
        assertEquals(setOf(s(3), s(1), s(5)), AudioSync.notYetWritten(t, 0))
    }

    @Test
    fun tappingWritingStartsTheAudioJustBeforeIt() {
        assertEquals(4_000L, AudioSync.seekFor(AudioMark(track, 5_000)))
        assertEquals(0L, AudioSync.seekFor(AudioMark(track, 300)), "never before the start")
        assertNull(AudioSync.seekFor(null))
    }

    @Test
    fun aTapPicksTheNearestStrokeWithinReachAndNothingFurther() {
        val lines = listOf(
            s(1) to AudioSync.Polyline(floatArrayOf(0f, 100f), floatArrayOf(0f, 0f)),
            s(2) to AudioSync.Polyline(floatArrayOf(0f, 100f), floatArrayOf(20f, 20f)),
        )
        assertEquals(s(1), AudioSync.strokeNear(lines, 50f, 6f, 15f))
        assertEquals(s(2), AudioSync.strokeNear(lines, 50f, 14f, 15f))
        assertNull(AudioSync.strokeNear(lines, 50f, 60f, 15f))
    }

    @Test
    fun aSinglePointStrokeAndAnEmptyOneAreHandled() {
        val dot = AudioSync.Polyline(floatArrayOf(10f), floatArrayOf(10f))
        assertEquals(5f, dot.distanceTo(13f, 14f), 0.001f)
        assertEquals(Float.MAX_VALUE, AudioSync.Polyline(floatArrayOf(), floatArrayOf()).distanceTo(0f, 0f))
    }

    @Test
    fun distanceToASegmentIsToItsEndsBeyondTheEnds() {
        val line = AudioSync.Polyline(floatArrayOf(0f, 10f), floatArrayOf(0f, 0f))
        assertEquals(3f, line.distanceTo(13f, 0f), 0.001f)
        assertEquals(4f, line.distanceTo(5f, 4f), 0.001f)
    }

    // ---- a recording on the page: place, move, lock, colour, collapse ------------------------

    private fun finished(d: NoteDocument): ObjectId {
        val t = d.beginAudioTrack(1)
        d.finishAudioTrack(t, "e".repeat(64) + ".ogg", 5_000)
        return t
    }

    private val spot = Transform(10f, 20f, 168f, 40f)

    @Test
    fun aRecordingStartsOffThePageAndCanBeAddedToOneAndTakenOff() {
        val d = doc()
        val page = d.state.firstPage()!!
        val t = finished(d)
        assertNull(d.state.audioTracks().single().placement)
        d.placeAudioTrack(t, page, spot)
        assertEquals(AudioPlacement(page, spot), d.state.audioTracks().single().placement)
        assertEquals(listOf(t), d.state.recordingsOn(page).map { it.id })
        d.unplaceAudioTrack(t)
        assertNull(d.state.audioTracks().single().placement)
        assertEquals(1, d.state.audioTracks().size, "taking it off the page keeps the recording")
        assertEquals(emptyList(), d.state.recordingsOn(page))
    }

    @Test
    fun aPlacedRecordingMovesAndResizesButALockedOneDoesNeither() {
        val d = doc()
        val t = finished(d)
        d.placeAudioTrack(t, d.state.firstPage()!!, spot)
        val bigger = Transform(100f, 200f, 300f, 80f)
        d.setObjectTransform(t, bigger)
        assertEquals(bigger, d.state.audioTracks().single().placement!!.transform)
        d.setObjectLocked(t, true)
        assertTrue(d.state.audioTracks().single().locked)
        d.setObjectTransform(t, spot)
        d.setAudioColor(t, AudioColors.ALL[0])
        d.deleteTextObject(t, "Delete recording")
        val still = d.state.audioTracks().single()
        assertEquals(bigger, still.placement!!.transform, "locked means locked")
        assertNull(still.color)
        d.setObjectLocked(t, false)
        d.setObjectTransform(t, spot)
        assertEquals(spot, d.state.audioTracks().single().placement!!.transform)
    }

    @Test
    fun aRecordingIsStackedWithThePicturesAndNotes() {
        val d = doc()
        val page = d.state.firstPage()!!
        val picture = d.addImage(page, "f".repeat(64) + ".png", RectPt(0f, 0f, 10f, 10f))
        val t = finished(d)
        d.placeAudioTrack(t, page, spot)
        assertEquals(listOf(picture, t), d.state.floatingObjectsOn(page), "a new one goes in front")
        assertTrue(d.sendBackward(t))
        assertEquals(listOf(t, picture), d.state.floatingObjectsOn(page))
        assertTrue(d.bringForward(t))
        assertEquals(listOf(picture, t), d.state.floatingObjectsOn(page))
    }

    @Test
    fun aRecordingPutOnAPageChangesThePageThumbnail() {
        val d = doc()
        val page = d.state.firstPage()!!
        val t = finished(d)
        val before = d.state.pageFingerprint(page)
        d.placeAudioTrack(t, page, spot)
        assertTrue(before != d.state.pageFingerprint(page))
    }

    @Test
    fun theColourIsKeptAndCanBeClearedBackToTheDefault() {
        val d = doc()
        val t = finished(d)
        assertNull(d.state.audioTracks().single().color)
        d.setAudioColor(t, AudioColors.ALL[2])
        assertEquals(AudioColors.ALL[2], d.state.audioTracks().single().color)
        d.setAudioColor(t, null)
        assertNull(d.state.audioTracks().single().color)
    }

    @Test
    fun placingMovingAndColouringAreUndoable() {
        val d = doc()
        val page = d.state.firstPage()!!
        val t = finished(d)
        d.placeAudioTrack(t, page, spot)
        d.setObjectTransform(t, spot.copy(x = 50f))
        d.setAudioColor(t, AudioColors.ALL[1])
        d.undo(); assertNull(d.state.audioTracks().single().color)
        d.undo(); assertEquals(10f, d.state.audioTracks().single().placement!!.x)
        d.undo(); assertNull(d.state.audioTracks().single().placement)
        d.redo(); assertEquals(spot, d.state.audioTracks().single().placement!!.transform)
    }

    @Test
    fun deletingAPageKeepsItsRecordingAndUndoPutsItBack() {
        val d = doc()
        val second = d.addPage(after = d.state.firstPage())
        val t = finished(d)
        d.placeAudioTrack(t, second, spot)
        d.setObjectLocked(t, true)
        d.deletePage(second)
        val track = d.state.audioTracks().single()
        assertEquals(t, track.id)
        assertNull(track.placement)
        assertFalse(track.locked, "a lock means nothing off the page, and would stop it being deleted")
        d.undo()
        assertEquals(AudioPlacement(second, spot), d.state.audioTracks().single().placement)
        assertTrue(d.state.audioTracks().single().locked)
    }

    @Test
    fun clearingAPageTakesTheRecordingOffItAndDoesNotDeleteIt() {
        val d = doc()
        val page = d.state.firstPage()!!
        val t = finished(d)
        d.placeAudioTrack(t, page, spot)
        d.addStroke(page, "d1", ballpoint, RectPt.EMPTY)
        d.clearPage(page)
        assertEquals(emptyList(), d.state.children(page))
        assertEquals(t, d.state.audioTracks().single().id)
        d.undo()
        assertEquals(2, d.state.children(page).size)
    }

    @Test
    fun aLockedRecordingStaysWhenAPageIsClearedAroundWhatIsLocked() {
        val d = doc()
        val page = d.state.firstPage()!!
        val t = finished(d)
        d.placeAudioTrack(t, page, spot)
        d.setObjectLocked(t, true)
        assertEquals(listOf(t), d.state.lockedOn(page))
        d.clearPage(page, includeLocked = false)
        assertEquals(listOf(t), d.state.children(page))
    }

    @Test
    fun duplicatingAPageCopiesItsRecording() {
        val d = doc()
        val page = d.state.firstPage()!!
        val t = finished(d)
        d.placeAudioTrack(t, page, spot)
        val copy = d.duplicatePage(page)
        assertEquals(2, d.state.audioTracks().size)
        val copied = d.state.recordingsOn(copy).single()
        assertTrue(copied.id != t)
        assertEquals(spot, copied.placement!!.transform)
    }

    @Test
    fun aPastedRecordingIsASecondOneWithTheSameSoundAndColour() {
        val d = doc()
        val page = d.state.firstPage()!!
        val t = finished(d)
        d.setAudioColor(t, AudioColors.ALL[4])
        val original = d.state.audioTracks().single()
        val copy = d.pasteRecording(page, original.asset, original, spot)
        val pasted = d.state.audioTrackOf(copy)!!
        assertEquals(original.copy(id = copy, placement = AudioPlacement(page, spot)), pasted)
        d.undo()
        assertEquals(listOf(t), d.state.audioTracks().map { it.id })
        assertNull(d.state.audioTrackOf(copy))
    }

    @Test
    fun aRecordingPlacedByAnEarlierVersionIsBroughtOntoItsPage() {
        val d = doc()
        val page = d.state.firstPage()!!
        val gone = d.addPage(after = page)
        val t = finished(d)
        val lost = finished(d)
        d.edit("as it was saved") {
            set(t, Fields.AUDIO_PAGE, com.example.noteapp.core.oplog.FieldValue.Ref(page))
            setSpec(t, Fields.TRANSFORM, Transform(x = 12f, y = 34f))
            set(lost, Fields.AUDIO_PAGE, com.example.noteapp.core.oplog.FieldValue.Ref(gone))
            delete(gone)
        }
        val depth = d.undoManager.undoDepth
        assertTrue(d.adoptPlacedRecordings())
        assertEquals(
            AudioPlacement(page, Transform(12f, 34f, RecordingShape.WIDTH_POINTS, RecordingShape.HEIGHT_POINTS)),
            d.state.audioTrackOf(t)!!.placement,
        )
        assertNull(d.state.audioTrackOf(lost)!!.placement)
        assertEquals(2, d.state.audioTracks().size)
        assertEquals(depth, d.undoManager.undoDepth, "nobody asked for this, so undo must not offer it")
        val revision = d.revision.value
        assertFalse(d.adoptPlacedRecordings())
        assertEquals(revision, d.revision.value, "opening the note again writes nothing")
    }

    @Test
    fun aNewRecordingFitsWhatIsOnScreenAndStaysOnThePage() {
        val page = RectPt(0f, 0f, 595f, 842f)
        val wide = RecordingShape.placedIn(RectPt(0f, 0f, 595f, 842f), page)
        assertEquals(RecordingShape.WIDTH_POINTS, wide.width)
        assertEquals(595f / 2f, wide.x + wide.width / 2f, 0.01f)
        // Zoomed far in, 70 points of page fill the screen.
        val near = RecordingShape.placedIn(RectPt(100f, 100f, 170f, 210f), page)
        assertTrue(near.width <= 35f, "it must fit the view: ${near.width}")
        assertTrue(near.x >= 100f && near.x + near.width <= 170f)
        assertEquals(RecordingShape.WIDTH_POINTS / RecordingShape.HEIGHT_POINTS, near.width / near.height, 0.01f)
        val pastTheEdge = RecordingShape.placedIn(RectPt(-400f, -300f, 100f, 60f), page)
        assertTrue(pastTheEdge.x >= 0f && pastTheEdge.y >= 0f)
    }
}
