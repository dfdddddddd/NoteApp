package com.example.noteapp.ui.note.text

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ObjectDrag
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.ColourSwatch
import com.example.noteapp.ui.components.spokenNames
import com.example.noteapp.ui.theme.appColors
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.stringResource

/**
 * What the handles and the object menu do, as the editor implements it.
 *
 * Every drag call carries the coalesce key [beginDrag] handed out, so a drag that reports a
 * hundred transforms is still one undo step.
 */
class TextObjectActions(
    val beginDrag: () -> String,
    val setTransform: (ObjectId, Transform, String) -> Unit,
    val setColumnWidth: (ObjectId, Int, Float, String) -> Unit,
    val setRowMinHeight: (ObjectId, Int, Float, String) -> Unit,
    /** Pins the object against being moved, resized, reshaped or typed into - or releases it. */
    val setLocked: (ObjectId, Boolean) -> Unit = { _, _ -> },
    /** Opens a table's own options: colours, grid lines. Tables only. */
    val openTableOptions: (ObjectId) -> Unit = {},
    /** The menu's Edit: the caret goes into the object. */
    val edit: (ObjectId) -> Unit = {},
    /** The menu's Delete. */
    val delete: (ObjectId) -> Unit = {},
    /** The menu's Export, picture. Tables only. */
    val exportPng: (ObjectId) -> Unit = {},
    /** The menu's Export, spreadsheet. Tables only. */
    val exportSpreadsheet: (ObjectId) -> Unit = {},
    /** The menu's Colour, for a sticky note. */
    val setStickyColor: (ObjectId, com.example.noteapp.core.doc.ArgbColor) -> Unit = { _, _ -> },
    /** A picture's Copy. */
    val copy: (ObjectId) -> Unit = {},
    /** One step up or down the page's stack of floating objects. */
    val bringForward: (ObjectId) -> Unit = {},
    val sendBackward: (ObjectId) -> Unit = {},
    /** A picture back to its own size and shape. */
    val resetSize: (ObjectId) -> Unit = {},
    /** A picture a quarter turn clockwise, its edges cut off, and words for what is on it. */
    val turnPicture: (ObjectId) -> Unit = {},
    val cropPicture: (ObjectId) -> Unit = {},
    val describePicture: (ObjectId) -> Unit = {},
    /** A picture anchored to the page's text, or freed to move on its own. */
    val setAnchoredToText: (ObjectId, Boolean) -> Unit = { _, _ -> },
    /** Takes a recording off the page without deleting it. */
    val takeOffPage: (ObjectId) -> Unit = {},
)

/** Test tags, so the Robolectric tests can find a control without knowing where it is drawn. */
const val MOVE_HANDLE_TAG: String = "text-object-move"
const val RESIZE_HANDLE_TAG: String = "text-object-resize"
const val WIDTH_HANDLE_TAG: String = "object-stretch-width"
const val HEIGHT_HANDLE_TAG: String = "object-stretch-height"
const val COLUMN_HANDLE_TAG: String = "table-column-border"
const val ROW_HANDLE_TAG: String = "table-row-border"
const val TABLE_OPTIONS_TAG: String = "table-options"
const val OBJECT_MENU_TAG: String = "object-menu"
const val MENU_EDIT_TAG: String = "object-menu-edit"
const val MENU_LOCK_TAG: String = "object-menu-lock"
const val MENU_EXPORT_TAG: String = "object-menu-export"
const val MENU_DELETE_TAG: String = "object-menu-delete"
const val MENU_COLOUR_TAG: String = "object-menu-colour"
const val MENU_COPY_TAG: String = "object-menu-copy"
const val MENU_MORE_TAG: String = "object-menu-more"
const val MENU_FORWARD_TAG: String = "object-menu-forward"
const val MENU_BACKWARD_TAG: String = "object-menu-backward"
const val MENU_RESET_SIZE_TAG: String = "object-menu-reset-size"
const val MENU_TURN_TAG: String = "object-menu-turn"
const val MENU_CROP_TAG: String = "object-menu-crop"
const val MENU_DESCRIBE_TAG: String = "object-menu-describe"
const val MENU_TEXT_ANCHOR_TAG: String = "object-menu-text-anchor"
const val MENU_OFF_PAGE_TAG: String = "object-menu-off-page"

