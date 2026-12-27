package com.example.noteapp.ui.note.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.noteapp.audio.AudioUiState
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.AudioColors
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.ColourSwatch
import com.example.noteapp.ui.components.LARGE_TEXT
import com.example.noteapp.ui.components.spokenNames
import org.jetbrains.compose.resources.stringResource

const val AUDIO_BAR_TAG: String = "audio-bar"
const val AUDIO_RECORDING_TAG: String = "audio-recording"
const val AUDIO_STOP_TAG: String = "audio-stop"
const val AUDIO_PLAY_TAG: String = "audio-play"
const val AUDIO_SEEK_TAG: String = "audio-seek"
const val AUDIO_REPLAY_TAG: String = "audio-replay"
const val AUDIO_TAP_TAG: String = "audio-tap-to-jump"
const val AUDIO_DELETE_TAG: String = "audio-delete"
const val AUDIO_TIME_TAG: String = "audio-time"
const val AUDIO_COLLAPSE_TAG: String = "audio-collapse"
const val AUDIO_EXPAND_TAG: String = "audio-expand"
const val AUDIO_ADD_TO_NOTE_TAG: String = "audio-add-to-note"
const val AUDIO_REMOVE_FROM_NOTE_TAG: String = "audio-remove-from-note"
const val AUDIO_NEXT_TAG: String = "audio-next"
const val AUDIO_PILL_TAG: String = "audio-pill"
fun audioColorTag(index: Int): String = "audio-color-$index"

/** "2:05" or "1:02:05". */
fun formatAudioTime(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "$m:${s.toString().padStart(2, '0')}"
}

/** Everything the player can ask for, so the composables take one thing rather than a dozen lambdas. */
class AudioActions(
    val onStop: () -> Unit = {},
    val onPlayPause: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onReplay: (Boolean) -> Unit = {},
    val onTapToJump: (Boolean) -> Unit = {},
    val onDelete: () -> Unit = {},
    val onCollapse: (Boolean) -> Unit = {},
    val onAddToNote: () -> Unit = {},
    val onRemoveFromNote: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onColor: (ArgbColor?) -> Unit = {},
)

private fun AudioUiState.tint(): Color =
    track?.color?.let { Color(it.packed) } ?: Color.Unspecified

