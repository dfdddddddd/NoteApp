package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.GestureSettings
import com.example.noteapp.language.appText
import com.example.noteapp.language.decimalText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.ChoicePills
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

const val SCRIBBLE_CHOICES_TAG: String = "gesture-scribble"
const val DOUBLE_TAP_CHOICES_TAG: String = "gesture-double-tap"
const val DOUBLE_TAP_DISTANCE_TAG: String = "gesture-double-tap-distance"
const val DOUBLE_TAP_TIME_TAG: String = "gesture-double-tap-time"

/**
 * What a scribble over text, and a double-tap, do.
 *
 * Both are *Off* until chosen, and the text says what each costs rather than only what it offers.
 * A gesture that edits text is the one a user should switch on knowing what it is, and the line
 * between "scribbling something out" and "shading it in" is one the app cannot see.
 */
@Composable
fun GestureSettingsSection(
    gestures: GestureSettings,
    onChange: (GestureSettings) -> Unit,
) {
    GestureChoices(
        title = stringResource(Res.string.gesture_scribble),
        detail = stringResource(Res.string.gesture_scribble_detail),
        options = listOf(
            GestureAction.OFF to stringResource(Res.string.off),
            GestureAction.REMOVE to stringResource(Res.string.gesture_erase),
        ),
        // A settings file from an earlier version can hold "select" here, which reads as off.
        selected = gestures.effectiveScribble,
        tag = SCRIBBLE_CHOICES_TAG,
        onSelect = { onChange(gestures.copy(scribble = it)) },
    )

    GestureChoices(
        title = stringResource(Res.string.gesture_double_tap),
        detail = stringResource(Res.string.gesture_double_tap_detail),
        options = listOf(
            GestureAction.OFF to stringResource(Res.string.off),
            GestureAction.SELECT to stringResource(Res.string.action_select),
            GestureAction.REMOVE to stringResource(Res.string.action_remove),
            GestureAction.TOGGLE_ERASER to stringResource(Res.string.gesture_toggle_eraser),
        ),
        selected = gestures.doubleTap,
        tag = DOUBLE_TAP_CHOICES_TAG,
        onSelect = { onChange(gestures.copy(doubleTap = it)) },
    )

    DoubleTapDistance(
        millimetres = gestures.doubleTapSlopMm,
        enabled = gestures.doubleTap != GestureAction.OFF,
        onChange = { onChange(gestures.copy(doubleTapSlopMm = it)) },
    )

    DoubleTapTime(
        millis = gestures.doubleTapWindowMillis,
        enabled = gestures.doubleTap != GestureAction.OFF,
        onChange = { onChange(gestures.copy(doubleTapWindowMillis = it)) },
    )
}

/**
 * The longest gap between the pen's two taps.
 *
 * The other half of the distance above it: that one is about how steady the hand is, this one is
 * about how fast it taps. Same shape, and disabled for the same reason while double-tap is off.
 */
@Composable
private fun DoubleTapTime(
    millis: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
) {
    val shown = millis.coerceIn(
        GestureSettings.MIN_WINDOW_MILLIS,
        GestureSettings.MAX_WINDOW_MILLIS,
    )
    Column(modifier = Modifier.padding(vertical = 10.dp)) {
        Text(
            stringResource(Res.string.gesture_gap, shown),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            stringResource(Res.string.gesture_gap_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = shown.toFloat(),
            onValueChange = { onChange(roundToFifty(it)) },
            valueRange = GestureSettings.MIN_WINDOW_MILLIS.toFloat()..
                GestureSettings.MAX_WINDOW_MILLIS.toFloat(),
            steps = TIME_SLIDER_STEPS,
            enabled = enabled,
            modifier = Modifier.testTag(DOUBLE_TAP_TIME_TAG).semantics { contentDescription = appText(Res.string.gesture_gap, shown); stateDescription = "$shown ms" },
        )
    }
}

/** Fifty-millisecond steps: finer than a person can tell apart by feel. */
private fun roundToFifty(value: Float): Int = ((value / 50f).roundToInt() * 50)

private val TIME_SLIDER_STEPS: Int =
    (GestureSettings.MAX_WINDOW_MILLIS - GestureSettings.MIN_WINDOW_MILLIS) / 50 - 1

/**
 * How far apart the pen's two taps may land.
 *
 * A slider because it is the number a hand disagrees about: too small and a double-tap that
 * wanders is two dots, too large and two quick dots become a double-tap. Disabled while double-tap
 * is off rather than hidden, so it does not appear and disappear as the choice above it changes -
 * and so the user can see that it exists before they need it.
 */
@Composable
private fun DoubleTapDistance(
    millimetres: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    val shown = millimetres.coerceIn(GestureSettings.MIN_SLOP_MM, GestureSettings.MAX_SLOP_MM)
    Column(modifier = Modifier.padding(vertical = 10.dp)) {
        Text(
            stringResource(Res.string.gesture_reach, decimalText(shown)),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            stringResource(Res.string.gesture_reach_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = shown,
            onValueChange = { onChange(roundToHalf(it)) },
            valueRange = GestureSettings.MIN_SLOP_MM..GestureSettings.MAX_SLOP_MM,
            // Half-millimetre steps: finer than a hand can tell apart, coarse enough to land on.
            steps = SLIDER_STEPS,
            enabled = enabled,
            modifier = Modifier.testTag(DOUBLE_TAP_DISTANCE_TAG).semantics { contentDescription = appText(Res.string.gesture_reach, decimalText(shown)); stateDescription = decimalText(shown) + " mm" },
        )
    }
}

private fun roundToHalf(value: Float): Float = (value * 2f).roundToInt() / 2f

/** Half-millimetre steps across the range, less the two ends a slider counts itself. */
private val SLIDER_STEPS: Int =
    ((GestureSettings.MAX_SLOP_MM - GestureSettings.MIN_SLOP_MM) / 0.5f).toInt() - 1

@Composable
internal fun <T> GestureChoices(
    title: String,
    detail: String,
    options: List<Pair<T, String>>,
    selected: T,
    tag: String,
    onSelect: (T) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 10.dp).testTag(tag)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        ChoicePills(options = options, selected = selected, onSelect = onSelect, modifier = Modifier.padding(top = 4.dp))
    }
}