/** Tag of the swatch for the palette colour at [index]. */
fun menuSwatchTag(index: Int): String = "object-menu-swatch-$index"
const val MENU_EXPORT_PNG_TAG: String = "object-menu-export-png"
const val MENU_EXPORT_XLSX_TAG: String = "object-menu-export-xlsx"

private val HANDLE_SIZE = 32.dp
private val BORDER_HANDLE_SIZE = 24.dp

/** Clear of the move handle and the column chips, which sit above the top edge. */
private val MENU_CLEARANCE = HANDLE_SIZE + 8.dp

/**
 * The selected text box or table: its outline, its handles and its menu.
 *
 * ## Why an overlay rather than part of the canvas
 *
 * The canvas is drawn by two interchangeable surfaces and its pointer events go through one
 * handler whose job is deciding between drawing, erasing, selecting and panning. Dragging a box
 * is none of those: it is a control, like the zoom buttons, and it needs to be *visible* to be
 * discovered at all. So it lives above the canvas as ordinary Compose, and the canvas layer
 * below is left alone.
 *
 * ## Why the viewport is read in layout and not in composition
 *
 * Every position here is derived from the viewport, which changes on every frame of a pan. Read
 * during composition that would recompose this overlay sixty times a second - the
 * recomposition-per-frame problem milestone 3 fixed for the page counter. `Modifier.offset {}`
 * and the menu's `Layout` both run in the *layout* phase, so a pan moves everything without
 * recomposing anything.
 *
 * ## Why a drag is measured from an anchor, and why the anchor is taken at the start
 *
 * Each pointer event reports the *total* movement since the drag began, applied to the object as
 * it was then. See [ObjectDrag]: accumulating per event means a clamp at the edge of the page is
 * permanent, so dragging out to the margin and back does not return.
 *
 * "As it was then" is the part that was wrong at first. The gesture lives in a `pointerInput`
 * block that is not restarted, so a lambda handed to it is the one from the handle's *first*
 * composition - and a second drag measured from the object's original position and the box jumped
 * back. A drag now asks for its anchor when it starts, through the latest composition.
 */
