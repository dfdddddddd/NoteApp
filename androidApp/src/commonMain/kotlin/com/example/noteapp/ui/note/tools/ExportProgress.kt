package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.note.ExportProgress
import org.jetbrains.compose.resources.stringResource

const val EXPORT_PROGRESS_TAG: String = "export-progress"

/**
 * Shown while an export runs, and blocking: the export reads the note as it is, and a pen stroke
 * landing half-way through a page it has already drawn would leave the file and the note
 * disagreeing about what the note says.
 */
@Composable
fun ExportProgressDialog(progress: ExportProgress) {
    AppDialog(
        onDismissRequest = {},
        confirmButton = {},
        title = { Text(stringResource(Res.string.export_running)) },
        text = {
            Column(Modifier.fillMaxWidth().testTag(EXPORT_PROGRESS_TAG)) {
                if (progress.total > 0) {
                    LinearProgressIndicator(
                        progress = { progress.done.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(Res.string.page_number, progress.done, progress.total))
                } else {
                    CircularProgressIndicator()
                }
            }
        },
    )
}

/** Shown while several notes are exported: which one it is on. */
@Composable
fun BatchProgressDialog(progress: com.example.noteapp.ui.library.BatchProgress) {
    AppDialog(
        onDismissRequest = {},
        confirmButton = {},
        title = { Text(stringResource(Res.string.export_running)) },
        text = {
            Column(Modifier.fillMaxWidth().testTag(EXPORT_PROGRESS_TAG)) {
                LinearProgressIndicator(
                    progress = { if (progress.total == 0) 0f else progress.done.toFloat() / progress.total },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (progress.title.isBlank()) stringResource(Res.string.export_finishing) else stringResource(Res.string.export_progress_note, progress.done + 1, progress.total, progress.title),
                )
            }
        },
    )
}
