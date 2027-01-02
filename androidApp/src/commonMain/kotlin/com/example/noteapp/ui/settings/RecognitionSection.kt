package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.noteapp.platform.Features
import com.example.noteapp.recognition.ModelStatus
import com.example.noteapp.recognition.RecognitionLanguages
import com.example.noteapp.recognition.RecognitionModelState
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.RowLine
import com.example.noteapp.ui.components.SwitchRow
import org.jetbrains.compose.resources.stringResource

const val RECOGNITION_SWITCH_TAG: String = "recognition-switch"
fun recognitionLanguageTag(tag: String): String = "recognition-language-$tag"
fun recognitionDownloadTag(tag: String): String = "recognition-download-$tag"
fun recognitionDeleteTag(tag: String): String = "recognition-delete-$tag"
fun recognitionStatusTag(tag: String): String = "recognition-status-$tag"

@Composable
fun RecognitionSection(
    automatic: Boolean,
    language: String,
    models: RecognitionModelState,
    onOnlyWhenAsked: (Boolean) -> Unit,
    onLanguage: (String) -> Unit,
) {
    val statuses by models.statuses.collectAsState()
    LaunchedEffect(Unit) { models.refresh() }
    RecognitionSectionContent(
        automatic = automatic,
        language = language,
        statuses = statuses,
        onOnlyWhenAsked = {
            onOnlyWhenAsked(it)
            if (!it) models.download(language)
        },
        onLanguage = {
            onLanguage(it)
            if (automatic) models.download(it)
        },
        onDownload = models::download,
        onDelete = models::delete,
    )
}

@Composable
fun RecognitionSectionContent(
    automatic: Boolean,
    language: String,
    statuses: Map<String, ModelStatus>,
    onOnlyWhenAsked: (Boolean) -> Unit,
    onLanguage: (String) -> Unit,
    onDownload: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwitchRow(
            stringResource(Res.string.recognition_manual), !automatic, onOnlyWhenAsked, Modifier.testTag(RECOGNITION_SWITCH_TAG),
            detail = stringResource(Res.string.recognition_manual_detail),
        )
        RowLine()
        Text(stringResource(Res.string.recognition_language), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
        for (tag in RecognitionLanguages.SUPPORTED) {
            val status = statuses[tag] ?: ModelStatus.UNKNOWN
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.heightIn(min = 48.dp).testTag(recognitionLanguageTag(tag))
                        .selectable(selected = language == tag, role = Role.RadioButton, onClick = { onLanguage(tag) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = language == tag, onClick = null, Modifier.padding(14.dp))
                    Column {
                        Text(RecognitionLanguages.nameOf(tag))
                        Text(
                            when (status) {
                                ModelStatus.UNKNOWN -> stringResource(Res.string.model_checking)
                                ModelStatus.NOT_DOWNLOADED -> stringResource(Res.string.model_missing)
                                ModelStatus.DOWNLOADING -> stringResource(Res.string.model_downloading)
                                ModelStatus.DOWNLOADED -> stringResource(Res.string.model_ready)
                                ModelStatus.FAILED -> stringResource(if (Features.playServices) Res.string.model_failed else Res.string.model_failed_network)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status == ModelStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(recognitionStatusTag(tag)),
                        )
                    }
                }
                when (status) {
                    ModelStatus.NOT_DOWNLOADED, ModelStatus.FAILED ->
                        OutlinedButton(onClick = { onDownload(tag) }, modifier = Modifier.testTag(recognitionDownloadTag(tag))) { Text(stringResource(Res.string.action_download)) }
                    // Not for the one in use: it would only be fetched again.
                    ModelStatus.DOWNLOADED -> if (!automatic || tag != language)
                        TextButton(onClick = { onDelete(tag) }, modifier = Modifier.testTag(recognitionDeleteTag(tag))) { Text(stringResource(Res.string.action_remove)) }
                    else -> Unit
                }
            }
        }
    }
}
