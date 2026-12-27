package com.example.noteapp.ui.note.audio

import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.noteapp.audio.AudioUiState
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.AudioPlacement
import com.example.noteapp.core.doc.AudioTrack
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.ink.Viewport
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The play buttons over the recordings on a page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h900dp-mdpi")
class RecordingButtonsTest {
    @get:Rule val compose = createComposeRule()

    private val page = ObjectId("pageAAAAAAAAAAAA")
    private val layout = CanvasLayout.of(CanvasMode.PAGED, listOf(PageDescriptor(page, PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK)))
    private val first = track("trackAAAAAAAAAAA", 50f, 80f)
    private val second = track("trackBBBBBBBBBBB", 50f, 200f)
    private val pressed = mutableListOf<ObjectId>()

    private fun track(id: String, x: Float, y: Float) = AudioTrack(
        ObjectId(id), "a".repeat(64) + ".ogg", 125_000, 0,
        placement = AudioPlacement(page, Transform(x, y, 168f, 40f)),
    )

    private fun show(state: AudioUiState = AudioUiState(), viewport: Viewport? = Viewport(1f)) = compose.setContent {
        RecordingButtons(listOf(first, second), state, layout, { viewport }, { pressed += it })
    }

    private fun live(track: AudioTrack) = compose.onAllNodes(hasTestTag(recordingLiveTag(track.id))).fetchSemanticsNodes().size

    @Test
    fun everyRecordingHasAButtonOfItsOwn() {
        show()
        compose.onNodeWithTag(recordingButtonTag(second.id)).performClick()
        compose.onNodeWithTag(recordingButtonTag(first.id)).performClick()
        assertEquals(listOf(second.id, first.id), pressed)
    }

    @Test
    fun theButtonSitsOnTheRecordingAndGrowsWithTheZoom() {
        show(viewport = Viewport(scale = 2f, offsetXPx = 30f, offsetYPx = -40f))
        val bounds = compose.onNodeWithTag(recordingButtonTag(first.id)).getUnclippedBoundsInRoot()
        // The page's own margin on the canvas is part of where the recording is.
        val x = 30f + 2f * layout.page(page)!!.toCanvasX(50f)
        val y = -40f + 2f * layout.page(page)!!.toCanvasY(80f)
        assertEquals(x, bounds.left.value, 1f)
        assertEquals(y, bounds.top.value, 1f)
        assertEquals(80.dp, bounds.right - bounds.left)
        assertEquals(80.dp, bounds.bottom - bounds.top)
    }

    @Test
    fun onlyTheRecordingInUseIsDrawnLive() {
        show(AudioUiState(tracks = listOf(first, second), selected = second.id, playing = true, positionMillis = 5_000, durationMillis = 125_000))
        assertEquals(0, live(first))
        assertEquals(1, live(second))
        compose.onNodeWithTag(recordingButtonTag(second.id)).assertContentDescriptionContains("Pause", substring = true)
        compose.onNodeWithTag(recordingButtonTag(first.id)).assertContentDescriptionContains("Play recording", substring = true)
    }

    @Test
    fun atRestTheCanvasDrawsItAndNothingIsDrawnOver() {
        show(AudioUiState(tracks = listOf(first, second), selected = first.id, durationMillis = 125_000))
        assertEquals(0, live(first))
    }

    @Test
    fun withNoViewportYetNothingFails() {
        show(viewport = null)
        assertEquals(1, compose.onAllNodes(hasTestTag(recordingButtonTag(first.id))).fetchSemanticsNodes().size)
    }
}