/**
 * The player while it floats over the screen: stop and a clock while recording; afterwards play, a
 * position slider, the two ways of using the writing as an index, and the way to add it to the
 * note. Folds to a pill.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioBar(
    state: AudioUiState,
    actions: AudioActions,
    modifier: Modifier = Modifier,
) {
    if (!state.showsBar) return
    val tint = state.tint()
    Surface(
        modifier = modifier.testTag(AUDIO_BAR_TAG),
        shape = RoundedCornerShape(16.dp),
        color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.surfaceContainer else tint,
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
    ) {
        when {
            state.recording -> FlowRow(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(Res.string.audio_recording), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(AUDIO_RECORDING_TAG))
                Text(formatAudioTime(state.elapsedMillis), modifier = Modifier.testTag(AUDIO_TIME_TAG))
                TextButton(onClick = actions.onStop, modifier = Modifier.testTag(AUDIO_STOP_TAG)) { Text(stringResource(Res.string.audio_stop)) }
            }

            state.barCollapsed -> Pill(state, actions)

            else -> Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                PlayerRow(state, actions, collapsible = true)
                FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.replay,
                        onClick = { actions.onReplay(!state.replay) },
                        label = { Text(stringResource(Res.string.audio_replay)) },
                        modifier = Modifier.testTag(AUDIO_REPLAY_TAG),
                    )
                    FilterChip(
                        selected = state.tapToJump,
                        onClick = { actions.onTapToJump(!state.tapToJump) },
                        label = { Text(stringResource(Res.string.audio_tap_to_listen)) },
                        modifier = Modifier.testTag(AUDIO_TAP_TAG),
                    )
                }
                // Wraps: on a phone all of this is wider than the screen, and what ran off it could not be pressed.
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    if (state.isPlaced) {
                        // Colour, lock and delete are in the menu over the recording itself.
                        TextButton(onClick = actions.onRemoveFromNote, modifier = Modifier.testTag(AUDIO_REMOVE_FROM_NOTE_TAG)) { Text(stringResource(Res.string.audio_off_page)) }
                        return@FlowRow
                    }
                    TextButton(onClick = actions.onAddToNote, modifier = Modifier.testTag(AUDIO_ADD_TO_NOTE_TAG)) { Text(stringResource(Res.string.audio_onto_page)) }
                    Colors(state, actions)
                    TextButton(onClick = actions.onDelete, modifier = Modifier.testTag(AUDIO_DELETE_TAG)) {
                        Text(stringResource(Res.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                    val loose = state.loose
                    if (loose.size > 1) {
                        TextButton(onClick = actions.onNext, modifier = Modifier.testTag(AUDIO_NEXT_TAG)) {
                            Text(stringResource(Res.string.audio_which, loose.indexOfFirst { it.id == state.selected } + 1, loose.size))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(state: AudioUiState, actions: AudioActions) {
    Row(
        Modifier.clickable(onClickLabel = stringResource(Res.string.audio_open_player), role = Role.Button) { actions.onCollapse(false) }
            .heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 8.dp).testTag(AUDIO_PILL_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val playing = state.playing
        Text(if (playing) "❚❚" else "▶", Modifier.clearAndSetSemantics { contentDescription = appText(if (playing) Res.string.audio_playing else Res.string.audio_paused) })
        Text(formatAudioTime(state.positionMillis) + " / " + formatAudioTime(state.durationMillis), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun PlayerRow(state: AudioUiState, actions: AudioActions, collapsible: Boolean) {
    val seek = @Composable { modifier: Modifier ->
        Slider(
            value = if (state.durationMillis > 0) state.positionMillis.toFloat() / state.durationMillis else 0f,
            onValueChange = { actions.onSeek((it * state.durationMillis).toLong()) },
            modifier = modifier.testTag(AUDIO_SEEK_TAG).semantics {
                contentDescription = appText(Res.string.audio_position)
                stateDescription = formatAudioTime(state.positionMillis)
            },
        )
    }
    // Large text would leave the slider no width between its neighbours: then it has a line of its own.
    val alone = LocalDensity.current.fontScale > LARGE_TEXT
    if (alone) seek(Modifier.fillMaxWidth())
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = actions.onPlayPause, modifier = Modifier.testTag(AUDIO_PLAY_TAG)) {
            Text(if (state.playing) stringResource(Res.string.audio_pause) else stringResource(Res.string.audio_play))
        }
        if (!alone) seek(Modifier.weight(1f))
        Text(
            "${formatAudioTime(state.positionMillis)} / ${formatAudioTime(state.durationMillis)}",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag(AUDIO_TIME_TAG),
        )
        if (collapsible) {
            TextButton(onClick = { actions.onCollapse(true) }, modifier = Modifier.testTag(AUDIO_COLLAPSE_TAG)) { Text(stringResource(Res.string.audio_fold)) }
        }
    }
}

/** Swatches for the recording's colour, and one for the default. */
@Composable
private fun Colors(state: AudioUiState, actions: AudioActions) {
    val current = state.track?.color
    val names = remember { AudioColors.ALL.spokenNames() }
    FlowRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // The default first, so a colour can always be taken back off.
        ColourSwatch(stringResource(Res.string.audio_no_colour), AudioColors.DEFAULT, current == null, Modifier.testTag(audioColorTag(-1))) { actions.onColor(null) }
        AudioColors.ALL.forEachIndexed { index, color ->
            ColourSwatch(names[index], color, current == color, Modifier.testTag(audioColorTag(index))) { actions.onColor(color) }
        }
    }
}
