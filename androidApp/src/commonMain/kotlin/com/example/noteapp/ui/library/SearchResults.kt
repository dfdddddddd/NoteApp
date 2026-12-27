package com.example.noteapp.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import org.jetbrains.compose.resources.stringResource

/** What a search found: each note's title, and the words around the match. */
@Composable
fun SearchResults(
    query: String,
    results: List<com.example.noteapp.core.search.SearchHit>,
    onOpen: (com.example.noteapp.core.search.SearchHit) -> Unit,
    modifier: Modifier = Modifier,
    handwriting: com.example.noteapp.recognition.HandwritingSearch? = null,
    notesBeingRead: Int = 0,
    onDownloadModel: () -> Unit = {},
) {
    Column(modifier) {
        HandwritingSearchNotice(handwriting, notesBeingRead, onDownloadModel)
        SearchResultList(query, results, onOpen, Modifier.weight(1f).fillMaxWidth())
    }
}

/** Says why something written by hand may be missing from the results. Nothing when nothing is. */
@Composable
private fun HandwritingSearchNotice(
    handwriting: com.example.noteapp.recognition.HandwritingSearch?,
    notesBeingRead: Int,
    onDownloadModel: () -> Unit,
) {
    val language = handwriting?.let { com.example.noteapp.recognition.RecognitionLanguages.nameOf(it.language) }.orEmpty()
    val status = handwriting?.status
    val text = when {
        status == com.example.noteapp.recognition.HandwritingSearch.Status.GETTING_MODEL ->
            stringResource(Res.string.search_model_downloading, language)
        status == com.example.noteapp.recognition.HandwritingSearch.Status.NO_MODEL ->
            stringResource(Res.string.search_model_missing, language)
        status == com.example.noteapp.recognition.HandwritingSearch.Status.ONLY_WHEN_ASKED ->
            stringResource(Res.string.search_manual_only)
        notesBeingRead > 0 -> stringResource(Res.string.search_still_reading)
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).testTag(SEARCH_HANDWRITING_TAG),
        )
        if (status == com.example.noteapp.recognition.HandwritingSearch.Status.NO_MODEL) {
            androidx.compose.material3.TextButton(onClick = onDownloadModel, modifier = Modifier.testTag(SEARCH_DOWNLOAD_TAG)) {
                Text(stringResource(Res.string.action_download))
            }
        }
    }
}

@Composable
private fun SearchResultList(
    query: String,
    results: List<com.example.noteapp.core.search.SearchHit>,
    onOpen: (com.example.noteapp.core.search.SearchHit) -> Unit,
    modifier: Modifier,
) {
    if (query.isBlank()) {
        Box(modifier, Alignment.Center) {
            Text(
                stringResource(Res.string.search_prompt),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        }
        return
    }
    if (results.isEmpty()) {
        Box(modifier, Alignment.Center) {
            Text(stringResource(Res.string.search_nothing_found, query), modifier = Modifier.padding(24.dp).testTag(SEARCH_EMPTY_TAG))
        }
        return
    }
    LazyColumn(modifier) {
        items(results, key = { it.noteId }) { hit ->
            Column(
                Modifier.fillMaxWidth()
                    .testTag(searchResultTag(hit.noteId))
                    .clickable(role = Role.Button) { onOpen(hit) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(hit.title.ifBlank { stringResource(Res.string.untitled_note) }, style = MaterialTheme.typography.titleSmall)
                if (hit.snippet.isNotBlank()) {
                    Text(
                        hit.snippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
            HorizontalDivider()
        }
    }
}
