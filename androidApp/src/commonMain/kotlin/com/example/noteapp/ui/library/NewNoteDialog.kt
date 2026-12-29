package com.example.noteapp.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.Orientation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.ScrollAxis
import com.example.noteapp.core.doc.withPaperColor
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.PaperColourChoice
import com.example.noteapp.ui.settings.readableName
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

/**
 * Collects the choices a note cannot change for free later.
 *
 * Canvas mode is asked up front because the three modes have genuinely different typed-text models
 * (section 3) - converting between them later is possible but shows the user a preview of what
 * changes. Paper size and background are asked here only as conveniences; both are editable at any
 * time, per note or per page.
 */
@Composable
fun NewNoteDialog(
    defaults: AppSettings,
    onDismiss: () -> Unit,
    /** Offers to make the note from a PDF instead. */
    onFromPdf: (() -> Unit)? = null,
    onCreate: (
        title: String,
        canvasMode: CanvasMode,
        pageSize: PageSize,
        background: BackgroundSpec,
        scrollAxis: ScrollAxis,
    ) -> Unit,
) {
    // Seeded from Settings -> New notes, so the dialog opens on whatever the user usually wants.
    var title by remember { mutableStateOf("") }
    var canvasMode by remember { mutableStateOf(defaults.defaultCanvasMode) }
    var paper by remember { mutableStateOf(defaults.defaultPageSize.format ?: PaperFormat.A4) }
    var landscape by remember {
        mutableStateOf(defaults.defaultPageSize.orientation == Orientation.LANDSCAPE)
    }
    var background by remember { mutableStateOf(defaults.defaultBackground) }
    var horizontalScroll by remember { mutableStateOf(false) }

    AppDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.card,
        title = { Text(stringResource(Res.string.new_note_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(Res.string.new_note_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onFromPdf != null) TextButton(onClick = onFromPdf) { Text(stringResource(Res.string.new_note_from_pdf)) }

                SectionLabel(stringResource(Res.string.new_note_canvas))
                CanvasModeOption(
                    selected = canvasMode == CanvasMode.PAGED,
                    title = stringResource(Res.string.canvas_paged),
                    detail = stringResource(Res.string.canvas_paged_detail),
                ) { canvasMode = CanvasMode.PAGED }
                CanvasModeOption(
                    selected = canvasMode == CanvasMode.INFINITE_SCROLL,
                    title = stringResource(Res.string.canvas_infinite_scroll),
                    detail = stringResource(Res.string.canvas_infinite_scroll_detail),
                ) { canvasMode = CanvasMode.INFINITE_SCROLL }
                CanvasModeOption(
                    selected = canvasMode == CanvasMode.INFINITE_CANVAS,
                    title = stringResource(Res.string.canvas_infinite_canvas),
                    detail = stringResource(Res.string.canvas_infinite_canvas_detail),
                ) { canvasMode = CanvasMode.INFINITE_CANVAS }

                if (canvasMode == CanvasMode.INFINITE_SCROLL) {
                    ToggleRow(
                        label = stringResource(Res.string.new_note_sideways),
                        checked = horizontalScroll,
                        onToggle = { horizontalScroll = it },
                    )
                }

                if (canvasMode != CanvasMode.INFINITE_CANVAS) {
                    SectionLabel(stringResource(Res.string.new_note_paper))
                    ChoicePills(
                        options = PaperFormat.entries.map { it to it.name.lowercase().replaceFirstChar(Char::uppercase) },
                        selected = paper,
                        onSelect = { paper = it },
                    )
                    if (canvasMode == CanvasMode.PAGED) {
                        ToggleRow(
                            label = stringResource(Res.string.new_note_landscape),
                            checked = landscape,
                            onToggle = { landscape = it },
                        )
                    }
                }

                SectionLabel(stringResource(Res.string.new_note_background))
                ChoicePills(
                    options = BackgroundPattern.entries.map { it to it.readableName() },
                    selected = background.pattern,
                    onSelect = { background = background.copy(pattern = it) },
                )

                SectionLabel(stringResource(Res.string.paper_colour))
                PaperColourChoice(background.paperColor, { background = background.withPaperColor(it) })
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val orientation =
                        if (landscape) Orientation.LANDSCAPE else Orientation.PORTRAIT
                    onCreate(
                        title.trim(),
                        canvasMode,
                        PageSize.of(paper, orientation),
                        background,
                        if (horizontalScroll) ScrollAxis.HORIZONTAL else ScrollAxis.VERTICAL,
                    )
                },
            ) { Text(stringResource(Res.string.action_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    Spacer(Modifier.height(8.dp))
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CanvasModeOption(
    selected: Boolean,
    title: String,
    detail: String,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, Modifier.padding(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Checkbox(checked = checked, onCheckedChange = null, Modifier.padding(14.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Small reusable prompt, used for renaming notes and naming folders. */
@Composable
fun TextPromptDialog(
    title: String,
    label: String,
    initial: String,
    onDismiss: () -> Unit,
    confirm: String = stringResource(Res.string.action_create),
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value.trim()) },
                enabled = value.isNotBlank(),
            ) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}
