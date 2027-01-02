package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.tools.PenPreset
import com.example.noteapp.core.tools.ToolPalette
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.spokenName
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import kotlin.math.min
import kotlin.math.roundToInt

fun penTag(id: String): String = "pen-$id"
fun sizeButtonTag(index: Int): String = "pen-size-$index"

/** What a pen is called where it stands for itself: its own name, or its kind and colour. */
internal fun PenPreset.title(shown: BrushSpec): String = when {
    id == ToolPalette.NORMAL_ID -> appText(Res.string.pen_normal)
    else -> name ?: (shown.pen.label() + ", " + shown.color.spokenName())
}

/** As TalkBack and VoiceOver read it out on the bar. */
internal fun PenPreset.spoken(shown: BrushSpec): String {
    val what = appText(Res.string.tool_pen_named, shown.pen.label()) + ", " + shown.color.spokenName()
    return if (id == ToolPalette.NORMAL_ID || name != null) title(shown) + ", " + what else what
}

internal fun pointsText(points: Float): String = (points * 10).roundToInt().let { if (it % 10 == 0) "${it / 10}" else "${it / 10}.${it % 10}" }

/** A pen's picture, and under it a line as thick as it writes, up to a limit. */
@Composable
internal fun PenFace(pen: PenPreset, shown: BrushSpec, height: Dp = 34.dp) {
    val edge = if (LocalIsDarkTheme.current) Color(0xFFC3CBD3) else Color(0xFF4A5560)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PenPictureImage(shown.pen, pen.shownPicture, shown.color, Modifier.size(height * 44f / 39f, height))
        Canvas(Modifier.size(height, MAX_LINE)) {
            val width = min(MAX_LINE.toPx() - 1.dp.toPx(), (0.8f + shown.sizePoints * 0.55f).dp.toPx())
            val from = Offset(width, size.height / 2f)
            val to = Offset(size.width - width, size.height / 2f)
            val dash = when (shown.line?.kind) {
                null -> null
                LineKind.DOTS -> PathEffect.dashPathEffect(floatArrayOf(0.1f, width * 2.2f))
                else -> PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx() + width))
            }
            // The thin edge keeps a black line to be seen on a dark bar.
            drawLine(edge, from, to, width + 1.dp.toPx(), StrokeCap.Round, dash, alpha = 0.6f)
            drawLine(Color(shown.color.withAlpha(0xFF).packed), from, to, width, StrokeCap.Round, dash)
        }
    }
}

private val MAX_LINE = 7.dp

/** One pen on the bar. The one in hand stands a little higher and is lit. */
@Composable
internal fun PenChip(pen: PenPreset, shown: BrushSpec, selected: Boolean, onClick: () -> Unit) = Box(
    Modifier
        .size(44.dp, 50.dp)
        .clip(RoundedCornerShape(14.dp))
        .background(if (selected) appColors.selected else Color.Transparent)
        .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        .testTag(penTag(pen.id))
        .semantics { contentDescription = pen.spoken(shown) },
    contentAlignment = Alignment.Center,
) { Box(Modifier.offset(y = if (selected) (-2).dp else 1.dp)) { PenFace(pen, shown) } }

/** Small, middle or big: a dot with its size under it. Grey while there is no pen in hand. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SizeButton(index: Int, points: Float, lit: Boolean, enabled: Boolean, onPick: () -> Unit, onSet: () -> Unit) {
    val color = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        lit -> appColors.onSelected
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        Modifier
            .size(44.dp, 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (lit) appColors.selected else Color.Transparent)
            .combinedClickable(enabled = enabled, role = Role.Button, onLongClick = onSet, onClick = if (lit) onSet else onPick)
            .testTag(sizeButtonTag(index))
            .semantics { contentDescription = appText(Res.string.pen_size_button, sizeName(index), pointsText(points)); selected = lit },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(18.dp), Alignment.Center) { Box(Modifier.size(listOf(6.dp, 11.dp, 17.dp)[index]).clip(CircleShape).background(color)) }
        Text(pointsText(points), Modifier.clearAndSetSemantics {}, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

internal fun sizeName(index: Int): String = appText(listOf(Res.string.pen_size_small, Res.string.pen_size_middle, Res.string.pen_size_big)[index])

/** The cover tape: a roll of it in its colour. */
@Composable
internal fun TapeButton(color: ArgbColor, active: Boolean, onClick: () -> Unit) {
    val edge = if (LocalIsDarkTheme.current) Color(0xFFC3CBD3) else Color(0xFF4A5560)
    val hole = if (active) appColors.selected else appColors.card
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) appColors.selected else Color.Transparent)
            .selectable(selected = active, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = appText(Res.string.tool_tape) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val unit = size.width / 24f
            val middle = Offset(11f * unit, 11f * unit)
            val end = Offset(22f * unit, 19f * unit)
            val tape = Color(color.withAlpha(0xFF).packed)
            // The end that hangs off it, under the roll.
            drawLine(edge, Offset(11f * unit, 18f * unit), end.copy(y = 18f * unit), 5f * unit)
            drawLine(tape, Offset(11f * unit, 18f * unit), end.copy(x = 21f * unit, y = 18f * unit), 3f * unit)
            drawCircle(edge, 10f * unit, middle)
            drawCircle(tape, 9f * unit, middle)
            drawCircle(edge, 4.5f * unit, middle)
            drawCircle(hole, 3.5f * unit, middle)
        }
    }
}
