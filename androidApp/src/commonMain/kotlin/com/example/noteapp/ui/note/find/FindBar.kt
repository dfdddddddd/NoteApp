package com.example.noteapp.ui.note.find

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.LARGE_TEXT
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

const val FIND_FIELD_TAG: String = "find-field"
const val FIND_COUNT_TAG: String = "find-count"

/** What the bar covers at the top of the canvas, which the place gone to must not be under. */
val FIND_BAR_HEIGHT = 72.dp

/** The search inside a note: what to look for, which place of how many, and on to the next. */
@Composable
fun FindBar(
    state: FindState,
    onQuery: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    onReadHandwriting: () -> Unit,
    onFocus: (Boolean) -> Unit,
    /** Goes up when the search is asked for again while it is open: Ctrl+F goes back to the field. */
    asked: Int,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    var field by remember { mutableStateOf(TextFieldValue(state.query)) }
    LaunchedEffect(asked) {
        field = field.copy(selection = TextRange(0, field.text.length))
        runCatching { focus.requestFocus() }
    }
    Surface(modifier.widthIn(max = 560.dp).fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = appColors.card, shadowElevation = 6.dp) {
        Column {
            Row(Modifier.height(52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), Alignment.CenterStart) {
                    if (field.text.isEmpty()) {
                        Text(
                            stringResource(if (LocalDensity.current.fontScale > LARGE_TEXT) Res.string.find_hint_short else Res.string.find_hint), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = field,
                        onValueChange = { field = it; onQuery(it.text) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onNext() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { onFocus(it.isFocused) }.testTag(FIND_FIELD_TAG)
                            .semantics { contentDescription = appText(Res.string.find_hint) },
                    )
                }
                val found = state.places.isNotEmpty()
                val count = when {
                    state.query.isBlank() -> ""
                    found -> stringResource(Res.string.find_count, state.current + 1, state.places.size)
                    state.searching -> stringResource(Res.string.find_searching)
                    else -> stringResource(Res.string.find_nothing)
                }
                Text(
                    count, Modifier.padding(horizontal = 8.dp).testTag(FIND_COUNT_TAG),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
                IconAction(Res.drawable.ic_keyboard_arrow_up, stringResource(Res.string.find_previous), onPrevious, enabled = found)
                IconAction(Res.drawable.ic_keyboard_arrow_down, stringResource(Res.string.find_next), onNext, enabled = found)
                IconAction(Res.drawable.ic_close, stringResource(Res.string.find_close), onClose)
            }
            if (state.unread) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Res.string.find_unread), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onReadHandwriting) { Text(stringResource(Res.string.find_read_now)) }
                }
            }
        }
    }
}

/** Marks over the canvas where the words are. Follows a pan in the drawing alone, without recomposing. */
@Composable
fun FindMarks(state: FindState, layout: CanvasLayout, viewportOf: () -> Viewport?, modifier: Modifier = Modifier) {
    if (state.places.isEmpty()) return
    val pages = remember(layout) { layout.pages.associateBy { it.id } }
    Canvas(modifier.fillMaxSize()) {
        val viewport = viewportOf() ?: return@Canvas
        val round = CornerRadius(3.dp.toPx())
        val room = 2.dp.toPx()
        state.places.forEachIndexed { index, place ->
            val page = pages[place.page] ?: return@forEachIndexed
            val current = index == state.current
            for (area in place.areas) {
                val on = viewport.toScreenRect(page.toCanvasRect(area))
                if (on.right < 0f || on.bottom < 0f || on.left > size.width || on.top > size.height) continue
                val corner = Offset(on.left - room, on.top - room)
                val extent = Size(on.width + 2 * room, on.height + 2 * room)
                drawRoundRect(if (current) CURRENT_MARK else MARK, corner, extent, round)
                if (current) drawRoundRect(CURRENT_EDGE, corner, extent, round, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

// Over white and over black paper alike, so not from the theme.
private val MARK = Color(0x59FFD400)
private val CURRENT_MARK = Color(0x73FF9100)
private val CURRENT_EDGE = Color(0xFFFF6D00)
