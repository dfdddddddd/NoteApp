package com.example.noteapp.ui.settings

import androidx.compose.runtime.Composable
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.StylusSettings
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.RowLine
import com.example.noteapp.ui.components.SwitchRow
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

const val PENCIL_SQUEEZE_TAG: String = "pencil-squeeze"
const val PENCIL_TAP_TAG: String = "pencil-tap"

/** What can be done in an instant. */
private val AT_ONCE: List<Pair<StylusButtonAction, StringResource>> = listOf(
    StylusButtonAction.TOGGLE_PEN_ERASER to Res.string.gesture_toggle_eraser,
    StylusButtonAction.UNDO to Res.string.action_undo,
    StylusButtonAction.REDO to Res.string.action_redo,
    StylusButtonAction.LASSO to Res.string.pencil_lasso,
    StylusButtonAction.LAST_PEN to Res.string.pencil_last_pen,
)

/** What an Apple Pencil does when it is squeezed or tapped, and whether it is felt. Shown on an iPad only. */
@Composable
fun PencilSettingsSection(stylus: StylusSettings, onChange: (StylusSettings) -> Unit) {
    val off = StylusButtonAction.NONE to Res.string.off
    GestureChoices(
        title = stringResource(Res.string.pencil_squeeze),
        detail = stringResource(Res.string.pencil_squeeze_detail),
        // Only a squeeze lasts, so only it can erase for as long as it does.
        options = (listOf(off, StylusButtonAction.ERASER to Res.string.pencil_erase_held) + AT_ONCE).map { (action, name) -> action to stringResource(name) },
        selected = stylus.squeezeAction,
        tag = PENCIL_SQUEEZE_TAG,
        onSelect = { onChange(stylus.copy(squeezeAction = it)) },
    )
    RowLine()
    GestureChoices(
        title = stringResource(Res.string.pencil_tap),
        detail = stringResource(Res.string.pencil_tap_detail),
        options = (listOf(off) + AT_ONCE).map { (action, name) -> action to stringResource(name) },
        selected = stylus.sideTapAction,
        tag = PENCIL_TAP_TAG,
        onSelect = { onChange(stylus.copy(sideTapAction = it)) },
    )
    RowLine()
    SwitchRow(
        stringResource(Res.string.pencil_vibration), stylus.vibrates, { onChange(stylus.copy(vibrates = it)) },
        detail = stringResource(Res.string.pencil_vibration_detail),
    )
}
