package com.example.noteapp.ui.note.tools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import com.example.noteapp.ui.note.NoteEditorViewModel

/**
 * The bar at the bottom of the screen: the pens, or the formatting controls while typing.
 *
 * ## Why this is not inside the editor screen any more
 *
 * It was, and with two panes open side by side there were two of them, each half a window wide -
 * a row of pens, colours, an eraser, a lasso, a ruler and undo, squeezed into a column of paper.
 * Reported from a device: the toolbar should be *whole*, however many panes are open.
 *
 * So the window owns one, for whichever pane has the keyboard, and it takes the editor it acts on
 * as a parameter. Each pane keeps its own title bar, which is per-note by nature - it carries that
 * note's name, its page count and its own menu.
 *
 * The sheets it opens live here too. They belong to the toolbar rather than to the editor
 * screen - a pen's settings are settings of the pen - and keeping them together is what lets the
 * bar move out of the pane in one piece.
 */
@Composable
fun EditorToolbar(
    viewModel: NoteEditorViewModel,
    modifier: Modifier = Modifier,
    showUndo: Boolean = true,
    handle: (@Composable () -> Unit)? = null,
    isUpright: Boolean = false,
    shape: Shape = RectangleShape,
) {
    val state by viewModel.state.collectAsState()
    var showPenSheet by remember { mutableStateOf(false) }
    var showColorSheet by remember { mutableStateOf(false) }
    var showEraserSheet by remember { mutableStateOf(false) }
    var showLassoSheet by remember { mutableStateOf(false) }
    var showShapeSheet by remember { mutableStateOf(false) }
    var showTapeSheet by remember { mutableStateOf(false) }

    if (state.loading || viewModel.inkController == null) return

    // The formatting bar *replaces* the drawing bar rather than joining it. Two toolbars would
    // take a third of a phone's screen, and while the caret is in a paragraph there is no pen to
    // choose.
    if (state.editingText) {
        TextFormatBar(state = state, viewModel = viewModel, modifier = modifier)
    } else {
        InkToolbar(
            state = state,
            onSelectFavourite = viewModel::selectFavourite,
            onOpenPenSettings = { showPenSheet = true },
            onOpenColors = { showColorSheet = true },
            onSelectEraser = { viewModel.selectEraser() },
            onOpenEraserSettings = { showEraserSheet = true },
            onSelectLasso = viewModel::selectLasso,
            onOpenLassoSettings = { showLassoSheet = true },
            onTape = { if (state.isTaping) showTapeSheet = true else viewModel.selectTape() },
            onSelectText = viewModel::selectTextTool,
            onToggleRuler = viewModel::toggleRuler,
            onShapes = {
                if (state.settings.shapeSnapEnabled) showShapeSheet = true else viewModel.setShapeSnapEnabled(true)
            },
            fingerDraws = com.example.noteapp.core.tools.fingerDraws(
                state.settings.fingerAction,
                state.settings.stylusSeen,
            ),
            onToggleFingerDrawing = { draws -> viewModel.setFingerDrawing(draws) },
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            showUndo = showUndo,
            handle = handle,
            isUpright = isUpright,
            shape = shape,
            modifier = modifier,
        )
    }

    if (showPenSheet) {
        PenSettingsSheet(
            brush = state.activeBrush,
            onBrushChange = viewModel::updateActiveBrush,
            onDismiss = { showPenSheet = false },
        )
    }

    if (showColorSheet) {
        ColorPickerSheet(
            color = state.activeBrush.color,
            recentColors = state.palette.recentColors,
            onColorChange = viewModel::chooseColor,
            onDismiss = { showColorSheet = false },
        )
    }

    if (showEraserSheet) {
        EraserSettingsSheet(
            settings = state.eraser,
            onSettingsChange = viewModel::updateEraser,
            onClearPage = {
                viewModel.clearCurrentPage()
                showEraserSheet = false
            },
            onDismiss = { showEraserSheet = false },
        )
    }

    if (showShapeSheet) {
        ShapeSettingsSheet(state.settings, viewModel::updateSettings, onDismiss = { showShapeSheet = false })
    }

    if (showTapeSheet) {
        TapeSettingsSheet(
            settings = state.palette.tape,
            recentColors = state.palette.recentColors,
            onSettingsChange = viewModel::updateTape,
            onShowAll = { shown ->
                viewModel.showUnderTapes(shown)
                showTapeSheet = false
            },
            onDismiss = { showTapeSheet = false },
        )
    }

    if (showLassoSheet) {
        LassoSettingsSheet(
            coverage = state.settings.selectionCoverage,
            onCoverageChange = viewModel::setSelectionCoverage,
            onDismiss = { showLassoSheet = false },
        )
    }
}
