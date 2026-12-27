package com.example.noteapp.ui.math

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.math.check.ReadLine
import com.example.noteapp.core.math.check.Verdict
import com.example.noteapp.core.settings.MathsMarkSettings
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.ColourSwatch
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.components.spokenNames
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

const val MATHS_MARKS_TAG = "maths-marks"
const val MATHS_MARKS_WHY_TAG = "maths-marks-why"
const val MATHS_MARKS_LOOK_TAG = "maths-marks-look"
const val MATHS_MARKS_CLOSE_TAG = "maths-marks-close"
fun mathsMarkStyleTag(style: MathsMarkSettings.Style) = "maths-marks-$style"
fun mathsMarkColorTag(index: Int) = "maths-marks-color-$index"

/** Something to be marked. [isDoubtful] when it may be the app that read it wrong. */
data class MathsMark(val bounds: RectPt, val isDoubtful: Boolean)

/**
 * Around what is wrong in this line, and around what it comes from in the one above. [boundsOf] says where a stroke is.
 * What has a stroke missing has been changed since, and is not marked any more.
 */
internal fun ReadLine.marks(boundsOf: (String) -> RectPt?): List<MathsMark> = if (check.verdict != Verdict.WRONG) emptyList() else marked.groupBy { it in strokeIds }.values.mapNotNull { ids ->
    ids.map { boundsOf(it) ?: return@mapNotNull null }.reduce { a, b -> a.union(b) }.let { MathsMark(it, isDoubtful || misread != null) }
}

/** The mistakes, over the page. They are no part of the note. Follows a pan in the drawing alone, without recomposing. */
@Composable
fun MathsMarksOnPage(marks: List<MathsMark>, page: ObjectId?, look: MathsMarkSettings, layout: CanvasLayout, viewportOf: () -> Viewport?, modifier: Modifier = Modifier) {
    val placed = remember(layout, page) { layout.pages.firstOrNull { it.id == page } } ?: return
    val color = Color(look.color.packed)
    Canvas(modifier.fillMaxSize()) {
        val viewport = viewportOf() ?: return@Canvas
        val room = 4.dp.toPx()
        val dashes = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx()))
        for (mark in marks) {
            val on = viewport.toScreenRect(placed.toCanvasRect(mark.bounds))
            val corner = Offset(on.left - room, on.top - room)
            val extent = Size(on.width + 2 * room, on.height + 2 * room)
            if (look.style == MathsMarkSettings.Style.UNDERLINE) {
                val y = on.bottom + room
                drawLine(color, Offset(corner.x, y), Offset(corner.x + extent.width, y), 3.dp.toPx(), StrokeCap.Round, if (mark.isDoubtful) dashes else null)
            } else {
                val round = CornerRadius(4.dp.toPx())
                drawRoundRect(color.copy(alpha = if (mark.isDoubtful) 0.15f else 0.35f), corner, extent, round)
                if (mark.isDoubtful) drawRoundRect(color, corner, extent, round, Stroke(1.5.dp.toPx(), pathEffect = dashes))
            }
        }
    }
}

/** Whether one of [marks] is so far up that a bar at the top would lie on it. */
internal fun areNearTop(marks: List<MathsMark>, page: ObjectId?, layout: CanvasLayout, viewport: Viewport?, barPx: Float): Boolean {
    val placed = layout.pages.firstOrNull { it.id == page } ?: return false
    return viewport != null && marks.any { mark -> viewport.toScreenRect(placed.toCanvasRect(mark.bounds)).let { it.top < barPx && it.bottom > 0f } }
}

/** What the bar may cover when it is open and its letters are large. */
internal val MATHS_MARKS_BAR_HEIGHT = 200.dp

/** How many mistakes are marked, what they look like, and the way back to what was said of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MathsMarksBar(
    marks: List<List<MathsMark>>, look: MathsMarkSettings,
    /** Changes what is kept by then: two quick taps both count. */ onLook: ((MathsMarkSettings) -> MathsMarkSettings) -> Unit, onWhy: () -> Unit, onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val doubtful = marks.count { mark -> mark.any { it.isDoubtful } }
    val sure = marks.size - doubtful
    val said = listOfNotNull(
        if (sure > 0) pluralStringResource(Res.plurals.maths_marked, sure, sure) else null,
        if (doubtful > 0) pluralStringResource(Res.plurals.maths_marked_doubtful, doubtful, doubtful) else null,
    ).joinToString(", ")
    var isLookOpen by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.widthIn(max = 440.dp).testTag(MATHS_MARKS_TAG), shape = RoundedCornerShape(20.dp), color = appColors.card, shadowElevation = 6.dp) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp)) {
            Row(Modifier.heightIn(min = 52.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                // In large letters one goes under the other.
                FlowRow(Modifier.weight(1f, fill = false).padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    Text(said, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
                    PillButton(stringResource(Res.string.maths_marked_why), onWhy, Modifier.heightIn(min = 44.dp).testTag(MATHS_MARKS_WHY_TAG), onCard = true)
                }
                IconAction(Res.drawable.ic_action_palette, stringResource(Res.string.maths_marked_look), { isLookOpen = !isLookOpen }, Modifier.testTag(MATHS_MARKS_LOOK_TAG), active = isLookOpen)
                IconAction(Res.drawable.ic_close, stringResource(Res.string.maths_marked_close), onClose, Modifier.testTag(MATHS_MARKS_CLOSE_TAG))
            }
            if (isLookOpen) FlowRow(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                ChoicePills(
                    listOf(MathsMarkSettings.Style.HIGHLIGHTER to stringResource(Res.string.maths_marked_highlighter), MathsMarkSettings.Style.UNDERLINE to stringResource(Res.string.maths_marked_underline)),
                    look.style, { style -> onLook { it.copy(style = style) } }, tagOf = ::mathsMarkStyleTag,
                )
                val names = remember { MathsMarkSettings.COLORS.spokenNames() }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MathsMarkSettings.COLORS.forEachIndexed { i, color -> ColourSwatch(names[i], color, look.color == color, Modifier.testTag(mathsMarkColorTag(i))) { onLook { it.copy(color = color) } } } }
            }
        }
    }
}