@Composable
fun TextObjectHandles(
    edited: EditedTextObject?,
    viewportOf: () -> Viewport?,
    actions: TextObjectActions,
    modifier: Modifier = Modifier,
) {
    val target = edited ?: return
    val accent = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val handlePx = with(density) { HANDLE_SIZE.toPx() }
    val borderHandlePx = with(density) { BORDER_HANDLE_SIZE.toPx() }
    val clearancePx = with(density) { MENU_CLEARANCE.toPx() }

    // Page coordinates to screen pixels, in one place: a page's own origin on the canvas, then
    // the viewport's scale and offset.
    fun screenX(pageX: Float): Float? =
        viewportOf()?.toScreenX(target.page.toCanvasX(pageX))

    fun screenY(pageY: Float): Float? =
        viewportOf()?.toScreenY(target.page.toCanvasY(pageY))

    fun scale(): Float = (viewportOf()?.scale ?: 1f).coerceAtLeast(0.01f)

    Box(modifier = modifier.fillMaxSize()) {
        // The outline, so it is obvious which object the handles belong to.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val left = screenX(target.outer.left) ?: return@Canvas
            val top = screenY(target.outer.top) ?: return@Canvas
            val right = screenX(target.outer.right) ?: return@Canvas
            val bottom = screenY(target.outer.bottom) ?: return@Canvas
            if (target.editing) {
                // Typing is on: a faint wash and a heavier outline, so the mode shows on the
                // object itself and not only in a menu that may be off to one side.
                drawRect(
                    color = accent.copy(alpha = 0.08f),
                    topLeft = Offset(left, top),
                    size = Size(right - left, bottom - top),
                )
            }
            drawRect(
                color = accent.copy(alpha = if (target.editing) 1f else 0.7f),
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                style = Stroke(width = (if (target.editing) 3f else 1.5f) * density.density),
            )
        }

        // The menu: above the object, or below it when there is no room above. Placed by a custom
        // layout so its own width is known when it is centred - an offset lambda cannot know it.
        ObjectMenuHost(
            anchorOf = {
                val left = screenX(target.outer.left)
                val right = screenX(target.outer.right)
                val top = screenY(target.outer.top)
                val bottom = screenY(target.outer.bottom)
                if (left == null || right == null || top == null || bottom == null) {
                    null
                } else {
                    MenuAnchor(left, right, top, bottom)
                }
            },
            clearancePx = clearancePx,
        ) {
            TextObjectMenu(
                isTable = target.isTable,
                isImage = target.isImage,
                stickyColor = target.stickyColor,
                onStickyColor = { actions.setStickyColor(target.id, it) },
                onCopy = { actions.copy(target.id) },
                onBringForward = { actions.bringForward(target.id) },
                onSendBackward = { actions.sendBackward(target.id) },
                onResetSize = { actions.resetSize(target.id) },
                onTurn = { actions.turnPicture(target.id) },
                onCrop = { actions.cropPicture(target.id) },
                onDescribe = { actions.describePicture(target.id) },
                isPdfPage = target.isPdfPage,
                isRecording = target.isRecording,
                isGraph = target.isGraph,
                onTakeOffPage = { actions.takeOffPage(target.id) },
                anchoredToText = target.anchoredToText,
                canAnchorToText = target.canAnchorToText,
                onAnchoredToTextChange = { actions.setAnchoredToText(target.id, it) },
                locked = target.locked,
                editing = target.editing,
                onEdit = { actions.edit(target.id) },
                onLockedChange = { actions.setLocked(target.id, it) },
                onExportPng = { actions.exportPng(target.id) },
                onExportSpreadsheet = { actions.exportSpreadsheet(target.id) },
                onDelete = { actions.delete(target.id) },
            )
        }

        // A table's own options (colours, grid lines) sit at its top-right corner. A text box has
        // none: there is nothing else about a box to set.
        if (target.isTable) {
            TapChip(
                tag = TABLE_OPTIONS_TAG,
                description = stringResource(Res.string.table_options),
                accent = accent,
                offset = {
                    val x = screenX(target.outer.right) ?: return@TapChip null
                    val y = screenY(target.outer.top) ?: return@TapChip null
                    IntOffset(x.roundToInt(), y.roundToInt())
                },
                draw = { colour -> drawOptionsDots(colour) },
                onTap = { actions.openTableOptions(target.id) },
            )
        }

        // Everything below moves or reshapes the object, so a lock takes all of it away. The menu
        // stays, because it is where a locked object is unlocked.
        if (target.locked) return@Box

        // Move: above and left of the top-left corner, so it never covers the first line of text.
        HandleChip(
            tag = MOVE_HANDLE_TAG,
            description = stringResource(Res.string.action_move),
            accent = accent,
            offset = {
                val x = screenX(target.outer.left) ?: return@HandleChip null
                val y = screenY(target.outer.top) ?: return@HandleChip null
                IntOffset((x - handlePx).roundToInt(), (y - handlePx).roundToInt())
            },
            size = HANDLE_SIZE,
            draw = { colour -> drawMoveGrip(colour) },
            onStart = { key ->
                val from = target.transform
                val within = target.pageBounds
                // Moved from where it was when the drag began. A table is then held entirely on
                // its page by the editor; the corner-keeping clamp here is the looser of the two.
                val update: DragUpdate = { dxPoints, dyPoints ->
                    actions.setTransform(
                        target.id,
                        ObjectDrag.moved(from, dxPoints, dyPoints, within),
                        key,
                    )
                }
                update
            },
            beginDrag = actions.beginDrag,
            scaleOf = ::scale,
        )

        // Resize: the bottom-right corner, which is the one every other app puts it on.
        HandleChip(
            tag = RESIZE_HANDLE_TAG,
            description = stringResource(Res.string.handle_resize),
            accent = accent,
            offset = {
                val x = screenX(target.outer.right) ?: return@HandleChip null
                val y = screenY(target.outer.bottom) ?: return@HandleChip null
                IntOffset(x.roundToInt(), y.roundToInt())
            },
            size = HANDLE_SIZE,
            draw = { colour -> drawResizeGrip(colour) },
            onStart = { key ->
                val spec = target.spec
                val from = target.transform
                val within = target.pageBounds
                val update: DragUpdate = if (spec != null) {
                    // A table has no stored size - its width is its columns and its height is
                    // what its rows measured - so the corner widens the last column. Writing a
                    // size here would be writing a number the layout then ignores.
                    val last = spec.columnCount - 1
                    val startWidth = spec.columnWidth(last)
                    ({ dxPoints, _ ->
                        actions.setColumnWidth(target.id, last, startWidth + dxPoints, key)
                    })
                } else if (target.isImage) {
                    // A picture's corner keeps its proportions; the side handles below stretch it.
                    ({ dxPoints, dyPoints ->
                        actions.setTransform(
                            target.id,
                            ObjectDrag.resizedProportionally(from, dxPoints, dyPoints, within),
                            key,
                        )
                    })
                } else {
                    ({ dxPoints, dyPoints ->
                        actions.setTransform(
                            target.id,
                            ObjectDrag.resized(from, dxPoints, dyPoints, within),
                            key,
                        )
                    })
                }
                update
            },
            beginDrag = actions.beginDrag,
            scaleOf = ::scale,
        )

        // A picture also has a handle in the middle of its right edge, which only widens it, and
        // one in the middle of its bottom edge, which only makes it taller: pulling a side
        // stretches it, as in every other app.
        if (target.isImage) {
            HandleChip(
                tag = WIDTH_HANDLE_TAG,
                description = stringResource(Res.string.handle_width),
                accent = accent,
                offset = {
                    val x = screenX(target.outer.right) ?: return@HandleChip null
                    val y = screenY((target.outer.top + target.outer.bottom) / 2f) ?: return@HandleChip null
                    IntOffset(x.roundToInt(), (y - borderHandlePx / 2f).roundToInt())
                },
                size = BORDER_HANDLE_SIZE,
                draw = { colour -> drawVerticalGrip(colour) },
                onStart = { key ->
                    val from = target.transform
                    val within = target.pageBounds
                    val update: DragUpdate = { dxPoints, _ ->
                        actions.setTransform(target.id, ObjectDrag.widened(from, dxPoints, within), key)
                    }
                    update
                },
                beginDrag = actions.beginDrag,
                scaleOf = ::scale,
            )
            HandleChip(
                tag = HEIGHT_HANDLE_TAG,
                description = stringResource(Res.string.handle_height),
                accent = accent,
                offset = {
                    val x = screenX((target.outer.left + target.outer.right) / 2f) ?: return@HandleChip null
                    val y = screenY(target.outer.bottom) ?: return@HandleChip null
                    IntOffset((x - borderHandlePx / 2f).roundToInt(), y.roundToInt())
                },
                size = BORDER_HANDLE_SIZE,
                draw = { colour -> drawHorizontalGrip(colour) },
                onStart = { key ->
                    val from = target.transform
                    val within = target.pageBounds
                    val update: DragUpdate = { _, dyPoints ->
                        actions.setTransform(target.id, ObjectDrag.heightened(from, dyPoints, within), key)
                    }
                    update
                },
                beginDrag = actions.beginDrag,
                scaleOf = ::scale,
            )
        }

        // A table's column borders, as chips above its top edge, and its row borders as chips
        // down its left. On the borders themselves they would fight with selecting text in a
        // cell, and a cell is the thing most often being aimed at.
        target.columnBorders.forEach { (column, borderX) ->
            HandleChip(
                tag = "$COLUMN_HANDLE_TAG-$column",
                description = stringResource(Res.string.table_column_width, column + 1),
                accent = accent,
                offset = {
                    val x = screenX(borderX) ?: return@HandleChip null
                    val y = screenY(target.outer.top) ?: return@HandleChip null
                    IntOffset(
                        (x - borderHandlePx / 2f).roundToInt(),
                        (y - borderHandlePx).roundToInt(),
                    )
                },
                size = BORDER_HANDLE_SIZE,
                draw = { colour -> drawVerticalGrip(colour) },
                onStart = { key ->
                    val startWidth = target.spec?.columnWidth(column) ?: 0f
                    val update: DragUpdate = { dxPoints, _ ->
                        actions.setColumnWidth(target.id, column, startWidth + dxPoints, key)
                    }
                    update
                },
                beginDrag = actions.beginDrag,
                scaleOf = ::scale,
            )
        }

        target.rowBorders.forEach { (row, borderY) ->
            HandleChip(
                tag = "$ROW_HANDLE_TAG-$row",
                description = stringResource(Res.string.table_row_height, row + 1),
                accent = accent,
                offset = {
                    val x = screenX(target.outer.left) ?: return@HandleChip null
                    val y = screenY(borderY) ?: return@HandleChip null
                    IntOffset(
                        (x - borderHandlePx).roundToInt(),
                        (y - borderHandlePx / 2f).roundToInt(),
                    )
                },
                size = BORDER_HANDLE_SIZE,
                draw = { colour -> drawHorizontalGrip(colour) },
                onStart = { key ->
                    val startHeight = target.rowHeightsPoints.getOrNull(row) ?: 0f
                    val update: DragUpdate = { _, dyPoints ->
                        actions.setRowMinHeight(target.id, row, startHeight + dyPoints, key)
                    }
                    update
                },
                beginDrag = actions.beginDrag,
                scaleOf = ::scale,
            )
        }
    }
}

