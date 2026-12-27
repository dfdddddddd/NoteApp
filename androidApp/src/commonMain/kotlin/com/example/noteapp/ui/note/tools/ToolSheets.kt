package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import com.example.noteapp.core.doc.Orientation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.Units
import com.example.noteapp.core.doc.isLightPaper
import com.example.noteapp.core.doc.withPaperColor
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.SelectionCoverage
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.TapeSettings
import com.example.noteapp.core.tools.TapeShape
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.LabelledSlider
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.PaperColourChoice
import com.example.noteapp.ui.components.SheetHeading
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.components.SwitchRow
import com.example.noteapp.ui.note.ink.InkPathCache
import com.example.noteapp.ui.note.ink.drawBand
import com.example.noteapp.ui.settings.readableName
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import org.jetbrains.compose.resources.stringResource

/** The one layout of every tool's sheet. */
@Composable
private fun ToolSheet(
    title: String,
    onDismiss: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = AppSheet(onDismiss) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        SheetTitle(title, trailing = trailing)
        content()
    }
}

/**
 * Pen settings: which pen, how wide, how opaque, and how it responds to the hand.
 *
 * Changing the pen *kind* resets the feel values to that pen's own defaults. That is deliberate:
 * a pencil with a ballpoint's pressure response is neither of them, and someone switching from
 * ballpoint to brush wants a brush, not a brush-shaped ballpoint.
 */
@Composable
fun PenSettingsSheet(
    brush: BrushSpec,
    onBrushChange: (BrushSpec) -> Unit,
    onDismiss: () -> Unit,
) = ToolSheet(stringResource(Res.string.pen), onDismiss, trailing = { PenSample(brush) }) {
    ChoicePills(PenKind.writing.map { it to it.label() }, brush.pen, { onBrushChange(BrushSpec.of(it, brush.color).copy(line = brush.line)) }, Modifier.padding(vertical = 8.dp))
    val percent = { value: Float -> if (value <= 0f) appText(Res.string.off) else "${(value * 100).roundToInt()}%" }
    LabelledSlider(
        stringResource(Res.string.size), "${(brush.sizePoints * 10).roundToInt() / 10f} pt", brush.sizePoints.coerceIn(MIN_PEN_SIZE, MAX_PEN_SIZE),
        { onBrushChange(brush.copy(sizePoints = it)) }, MIN_PEN_SIZE..MAX_PEN_SIZE,
    )
    LabelledSlider(stringResource(Res.string.opacity), percent(brush.opacity), brush.opacity.coerceIn(0.05f, 1f), { onBrushChange(brush.copy(opacity = it)) }, 0.05f..1f)
    LabelledSlider(stringResource(Res.string.pen_pressure), percent(brush.pressureResponse), brush.pressureResponse, { onBrushChange(brush.copy(pressureResponse = it)) }, 0f..1f)
    LabelledSlider(stringResource(Res.string.pen_tilt), percent(brush.tiltResponse), brush.tiltResponse, { onBrushChange(brush.copy(tiltResponse = it)) }, 0f..1f)
    LabelledSlider(stringResource(Res.string.pen_smoothing), percent(brush.smoothing), brush.smoothing, { onBrushChange(brush.copy(smoothing = it)) }, 0f..1f)
    Hint(stringResource(Res.string.pen_smoothing_hint))
    MenuDivider()
    LineStyleChoice(brush.line) { onBrushChange(brush.copy(line = it)) }
}

/** An unbroken line, or marks at even distances: what a hand cannot keep up for long. */
@Composable
private fun LineStyleChoice(line: LinePattern?, onChange: (LinePattern?) -> Unit) {
    ChoicePills(
        listOf(
            null to stringResource(Res.string.line_solid),
            LineKind.DASHES to stringResource(Res.string.line_dashes),
            LineKind.DOTS to stringResource(Res.string.line_dots),
            LineKind.DASH_DOT to stringResource(Res.string.line_dash_dot),
        ),
        line?.kind, { kind -> onChange(kind?.let { (line ?: LinePattern()).copy(kind = it) }) }, Modifier.padding(vertical = 8.dp),
    )
    if (line == null) return
    val points = { value: Float -> "${value.roundToInt()} pt" }
    if (line.kind != LineKind.DOTS) LabelledSlider(
        stringResource(Res.string.line_dash_length), points(line.dashPoints), line.dashPoints.coerceIn(MIN_DASH, MAX_DASH),
        { onChange(line.copy(dashPoints = it)) }, MIN_DASH..MAX_DASH,
    )
    LabelledSlider(
        stringResource(Res.string.line_gap), points(line.gapPoints), line.gapPoints.coerceIn(MIN_GAP, MAX_GAP),
        { onChange(line.copy(gapPoints = it)) }, MIN_GAP..MAX_GAP,
    )
}

