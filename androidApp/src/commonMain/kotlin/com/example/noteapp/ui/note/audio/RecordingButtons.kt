package com.example.noteapp.ui.note.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import com.example.noteapp.audio.AudioUiState
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.AudioTrack
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.graphics.restore
import com.example.noteapp.graphics.save
import com.example.noteapp.graphics.scale
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

fun recordingButtonTag(id: ObjectId): String = "recording-play-${id.value}"
fun recordingLiveTag(id: ObjectId): String = "recording-live-${id.value}"

/**
 * The play buttons of the recordings on the pages, and the live face of the one in use.
 *
 * Only the round button is a control. It plays whatever tool is in hand - a pen should not have to
 * be put down to listen - while the rest of the recording belongs to the canvas, where a tap
 * selects it and the pen writes over it, exactly as with a picture.
 *
 * Follows the page in the layout phase, as the object handles do, so a pan does not recompose.
 */
@Composable
fun RecordingButtons(
    /** The recordings whose button can be reached: one lying under a picture has none to press. */
    recordings: List<AudioTrack>,
    state: AudioUiState,
    layout: CanvasLayout,
    viewportOf: () -> Viewport?,
    onPlayPause: (ObjectId) -> Unit,
) {
    if (recordings.isEmpty()) return
    Box(Modifier.fillMaxSize()) {
        for (recording in recordings) {
            val placement = recording.placement ?: continue
            val bounds = placement.transform.bounds
            key(recording.id) {
                val inUse = state.selected == recording.id && !state.recording
                val playing = inUse && state.playing
                if (inUse && (playing || state.positionMillis > 0L)) {
                    val painter = remember { RecordingPainter() }
                    Canvas(Modifier.over(bounds, placement.page, layout, viewportOf).testTag(recordingLiveTag(recording.id))) {
                        val scale = size.width / bounds.width
                        drawIntoCanvas {
                            val native = it.nativeCanvas
                            native.save()
                            native.scale(scale, scale)
                            painter.draw(native, RectPt(0f, 0f, bounds.width, bounds.height), recording, playing, state.positionMillis)
                            native.restore()
                        }
                    }
                }
                Box(
                    Modifier
                        .over(RecordingLayout.button(bounds), placement.page, layout, viewportOf)
                        .testTag(recordingButtonTag(recording.id))
                        .semantics {
                            contentDescription =
                                appText(if (playing) Res.string.recording_pause_named else Res.string.recording_play_named, formatAudioTime(recording.durationMillis))
                        }
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onPlayPause(recording.id) },
                )
            }
        }
    }
}

/** Lays this out exactly over [bounds] of [page], wherever the viewport has it. */
internal fun Modifier.over(bounds: RectPt, page: ObjectId, layout: CanvasLayout, viewportOf: () -> Viewport?): Modifier =
    layout { measurable, constraints ->
        val viewport = viewportOf()
        val placed = layout.page(page)
        if (viewport == null || placed == null) {
            measurable.measure(Constraints.fixed(0, 0))
            return@layout layout(0, 0) {}
        }
        val left = viewport.toScreenX(placed.toCanvasX(bounds.left))
        val top = viewport.toScreenY(placed.toCanvasY(bounds.top))
        // Capped: at 800% a recording can be several screens wide, and constraints have a limit.
        val width = (bounds.width * viewport.scale).roundToInt().coerceIn(0, MAX_EXTENT_PX)
        val height = (bounds.height * viewport.scale).roundToInt().coerceIn(0, MAX_EXTENT_PX)
        val content = measurable.measure(Constraints.fixed(width, height))
        layout(constraints.constrainWidth(width), constraints.constrainHeight(height)) {
            content.place(left.roundToInt(), top.roundToInt())
        }
    }

private fun Constraints.constrainWidth(width: Int) = width.coerceIn(minWidth, maxWidth)
private fun Constraints.constrainHeight(height: Int) = height.coerceIn(minHeight, maxHeight)

private const val MAX_EXTENT_PX = 30_000
