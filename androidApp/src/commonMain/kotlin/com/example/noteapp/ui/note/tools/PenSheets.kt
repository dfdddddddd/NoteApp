package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.tools.PenPreset
import com.example.noteapp.core.tools.ToolPalette
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.LabelledSlider
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.SheetHeading
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.theme.appColors
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

const val PRESETS_GRID_TAG: String = "presets-grid"
fun presetTag(id: String): String = "preset-$id"
fun presetMarkTag(id: String): String = "preset-mark-$id"
fun penPictureTag(index: Int): String = "pen-picture-$index"
fun penKindTag(kind: PenKind): String = "pen-kind-$kind"
const val PEN_NAME_TAG: String = "pen-name"
const val ALWAYS_STRAIGHT_TAG: String = "always-straight"
const val FITS_TEXT_TAG: String = "fits-text"

/** What can be done to a pen from its sheet. Everything is kept at once. */
class PenSheetActions(
    val onBrush: (BrushSpec) -> Unit = {},
    val onKind: (PenKind) -> Unit = {},
    val onColor: (ArgbColor) -> Unit = {},
    val onPicture: (Int) -> Unit = {},
    val onName: (String) -> Unit = {},
    val onReset: () -> Unit = {},
    val onSaveAsNew: () -> Unit = {},
    val onDelete: () -> Unit = {},
)

/**
 * Pen settings: which pen, how wide, how opaque, and how it responds to the hand.
 *
 * It opens small, with what a new preset takes, and the colours are only there once it is swiped up.
 *
 * Another *kind* of pen comes with what it was set to when this pen last was one, or with the kind's own
 * values: a pencil with a ballpoint's pressure response is neither of them.
 */
@Composable
fun PenSettingsSheet(
    pen: PenPreset,
    /** The pen as it writes on the paper in view. */
    brush: BrushSpec,
    recentColors: List<ArgbColor>,
    canDelete: Boolean,
    actions: PenSheetActions,
    onDismiss: () -> Unit,
) {
    val isNormal = pen.id == ToolPalette.NORMAL_ID
    val halfTheWindow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } / 2
    ToolSheet(pen.title(brush), onDismiss, trailing = { PenSample(brush) }, opensSmall = true) {
        // At least as high as the sheet is when it opens, so that no colour shows there on any screen.
        Column(Modifier.fillMaxWidth().heightIn(min = halfTheWindow)) {
            SaveAndName(pen, isNormal, actions)
            KindChoice(brush, actions.onKind)
            SizeSlider(stringResource(Res.string.size), brush.sizePoints) { actions.onBrush(brush.copy(sizePoints = it)) }
            if (brush.pen == PenKind.HIGHLIGHTER) HighlighterChoices(brush, actions.onBrush)
            if (isNormal) Hint(stringResource(Res.string.pen_normal_hint))
            HandChoices(brush, actions.onBrush)
            if (!isNormal) {
                SheetHeading(stringResource(Res.string.pen_picture))
                PictureChoice(pen, brush, actions.onPicture)
            }
        }
        SheetHeading(stringResource(Res.string.colour))
        ColorPicker(color = brush.color, recentColors = recentColors, onColorChange = actions.onColor)
        MenuDivider()
        MenuRow(stringResource(Res.string.pen_reset), actions.onReset, icon = Res.drawable.ic_action_undo)
        if (canDelete && !isNormal) MenuRow(stringResource(Res.string.action_delete), actions.onDelete, icon = Res.drawable.ic_delete, danger = true)
    }
}

