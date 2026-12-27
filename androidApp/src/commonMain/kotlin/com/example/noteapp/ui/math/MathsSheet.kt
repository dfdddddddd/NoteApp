package com.example.noteapp.ui.math

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.math.MathLayout
import com.example.noteapp.core.math.MathParse
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.MathText
import com.example.noteapp.core.math.ReadSign
import com.example.noteapp.core.math.check.AngleUnit
import com.example.noteapp.core.math.check.AngleUse
import com.example.noteapp.core.math.check.ReadLine
import com.example.noteapp.core.math.check.Verdict
import com.example.noteapp.core.math.reading.MathSignChoices
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.platform.copyText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.assistant.words
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.components.SheetHeading
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.theme.appColors
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

const val MATHS_READ_WITH_AI_TAG: String = "maths-read-with-ai"
const val MATHS_SHEET_TAG = "maths-sheet"
const val MATHS_INK_TAG = "maths-ink"
const val MATHS_RESULT_TAG = "maths-result"
const val MATHS_COPY_TAG = "maths-copy"
const val MATHS_COPY_TEXT_TAG = "maths-copy-text"
fun mathsSignTag(index: Int) = "maths-sign-$index"
fun mathsChoiceTag(sign: String) = "maths-choice-$sign"

/** What was read in the selected ink, while there is any. */
@Composable
fun MathsSheet(maths: MathsOfSelection) {
    val state by maths.state.collectAsState()
    state?.takeUnless { it.isOnPage }?.let { now -> AppSheet(maths::close) { MathsSheetContent(now, maths::correct, maths::takeApart, maths::putTogether, maths::forget, maths::ask, maths::chooseUnit, maths::showOnPage, maths.otherPlace, maths::readByOther) } }
}

/** A sign that was written, and is not only there to hold the others together. */
private class Written(val text: String, val sign: ReadSign)

private fun written(reading: MathReading?): List<Written> {
    val seen = HashSet<List<String>>()
    // The two halves of a matrix are the same strokes.
    return reading?.tokens.orEmpty().zip(reading?.signs.orEmpty()).filter { (_, sign) -> sign.strokeIds.isNotEmpty() && seen.add(sign.strokeIds) }.map { (token, sign) -> Written(token.text, sign) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MathsSheetContent(
    state: MathsState,
    onCorrect: (List<String>, String) -> Unit,
    onApart: (List<String>) -> Unit,
    onTogether: (List<String>) -> Unit,
    onForget: () -> Unit,
    onAsk: (MathsAsked) -> Unit = {},
    onUnit: (AngleUnit) -> Unit = {},
    onShowOnPage: () -> Unit = {},
    /** Where a language model would read it, or null while none is set up. */
    otherPlace: String? = null,
    onReadByOther: () -> Unit = {},
) {
    // By its strokes, as its place changes when others are put right.
    var chosen by remember(state.ink) { mutableStateOf<List<String>?>(null) }
    val signs = remember(state.reading) { written(state.reading) }
    val at = signs.indexOfFirst { it.sign.strokeIds == chosen }
    fun choose(sign: Written) { chosen = sign.sign.strokeIds.takeIf { it != chosen } }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp).testTag(MATHS_SHEET_TAG),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SheetTitle(stringResource(Res.string.maths_title))
        val wrong = remember(state.help) { state.help?.lines.orEmpty().filter { it.check.verdict == Verdict.WRONG } }
        InkView(state.ink, chosen.orEmpty().toSet(), wrong) { id -> signs.firstOrNull { id in it.sign.strokeIds }?.let(::choose) }
        // Checked, each line is shown with what there is to say of it.
        if (state.help?.asked != MathsAsked.CHECK || state.help.lines == null) Result(state)
        if (otherPlace != null && !state.busy) ReadByOther(state, otherPlace, onReadByOther)
        if (signs.isEmpty()) return@Column
        MathsHelpView(state.help, onAsk, onCorrect, onShowOnPage) { if (state.angleUse != AngleUse.NONE) AngleChoice(state.angleUse, state.angles, onUnit) }

        SheetHeading(stringResource(Res.string.maths_signs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            signs.forEachIndexed { i, sign -> SignKey(sign.text, { choose(sign) }, Modifier.testTag(mathsSignTag(i)), i == at, sign.sign.isDoubtful) }
        }
        if (signs.any { it.sign.isDoubtful }) Text(stringResource(Res.string.maths_outlined), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (at >= 0) {
            val sign = signs[at]
            val ids = sign.sign.strokeIds
            fun say(action: () -> Unit) { chosen = null; action() }
            @Composable
            fun keys(choices: List<String>, tag: (String) -> String) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (choice in choices) SignKey(choice, { say { onCorrect(ids, choice) } }, Modifier.testTag(tag(choice)), choice == sign.text, false)
            }
            SheetHeading(stringResource(Res.string.maths_is_this))
            // The likely ones first; each is in its own group as well.
            if (sign.sign.alternatives.isNotEmpty()) keys(sign.sign.alternatives) { "likely-$it" }
            // A model says what it read, and not where: only what it is can be put right.
            if (state.readBy == null && (ids.size > 1 || at < signs.size - 1)) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ids.size > 1) PillButton(stringResource(Res.string.maths_apart), { say { onApart(ids) } }, Modifier.heightIn(min = 44.dp), onCard = true)
                signs.getOrNull(at + 1)?.let { next -> PillButton(stringResource(Res.string.maths_together), { say { onTogether(ids + next.sign.strokeIds) } }, Modifier.heightIn(min = 44.dp), onCard = true) }
            }
            val groups = listOf(
                Res.string.maths_digits to MathSignChoices.DIGITS, Res.string.maths_operators to MathSignChoices.OPERATORS,
                Res.string.maths_small to MathSignChoices.SMALL, Res.string.maths_capital to MathSignChoices.CAPITAL, Res.string.maths_greek to MathSignChoices.GREEK,
            )
            for ((name, choices) in groups) {
                SheetHeading(stringResource(name))
                keys(choices, ::mathsChoiceTag)
            }
        }
        Actions(state, onForget)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(state: MathsState, onForget: () -> Unit) {
    val copied = stringResource(Res.string.maths_copied)
    val label = stringResource(Res.string.maths_title)
    val latex = remember(state.reading) { state.reading?.let(::tidy).orEmpty() }
    val plain = remember(state.reading) { state.reading?.let(::plain).orEmpty() }
    var isCopied by remember(latex) { mutableStateOf<String?>(null) }
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun copy(name: StringResource, tag: String, text: String) = PillButton(if (isCopied == tag) copied else stringResource(name), {
            copyText(label, text); isCopied = tag
        }, Modifier.heightIn(min = 44.dp).testTag(tag), icon = if (isCopied == tag) Res.drawable.ic_check else Res.drawable.ic_content_copy, onCard = true)
        copy(Res.string.maths_copy, MATHS_COPY_TAG, latex)
        if (plain.isNotEmpty()) copy(Res.string.maths_copy_text, MATHS_COPY_TEXT_TAG, plain)
        if (state.corrected > 0 || state.readBy != null) PillButton(stringResource(if (state.readBy != null) Res.string.maths_own_reading else Res.string.maths_forget), onForget, Modifier.heightIn(min = 44.dp), icon = Res.drawable.ic_action_undo, onCard = true)
    }
}

