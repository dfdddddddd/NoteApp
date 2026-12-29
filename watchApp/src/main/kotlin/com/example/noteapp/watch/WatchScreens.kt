package com.example.noteapp.watch

import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.BasicSwipeToDismissBox
import androidx.wear.compose.foundation.hierarchicalFocusGroup
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import java.io.File

/** All of the app: the list, and over it the note that is open. */
@Composable
fun WatchApp(shelf: WatchShelf, onLeave: () -> Unit, sharp: (File, PageView.Region) -> Bitmap? = ::sharpPart) {
    val version by shelf.changes.collectAsState()
    val notes = remember(shelf, version) { shelf.notes() }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val open = notes.find { it.id == openId }
    // While a page is zoomed in, a finger that goes to the right moves the page.
    var isZoomed by remember(openId) { mutableStateOf(false) }

    // Taken off while it was open. If it comes back, it does not open by itself.
    LaunchedEffect(openId, open == null) { if (open == null) openId = null }
    BackHandler(enabled = open != null && !isZoomed) { openId = null }

    MaterialTheme {
        BasicSwipeToDismissBox(
            onDismissed = { if (open == null) onLeave() else openId = null },
            backgroundKey = if (open == null) "outside" else "list",
            contentKey = open?.id?.let { "note $it" } ?: "list",
            userSwipeEnabled = !isZoomed,
        ) { isBackground ->
            Box(Modifier.fillMaxSize().hierarchicalFocusGroup(active = !isBackground)) {
                when {
                    open != null && !isBackground -> NotePages(shelf, open, version, sharp, onZoomed = { isZoomed = it })
                    open != null || !isBackground -> NoteList(notes, onOpen = { openId = it })
                }
            }
        }
    }
}

@Composable
private fun NoteList(notes: List<WatchNote>, onOpen: (String) -> Unit) {
    val state = rememberTransformingLazyColumnState()
    // Rows get smaller towards the top and the bottom, so that the round edge does not cut them off.
    val shrinking = rememberTransformationSpec()
    ScreenScaffold(scrollState = state) { padding ->
        if (notes.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), Alignment.Center) {
                Text(stringResource(R.string.nothing_here), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            }
            return@ScreenScaffold
        }
        TransformingLazyColumn(state = state, contentPadding = padding) {
            item(key = "heading") { ListHeader { Text(stringResource(R.string.notes)) } }
            items(notes, key = { "note " + it.id }) { note ->
                Button(
                    onClick = { onOpen(note.id) },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, shrinking),
                    transformation = SurfaceTransformation(shrinking),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    secondaryLabel = { Text(changed(note.modifiedAtMillis), maxLines = 1) },
                    label = { Text(note.title.ifBlank { stringResource(R.string.untitled) }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

/** The time for today, and the day for any other. */
@Composable
private fun changed(atMillis: Long): String {
    val context = LocalContext.current
    val flags = if (DateUtils.isToday(atMillis)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    return remember(atMillis, flags) { DateUtils.formatDateTime(context, atMillis, flags) }
}

/**
 * How far to turn for one page. A bezel moves in clicks, and each is a page; a crown turns smoothly, and
 * there it takes a turn that would scroll a fifth of the screen.
 */
@Composable
internal fun rememberBezelSteps(screenPx: Float): BezelSteps {
    val context = LocalContext.current
    return remember(screenPx) {
        val hasClicks = context.packageManager.hasSystemFeature(CLICKS)
        BezelSteps(stepPx = if (hasClicks) 1f else screenPx / 5)
    }
}

/** What Wear OS calls a bezel or crown with clicks. */
private const val CLICKS = "android.hardware.rotaryencoder.lowres"
