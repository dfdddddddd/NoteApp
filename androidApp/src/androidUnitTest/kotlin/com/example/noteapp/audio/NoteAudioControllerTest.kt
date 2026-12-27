package com.example.noteapp.audio

import android.view.MotionEvent
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.audioMarkOf
import com.example.noteapp.core.doc.audioTracks
import com.example.noteapp.core.doc.deleteAudioTrack
import com.example.noteapp.core.doc.finishAudioTrack
import com.example.noteapp.core.doc.beginAudioTrack
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.placeAudioTrack
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import java.io.File
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class NoteAudioControllerTest {

    private class FakeRecorder : AudioRecorderEngine {
        var elapsed = 0L
        var failToStart = false
        var content: ByteArray = "OggS audio".encodeToByteArray()
        var failToStop = false
        var started: File? = null
        override fun start(file: File) {
            if (failToStart) error("microphone busy")
            started = file
            file.writeBytes(content)
        }
        override fun stop(): Long {
            if (failToStop) error("recorder fault")
            return elapsed
        }
        override val elapsedMillis: Long get() = elapsed
    }

    private class FakePlayer : AudioPlayerEngine {
        var loadedFile: File? = null
        var loadOk = true
        var position = 0L
        var duration = 0L
        var playing = false
        var seeks = mutableListOf<Long>()
        override fun load(file: File): Boolean { loadedFile = file; return loadOk }
        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun seekTo(millis: Long) { seeks += millis; position = millis }
        override val positionMillis get() = position
        override val durationMillis get() = duration
        override val isPlaying get() = playing
        override fun release() { loadedFile = null; playing = false }
    }

    private val scratch = java.nio.file.Files.createTempDirectory("audio-test").toFile().also { it.deleteOnExit() }
    private var clock = 1_000_000L
    private val recorder = FakeRecorder()
    private val player = FakePlayer()
    private val recording = File.createTempFile("played", ".ogg").also { it.deleteOnExit(); it.writeText("x") }

    private fun setUp(): Pair<CanvasInputFixture, NoteAudioController> {
        val f = CanvasInputFixture(pageCount = 1)
        val c = NoteAudioController(f.note, f.committer, f.cache, recorder, player, scratch, { clock }, assetFile = { recording })
        return f to c
    }

    @After
    fun noLeftovers() {
        assertTrue(scratch.listFiles().orEmpty().isEmpty(), "scratch files left: ${scratch.listFiles()?.toList()}")
    }

    private fun CanvasInputFixture.writeAt(y: Float) {
        controller.stylusSeen = true
        val from = screenOf(100f, y)
        val to = screenOf(160f, y + 20f)
        straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
    }

    /** Every audio track object, finished or not: a failed recording must not leave one behind. */
    private fun CanvasInputFixture.trackObjects(): Int =
        note.state.children(com.example.noteapp.core.oplog.DocumentState.ROOT)
            .count { note.state.typeOf(it) == com.example.noteapp.core.doc.ObjectTypes.AUDIO_TRACK }

    private fun CanvasInputFixture.strokes(): List<ObjectId> = note.state.strokesOn(note.state.pages().single())

    private fun recordSomething(f: CanvasInputFixture, c: NoteAudioController, secondsPerStroke: Long = 5, count: Int = 3): ObjectId {
        assertTrue(c.startRecording())
        repeat(count) { i ->
            recorder.elapsed += secondsPerStroke * 1000
            f.writeAt(100f + i * 100f)
        }
        recorder.elapsed += 2_000
        c.stopRecording()
        return c.state.value.selected!!
    }

    // ---- recording ---------------------------------------------------------------------------

    @Test
    fun aRecordingIsStoredInTheNoteWithItsLength() {
        val (f, c) = setUp()
        val track = recordSomething(f, c)
        val saved = f.note.state.audioTracks().single()
        assertEquals(track, saved.id)
        assertEquals(17_000L, saved.durationMillis)
        assertEquals("OggS audio", String(f.note.readAsset(saved.asset)))
        assertFalse(c.state.value.recording)
    }

    @Test
    fun strokesWrittenWhileRecordingAreMarkedWithWhereTheyBegan() {
        val (f, c) = setUp()
        val track = recordSomething(f, c)
        val marks = f.strokes().map { f.note.state.audioMarkOf(it) }
        assertEquals(3, marks.size)
        assertTrue(marks.all { it != null && it.track == track })
        // 5, 10, 15 s of recorder time at commit, less how long each stroke took to write.
        val at = marks.map { it!!.atMillis }
        assertTrue(at[0] in 4_000L..5_000L && at[1] in 9_000L..10_000L && at[2] in 14_000L..15_000L, at.toString())
    }

    @Test
    fun writingAfterTheRecordingStoppedIsNotMarked() {
        val (f, c) = setUp()
        recordSomething(f, c)
        f.writeAt(700f)
        assertNull(f.note.state.audioMarkOf(f.strokes().last()))
    }

    @Test
    fun aRecorderThatCannotStartLeavesNoTrackAndSaysWhy() {
        val (f, c) = setUp()
        recorder.failToStart = true
        assertFalse(c.startRecording())
        assertTrue(f.note.state.audioTracks().isEmpty())
        assertEquals(0, f.trackObjects(), "a half-made track was left in the note")
        assertTrue("microphone busy" in c.state.value.message!!)
        f.writeAt(100f)
        assertNull(f.note.state.audioMarkOf(f.strokes().single()), "no recording, so no mark")
    }

    @Test
    fun aRecordingThatCannotBeSavedIsDroppedNotLeftHalfThere() {
        val (f, c) = setUp()
        assertTrue(c.startRecording())
        recorder.failToStop = true
        c.stopRecording()
        assertTrue(f.note.state.audioTracks().isEmpty())
        assertEquals(0, f.trackObjects(), "a track with no file was left in the note")
        assertTrue("could not be saved" in c.state.value.message!!)
        assertFalse(c.state.value.recording)
    }

    @Test
    fun anEmptyRecordingIsNotKept() {
        val (f, c) = setUp()
        recorder.content = ByteArray(0)
        c.startRecording()
        c.stopRecording()
        assertTrue(f.note.state.audioTracks().isEmpty())
    }

    @Test
    fun leavingTheNoteWhileRecordingKeepsWhatWasRecorded() {
        val (f, c) = setUp()
        c.startRecording()
        recorder.elapsed = 9_000
        c.release()
        assertEquals(9_000L, f.note.state.audioTracks().single().durationMillis)
    }

    // ---- playback ----------------------------------------------------------------------------

    @Test
    fun tappingWritingJumpsTheRecordingToJustBeforeIt() {
        val (f, c) = setUp()
        recordSomething(f, c)
        val second = f.strokes()[1]
        val mark = f.note.state.audioMarkOf(second)
        c.jumpTo(mark)
        assertEquals(mark!!.atMillis - 1_000, player.seeks.last())
        assertTrue(player.playing)
        assertTrue(c.state.value.playing)
    }

    @Test
    fun aMarkForARecordingThatIsGoneDoesNothing() {
        val (f, c) = setUp()
        recordSomething(f, c)
        val stale = com.example.noteapp.core.doc.AudioMark(ObjectId("trackGoneGoneGone"), 5_000)
        val before = player.seeks.size
        val selected = c.state.value.selected
        c.jumpTo(stale)
        assertEquals(selected, c.state.value.selected, "a mark for a deleted recording must not change what is selected")
        assertEquals(before, player.seeks.size)
        assertFalse(player.playing)
    }

    @Test
    fun theTickFollowsThePlayerAndSaysWhenItHasFinished() {
        val (f, c) = setUp()
        recordSomething(f, c)
        player.duration = 17_000
        c.play()
        player.position = 4_000
        c.tick()
        assertEquals(4_000L, c.state.value.positionMillis)
        assertTrue(c.state.value.playing)
        player.position = 17_000
        player.playing = false
        c.tick()
        assertFalse(c.state.value.playing)
    }

    @Test
    fun aRecordingThatCannotBeLoadedSaysSoAndDoesNotPlay() {
        val (f, c) = setUp()
        recordSomething(f, c)
        player.loadOk = false
        c.play()
        assertFalse(c.state.value.playing)
        assertTrue("could not be played" in c.state.value.message!!)
    }

    @Test
    fun playingIsRefusedWhileRecording() {
        val (f, c) = setUp()
        recordSomething(f, c)
        c.startRecording()
        c.play()
        assertFalse(player.playing)
        c.stopRecording()
    }

    // ---- replay ------------------------------------------------------------------------------

    @Test
    fun replayHidesWritingThatComesLaterThanThePlayhead() {
        val (f, c) = setUp()
        recordSomething(f, c)
        val ids = f.strokes()
        c.setReplay(true)
        c.seekTo(0)
        assertEquals(ids.toSet(), c.state.value.hiddenStrokes)
        c.seekTo(10_500)
        assertEquals(setOf(ids[2]), c.state.value.hiddenStrokes)
        c.seekTo(17_000)
        assertEquals(emptySet(), c.state.value.hiddenStrokes)
    }

    @Test
    fun withReplayOffNothingIsHiddenWhereverThePlayheadIs() {
        val (f, c) = setUp()
        recordSomething(f, c)
        c.seekTo(0)
        assertEquals(emptySet(), c.state.value.hiddenStrokes)
    }

    @Test
    fun writingFromNoRecordingIsNeverHiddenByReplay() {
        val (f, c) = setUp()
        f.writeAt(50f)
        val plain = f.strokes().single()
        recordSomething(f, c)
        c.setReplay(true)
        c.seekTo(0)
        assertFalse(plain in c.state.value.hiddenStrokes)
    }

    // ---- tapping on writing ------------------------------------------------------------------

    @Test
    fun aTapOnMarkedWritingJumpsToItOnlyInTapToJumpMode() {
        val (f, c) = setUp()
        recordSomething(f, c)
        val page = f.note.state.pages().single()
        assertFalse(c.tapped(page, 130f, 210f, 12f), "not in tap-to-jump mode")
        c.setTapToJump(true)
        assertTrue(c.tapped(page, 130f, 210f, 12f))
        assertNotNull(player.seeks.lastOrNull())
        assertTrue(player.playing)
    }

    @Test
    fun aTapOnEmptyPaperDoesNothing() {
        val (f, c) = setUp()
        recordSomething(f, c)
        c.setTapToJump(true)
        assertFalse(c.tapped(f.note.state.pages().single(), 500f, 800f, 12f))
        assertFalse(player.playing)
    }

    // ---- housekeeping ------------------------------------------------------------------------

    @Test
    fun deletingTheRecordingKeepsTheWritingAndClearsReplay() {
        val (f, c) = setUp()
        recordSomething(f, c)
        c.setReplay(true)
        c.seekTo(0)
        c.deleteSelected()
        assertTrue(f.note.state.audioTracks().isEmpty())
        assertEquals(3, f.strokes().size)
        assertEquals(emptySet(), c.state.value.hiddenStrokes)
        assertFalse(c.state.value.replay)
    }

    @Test
    fun aSecondRecordingIsSeparateAndSelected() {
        val (f, c) = setUp()
        val first = recordSomething(f, c)
        recorder.elapsed = 0
        clock += 100_000
        val second = recordSomething(f, c, count = 1)
        assertEquals(2, f.note.state.audioTracks().size)
        assertEquals(second, c.state.value.selected)
        assertTrue(first != second)
    }

    // ---- the recording as part of the note ---------------------------------------------------

    private val spot = com.example.noteapp.core.doc.Transform(10f, 10f, 168f, 40f)

    private fun CanvasInputFixture.place(c: NoteAudioController, track: ObjectId) {
        note.document.placeAudioTrack(track, note.state.pages().single(), spot)
        c.refreshTracks()
    }

    @Test
    fun stoppingSaysWhichRecordingWasStoredSoItCanBePutOnThePage() {
        val (f, c) = setUp()
        c.startRecording()
        recorder.elapsed = 3_000
        assertEquals(f.note.state.children(com.example.noteapp.core.oplog.DocumentState.ROOT).last(), c.stopRecording())
        recorder.failToStop = true
        c.startRecording()
        assertNull(c.stopRecording(), "nothing was stored")
        assertNull(c.stopRecording(), "nothing is being recorded")
    }

    @Test
    fun selectingARecordingOnThePageMakesItTheOneTheBarPlays() {
        val (f, c) = setUp()
        val onPage = recordSomething(f, c, count = 1)
        f.place(c, onPage)
        clock += 100_000
        val loose = recordSomething(f, c, count = 1)
        assertEquals(loose, c.state.value.selected)

        c.objectSelected(onPage)
        assertEquals(onPage, c.state.value.selected)
        assertTrue(c.state.value.selectedOnPage && c.state.value.showsBar)

        c.objectSelected(null)
        assertFalse(c.state.value.selectedOnPage)
        assertEquals(loose, c.state.value.selected, "a recording on no page has only the bar, so the bar goes back to it")
    }

    @Test
    fun lettingGoOfARecordingThatIsPlayingDoesNotStopIt() {
        val (f, c) = setUp()
        val onPage = recordSomething(f, c, count = 1)
        f.place(c, onPage)
        clock += 100_000
        val loose = recordSomething(f, c, count = 1)
        c.playPause(onPage)
        c.objectSelected(null)
        assertTrue(player.playing)
        assertEquals(onPage, c.state.value.selected)
        player.playing = false
        c.tick()
        assertEquals(loose, c.state.value.selected, "once it has finished, the bar is given back")
    }

    @Test
    fun theButtonOnThePagePlaysPausesAndStartsAgainAfterTheEnd() {
        val (f, c) = setUp()
        val track = recordSomething(f, c)
        f.place(c, track)
        c.playPause(track)
        assertTrue(player.playing)
        player.position = 4_000
        c.tick()
        c.playPause(track)
        assertFalse(player.playing)
        val seeks = player.seeks.size
        c.playPause(track)
        assertEquals(seeks, player.seeks.size, "it goes on from where it was paused")
        player.position = 16_950
        player.playing = false
        c.tick()
        c.playPause(track)
        assertEquals(0L, player.seeks.last(), "it had finished, so it starts from the beginning")
        assertTrue(player.playing)
    }

    @Test
    fun theBarStepsThroughEveryRecordingThatIsOnNoPage() {
        val (f, c) = setUp()
        val ids = List(3) { clock += 100_000; recordSomething(f, c, count = 1) }
        f.place(c, ids[1])
        c.selectNextLoose()
        val a = c.state.value.selected
        c.selectNextLoose()
        assertEquals(setOf(ids[0], ids[2]), setOf(a, c.state.value.selected))
    }

    @Test
    fun aRecordingPlacedByAnEarlierVersionIsOnItsPageWhenTheNoteOpens() {
        val f = CanvasInputFixture(pageCount = 1)
        val page = f.note.state.pages().single()
        val track = f.note.document.beginAudioTrack(1)
        f.note.document.finishAudioTrack(track, f.note.writeAsset("OggS".encodeToByteArray(), "ogg"), 1_000)
        f.note.document.edit("as saved before") {
            set(track, com.example.noteapp.core.doc.Fields.AUDIO_PAGE, com.example.noteapp.core.oplog.FieldValue.Ref(page))
        }
        val c = NoteAudioController(f.note, f.committer, f.cache, recorder, player, scratch, { clock }, assetFile = { recording })
        assertEquals(page, c.state.value.track!!.placement!!.page)
    }

    @Test
    fun theColourIsKeptInTheNote() {
        val (f, c) = setUp()
        recordSomething(f, c)
        c.setColor(com.example.noteapp.core.doc.AudioColors.ALL[1])
        assertEquals(com.example.noteapp.core.doc.AudioColors.ALL[1], f.note.state.audioTracks().single().color)
    }

    @Test
    fun foldingTheFloatingPlayerIsOnScreenOnlyAndNotWrittenToTheNote() {
        val (f, c) = setUp()
        recordSomething(f, c)
        val revision = f.note.document.revision.value
        c.setCollapsed(true)
        assertTrue(c.state.value.barCollapsed)
        assertEquals(revision, f.note.document.revision.value)
        c.setCollapsed(false)
        assertFalse(c.state.value.barCollapsed)
    }

    @Test
    fun aRecordingBeingMadeIsNeverShownAsPlaced() {
        val (f, c) = setUp()
        recordSomething(f, c)
        f.place(c, c.state.value.selected!!)
        c.startRecording()
        assertFalse(c.state.value.isPlaced)
        c.stopRecording()
    }

    // ---- what must not be lost ---------------------------------------------------------------

    @Test
    fun aRecordingThatCouldNotBeStoredIsKeptAndStoredLater() {
        val (f, c) = setUp()
        c.startRecording()
        recorder.elapsed = 4_000
        // Taken away underneath it, as a full or unmounted disk would: reading it back fails.
        val file = recorder.started!!
        val aside = File(file.parentFile, "aside")
        c.beforeStoring = { file.renameTo(aside) }
        c.stopRecording()
        assertTrue(f.note.state.audioTracks().isEmpty())
        assertTrue("It is kept" in c.state.value.message!!, c.state.value.message)

        c.beforeStoring = {}
        aside.renameTo(file)
        c.release()

        val saved = f.note.state.audioTracks().single()
        assertEquals(4_000L, saved.durationMillis)
        assertEquals("OggS audio", String(f.note.readAsset(saved.asset)))
    }

    @Test
    fun undoDoesNotOfferToBringBackARecordingThatNeverStarted() {
        val (f, c) = setUp()
        recorder.failToStart = true
        val before = f.note.document.undoManager.undoLabel
        c.startRecording()
        assertEquals(before, f.note.document.undoManager.undoLabel)
    }

    @Test
    fun aRecordingDeletedElsewhereStopsPlayingAndLeavesTheBar() {
        val (f, c) = setUp()
        val track = recordSomething(f, c)
        c.play()
        f.note.document.deleteAudioTrack(track)

        c.refreshTracks()

        assertFalse(player.playing)
        assertFalse(c.state.value.playing)
        assertFalse(c.state.value.hasAudio)
        assertNull(c.state.value.selected)
    }
}