/** What a handle does while one drag is in flight, told how far it has gone since it began. */
private typealias DragUpdate = (dxPoints: Float, dyPoints: Float) -> Unit

/** Called as a drag begins, so the anchor is taken then; returns what to do as it moves. */
private typealias DragStart = (key: String) -> DragUpdate

/** One tappable chip: a table's options. */
@Composable
private fun TapChip(
    tag: String,
    description: String,
    accent: Color,
    offset: () -> IntOffset?,
    draw: androidx.compose.ui.graphics.drawscope.DrawScope.(Color) -> Unit,
    onTap: () -> Unit,
) {
    Box(
        modifier = Modifier
            .offset { offset() ?: IntOffset(-10_000, -10_000) }
            .size(HANDLE_SIZE)
            .testTag(tag)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onTap),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) { draw(accent) }
    }
}

/**
 * One draggable handle.
 *
 * [offset] returns null while the viewport is not ready yet, which is the one frame between a
 * note opening and its canvas being measured.
 */
@Composable
private fun HandleChip(
    tag: String,
    description: String,
    accent: Color,
    offset: () -> IntOffset?,
    size: Dp,
    draw: androidx.compose.ui.graphics.drawscope.DrawScope.(Color) -> Unit,
    onStart: DragStart,
    beginDrag: () -> String,
    scaleOf: () -> Float,
) {
    // The gesture below is not restarted when the object changes, so every lambda it uses is read
    // through here. Without this it would hold the ones from the first composition.
    val currentStart by rememberUpdatedState(onStart)
    val currentBegin by rememberUpdatedState(beginDrag)
    val currentScale by rememberUpdatedState(scaleOf)

    Box(
        modifier = Modifier
            .offset { offset() ?: IntOffset(-10_000, -10_000) }
            .size(size)
            .testTag(tag)
            .semantics { contentDescription = description }
            .pointerInput(tag) {
                var update: DragUpdate = { _, _ -> }
                var scale = 1f
                var totalX = 0f
                var totalY = 0f
                detectDragGestures(
                    onDragStart = {
                        scale = currentScale()
                        totalX = 0f
                        totalY = 0f
                        update = currentStart(currentBegin())
                    },
                    onDrag = { _, delta ->
                        totalX += delta.x
                        totalY += delta.y
                        update(totalX / scale, totalY / scale)
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) { draw(accent) }
    }
}

// ------------------------------------------------------------------------ the object menu

/** The object's edges on screen, in pixels. */
private class MenuAnchor(val left: Float, val right: Float, val top: Float, val bottom: Float)

/**
 * Places the menu centred over the object, above it - or below when there is no room above.
 *
 * A custom layout, because centring needs the menu's own width and the height decides above or
 * below, and neither is known until it is measured. It runs in the layout phase, so reading the
 * viewport here follows a pan without recomposing.
 */
@Composable
private fun ObjectMenuHost(
    anchorOf: () -> MenuAnchor?,
    clearancePx: Float,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val menu = measurables.firstOrNull()
            ?.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val anchor = anchorOf()
            if (menu == null || anchor == null) return@layout
            val centre = (anchor.left + anchor.right) / 2f
            val x = (centre - menu.width / 2f).roundToInt()
                .coerceIn(0, (constraints.maxWidth - menu.width).coerceAtLeast(0))
            val above = (anchor.top - clearancePx - menu.height).roundToInt()
            val y = if (above >= 0) above else (anchor.bottom + clearancePx).roundToInt()
            menu.place(x, y)
        }
    }
}