@Composable
private fun ReadByOther(state: MathsState, place: String, onRead: () -> Unit) {
    val small = MaterialTheme.typography.bodySmall
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    if (state.readBy != null) return Text(stringResource(Res.string.maths_read_by_ai, state.readBy), style = small, color = quiet)
    if (state.isAsking) {
        val waiting = stringResource(Res.string.assistant_waiting)
        return CircularProgressIndicator(Modifier.size(28.dp).semantics { contentDescription = waiting })
    }
    PillButton(stringResource(Res.string.maths_read_with_ai), onRead, Modifier.heightIn(min = 44.dp).testTag(MATHS_READ_WITH_AI_TAG), icon = Res.drawable.ic_auto_awesome, onCard = true)
    val said = state.askingFailed?.words() ?: stringResource(if (state.isNothingFound) Res.string.maths_ai_nothing else Res.string.maths_ai_sends, place)
    Text(said, style = small, color = if (state.askingFailed != null) MaterialTheme.colorScheme.error else quiet)
}

/** On one line, as it is typed: for a message or a search. Empty where some line of it is no equation. */
private fun plain(reading: MathReading): String {
    val lines = MathParser().parseLines(reading.latex).map { it.orNull() }
    return if (null in lines) "" else lines.joinToString("\n") { MathText.of(it!!) }
}

/** As a person would write it, where it is an equation; otherwise sign by sign as it was read. */
private fun tidy(reading: MathReading): String {
    val lines = MathParser().parseLines(reading.latex)
    return if (lines.isNotEmpty() && lines.all { it is MathParse.Good }) lines.joinToString(" \\\\\n") { com.example.noteapp.core.math.MathPrinter.latex((it as MathParse.Good).expr) } else reading.latex
}

