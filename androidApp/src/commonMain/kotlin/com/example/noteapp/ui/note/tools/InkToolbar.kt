package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.tools.PenPreset
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.theme.appColors
import kotlin.math.min
import org.jetbrains.compose.resources.stringResource

const val TOOLS_TAG: String = "toolbar-tools"
const val FINGER_TOGGLE_TAG: String = "toolbar-finger-drawing"

/**
 * The drawing toolbar: the normal pen and the presets, the colour and three sizes, the other tools, and undo/redo.
 *
 * The favourites bar is the centre of it, and that is a deliberate reading of the spec. Switching
 * pen is the single most frequent action while writing, so it gets one tap and no menu; everything
 * that is adjusted occasionally - size, pressure response, eraser mode - is one level down, behind
 * a long press or a second tap on the active pen.
 *
 * What there is no room for is reached by pushing the bar along. Undo and redo are outside of that, and always seen.
 */
@Composable
fun InkToolbar(
    state: NoteEditorViewModel.UiState,
    onSelectPen: (String) -> Unit,
    onOpenPenSettings: () -> Unit,
    onOpenPresets: () -> Unit,
    onOpenColors: () -> Unit,
    onPickSize: (Int) -> Unit,
    /** Opens the slider of one of the three sizes. */
    onSetSize: (Int) -> Unit,
    onSelectEraser: () -> Unit,
    onOpenEraserSettings: () -> Unit,
    onSelectLasso: () -> Unit,
    onOpenLassoSettings: () -> Unit,
    /** Takes up the cover tape, or opens its settings when it is in hand. */
    onTape: () -> Unit,
    onSelectText: () -> Unit,
    onToggleRuler: () -> Unit,
    /** Turns shape snapping on, or opens its settings when it is on. */
    onShapes: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier,
    /** Whether one finger draws. Lit when it does. */
    fingerDraws: Boolean = false,
    onToggleFingerDrawing: (Boolean) -> Unit = {},
    /** False where the title bar above has the undo button, as on a phone. */
    showUndo: Boolean = true,
    /** Where it can be moved about: what it is taken by. It then only takes the room it needs. */
    handle: (@Composable () -> Unit)? = null,
    isUpright: Boolean = false,
    shape: Shape = RectangleShape,
) {
    val tools: @Composable () -> Unit = {
        val palette = state.palette
        val isPenInHand = state.tool is Tool.Pen
        val chip = @Composable { pen: PenPreset ->
            val inHand = isPenInHand && pen.id == palette.penInHand.id
            // Tapping the pen that is already active opens its settings, which is
            // what makes size and pressure reachable without a menu.
            key(pen.id) { PenChip(pen, state.brushOf(pen), inHand, onClick = { if (inHand) onOpenPenSettings() else onSelectPen(pen.id) }) }
        }
        chip(palette.normal)
        Separator(isUpright)
        palette.favourites.forEach { chip(it) }
        IconAction(
            Res.drawable.ic_action_presets, stringResource(Res.string.presets_all), onOpenPresets,
            // Lit for the pen in hand that is nowhere else to be seen.
            active = isPenInHand && !palette.isNormalInHand && !palette.isOnBar(palette.penInHand.id),
        )
        IconAction(Res.drawable.ic_action_palette, stringResource(Res.string.colour), onOpenColors)
        palette.sizesOf(palette.activePen.pen).forEachIndexed { index, points ->
            SizeButton(index, points, lit = isPenInHand && index == palette.sizeInHand, enabled = isPenInHand, onPick = { onPickSize(index) }, onSet = { onSetSize(index) })
        }
        Separator(isUpright)
        IconAction(
            Res.drawable.ic_tool_eraser, stringResource(Res.string.tool_eraser), { if (state.isErasing) onOpenEraserSettings() else onSelectEraser() },
            active = state.isErasing,
        )
        IconAction(Res.drawable.ic_tool_lasso, stringResource(Res.string.tool_lasso), { if (state.isSelecting) onOpenLassoSettings() else onSelectLasso() }, active = state.isSelecting)
        TapeButton(palette.tape.color, state.isTaping, onTape)
        IconAction(Res.drawable.ic_tool_text, stringResource(Res.string.tool_text), onSelectText, active = state.isTyping)
        IconAction(Res.drawable.ic_tool_ruler, stringResource(Res.string.tool_ruler), onToggleRuler, active = state.ruler.visible)
        IconAction(Res.drawable.ic_tool_shapes, stringResource(Res.string.tool_shapes), onShapes, active = state.settings.shapeSnapEnabled)
        IconAction(
            Res.drawable.ic_tool_finger, if (fingerDraws) stringResource(Res.string.tool_finger_on) else stringResource(Res.string.tool_finger_off),
            { onToggleFingerDrawing(!fingerDraws) }, Modifier.testTag(FINGER_TOGGLE_TAG), active = fingerDraws,
        )
    }
    val undoAndRedo: @Composable () -> Unit = {
        Separator(isUpright)
        if (showUndo) IconAction(Res.drawable.ic_action_undo, stringResource(Res.string.action_undo), onUndo, enabled = state.canUndo)
        // The undo arrow turned through half a circle, as asked for - and as it should
        // be: redo *is* undo the other way round, so one glyph serves both and the
        // pair cannot drift into looking like unrelated actions.
        IconAction(
            Res.drawable.ic_action_undo, stringResource(Res.string.action_redo), onRedo, Modifier.rotate(180f),
            enabled = state.canRedo,
        )
    }
    val scroll = rememberScrollState()
    if (handle != null) {
        // Placed, and kept clear of the system's bars, by whoever gives it a handle.
        Surface(modifier, shape = shape, color = appColors.card, contentColor = MaterialTheme.colorScheme.onSurface,
            // White paper is as white as the bar.
            border = if (shape == RectangleShape) null else BorderStroke(1.dp, appColors.line), shadowElevation = if (shape == RectangleShape) 0.dp else 6.dp) {
            if (isUpright) {
                Column(Modifier.width(TOOLBAR_THICKNESS), horizontalAlignment = Alignment.CenterHorizontally) {
                    handle()
                    Column(
                        Modifier.weight(1f, fill = false).fadingEnds(scroll, isUpright = true).verticalScroll(scroll).testTag(TOOLS_TAG),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { tools() }
                    Column(Modifier.padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { undoAndRedo() }
                }
            } else {
                Row(Modifier.height(TOOLBAR_THICKNESS), verticalAlignment = Alignment.CenterVertically) {
                    handle()
                    Row(
                        Modifier.weight(1f, fill = false).fadingEnds(scroll, isUpright = false).horizontalScroll(scroll).testTag(TOOLS_TAG),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { tools() }
                    Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) { undoAndRedo() }
                }
            }
        }
        return
    }
    Surface(modifier = modifier.fillMaxWidth(), color = appColors.card, contentColor = MaterialTheme.colorScheme.onSurface) {
        // The app draws edge to edge, and a Material 3 Scaffold does not inset a custom bottom
        // bar for you: without this the favourites sit under the navigation bar, where the
        // gesture pill swallows the taps. Horizontal too, for a landscape tablet whose bar is
        // down one side.
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)), Alignment.Center) {
            Row(Modifier.height(TOOLBAR_THICKNESS).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f, fill = false).fadingEnds(scroll, isUpright = false).horizontalScroll(scroll).testTag(TOOLS_TAG),
                    verticalAlignment = Alignment.CenterVertically,
                ) { tools() }
                undoAndRedo()
            }
        }
    }
}

