package com.example.noteapp.ui.note.canvas

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlinx.coroutines.delay

const val PAGE_READER_TAG: String = "page-reader"

/**
 * The page being looked at, for TalkBack: which one it is, the words on it, and the way to the next.
 *
 * The canvas is a picture, and says nothing by itself. This lies over it, takes no touches, and is there
 * only while something reads the screen, so that it costs the pen nothing.
 */
@Composable
fun PageReader(
    page: PlacedPage?,
    pageCount: Int,
    /** Moves when anything on the page does. */
    revision: Any,
    wordsOn: suspend (PlacedPage) -> String,
    onGoTo: (Int) -> Unit,
) {
    if (page == null || !screenIsRead()) return
    var words by remember(page.id) { mutableStateOf("") }
    LaunchedEffect(page.id, revision) {
        delay(SETTLE_MILLIS)
        words = wordsOn(page).take(MOST_LETTERS)
    }
    Box(
        Modifier.fillMaxSize().testTag(PAGE_READER_TAG).semantics {
            contentDescription = appText(Res.string.page_number, page.index + 1, pageCount) + "\n" + words.ifEmpty { appText(Res.string.page_text_none) }
            customActions = listOfNotNull(
                (page.index + 1).takeIf { it < pageCount }?.let { CustomAccessibilityAction(appText(Res.string.page_next)) { onGoTo(it); true } },
                (page.index - 1).takeIf { it >= 0 }?.let { CustomAccessibilityAction(appText(Res.string.page_previous)) { onGoTo(it); true } },
            )
        },
    )
}

/** Whether something that reads the screen out, like TalkBack, is on now. */
@Composable
internal expect fun screenIsRead(): Boolean

private const val SETTLE_MILLIS = 400L

/** More than this in one go is refused by the system, and nobody listens to the end of it. */
private const val MOST_LETTERS = 20_000