/** Keeps the pen as a preset of its own, beside the name of the one in hand where there is room. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SaveAndName(pen: PenPreset, isNormal: Boolean, actions: PenSheetActions) =
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (!isNormal) NameField(pen, Modifier.widthIn(min = 200.dp).weight(1f), actions.onName)
        Button(actions.onSaveAsNew, Modifier.weight(1f).padding(vertical = 8.dp)) {
            Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(18.dp))
            Text(stringResource(Res.string.pen_save_new), Modifier.padding(start = 8.dp))
        }
    }

/** How opaque the ink is, how it answers the hand, and whether its line is broken. */
@Composable
private fun HandChoices(brush: BrushSpec, onBrush: (BrushSpec) -> Unit) {
    val percent = { value: Float -> if (value <= 0f) appText(Res.string.off) else "${(value * 100).roundToInt()}%" }
    LabelledSlider(stringResource(Res.string.opacity), percent(brush.opacity), brush.opacity.coerceIn(0.05f, 1f), { onBrush(brush.copy(opacity = it)) }, 0.05f..1f)
    LabelledSlider(stringResource(Res.string.pen_pressure), percent(brush.pressureResponse), brush.pressureResponse, { onBrush(brush.copy(pressureResponse = it)) }, 0f..1f)
    LabelledSlider(stringResource(Res.string.pen_tilt), percent(brush.tiltResponse), brush.tiltResponse, { onBrush(brush.copy(tiltResponse = it)) }, 0f..1f)
    LabelledSlider(stringResource(Res.string.pen_smoothing), percent(brush.smoothing), brush.smoothing, { onBrush(brush.copy(smoothing = it)) }, 0f..1f)
    Hint(stringResource(Res.string.pen_smoothing_hint))
    LineStyleChoice(brush.line) { onBrush(brush.copy(line = it)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HighlighterChoices(brush: BrushSpec, onBrush: (BrushSpec) -> Unit) {
    FlowRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SwitchPill(stringResource(Res.string.highlighter_straight), brush.straight, ALWAYS_STRAIGHT_TAG) { onBrush(brush.copy(straight = it)) }
        SwitchPill(stringResource(Res.string.highlighter_fits_text), brush.fitsText, FITS_TEXT_TAG) { onBrush(brush.copy(fitsText = it)) }
    }
    if (brush.fitsText) Hint(stringResource(Res.string.highlighter_fits_text_hint))
}

@Composable
private fun SwitchPill(label: String, on: Boolean, tag: String, onChange: (Boolean) -> Unit) = Row(
    Modifier
        .clip(CircleShape)
        .background(if (on) appColors.selected else appColors.field)
        .toggleable(on, role = Role.Switch, onValueChange = onChange)
        .testTag(tag)
        .heightIn(min = 44.dp)
        .padding(horizontal = 14.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) {
    val color = if (on) appColors.onSelected else MaterialTheme.colorScheme.onSurface
    if (on) Icon(painterResource(Res.drawable.ic_check), null, Modifier.size(18.dp), tint = color)
    Text(label, style = MaterialTheme.typography.labelLarge, color = color)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KindChoice(brush: BrushSpec, onKind: (PenKind) -> Unit) =
    FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (kind in PenKind.writing) {
            val chosen = kind == brush.pen
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (chosen) appColors.selected else appColors.field)
                    .selectable(selected = chosen, role = Role.RadioButton) { onKind(kind) }
                    .testTag(penKindTag(kind))
                    .heightIn(min = 44.dp)
                    .padding(start = 8.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PenPictureImage(kind, 0, brush.color, Modifier.size(32.dp, 28.dp))
                Text(kind.label(), style = MaterialTheme.typography.labelLarge, color = if (chosen) appColors.onSelected else MaterialTheme.colorScheme.onSurface)
            }
        }
    }

/** The five pictures of this kind, in the colour of the pen. Only how it looks on the bar: it writes the same. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PictureChoice(pen: PenPreset, brush: BrushSpec, onPicture: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    PenPicture.of(brush.pen).forEachIndexed { index, picture ->
        val name = stringResource(picture.name)
        Box(
            Modifier
                .size(60.dp, 56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (index == pen.shownPicture) appColors.selected else Color.Transparent)
                .selectable(selected = index == pen.shownPicture, role = Role.RadioButton) { onPicture(index) }
                .testTag(penPictureTag(index))
                .semantics { contentDescription = name },
            Alignment.Center,
        ) { PenPictureImage(brush.pen, index, brush.color, Modifier.size(50.dp, 44.dp)) }
    }
}

@Composable
private fun NameField(pen: PenPreset, modifier: Modifier, onName: (String) -> Unit) {
    var text by remember(pen.id) { mutableStateOf(pen.name.orEmpty()) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it.take(PenPreset.MAX_NAME_LENGTH); onName(text) },
        label = { Text(stringResource(Res.string.pen_name)) },
        placeholder = { Text(stringResource(Res.string.pen_name_hint)) },
        singleLine = true,
        modifier = modifier.testTag(PEN_NAME_TAG),
    )
}

@Composable
private fun SizeSlider(label: String, points: Float, onChange: (Float) -> Unit) =
    LabelledSlider(label, "${pointsText(points)} pt", points.coerceIn(MIN_PEN_SIZE, MAX_PEN_SIZE), onChange, MIN_PEN_SIZE..MAX_PEN_SIZE)

private const val MIN_PEN_SIZE = 0.4f
private const val MAX_PEN_SIZE = 40f

/** What one of the three size buttons stands for. */
@Composable
fun SizeSheet(index: Int, points: Float, onChange: (Float) -> Unit, onDismiss: () -> Unit) = ToolSheet(sizeName(index), onDismiss) {
    SizeSlider(stringResource(Res.string.size), points, onChange)
    Hint(stringResource(Res.string.pen_size_hint))
}

/** What can be done with the presets, all of which are there, on the bar or not. */
class PresetActions(
    /** Takes a pen up, or opens its settings if it is in hand already. */
    val onPick: (String) -> Unit = {},
    val onBar: (String, Boolean) -> Unit = { _, _ -> },
    val onMove: (String, Int) -> Unit = { _, _ -> },
    val onNew: () -> Unit = {},
)

@Composable
fun AllPresetsSheet(palette: ToolPalette, brushOf: (PenPreset) -> BrushSpec, actions: PresetActions, onDismiss: () -> Unit) = AppSheet(onDismiss) {
    var arranging by remember { mutableStateOf(false) }
    val count = palette.favourites.size
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        SheetTitle(stringResource(Res.string.presets_all), trailing = {
            TextButton({ arranging = !arranging }) { Text(stringResource(if (arranging) Res.string.presets_arranged else Res.string.presets_arrange)) }
        })
        Text(stringResource(Res.string.presets_on_bar, count, ToolPalette.MAX_FAVOURITES), style = MaterialTheme.typography.labelLarge)
        Hint(stringResource(if (count >= ToolPalette.MAX_FAVOURITES) Res.string.presets_full else Res.string.presets_hint))
        LazyVerticalGrid(
            GridCells.Adaptive(124.dp), Modifier.fillMaxWidth().weight(1f, fill = false).padding(top = 10.dp, bottom = 20.dp).testTag(PRESETS_GRID_TAG),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(palette.presets, key = { it.id }) { pen ->
                PresetTile(pen, brushOf(pen), palette, arranging, actions)
            }
            item(key = "new") {
                Column(
                    Modifier.heightIn(min = TILE_HEIGHT).clip(TileShape).border(1.dp, MaterialTheme.colorScheme.outline, TileShape).clickable(role = Role.Button, onClick = actions.onNew),
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Icon(painterResource(Res.drawable.ic_add), null)
                    Text(stringResource(Res.string.presets_new), Modifier.fillMaxWidth().padding(4.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private val TileShape = RoundedCornerShape(14.dp)
private val TILE_HEIGHT = 112.dp

@Composable
private fun PresetTile(pen: PenPreset, shown: BrushSpec, palette: ToolPalette, arranging: Boolean, actions: PresetActions) {
    val inHand = pen.id == palette.penInHand.id
    val onBar = palette.isOnBar(pen.id)
    val title = pen.title(shown)
    Box(
        Modifier
            .heightIn(min = TILE_HEIGHT)
            .clip(TileShape)
            .background(if (inHand) appColors.selected else if (onBar) Color.Transparent else appColors.field)
            .selectable(selected = inHand, role = Role.RadioButton) { actions.onPick(pen.id) }
            .testTag(presetTag(pen.id))
            .semantics { contentDescription = pen.spoken(shown) },
    ) {
        Column(Modifier.fillMaxWidth().padding(6.dp).align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            PenFace(pen, shown, 44.dp)
            if (!arranging) Text(
                title, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                color = if (inHand) appColors.onSelected else MaterialTheme.colorScheme.onSurface,
            ) else Row {
                IconAction(Res.drawable.ic_keyboard_arrow_right, appText(Res.string.preset_earlier, title), { actions.onMove(pen.id, -1) }, Modifier.rotate(180f))
                IconAction(Res.drawable.ic_keyboard_arrow_right, appText(Res.string.preset_later, title), { actions.onMove(pen.id, 1) })
            }
        }
        if (!arranging) Box(Modifier.align(Alignment.TopEnd)) {
            IconAction(
                if (onBar) Res.drawable.ic_check else Res.drawable.ic_add, appText(Res.string.preset_show_on_bar, title), { actions.onBar(pen.id, !onBar) },
                Modifier.testTag(presetMarkTag(pen.id)), active = onBar, enabled = onBar || palette.favourites.size < ToolPalette.MAX_FAVOURITES,
            )
        }
    }
}