/**
 * The menu over a selected box or table: Edit, Lock, Export, Delete.
 *
 * One bar for every kind of object, of pictures rather than words, so that it is as wide on a phone
 * as on a tablet and what is done to a picture is found where it is for a note or a recording.
 *
 * ## The rules
 *
 * A locked object can be unlocked and exported, and nothing else: Edit and Delete are shown but
 * inert, because an item that disappears reads as a bug and the reason these two are inert is the
 * label two items along. A text box has no Export - there is no spreadsheet of a box. Edit is a
 * toggle: while typing is on it reads "Done".
 *
 * Export opens a second pill above the first rather than a popup: a popup is a separate window,
 * which is why the options sheets could not be tested, and a menu that cannot be tested is one
 * that breaks without anyone knowing.
 */
@Composable
fun TextObjectMenu(
    isTable: Boolean,
    locked: Boolean,
    editing: Boolean,
    onEdit: () -> Unit,
    onLockedChange: (Boolean) -> Unit,
    onExportPng: () -> Unit,
    onExportSpreadsheet: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    /** A picture has no text to edit, so its menu is Lock and Delete only. */
    isImage: Boolean = false,
    /** The fill, when the object is a sticky note: the menu then offers Colour. */
    stickyColor: com.example.noteapp.core.doc.ArgbColor? = null,
    onStickyColor: (com.example.noteapp.core.doc.ArgbColor) -> Unit = {},
    onCopy: () -> Unit = {},
    onBringForward: () -> Unit = {},
    onSendBackward: () -> Unit = {},
    onResetSize: () -> Unit = {},
    anchoredToText: Boolean = false,
    canAnchorToText: Boolean = false,
    onAnchoredToTextChange: (Boolean) -> Unit = {},
    /** A placed PDF page: no Copy, Reset size or Anchor to text, which are about pictures. */
    isPdfPage: Boolean = false,
    /** A recording has a picture's menu, a colour, and a way off the page that keeps it. */
    isRecording: Boolean = false,
    /** A graph has a picture's menu, and Edit for its equation. */
    isGraph: Boolean = false,
    onTakeOffPage: () -> Unit = {},
    onTurn: () -> Unit = {},
    onCrop: () -> Unit = {},
    onDescribe: () -> Unit = {},
) {
    var exportOpen by remember { mutableStateOf(false) }
    var colourOpen by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    val showMore = moreOpen && isImage
    // A menu that was showing Export must not keep it open across a different object.
    val showExport = exportOpen && isTable
    val showColours = colourOpen && stickyColor != null

    Column(
        modifier = modifier.testTag(OBJECT_MENU_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showMore && !isPdfPage && !isRecording && !isGraph) {
            MenuPill {
                // Stays open: a photo that is upside down is turned twice.
                MenuItem(stringResource(Res.string.picture_turn), Res.drawable.ic_rotate_right, MENU_TURN_TAG, enabled = !locked, named = true, onClick = onTurn)
                MenuItem(stringResource(Res.string.picture_crop), Res.drawable.ic_crop, MENU_CROP_TAG, enabled = !locked, named = true) {
                    moreOpen = false
                    onCrop()
                }
                MenuItem(stringResource(Res.string.picture_describe), Res.drawable.ic_text_ad, MENU_DESCRIBE_TAG, enabled = !locked, named = true) {
                    moreOpen = false
                    onDescribe()
                }
            }
        }
        if (showMore) {
            // A picture's arranging, a row above: the main row stays the four everyday actions.
            MenuPill {
                MenuItem(stringResource(Res.string.object_forward), Res.drawable.ic_flip_to_front, MENU_FORWARD_TAG, enabled = !locked, named = true) {
                    moreOpen = false
                    onBringForward()
                }
                MenuItem(stringResource(Res.string.object_backward), Res.drawable.ic_flip_to_back, MENU_BACKWARD_TAG, enabled = !locked, named = true) {
                    moreOpen = false
                    onSendBackward()
                }
                if (!isPdfPage) {
                    MenuItem(stringResource(Res.string.object_reset_size), Res.drawable.ic_aspect_ratio, MENU_RESET_SIZE_TAG, enabled = !locked, named = true) {
                        moreOpen = false
                        onResetSize()
                    }
                    if (isRecording) {
                        MenuItem(stringResource(Res.string.object_off_page), Res.drawable.ic_close, MENU_OFF_PAGE_TAG, enabled = !locked, named = true) {
                            moreOpen = false
                            onTakeOffPage()
                        }
                    }
                }
            }
        }
        if (showColours) {
            MenuPill {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val colours = com.example.noteapp.core.doc.StickyColors.ALL +
                        if (isRecording) listOf(com.example.noteapp.core.doc.AudioColors.DEFAULT) else emptyList()
                    val names = colours.spokenNames()
                    colours.forEachIndexed { index, colour ->
                        ColourSwatch(names[index], colour, chosen = colour == stickyColor, Modifier.testTag(menuSwatchTag(index))) {
                            colourOpen = false
                            onStickyColor(colour)
                        }
                    }
                }
            }
        }
        if (showExport) {
            MenuPill {
                MenuItem(stringResource(Res.string.picture), Res.drawable.ic_image, MENU_EXPORT_PNG_TAG, named = true) {
                    exportOpen = false
                    onExportPng()
                }
                MenuItem(stringResource(Res.string.spreadsheet), Res.drawable.ic_table, MENU_EXPORT_XLSX_TAG, named = true) {
                    exportOpen = false
                    onExportSpreadsheet()
                }
            }
        }
        MenuPill {
            // A toggle. While typing is on it is a tick, and lit, so the mode is never a secret: the
            // only other sign is a caret that blinks, which an empty cell hides.
            if (!isImage || isGraph) {
                MenuItem(
                    label = if (editing) stringResource(Res.string.action_done) else stringResource(Res.string.action_edit),
                    icon = if (editing) Res.drawable.ic_check else Res.drawable.ic_edit,
                    tag = MENU_EDIT_TAG,
                    enabled = !locked,
                    selected = editing,
                ) {
                    exportOpen = false
                    onEdit()
                }
            }
            if (isImage) {
                // Arranging opens a row above: the bar itself stays the everyday actions.
                MenuItem(stringResource(Res.string.object_arrange), Res.drawable.ic_layers, MENU_MORE_TAG, selected = showMore) {
                    colourOpen = false
                    moreOpen = !moreOpen
                }
            }
            if (isImage && !isPdfPage) {
                // Says what tapping it will do. Disabled on a page with no text to anchor to.
                MenuItem(
                    label = if (anchoredToText) stringResource(Res.string.object_free) else stringResource(Res.string.object_anchor),
                    icon = Res.drawable.ic_anchor,
                    tag = MENU_TEXT_ANCHOR_TAG,
                    enabled = !locked && (anchoredToText || canAnchorToText),
                    selected = anchoredToText,
                ) {
                    moreOpen = false
                    onAnchoredToTextChange(!anchoredToText)
                }
            }
            if (stickyColor != null) {
                MenuItem(stringResource(Res.string.colour), Res.drawable.ic_action_palette, MENU_COLOUR_TAG, enabled = !locked, selected = showColours) {
                    exportOpen = false
                    moreOpen = false
                    colourOpen = !colourOpen
                }
            }
            MenuItem(
                if (locked) stringResource(Res.string.action_unlock) else stringResource(Res.string.action_lock), if (locked) Res.drawable.ic_lock else Res.drawable.ic_lock_open, MENU_LOCK_TAG,
                selected = locked,
            ) {
                exportOpen = false
                onLockedChange(!locked)
            }
            if (isImage && !isPdfPage) {
                MenuItem(stringResource(Res.string.action_copy), Res.drawable.ic_content_copy, MENU_COPY_TAG) {
                    moreOpen = false
                    onCopy()
                }
            }
            if (isTable) {
                MenuItem(stringResource(Res.string.action_export_short), Res.drawable.ic_upload, MENU_EXPORT_TAG, selected = showExport) {
                    exportOpen = !exportOpen
                }
            }
            MenuItem(stringResource(Res.string.action_delete), Res.drawable.ic_delete, MENU_DELETE_TAG, enabled = !locked, colour = MaterialTheme.colorScheme.error) {
                exportOpen = false
                onDelete()
            }
        }
    }
}

