package com.example.noteapp.ui.note

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.TextConflict
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

const val TEXT_CONFLICT_TAG: String = "text-conflict"

/** A paragraph that two devices rewrote: both texts, and which to keep. Stays until it is answered. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextConflictNotice(conflict: TextConflict, onChoose: (NoteEditorViewModel.TextChoice) -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.widthIn(max = 440.dp).testTag(TEXT_CONFLICT_TAG), shape = RoundedCornerShape(16.dp), color = appColors.card, shadowElevation = 6.dp) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(Res.string.conflict_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Version(stringResource(Res.string.conflict_here), conflict.text)
            Version(stringResource(Res.string.conflict_there), conflict.otherText)
            FlowRow {
                TextButton({ onChoose(NoteEditorViewModel.TextChoice.THIS) }) { Text(stringResource(Res.string.conflict_keep_this)) }
                TextButton({ onChoose(NoteEditorViewModel.TextChoice.OTHER) }) { Text(stringResource(Res.string.conflict_use_other)) }
                TextButton({ onChoose(NoteEditorViewModel.TextChoice.BOTH) }) { Text(stringResource(Res.string.conflict_keep_both)) }
            }
        }
    }
}

@Composable
private fun Version(label: String, text: String) = Column {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(text.ifBlank { "–" }, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
}
