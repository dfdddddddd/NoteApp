package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.ColorMath
import com.example.noteapp.core.tools.ToolPalette
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.ColourSwatch
import com.example.noteapp.ui.components.spokenName
import com.example.noteapp.ui.components.spokenNames
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

const val COLOUR_SQUARE_TAG: String = "colour-square"
const val HUE_STRIP_TAG: String = "hue-strip"
fun colourChannelTag(name: String): String = "colour-channel-$name"

/**
 * The full colour picker: saturation/value square, hue strip, opacity strip, hex entry, swatches
 * and recently used colours.
 *
 * All of the conversion maths lives in [ColorMath] in shared code, so this file is layout and
 * gesture handling only - and the picker behaves identically on every platform that reuses it.
 */
@Composable
fun ColorPicker(
    color: ArgbColor,
    recentColors: List<ArgbColor>,
    onColorChange: (ArgbColor) -> Unit,
    modifier: Modifier = Modifier,
    /** For what is never see-through and comes with colours of its own: paper, and folders. */
    opaque: Boolean = false,
) {
    // Hue is kept in local state rather than derived from the colour, because a fully desaturated
    // or black colour has no hue to recover - and resetting the strip to red every time the user
    // dragged value to zero would be maddening.
    var hue by remember { mutableStateOf(ColorMath.toHsv(color).hue) }
    val hsv = ColorMath.toHsv(color)
    // A colour that came from elsewhere - typed, or a swatch - brings its hue along, if it has one.
    var made by remember { mutableStateOf(color) }
    if (color != made) {
        made = color
        if (hsv.saturation > 0f && hsv.value > 0f) hue = hsv.hue
    }
    val dragged = { picked: ArgbColor ->
        made = picked
        onColorChange(picked)
    }
    var hexText by remember(color.packed) { mutableStateOf(if (opaque) "#" + color.toHex().takeLast(6) else color.toHex()) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SaturationValueSquare(
            hue = hue,
            saturation = hsv.saturation,
            value = hsv.value,
            said = color.spokenName(),
            onChange = { saturation, value ->
                dragged(ColorMath.fromHsv(hue, saturation, value, color.alpha))
            },
            modifier = Modifier.fillMaxWidth().height(180.dp).testTag(COLOUR_SQUARE_TAG),
        )

        HueStrip(
            hue = hue,
            onChange = { newHue ->
                hue = newHue
                // White and grey have no hue to change, so paper that is one of them takes a light tint.
                val saturation = if (opaque && hsv.saturation == 0f) 0.25f else hsv.saturation
                dragged(ColorMath.fromHsv(newHue, saturation, hsv.value, color.alpha))
            },
            modifier = Modifier.fillMaxWidth().height(STRIP_HEIGHT).testTag(HUE_STRIP_TAG),
        )

        if (!opaque) OpacityStrip(
            color = color,
            onChange = { alpha -> onColorChange(color.withAlpha(alpha)) },
            modifier = Modifier.fillMaxWidth().height(STRIP_HEIGHT).testTag(OPACITY_STRIP_TAG),
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(color.packed))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            OutlinedTextField(
                value = hexText,
                onValueChange = { typed ->
                    hexText = typed
                    // Accepted only once it parses, so half-typed input does not reset the colour.
                    runCatching { ArgbColor.parse(typed) }.getOrNull()?.let(onColorChange)
                },
                label = { Text(stringResource(Res.string.colour_hex)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChannelField("R", stringResource(Res.string.colour_red_part), color.red, Modifier.weight(1f)) { dragged(ArgbColor.of(color.alpha, it, color.green, color.blue)) }
            ChannelField("G", stringResource(Res.string.colour_green_part), color.green, Modifier.weight(1f)) { dragged(ArgbColor.of(color.alpha, color.red, it, color.blue)) }
            ChannelField("B", stringResource(Res.string.colour_blue_part), color.blue, Modifier.weight(1f)) { dragged(ArgbColor.of(color.alpha, color.red, color.green, it)) }
        }

        if (opaque) return@Column
        SwatchGrid(stringResource(Res.string.colour_swatches), ToolPalette.defaultSwatches(), color, onColorChange)
        // The full grid under the short one, rather than instead of it: the fourteen at the top
        // are the ones a pen is usually set to, and hunting for black in a wall of seventy
        // swatches would be a worse picker, not a better one.
        SwatchGrid(stringResource(Res.string.colour_more), ToolPalette.fullSwatches(), color, onColorChange)
        if (recentColors.isNotEmpty()) {
            SwatchGrid(stringResource(Res.string.recent), recentColors, color, onColorChange)
        }
    }
}

/** How much red, green or blue, 0 to 255, to read or to type. */
@Composable
private fun ChannelField(name: String, said: String, value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed.filter(Char::isDigit).take(3)
            // An emptied field is one about to be typed in, not a zero.
            text.toIntOrNull()?.let { onChange(it.coerceAtMost(255)) }
        },
        label = { Text(name) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier.testTag(colourChannelTag(name)).semantics { contentDescription = said },
    )
}

@Composable
private fun SaturationValueSquare(
    hue: Float,
    saturation: Float,
    value: Float,
    /** The colour in words. */
    said: String,
    onChange: (saturation: Float, value: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest by rememberUpdatedState(onChange) // the touch handlers outlive the colour they began with

    fun report(position: Offset, size: IntSize) {
        latest(
            (position.x / size.width).coerceIn(0f, 1f),
            1f - (position.y / size.height).coerceIn(0f, 1f),
        )
    }

    androidx.compose.foundation.Canvas(
        modifier = modifier
            .semantics {
                contentDescription = appText(Res.string.colour_shade)
                stateDescription = said
                // Two directions, so no slider for TalkBack: a step each way instead.
                fun step(label: StringResource, more: Float, brighter: Float) = CustomAccessibilityAction(appText(label)) {
                    latest((saturation + more).coerceIn(0f, 1f), (value + brighter).coerceIn(0f, 1f))
                    true
                }
                customActions = listOf(
                    step(Res.string.colour_brighter, 0f, SHADE_STEP), step(Res.string.colour_darker, 0f, -SHADE_STEP),
                    step(Res.string.colour_stronger, SHADE_STEP, 0f), step(Res.string.colour_paler, -SHADE_STEP, 0f),
                )
            }
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { report(it, size) }, onPress = { report(it, size) })
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ -> report(change.position, size) }
            },
    ) {
        val pure = Color(ColorMath.fromHsv(hue, 1f, 1f, 255).packed)
        // Saturation left to right, value top to bottom - the arrangement every drawing app uses.
        drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pure)))
        drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))

        val thumb = Offset(saturation * size.width, (1f - value) * size.height)
        drawCircle(Color.White, radius = 9f, center = thumb, style = Stroke(width = 3f))
        drawCircle(Color.Black, radius = 12f, center = thumb, style = Stroke(width = 1.5f))
    }
}

