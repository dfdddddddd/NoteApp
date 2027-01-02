package com.example.noteapp.ui.note.audio

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.noteapp.audio.AudioUiState
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.AudioColors
import com.example.noteapp.core.doc.AudioPlacement
import com.example.noteapp.core.doc.AudioTrack
import com.example.noteapp.core.doc.Transform
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class AudioBarTest {
    @get:Rule val compose = createComposeRule()
    private val log = mutableListOf<String>()
    private val track = AudioTrack(ObjectId("trackAAAAAAAAAAA"), "a".repeat(64) + ".ogg", 125_000, 0)

    private fun show(state: AudioUiState) {
        compose.setContent {
            AudioBar(state, actions())
        }
    }

    private fun actions() = AudioActions(
        onStop = { log += "stop" }, onPlayPause = { log += "playpause" }, onSeek = { log += "seek=$it" },
        onReplay = { log += "replay=$it" }, onTapToJump = { log += "tap=$it" }, onDelete = { log += "delete" },
        onCollapse = { log += "collapse=$it" }, onAddToNote = { log += "add" }, onRemoveFromNote = { log += "remove" },
        onNext = { log += "next" }, onColor = { log += "color=${it?.let { c -> AudioColors.ALL.indexOf(c) }}" },
    )

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun timeIsShownTheWayPeopleReadIt() {
        assertEquals("0:00", formatAudioTime(0))
        assertEquals("2:05", formatAudioTime(125_000))
        assertEquals("1:02:05", formatAudioTime(3_725_000))
        assertEquals("0:00", formatAudioTime(-5))
    }

    @Test
    fun nothingShowsWithNoRecordingAndNothingBeingRecorded() {
        show(AudioUiState())
        assertEquals(0, count(AUDIO_BAR_TAG))
    }

    @Test
    fun whileRecordingItShowsAClockAndStop() {
        show(AudioUiState(recording = true, elapsedMillis = 65_000))
        compose.onNodeWithTag(AUDIO_TIME_TAG).assertTextContains("1:05")
        compose.onNodeWithTag(AUDIO_STOP_TAG).performClick()
        assertEquals(listOf("stop"), log)
        assertEquals(0, count(AUDIO_PLAY_TAG), "no playback controls while recording")
    }

    @Test
    fun withARecordingItOffersPlaySeekReplayTapAndDelete() {
        show(AudioUiState(tracks = listOf(track), selected = track.id, durationMillis = 125_000, positionMillis = 5_000))
        compose.onNodeWithTag(AUDIO_TIME_TAG).assertTextContains("0:05 / 2:05")
        compose.onNodeWithTag(AUDIO_PLAY_TAG).performClick()
        compose.onNodeWithTag(AUDIO_REPLAY_TAG).performClick()
        compose.onNodeWithTag(AUDIO_TAP_TAG).performClick()
        compose.onNodeWithTag(AUDIO_DELETE_TAG).performClick()
        assertEquals(listOf("playpause", "replay=true", "tap=true", "delete"), log)
    }

    @Test
    fun theButtonSaysPauseWhilePlayingAndTheChipsShowWhatIsOn() {
        show(AudioUiState(tracks = listOf(track), selected = track.id, durationMillis = 125_000, playing = true, replay = true, tapToJump = true))
        compose.onNodeWithTag(AUDIO_PLAY_TAG).assertTextContains("Pause")
        compose.onNodeWithTag(AUDIO_REPLAY_TAG).performClick()
        compose.onNodeWithTag(AUDIO_TAP_TAG).performClick()
        assertEquals(listOf("replay=false", "tap=false"), log, "pressing an active chip turns it off")
    }

    // ---- fold, add to note, colour -----------------------------------------------------------

    @Test
    fun theFoldButtonAsksToFold() {
        show(AudioUiState(tracks = listOf(track), selected = track.id, durationMillis = 125_000))
        compose.onNodeWithTag(AUDIO_COLLAPSE_TAG).performClick()
        assertEquals(listOf("collapse=true"), log)
    }

    @Test
    fun aFoldedPlayerIsAPillWithTheTimeAndTappingItOpensItAgain() {
        show(AudioUiState(tracks = listOf(track), selected = track.id, durationMillis = 125_000, positionMillis = 5_000, barCollapsed = true))
        assertEquals(0, count(AUDIO_SEEK_TAG), "no slider while folded")
        compose.onNodeWithTag(AUDIO_PILL_TAG).assertTextContains("0:05 / 2:05", substring = true)
        compose.onNodeWithTag(AUDIO_PILL_TAG).performClick()
        assertEquals(listOf("collapse=false"), log)
    }

    @Test
    fun addToNoteAndColourAreOfferedAndReported() {
        show(AudioUiState(tracks = listOf(track), selected = track.id, durationMillis = 125_000))
        compose.onNodeWithTag(AUDIO_ADD_TO_NOTE_TAG).performClick()
        compose.onNodeWithTag(audioColorTag(2)).performClick()
        compose.onNodeWithTag(audioColorTag(-1)).performClick()
        assertEquals(listOf("add", "color=2", "color=null"), log)
    }

    // ---- on the page --------------------------------------------------------------------------

    private val placed = track.copy(placement = AudioPlacement(ObjectId("pageAAAAAAAAAAAA"), Transform(10f, 20f, 168f, 40f)))
    private val onPage = AudioUiState(tracks = listOf(placed), selected = placed.id, durationMillis = 125_000)

    @Test
    fun aRecordingOnThePageNeedsNoBar() {
        show(onPage)
        assertEquals(0, count(AUDIO_BAR_TAG), "it has its own button there")
    }

    @Test
    fun selectingItOnThePageBringsUpThePlayerWithTheWayOff() {
        show(onPage.copy(selectedOnPage = true))
        assertEquals(1, count(AUDIO_SEEK_TAG))
        assertEquals(0, count(AUDIO_ADD_TO_NOTE_TAG))
        assertEquals(0, count(AUDIO_DELETE_TAG), "the menu over it has delete")
        compose.onNodeWithTag(AUDIO_REMOVE_FROM_NOTE_TAG).performClick()
        assertEquals(listOf("remove"), log)
    }

    @Test
    fun theBarStaysWhileAnythingInItIsOnSoThatItCanBeTurnedOff() {
        for (state in listOf(onPage.copy(playing = true), onPage.copy(replay = true), onPage.copy(tapToJump = true))) {
            assertEquals(true, state.showsBar)
        }
        assertEquals(false, onPage.showsBar)
        assertEquals(true, onPage.copy(recording = true).showsBar)
    }

    @Test
    fun withSeveralRecordingsOnNoPageAllCanBeReached() {
        val other = track.copy(id = ObjectId("trackBBBBBBBBBBB"))
        show(AudioUiState(tracks = listOf(track, placed.copy(id = ObjectId("trackCCCCCCCCCCC")), other), selected = other.id, durationMillis = 125_000))
        compose.onNodeWithTag(AUDIO_NEXT_TAG).assertTextContains("2 of 2", substring = true)
        compose.onNodeWithTag(AUDIO_NEXT_TAG).performClick()
        assertEquals(listOf("next"), log)
    }

    @Test
    fun aSingleRecordingHasNoNext() {
        show(AudioUiState(tracks = listOf(track), selected = track.id, durationMillis = 125_000))
        assertEquals(0, count(AUDIO_NEXT_TAG))
    }

    /** The colour is the recording's on the page. Behind the player's buttons it made some of them hard to see. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun thePlayerLooksTheSameWhateverTheRecordingsColour() {
        val state = androidx.compose.runtime.mutableStateOf(AudioUiState())
        lateinit var view: android.view.View
        compose.setContent { view = androidx.compose.ui.platform.LocalView.current; AudioBar(state.value, actions()) }
        for (folded in listOf(false, true)) {
            val behind = (listOf(null) + AudioColors.ALL).map { color ->
                state.value = AudioUiState(tracks = listOf(track.copy(color = color)), selected = track.id, durationMillis = 125_000, barCollapsed = folded)
                compose.waitForIdle()
                val at = compose.onNodeWithTag(AUDIO_BAR_TAG).fetchSemanticsNode().boundsInRoot
                val picture = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(picture))
                picture.getPixel(at.center.x.toInt(), at.top.toInt() + 4)
            }
            assertEquals(1, behind.toSet().size, "folded: $folded")
            assertEquals(255, android.graphics.Color.alpha(behind[0]))
        }
    }
}
