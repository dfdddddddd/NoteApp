package com.example.noteapp.ui.note.text

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import org.jetbrains.compose.resources.stringResource

const val TYPE_WRITING_FIELD_TAG: String = "type-writing-field"
const val TYPE_WRITING_KEEP_TAG: String = "type-writing-keep"
const val TYPE_WRITING_DONE_TAG: String = "type-writing-done"

/**
 * What the handwriting was read as, to be put right before it takes the handwriting's place. [left] strokes were not read
 * and stay as they are.
 */
@Composable
fun TypeWritingDialog(read: String, left: Int, onDone: (text: String, keep: Boolean) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable(read) { mutableStateOf(read) }
    var keep by rememberSaveable(read) { mutableStateOf(false) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.typing_menu)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text(stringResource(Res.string.typing_label)) },
                    minLines = 2, maxLines = 8,
                    modifier = Modifier.fillMaxWidth().testTag(TYPE_WRITING_FIELD_TAG),
                )
                if (left > 0) Text(stringResource(Res.string.typing_left), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(keep, role = Role.Checkbox) { keep = it }.testTag(TYPE_WRITING_KEEP_TAG),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(keep, onCheckedChange = null)
                    Text(stringResource(Res.string.typing_keep), Modifier.padding(start = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(text, keep) }, enabled = text.isNotBlank(), modifier = Modifier.testTag(TYPE_WRITING_DONE_TAG)) { Text(stringResource(Res.string.action_insert)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
