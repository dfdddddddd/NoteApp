package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.SheetTitle
import org.jetbrains.compose.resources.stringResource

const val TABLE_SHEET_TAG: String = "table-insert-sheet"
const val TABLE_ROWS_MORE_TAG: String = "table-rows-more"
const val TABLE_ROWS_FEWER_TAG: String = "table-rows-fewer"
const val TABLE_COLUMNS_MORE_TAG: String = "table-columns-more"
const val TABLE_COLUMNS_FEWER_TAG: String = "table-columns-fewer"
const val TABLE_INSERT_TAG: String = "table-insert"

/**
 * How many rows and columns, asked before the table is made.
 *
 * It used to insert a 3x3 and leave the user to add rows one at a time from the caret menu, which
 * is several taps for the common case of "I know what shape I want". Steppers rather than a drag
 * grid: a grid is quicker with a mouse and almost unusable with a thumb at the edge of a tablet,
 * and the preview below already says what you are about to get.
 *
 * The limits here are the sheet's, not the model's: the document will take a thousand rows by
 * sixty-four columns, which is a sensible ceiling for a *document* and a silly range for a pair of
 * steppers. More rows than this are added from the caret's menu, a row at a time, where someone
 * who genuinely wants a hundred of them already is.
 */
@Composable
fun TableInsertSheet(
    onInsert: (rows: Int, columns: Int) -> Unit,
    onDismiss: () -> Unit,
    initialRows: Int = 3,
    initialColumns: Int = 3,
) {
    AppSheet(onDismiss) {
        TableInsertSheetContent(
            onInsert = onInsert,
            onDismiss = onDismiss,
            initialRows = initialRows,
            initialColumns = initialColumns,
        )
    }
}

/**
 * The sheet's contents, without the sheet.
 *
 * Split out so the steppers and the insert button can be driven by a test: a modal bottom sheet
 * puts its content in a separate window, which Robolectric does not compose - so a test of the
 * whole sheet can only assert that nothing appeared.
 */
@Composable
fun TableInsertSheetContent(
    onInsert: (rows: Int, columns: Int) -> Unit,
    onDismiss: () -> Unit,
    initialRows: Int = 3,
    initialColumns: Int = 3,
) {
    var rows by rememberSaveable { mutableIntStateOf(initialRows) }
    var columns by rememberSaveable { mutableIntStateOf(initialColumns) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
                .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .testTag(TABLE_SHEET_TAG),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SheetTitle(stringResource(Res.string.table_insert))

        Stepper(
            label = stringResource(Res.string.table_rows),
            value = rows,
            range = 1..SHEET_MAX_ROWS,
            fewerTag = TABLE_ROWS_FEWER_TAG,
            moreTag = TABLE_ROWS_MORE_TAG,
            onChange = { rows = it },
        )
        Stepper(
            label = stringResource(Res.string.table_columns),
            value = columns,
            range = 1..SHEET_MAX_COLUMNS,
            fewerTag = TABLE_COLUMNS_FEWER_TAG,
            moreTag = TABLE_COLUMNS_MORE_TAG,
            onChange = { columns = it },
        )

        TablePreview(rows = rows, columns = columns)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
            Button(
                onClick = { onInsert(rows, columns) },
                modifier = Modifier.testTag(TABLE_INSERT_TAG),
            ) {
                Text(stringResource(Res.string.table_insert_size, rows, columns))
            }
        }
    }
}

@Composable
private fun Stepper(
    label: String,
    value: Int,
    range: IntRange,
    fewerTag: String,
    moreTag: String,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f, fill = false).widthIn(min = 88.dp), style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton(
            onClick = { onChange((value - 1).coerceIn(range)) },
            enabled = value > range.first,
            modifier = Modifier.testTag(fewerTag),
        ) {
            AppIcon(Res.drawable.ic_action_zoom_out, stringResource(Res.string.table_fewer, label), tint = LocalContentColor.current)
        }
        Text(
            text = value.toString(),
            modifier = Modifier.widthIn(min = 40.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
        )
        FilledTonalIconButton(
            onClick = { onChange((value + 1).coerceIn(range)) },
            enabled = value < range.last,
            modifier = Modifier.testTag(moreTag),
        ) {
            AppIcon(Res.drawable.ic_add, stringResource(Res.string.table_more, label), tint = LocalContentColor.current)
        }
    }
}

/** A small grid of the shape about to be inserted. Capped, so a 50-row table stays a sheet. */
@Composable
private fun TablePreview(rows: Int, columns: Int) {
    val shownRows = minOf(rows, PREVIEW_LIMIT)
    val shownColumns = minOf(columns, PREVIEW_LIMIT)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(shownRows) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(shownColumns) {
                    Surface(
                        modifier = Modifier.size(width = 26.dp, height = 18.dp),
                        shape = RoundedCornerShape(2.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {}
                }
                if (columns > shownColumns) {
                    Box(
                        modifier = Modifier.height(18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(" ...", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (rows > shownRows) {
            Text("...", style = MaterialTheme.typography.labelSmall)
        }
    }
}

private const val PREVIEW_LIMIT = 6

/** As many as a pair of steppers can reasonably offer; the model itself allows far more. */
private const val SHEET_MAX_ROWS = 50
private const val SHEET_MAX_COLUMNS = 12