@Composable
private fun HueStrip(
    hue: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest by rememberUpdatedState(onChange) // the touch handlers outlive the colour they began with

    fun report(position: Offset, size: IntSize) {
        latest((position.x / size.width).coerceIn(0f, 1f) * 360f)
    }

    androidx.compose.foundation.Canvas(
        modifier = modifier
            .semantics {
                contentDescription = appText(Res.string.colour_hue)
                stateDescription = ColorMath.fromHsv(hue, 1f, 1f).spokenName()
                progressBarRangeInfo = ProgressBarRangeInfo(hue, 0f..360f)
                setProgress { latest(it.coerceIn(0f, 360f)); true }
            }
            .pointerInput(Unit) { detectTapGestures(onTap = { report(it, size) }, onPress = { report(it, size) }) }
            .pointerInput(Unit) { detectDragGestures { change, _ -> report(change.position, size) } }
            // Touched over all of its height, and drawn slimmer.
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp)),
    ) {
        val stops = (0..6).map { step ->
            Color(ColorMath.fromHsv(step * 60f, 1f, 1f, 255).packed)
        }
        drawRect(brush = Brush.horizontalGradient(stops))
        val x = (hue / 360f) * size.width
        drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeWidth = 4f)
        drawLine(Color.Black, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5f)
    }
}

@Composable
private fun OpacityStrip(
    color: ArgbColor,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest by rememberUpdatedState(onChange) // the touch handlers outlive the colour they began with

    fun report(position: Offset, size: IntSize) {
        latest(((position.x / size.width).coerceIn(0f, 1f) * 255f).roundToInt())
    }

    androidx.compose.foundation.Canvas(
        modifier = modifier
            .semantics {
                contentDescription = appText(Res.string.opacity)
                stateDescription = "${(color.alpha / 2.55f).roundToInt()} %"
                progressBarRangeInfo = ProgressBarRangeInfo(color.alpha / 255f, 0f..1f)
                setProgress { latest((it.coerceIn(0f, 1f) * 255f).roundToInt()); true }
            }
            .pointerInput(Unit) { detectTapGestures(onTap = { report(it, size) }, onPress = { report(it, size) }) }
            .pointerInput(Unit) { detectDragGestures { change, _ -> report(change.position, size) } }
            // Touched over all of its height, and drawn slimmer.
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp)),
    ) {
        // Chequerboard behind the gradient, so "transparent" reads as transparent rather than
        // as whatever colour happens to be underneath.
        val cell = size.height / 2f
        var x = 0f
        var row = 0
        while (x < size.width) {
            var y = 0f
            var column = row
            while (y < size.height) {
                if (column % 2 == 0) {
                    drawRect(
                        color = Color(0xFFE0E0E0),
                        topLeft = Offset(x, y),
                        size = androidx.compose.ui.geometry.Size(cell, cell),
                    )
                }
                y += cell
                column += 1
            }
            x += cell
            row += 1
        }
        val opaque = Color(color.withAlpha(255).packed)
        drawRect(brush = Brush.horizontalGradient(listOf(opaque.copy(alpha = 0f), opaque)))

        val position = (color.alpha / 255f) * size.width
        drawLine(Color.White, Offset(position, 0f), Offset(position, size.height), strokeWidth = 4f)
        drawLine(Color.Black, Offset(position, 0f), Offset(position, size.height), strokeWidth = 1.5f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchGrid(
    label: String,
    colors: List<ArgbColor>,
    current: ArgbColor,
    onPick: (ArgbColor) -> Unit,
) {
    val names = remember(colors) { colors.spokenNames() }
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        // As many to a line as there is room for, each far enough from the next to be hit by a finger.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            colors.forEachIndexed { index, swatch -> ColourSwatch(names[index], swatch, chosen = swatch == current) { onPick(swatch) } }
        }
    }
}

private val STRIP_HEIGHT = 44.dp

/** What one step of TalkBack's changes in the square. */
private const val SHADE_STEP = 0.1f

const val OPACITY_STRIP_TAG: String = "colour-opacity-strip"