@Composable
private fun MenuPill(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = appColors.card,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 6.dp,
    ) {
        // On a narrow phone with large letters the names need a second line.
        FlowRow(Modifier.padding(horizontal = 4.dp)) {
            content()
        }
    }
}

/** One action on the bar: its picture, and its name beside it in the rows that open above. */
@Composable
private fun MenuItem(
    label: String,
    icon: DrawableResource,
    tag: String,
    enabled: Boolean = true,
    selected: Boolean = false,
    named: Boolean = false,
    colour: Color = if (selected) appColors.onSelected else MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    val tint = colour.copy(alpha = if (enabled) 1f else 0.38f)
    Row(
        modifier = Modifier
            .testTag(tag)
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) appColors.selected else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (!named) contentDescription = label; if (selected) this.selected = true }
            .height(42.dp)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AppIcon(icon, null, tint = tint)
        if (named) Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = tint.alpha))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.chipBackground(accent: Color) {
    drawCircle(color = accent, radius = size.minDimension / 2f)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMoveGrip(accent: Color) {
    chipBackground(accent)
    // Four dots: a grip, not an arrow, because an arrow has to point somewhere and this does not.
    val step = size.minDimension / 5f
    val centre = Offset(size.width / 2f, size.height / 2f)
    for (dx in -1..1 step 2) {
        for (dy in -1..1 step 2) {
            drawCircle(
                color = Color.White,
                radius = step / 4f,
                center = Offset(centre.x + dx * step / 1.6f, centre.y + dy * step / 1.6f),
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawResizeGrip(accent: Color) {
    chipBackground(accent)
    val inset = size.minDimension / 3.2f
    drawLine(
        color = Color.White,
        start = Offset(inset, size.height - inset),
        end = Offset(size.width - inset, inset),
        strokeWidth = size.minDimension / 12f,
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawOptionsDots(accent: Color) {
    chipBackground(accent)
    val step = size.minDimension / 5f
    for (index in -1..1) {
        drawCircle(
            color = Color.White,
            radius = step / 4.5f,
            center = Offset(size.width / 2f, size.height / 2f + index * step * 0.8f),
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawVerticalGrip(accent: Color) {
    chipBackground(accent)
    val inset = size.minDimension / 3.5f
    drawLine(
        color = Color.White,
        start = Offset(size.width / 2f, inset),
        end = Offset(size.width / 2f, size.height - inset),
        strokeWidth = size.minDimension / 10f,
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHorizontalGrip(accent: Color) {
    chipBackground(accent)
    val inset = size.minDimension / 3.5f
    drawLine(
        color = Color.White,
        start = Offset(inset, size.height / 2f),
        end = Offset(size.width - inset, size.height / 2f),
        strokeWidth = size.minDimension / 10f,
    )
}
