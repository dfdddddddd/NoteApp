package com.example.noteapp.ui.together

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.LivePen
import com.example.noteapp.together.TogetherService
import kotlin.math.roundToInt

const val OTHER_PEN_TAG: String = "other-pen"

/** White can be read on each of them. */
private val COLOURS = listOf(0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFF6A1B9A, 0xFFAD5200, 0xFF00695C).map(::Color)

/** Shows where the others' pens are, each with its name. */
@Composable
fun OtherPens(together: TogetherService, noteId: NoteId?, layout: CanvasLayout, viewportOf: () -> Viewport?) {
    val live by together.live.collectAsState()
    val session = live[noteId] ?: return
    val pens by session.pens.collectAsState()
    if (pens.isEmpty()) return
    val names = session.status.collectAsState().value.peers.associate { it.number to it.name }
    for ((number, pen) in pens) key(number) {
        val colour = COLOURS[number.mod(COLOURS.size)]
        Row(
            // It moves all the time and says nothing that is not in the note: not to be read out.
            Modifier.at(pen, layout, viewportOf).clearAndSetSemantics { testTag = OTHER_PEN_TAG },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.layout.Box(Modifier.size(10.dp).clip(CircleShape).background(colour))
            Text(
                names[number].orEmpty(), Modifier.padding(start = 4.dp).clip(CircleShape).background(colour).padding(horizontal = 6.dp, vertical = 1.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** With the middle of the dot on the place. Read while laying out, so that moving the page recomposes nothing. */
private fun Modifier.at(pen: LivePen, layout: CanvasLayout, viewportOf: () -> Viewport?): Modifier = layout { measurable, constraints ->
    val content = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val viewport = viewportOf()
    val page = layout.page(pen.page)
    layout(constraints.maxWidth, constraints.maxHeight) {
        if (viewport == null || page == null) return@layout
        val x = viewport.toScreenX(page.toCanvasX(pen.x)) - 5.dp.toPx()
        val y = viewport.toScreenY(page.toCanvasY(pen.y)) - content.height / 2f
        if (x > -content.width && y > -content.height && x < constraints.maxWidth && y < constraints.maxHeight) content.place(x.roundToInt(), y.roundToInt())
    }
}

/**
 * Tells the others where the pen is. Only looks at what passes on its way to the canvas, and is not there at all
 * unless somebody is: nothing may stand between the pen and the page for those who write alone.
 */
@Composable
fun followPen(together: TogetherService?, noteId: NoteId?, layout: CanvasLayout, viewportOf: () -> Viewport?): Modifier {
    val live = together?.live?.collectAsState()?.value?.get(noteId) ?: return Modifier
    val status by live.status.collectAsState()
    if (status.peers.isEmpty() || noteId == null) return Modifier
    return Modifier.pointerInput(live, layout) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                val viewport = viewportOf()
                val isOver = event.type == PointerEventType.Release || event.type == PointerEventType.Exit || event.changes.size > 1
                val x = viewport?.toPageX(change.position.x)
                val y = viewport?.toPageY(change.position.y)
                val page = if (isOver || x == null || y == null) null else layout.pageForInput(x, y)
                together.penAt(noteId, page?.let { LivePen(it.id, it.toPageX(x!!), it.toPageY(y!!)) })
            }
        }
    }
}