@Composable
private fun Result(state: MathsState) {
    val lines = remember(state.reading) { state.reading?.let { MathParser().parseLines(it.latex) }.orEmpty() }
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), color = appColors.field) {
        Box(Modifier.heightIn(min = 84.dp).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag(MATHS_RESULT_TAG), contentAlignment = Alignment.Center) {
            val good = lines.mapNotNull { it.orNull() }
            when {
                state.failed -> Text(stringResource(Res.string.maths_failed))
                state.reading == null && state.busy -> CircularProgressIndicator()
                state.reading == null -> Text(stringResource(Res.string.maths_nothing))
                good.size == lines.size && good.isNotEmpty() -> MathView(good, 30.sp)
                else -> Text(stringResource(Res.string.maths_unfinished), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SignKey(sign: String, onClick: () -> Unit, modifier: Modifier, active: Boolean, doubtful: Boolean) {
    val shown = remember(sign) { MathLayout.shown(sign) }
    val said = if (doubtful) stringResource(Res.string.maths_doubtful, shown) else shown
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier.clip(shape).selectable(active, role = Role.Button, onClick = onClick).semantics { contentDescription = said },
        shape = shape,
        color = if (active) appColors.selected else appColors.field,
        contentColor = if (active) appColors.onSelected else MaterialTheme.colorScheme.onSurface,
        border = if (doubtful) BorderStroke(2.dp, MaterialTheme.colorScheme.error) else null,
    ) {
        Box(Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(shown, fontFamily = FontFamily.Serif, fontSize = 20.sp, maxLines = 1)
        }
    }
}

/** The ink itself, with the strokes of the [chosen] sign lit and what is [wrong] in a box: a dashed one where it may be the reading that is. */
@Composable
private fun InkView(ink: List<InkStroke>, chosen: Set<String>, wrong: List<ReadLine>, onTap: (String) -> Unit) {
    val said = stringResource(Res.string.maths_your_writing)
    val (plain, lit) = MaterialTheme.colorScheme.onSurface to MaterialTheme.colorScheme.primary
    val error = MaterialTheme.colorScheme.error
    // Several lines need more room to be read.
    val height = remember(ink) { ink.filter { it.x.isNotEmpty() }.map { it.bounds }.takeIf { it.isNotEmpty() }?.reduce(::around)?.let { 340 * (it.bottom - it.top) / max(it.right - it.left, 1f) }?.coerceIn(130f, 290f) ?: 130f }
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val where = remember(ink) { ink.filter { it.x.isNotEmpty() }.associate { it.id to it.bounds } }
    Canvas(
        Modifier.fillMaxWidth().height(height.dp).testTag(MATHS_INK_TAG).semantics { contentDescription = said }.pointerInput(ink) {
            detectTapGestures { at ->
                val fit = Fit(ink, Size(size.width.toFloat(), size.height.toFloat()), 10.dp.toPx())
                fun far(stroke: InkStroke) = stroke.x.indices.minOf { hypot(fit.x(stroke.x[it]) - at.x, fit.y(stroke.y[it]) - at.y) }
                ink.filter { it.x.isNotEmpty() }.minByOrNull(::far)?.takeIf { far(it) < 32.dp.toPx() }?.let { tap(it.id) }
            }
        },
    ) {
        val fit = Fit(ink, size, 10.dp.toPx())
        for (line in wrong) for ((marked, isDoubtful) in line.marks(where::get)) {
            val edge = 5.dp.toPx()
            val (from, to) = Offset(fit.x(marked.left) - edge, fit.y(marked.top) - edge) to Offset(fit.x(marked.right) + edge, fit.y(marked.bottom) + edge)
            val box = Size(to.x - from.x, to.y - from.y)
            val round = CornerRadius(6.dp.toPx())
            if (!isDoubtful) drawRoundRect(error.copy(alpha = 0.14f), from, box, round)
            drawRoundRect(error, from, box, round, Stroke(1.5.dp.toPx(), pathEffect = if (isDoubtful) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null))
        }
        for (stroke in ink) {
            if (stroke.x.isEmpty()) continue
            val isLit = stroke.id in chosen
            val color = if (isLit) lit else plain
            val width = (if (isLit) 3.4f else 2.2f).dp.toPx()
            if (stroke.x.size == 1) { drawCircle(color, width * 0.7f, Offset(fit.x(stroke.x[0]), fit.y(stroke.y[0]))); continue }
            val path = Path().apply {
                moveTo(fit.x(stroke.x[0]), fit.y(stroke.y[0]))
                for (i in 1 until stroke.x.size) lineTo(fit.x(stroke.x[i]), fit.y(stroke.y[i]))
            }
            drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private fun around(a: RectPt, b: RectPt) = RectPt(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))

/** All of [ink] in the middle of [size], as large as it goes but not blown up. */
private class Fit(ink: List<InkStroke>, private val size: Size, margin: Float) {
    private val bounds = ink.filter { it.x.isNotEmpty() }.map { it.bounds }
    private val left = bounds.minOf { it.left }
    private val top = bounds.minOf { it.top }
    private val width = max(bounds.maxOf { it.right } - left, 1f)
    private val height = max(bounds.maxOf { it.bottom } - top, 1f)
    private val scale = min(min((size.width - 2 * margin) / width, (size.height - 2 * margin) / height), margin * 0.4f)
    fun x(at: Float) = size.width / 2 + (at - left - width / 2) * scale
    fun y(at: Float) = size.height / 2 + (at - top - height / 2) * scale
}
