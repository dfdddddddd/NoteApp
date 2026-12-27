package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.tools.ToolPalette
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.ColourSwatch
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.components.SwitchRow
import com.example.noteapp.ui.components.spokenNames
import org.jetbrains.compose.resources.stringResource

const val TABLE_OPTIONS_SHEET_TAG: String = "table-options-sheet"
const val TABLE_LOCK_SWITCH_TAG: String = "table-lock-switch"
const val TABLE_HEADER_SWITCH_TAG: String = "table-header-switch"
const val TABLE_GRID_SWITCH_TAG: String = "table-grid-switch"
const val TABLE_EXPORT_PNG_TAG: String = "table-export-png"
const val TABLE_EXPORT_XLSX_TAG: String = "table-export-xlsx"
const val TABLE_BORDER_SWATCHES_TAG: String = "table-border-swatches"
const val TABLE_HEADER_SWATCHES_TAG: String = "table-header-swatches"

/**
 * Everything about a table that is not its shape: colours, grid lines, the lock, exports.
 *
 * Opened from the table's own options chip rather than from the editor's menu, because every one
 * of these settings is about *that* table and the editor menu is already the longest list in the
 * app.
 */
@Composable
fun TableOptionsSheet(
    spec: TableSpec,
    locked: Boolean,
    onChange: (TableSpec) -> Unit,
    onLockedChange: (Boolean) -> Unit,
    onExportPng: () -> Unit,
    onExportSpreadsheet: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismiss) {
        TableOptionsSheetContent(
            spec = spec,
            locked = locked,
            onChange = onChange,
            onLockedChange = onLockedChange,
            onExportPng = onExportPng,
            onExportSpreadsheet = onExportSpreadsheet,
            onDismiss = onDismiss,
        )
    }
}

/** The contents, without the sheet, so a test can reach them. See [TableInsertSheetContent]. */
@Composable
fun TableOptionsSheetContent(
    spec: TableSpec,
    locked: Boolean,
    onChange: (TableSpec) -> Unit,
    onLockedChange: (Boolean) -> Unit,
    onExportPng: () -> Unit,
    onExportSpreadsheet: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
                .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .testTag(TABLE_OPTIONS_SHEET_TAG),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetTitle(stringResource(Res.string.table))

        SwitchRow(
            title = stringResource(Res.string.table_locked),
            detail = stringResource(Res.string.table_locked_detail),
            checked = locked,
            modifier = Modifier.testTag(TABLE_LOCK_SWITCH_TAG),
            onChange = onLockedChange,
        )

        // Everything below changes the table, which a lock exists to prevent. Shown but inert,
        // rather than hidden: a disappearing list of settings reads as a bug, and the reason they
        // are inert is the switch directly above them.
        SwitchRow(
            title = stringResource(Res.string.table_header),
            detail = stringResource(Res.string.table_header_detail),
            checked = spec.headerRow,
            modifier = Modifier.testTag(TABLE_HEADER_SWITCH_TAG),
            enabled = !locked,
            onChange = { onChange(spec.copy(headerRow = it)) },
        )
        SwitchRow(
            title = stringResource(Res.string.table_grid),
            detail = stringResource(Res.string.table_grid_detail),
            checked = spec.innerBorders,
            modifier = Modifier.testTag(TABLE_GRID_SWITCH_TAG),
            enabled = !locked,
            onChange = { onChange(spec.copy(innerBorders = it)) },
        )

        ColorRow(
            label = stringResource(Res.string.table_border_colour),
            selected = spec.borderColor,
            tag = TABLE_BORDER_SWATCHES_TAG,
            enabled = !locked,
            onPick = { onChange(spec.copy(borderColor = it)) },
        )
        ColorRow(
            label = stringResource(Res.string.table_header_fill),
            selected = spec.headerFill ?: ArgbColor.TRANSPARENT,
            tag = TABLE_HEADER_SWATCHES_TAG,
            enabled = !locked,
            includeNone = true,
            onPick = { picked ->
                onChange(
                    spec.copy(
                        headerFill = picked.takeIf { it != ArgbColor.TRANSPARENT },
                        // A fill nobody can see is not a choice, so picking one turns the header
                        // row on rather than leaving the user to wonder why nothing happened.
                        headerRow = spec.headerRow || picked != ArgbColor.TRANSPARENT,
                    ),
                )
            },
        )

        HorizontalDivider()

        Text(stringResource(Res.string.table_export), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { onDismiss(); onExportPng() },
                modifier = Modifier.testTag(TABLE_EXPORT_PNG_TAG),
            ) {
                Text(stringResource(Res.string.table_export_picture))
            }
            FilledTonalButton(
                onClick = { onDismiss(); onExportSpreadsheet() },
                modifier = Modifier.testTag(TABLE_EXPORT_XLSX_TAG),
            ) {
                Text(stringResource(Res.string.table_export_sheet))
            }
        }
        Text(
            stringResource(Res.string.table_export_detail),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_done)) }
        }
    }
}

/**
 * A scrolling row of the full palette.
 *
 * The whole grid rather than a handful: "add an option for more colours" was the ask, and a row
 * that scrolls costs nothing until it is used. [includeNone] puts a transparent swatch first,
 * which is how a header fill is turned off.
 */
@Composable
private fun ColorRow(
    label: String,
    selected: ArgbColor,
    tag: String,
    onPick: (ArgbColor) -> Unit,
    enabled: Boolean = true,
    includeNone: Boolean = false,
) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val colors = buildList {
            if (includeNone) add(ArgbColor.TRANSPARENT)
            addAll(ToolPalette.fullSwatches())
        }
        val names = remember(colors) { colors.spokenNames() }
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(tag),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(colors.size) { index ->
                val swatch = colors[index]
                ColourSwatch(names[index], swatch, chosen = swatch == selected, Modifier.testTag("$tag-$index"), enabled = enabled) { onPick(swatch) }
            }
        }
    }
}
