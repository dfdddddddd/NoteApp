package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.ExportResolution
import com.example.noteapp.export.ExportForm
import com.example.noteapp.export.ExportOptions
import com.example.noteapp.export.PagesChoice
import com.example.noteapp.language.nameRes
import com.example.noteapp.platform.Features
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.components.SwitchRow
import org.jetbrains.compose.resources.stringResource

fun exportFormatTag(format: ExportFormat): String = "export-format-${format.name}"
fun exportPagesTag(choice: PagesChoice): String = "export-pages-${choice.name}"
fun exportDpiTag(dpi: Int): String = "export-dpi-$dpi"
const val EXPORT_RANGE_FIELD_TAG: String = "export-range"
const val EXPORT_RANGE_ERROR_TAG: String = "export-range-error"
const val EXPORT_TRANSPARENT_TAG: String = "export-transparent"
const val EXPORT_SHARE_TAG: String = "export-share"
const val EXPORT_FOLDER_TAG: String = "export-folder"
const val EXPORT_EXPLANATION_TAG: String = "export-explanation"

/** Export the note as a PDF, pictures, a Word document or text, to share or to a folder. */
@Composable
fun ExportSheet(
    paged: Boolean,
    pageCount: Int,
    currentPage: Int,
    onShare: (ExportOptions) -> Unit,
    onSaveToFolder: (ExportOptions) -> Unit,
    onDismiss: () -> Unit,
    heading: String = stringResource(Res.string.action_export_short),
) {
    AppSheet(onDismiss) {
        ExportSheetContent(paged, pageCount, currentPage, onShare, onSaveToFolder, heading)
    }
}

/** The sheet's contents, apart from the sheet, so a test can reach them. */
@Composable
fun ExportSheetContent(
    paged: Boolean,
    pageCount: Int,
    currentPage: Int,
    onShare: (ExportOptions) -> Unit,
    onSaveToFolder: (ExportOptions) -> Unit,
    heading: String = stringResource(Res.string.action_export_short),
) {
    var form by remember { mutableStateOf(ExportForm()) }
    val result = form.options(paged, pageCount, currentPage)

    Column(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SheetTitle(heading)

        ChoicePills(
            ExportFormat.entries.map { it to stringResource(it.nameRes()) }, form.format, { form = form.copy(format = it) }, tagOf = ::exportFormatTag,
        )
        Text(
            form.explanation,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(EXPORT_EXPLANATION_TAG),
        )

        if (form.asksPages(paged, pageCount)) {
            Text(stringResource(Res.string.pages), style = MaterialTheme.typography.labelLarge)
            ChoicePills(
                options = PagesChoice.entries.map { choice ->
                    choice to when (choice) {
                        PagesChoice.ALL -> stringResource(Res.string.export_all_pages, pageCount)
                        PagesChoice.THIS_PAGE -> stringResource(Res.string.export_this_page, currentPage + 1)
                        PagesChoice.RANGE -> stringResource(Res.string.export_choose)
                    }
                },
                selected = form.pages,
                onSelect = { form = form.copy(pages = it) },
                tagOf = ::exportPagesTag,
            )
            if (form.pages == PagesChoice.RANGE) {
                OutlinedTextField(
                    value = form.rangeText,
                    onValueChange = { form = form.copy(rangeText = it.take(80)) },
                    label = { Text(stringResource(Res.string.export_range_hint)) },
                    singleLine = true,
                    isError = result is ExportForm.Result.Problem && form.rangeText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag(EXPORT_RANGE_FIELD_TAG),
                )
                if (result is ExportForm.Result.Problem && form.rangeText.isNotBlank()) {
                    Text(
                        result.reason,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.testTag(EXPORT_RANGE_ERROR_TAG),
                    )
                }
            }
        }

        if (form.asksResolution) {
            Text(stringResource(Res.string.export_resolution), style = MaterialTheme.typography.labelLarge)
            ChoicePills(ExportResolution.CHOICES.map { it to stringResource(Res.string.export_dpi, it) }, form.dpi, { form = form.copy(dpi = it) }, tagOf = ::exportDpiTag)
        }
        if (form.asksTransparency) {
            SwitchRow(
                stringResource(Res.string.export_transparent), form.transparent, { form = form.copy(transparent = it) },
                Modifier.testTag(EXPORT_TRANSPARENT_TAG), detail = stringResource(Res.string.export_transparent_detail),
            )
        }

        val ready = (result as? ExportForm.Result.Ready)?.options
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            OutlinedButton(
                onClick = { ready?.let(onSaveToFolder) },
                enabled = ready != null,
                modifier = Modifier.testTag(EXPORT_FOLDER_TAG),
            ) { Text(stringResource(Res.string.export_to_folder)) }
            Button(
                onClick = { ready?.let(onShare) },
                enabled = ready != null,
                modifier = Modifier.testTag(EXPORT_SHARE_TAG),
            ) { Text(stringResource(if (Features.sharing) Res.string.action_share else Res.string.action_save_as)) }
        }
    }
}