private const val MIN_DASH = 2f
private const val MAX_DASH = 60f
private const val MIN_GAP = 1f
private const val MAX_GAP = 40f

/** A stroke as the pen would leave it, drawn by what draws the page. */
@Composable
private fun PenSample(brush: BrushSpec) {
    Canvas(Modifier.size(112.dp, 36.dp)) {
        val scale = 1.dp.toPx() * SAMPLE_SCALE
        val width = size.width / scale
        val height = size.height / scale
        val drawn = brush.copy(sizePoints = brush.sizePoints.coerceAtMost(height * 0.6f), smoothing = 0f)
        val points = StrokePoints(
            FloatArray(SAMPLE_POINTS) { width * (0.06f + 0.88f * it / (SAMPLE_POINTS - 1)) },
            FloatArray(SAMPLE_POINTS) { height * (0.5f + 0.26f * sin(it * 4f * PI.toFloat() / (SAMPLE_POINTS - 1))) },
        )
        withTransform({ scale(scale, scale, Offset.Zero) }) {
            for (band in InkPathCache.buildBands(points, drawn)) drawBand(band, drawn, scale)
        }
    }
}

private const val SAMPLE_SCALE = 1.6f
private const val SAMPLE_POINTS = 60

/** Colour, in a sheet. The picker itself is reusable; this is just the container. */
@Composable
fun ColorPickerSheet(
    color: ArgbColor,
    recentColors: List<ArgbColor>,
    onColorChange: (ArgbColor) -> Unit,
    onDismiss: () -> Unit,
) = ToolSheet(stringResource(Res.string.colour), onDismiss) {
    ColorPicker(color = color, recentColors = recentColors, onColorChange = onColorChange)
}

@Composable
fun EraserSettingsSheet(
    settings: EraserSettings,
    onSettingsChange: (EraserSettings) -> Unit,
    onClearPage: () -> Unit,
    onDismiss: () -> Unit,
) = ToolSheet(stringResource(Res.string.tool_eraser), onDismiss) {
    ChoicePills(
        listOf(
            EraserMode.WHOLE_STROKE to stringResource(Res.string.eraser_whole),
            EraserMode.PARTIAL to stringResource(Res.string.eraser_partial),
            EraserMode.CIRCLE to stringResource(Res.string.eraser_circle),
        ),
        settings.mode, { onSettingsChange(settings.copy(mode = it)) }, Modifier.padding(vertical = 8.dp),
    )
    // A loop has no width, so there is nothing for the size to do.
    if (settings.mode == EraserMode.CIRCLE) Hint(stringResource(Res.string.eraser_circle_hint)) else LabelledSlider(
        stringResource(Res.string.size), "${settings.sizePoints.roundToInt()} pt", settings.sizePoints.coerceIn(MIN_ERASER_SIZE, MAX_ERASER_SIZE),
        { onSettingsChange(settings.copy(sizePoints = it)) }, MIN_ERASER_SIZE..MAX_ERASER_SIZE,
    )
    SwitchRow(
        stringResource(Res.string.eraser_highlighter), settings.highlighterOnly, { onSettingsChange(settings.copy(highlighterOnly = it, tapeOnly = false)) },
        detail = stringResource(Res.string.eraser_highlighter_detail),
    )
    SwitchRow(
        stringResource(Res.string.eraser_tape), settings.tapeOnly, { onSettingsChange(settings.copy(tapeOnly = it, highlighterOnly = false)) },
        detail = stringResource(Res.string.eraser_tape_detail),
    )
    MenuDivider()
    MenuRow(stringResource(Res.string.eraser_clear_page), onClearPage, icon = Res.drawable.ic_tool_eraser, danger = true)
    Hint(stringResource(Res.string.eraser_clear_hint))
}