/** Tools fade out at the end where there are more of them, which is how it is seen that the bar can be pushed along. */
private fun Modifier.fadingEnds(scroll: ScrollState, isUpright: Boolean): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        // Narrower than a picture on a button, so that one that is there by half can still be made out.
        val fade = 16.dp.toPx()
        val length = if (isUpright) size.height else size.width
        fun band(from: Float, to: Float) = drawRect(
            if (isUpright) Brush.verticalGradient(listOf(Color.Transparent, Color.Black), from, to) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), from, to),
            topLeft = if (isUpright) Offset(0f, min(from, to)) else Offset(min(from, to), 0f),
            size = if (isUpright) Size(size.width, fade) else Size(fade, size.height),
            blendMode = BlendMode.DstIn,
        )
        if (scroll.canScrollBackward) band(0f, fade)
        if (scroll.canScrollForward) band(length, length - fade)
    }

@Composable
private fun Separator(isUpright: Boolean) = if (isUpright) HorizontalDivider(Modifier.padding(vertical = 6.dp).width(26.dp), color = appColors.line)
else VerticalDivider(Modifier.padding(horizontal = 6.dp).height(26.dp), color = appColors.line)

/** Human-readable pen names, shared by the toolbar and the pen settings sheet. */
fun PenKind.label(): String = when (this) {
    PenKind.BALLPOINT -> appText(Res.string.pen_ballpoint)
    PenKind.FOUNTAIN -> appText(Res.string.pen_fountain)
    PenKind.CALLIGRAPHY -> appText(Res.string.pen_calligraphy)
    PenKind.PENCIL -> appText(Res.string.pen_pencil)
    PenKind.BRUSH -> appText(Res.string.pen_brush)
    PenKind.MARKER -> appText(Res.string.pen_marker)
    PenKind.HIGHLIGHTER -> appText(Res.string.pen_highlighter)
    PenKind.TAPE -> appText(Res.string.tool_tape)
}

val TOOLBAR_THICKNESS = 56.dp
