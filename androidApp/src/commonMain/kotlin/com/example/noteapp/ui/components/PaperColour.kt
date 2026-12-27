package com.example.noteapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.ColorMath
import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.doc.isLightPaper
import com.example.noteapp.language.shownName
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.note.tools.ColorPicker
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

const val PAPER_COLOUR_OWN_TAG: String = "paper-colour-own"
fun paperColourTag(name: String): String = "paper-colour-$name"

/**
 * The colour of the paper: the named ones, and one of your own from a picker that opens underneath.
 *
 * Dragging over the picker gives a colour for every place the finger passes. With [settleMillis] only
 * one it rests on is handed on, which is what a note wants: each is an undo step and a line in its file.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaperColourChoice(color: ArgbColor, onPick: (ArgbColor) -> Unit, modifier: Modifier = Modifier, settleMillis: Long = 0) {
    var draft by remember { mutableStateOf<ArgbColor?>(null) }
    var picking by remember { mutableStateOf(false) }
    val shown = draft ?: color
    val latest by rememberUpdatedState(onPick)
    LaunchedEffect(draft, color) {
        val wanted = draft ?: return@LaunchedEffect
        if (wanted != color) {
            delay(settleMillis)
            latest(wanted)
        } else {
            draft = null
        }
    }
    val unsent by rememberUpdatedState(draft?.takeIf { it != color })
    DisposableEffect(Unit) { onDispose { unsent?.let { latest(it) } } }

    val named = PaperColors.PRESETS.any { it.color == shown }
    Column(modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (choice in PaperColors.PRESETS) {
                ColourSwatch(choice.shownName(), choice.color, chosen = choice.color == shown, Modifier.testTag(paperColourTag(choice.name))) {
                    draft = null
                    onPick(choice.color)
                }
            }
            ColourSwatch(stringResource(Res.string.paper_own_colour), shown.takeIf { !named }, chosen = !named, Modifier.testTag(PAPER_COLOUR_OWN_TAG)) { picking = !picking }
        }
        if (picking) {
            ColorPicker(
                color = shown, recentColors = emptyList(), onColorChange = { draft = it.withAlpha(0xFF) },
                modifier = Modifier.padding(top = 12.dp), opaque = true,
            )
        }
        val hint = when {
            !shown.isLightPaper -> stringResource(Res.string.paper_hint_dark)
            shown == ArgbColor.WHITE -> stringResource(Res.string.paper_hint_white)
            else -> null
        }
        if (hint != null) {
            Text(
                hint, Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A round sample of a colour; with none, all of them. One that cannot be seen is a dash. */
@Composable
fun ColourSwatch(name: String, color: ArgbColor?, chosen: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val fill = if (color != null) Modifier.background(Color(color.packed)) else Modifier.background(EVERY_COLOUR)
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name }
            .then(if (chosen) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
            .padding(4.dp)
            .clip(CircleShape)
            .then(fill)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (color?.alpha == 0) AppIcon(Res.drawable.ic_horizontal_rule, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
        else if (chosen && color != null) AppIcon(Res.drawable.ic_check, null, Modifier.size(18.dp), tint = Color(ColorMath.contrastingInk(color).packed))
    }
}

private val EVERY_COLOUR = Brush.sweepGradient(
    (0..6).map { Color(ColorMath.fromHsv(it * 60f, 0.55f, 1f).packed) },
)