/** What a stroke does when the pen is held still at the end of it. */
@Composable
fun ShapeSettingsSheet(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) = ToolSheet(stringResource(Res.string.tool_shapes), onDismiss) {
    SwitchRow(
        stringResource(Res.string.shape_snap), settings.shapeSnapEnabled, { on -> onChange { it.copy(shapeSnapEnabled = on) } },
        detail = stringResource(Res.string.shape_snap_detail),
    )
    LabelledSlider(
        stringResource(Res.string.shape_hold), stringResource(Res.string.milliseconds, settings.shapeSnapHoldMillis), settings.shapeSnapHoldMillis.toFloat(),
        { millis -> onChange { it.copy(shapeSnapHoldMillis = millis.toLong()) } }, 250f..1_500f, steps = 4, enabled = settings.shapeSnapEnabled,
    )
    if (settings.shapeSnapEnabled) SwitchRow(
        stringResource(Res.string.shape_adjust), settings.shapeAdjust, { on -> onChange { it.copy(shapeAdjust = on) } },
        detail = stringResource(Res.string.shape_adjust_detail),
    )
}

/** The cover tape: how it is laid, what it looks like, and what is under all of them. */
@Composable
fun TapeSettingsSheet(
    settings: TapeSettings,
    recentColors: List<ArgbColor>,
    onSettingsChange: (TapeSettings) -> Unit,
    onShowAll: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) = ToolSheet(stringResource(Res.string.tool_tape), onDismiss) {
    Hint(stringResource(Res.string.tape_hint))
    ChoicePills(
        listOf(TapeShape.RECTANGLE to stringResource(Res.string.tape_rectangle), TapeShape.FREEHAND to stringResource(Res.string.tape_freehand)),
        settings.shape, { onSettingsChange(settings.copy(shape = it)) }, Modifier.padding(vertical = 8.dp),
    )
    // A rectangle is as wide as it is drawn.
    if (settings.shape == TapeShape.FREEHAND) LabelledSlider(
        stringResource(Res.string.size), "${settings.widthPoints.roundToInt()} pt", settings.widthPoints.coerceIn(MIN_TAPE_WIDTH, MAX_TAPE_WIDTH),
        { onSettingsChange(settings.copy(widthPoints = it)) }, MIN_TAPE_WIDTH..MAX_TAPE_WIDTH,
    )
    MenuDivider()
    MenuRow(stringResource(Res.string.tape_show_all), { onShowAll(true) }, icon = Res.drawable.ic_visibility)
    MenuRow(stringResource(Res.string.tape_cover_all), { onShowAll(false) }, icon = Res.drawable.ic_visibility_off)
    MenuDivider()
    ColorPicker(color = settings.color, recentColors = recentColors, onColorChange = { onSettingsChange(settings.copy(color = it)) })
}

private const val MIN_TAPE_WIDTH = 6f
private const val MAX_TAPE_WIDTH = 60f

/** How the lasso decides what it caught. */
@Composable
fun LassoSettingsSheet(
    coverage: SelectionCoverage,
    onCoverageChange: (SelectionCoverage) -> Unit,
    onDismiss: () -> Unit,
) = ToolSheet(stringResource(Res.string.tool_lasso), onDismiss) {
    ChoicePills(
        listOf(
            SelectionCoverage.CONTAINS to stringResource(Res.string.lasso_circle),
            SelectionCoverage.TOUCHES to stringResource(Res.string.lasso_touch),
        ),
        coverage, onCoverageChange, Modifier.padding(vertical = 8.dp),
    )
    Hint(stringResource(if (coverage == SelectionCoverage.CONTAINS) Res.string.lasso_circle_hint else Res.string.lasso_touch_hint))
}

/** Paper and ruling for one page. */
@Composable
fun PageSettingsSheet(
    pageSize: PageSize,
    background: BackgroundSpec,
    onPageSizeChange: (PageSize) -> Unit,
    onBackgroundChange: (BackgroundSpec) -> Unit,
    onApplyToAllPages: () -> Unit,
    onDismiss: () -> Unit,
    /** Null where the paper has no sides to widen, or only one page. */
    onSideSpaceToAllPages: (() -> Unit)? = null,
    canWiden: Boolean = true,
) = ToolSheet(stringResource(Res.string.page_setup), onDismiss) {
    SheetHeading(stringResource(Res.string.new_note_paper))
    ChoicePills(PaperFormat.entries.map { it to it.name.lowercase().replaceFirstChar(Char::uppercase) }, pageSize.format, { format -> format?.let { onPageSizeChange(PageSize.of(it, pageSize.orientation).withSideSpaceOf(pageSize)) } })
    ChoicePills(
        listOf(Orientation.PORTRAIT to stringResource(Res.string.page_upright), Orientation.LANDSCAPE to stringResource(Res.string.page_sideways)),
        pageSize.orientation, { onPageSizeChange(pageSize.withOrientation(it)) }, Modifier.padding(top = 6.dp),
    )
    if (canWiden) {
        SheetHeading(stringResource(Res.string.side_space))
        Hint(stringResource(Res.string.side_space_hint))
        SideSpaceSlider(stringResource(Res.string.side_space_left), pageSize.spaceLeftPoints) { onPageSizeChange(pageSize.copy(spaceLeftPoints = it)) }
        SideSpaceSlider(stringResource(Res.string.side_space_right), pageSize.spaceRightPoints) { onPageSizeChange(pageSize.copy(spaceRightPoints = it)) }
        if (onSideSpaceToAllPages != null) {
            MenuRow(stringResource(Res.string.side_space_all), onSideSpaceToAllPages, icon = Res.drawable.ic_library_books)
        }
    }
    SheetHeading(stringResource(Res.string.paper_colour))
    PaperColourChoice(background.paperColor, { onBackgroundChange(background.withPaperColor(it)) }, settleMillis = 300)
    SheetHeading(stringResource(Res.string.page_ruling))
    ChoicePills(BackgroundPattern.entries.map { it to it.readableName() }, background.pattern, { onBackgroundChange(background.copy(pattern = it)) })
    if (background.pattern != BackgroundPattern.BLANK) {
        LabelledSlider(
            stringResource(Res.string.page_spacing), "${(background.spacingMm * 10).roundToInt() / 10f} mm", background.spacingMm.coerceIn(3f, 20f),
            { onBackgroundChange(background.copy(spacingMm = it)) }, 3f..20f, Modifier.padding(top = 8.dp),
        )
        ChoicePills(
            listOf(5f, 7f, 8f).map { it to "${it.roundToInt()} mm" }, background.spacingMm,
            { onBackgroundChange(background.copy(spacingMm = it)) },
        )
        LabelledSlider(
            stringResource(Res.string.opacity), "${(background.opacity * 100).roundToInt()}%", background.opacity,
            { onBackgroundChange(background.copy(opacity = it)) }, 0f..1f,
        )
        LabelledSlider(
            stringResource(Res.string.page_line_width), "${(background.lineWidthPoints * 10).roundToInt() / 10f} pt", background.lineWidthPoints.coerceIn(0.2f, 3f),
            { onBackgroundChange(background.copy(lineWidthPoints = it)) }, 0.2f..3f,
        )
        SwitchRow(stringResource(Res.string.page_margin), background.marginLine, { onBackgroundChange(background.copy(marginLine = it)) })
    }
    if (background.paperColor.isLightPaper) SwitchRow(
        stringResource(Res.string.page_darken), background.invertInDarkTheme, { onBackgroundChange(background.copy(invertInDarkTheme = it)) },
        detail = stringResource(Res.string.page_darken_detail),
    )
    MenuDivider()
    MenuRow(stringResource(Res.string.page_apply_all), onApplyToAllPages, icon = Res.drawable.ic_library_books)
}

/** The page is laid out again when the slider is let go, and one drag is one step to undo. */
@Composable
private fun SideSpaceSlider(label: String, points: Float, onChange: (Float) -> Unit) {
    var millimetres by remember(points) { mutableFloatStateOf(Units.pointsToMm(points)) }
    LabelledSlider(
        label, "${millimetres.roundToInt()} mm", millimetres.coerceIn(0f, MAX_SIDE_SPACE_MM),
        { millimetres = (it / SIDE_SPACE_STEP_MM).roundToInt() * SIDE_SPACE_STEP_MM }, 0f..MAX_SIDE_SPACE_MM,
        sliderModifier = Modifier.semantics { contentDescription = label },
        onFinished = { onChange(Units.mmToPoints(millimetres)) },
    )
}

/** As wide again as an A4 sheet, on either side. */
private const val MAX_SIDE_SPACE_MM = 210f
private const val SIDE_SPACE_STEP_MM = 5f

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

private const val MIN_PEN_SIZE = 0.4f
private const val MAX_PEN_SIZE = 40f
private const val MIN_ERASER_SIZE = 6f
private const val MAX_ERASER_SIZE = 120f
