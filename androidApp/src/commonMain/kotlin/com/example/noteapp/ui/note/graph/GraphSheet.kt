package com.example.noteapp.ui.note.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.GraphLayout
import com.example.noteapp.core.doc.GraphSlider
import com.example.noteapp.core.doc.GraphSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.math.graph.GraphEquation
import com.example.noteapp.core.math.graph.GraphTicks
import com.example.noteapp.graphics.restore
import com.example.noteapp.graphics.save
import com.example.noteapp.graphics.scale
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.SheetTitle
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

const val GRAPH_EQUATION_TAG: String = "graph-equation"
const val GRAPH_PROBLEM_TAG: String = "graph-problem"
const val GRAPH_SAVE_TAG: String = "graph-save"
const val GRAPH_PICTURE_TAG: String = "graph-as-picture"
/** Tag of the box for one end of a range: `x-from`, `y-to`, or a letter's. */
fun graphRangeTag(of: String, isFrom: Boolean): String = "graph-range-$of-${if (isFrom) "from" else "to"}"

/** Asks what a graph is of, for a new one or, with [initial], for one that is on the page. */
@Composable
fun GraphSheet(
    initial: GraphSpec?,
    onSave: (GraphSpec) -> Unit,
    /** Adds it as a plain picture. Null where there is a graph already. */
    onPicture: ((GraphSpec) -> Unit)?,
    onDismiss: () -> Unit,
) = AppSheet(onDismiss) { GraphSheetContent(initial, onSave, onPicture, onDismiss) }

/** Without the sheet, which a test cannot see into. */
@Composable
fun GraphSheetContent(initial: GraphSpec?, onSave: (GraphSpec) -> Unit, onPicture: ((GraphSpec) -> Unit)?, onDismiss: () -> Unit) {
    val start = remember { initial ?: GraphSpec(FIRST_EQUATION) }
    var typed by remember { mutableStateOf(start.equation) }
    // As typed, for "-" on the way to "-5" is no number yet.
    val ranges = remember { mutableStateMapOf<String, Pair<String, String>>() }
    val reading = remember(typed) { GraphEquation.read(typed) }
    val equation = (reading as? GraphEquation.Reading.Good)?.equation
    val letters = equation?.letters.orEmpty()

    fun shownRange(of: String, from: Double, to: Double) = ranges[of] ?: (plain(from) to plain(to))
    fun range(of: String, from: Double, to: Double): Pair<Double, Double>? {
        val (low, high) = shownRange(of, from, to).let { numberOf(it.first) to numberOf(it.second) }
        return if (low != null && high != null && low < high) low to high else null
    }
    val window = start.window
    val across = range(ACROSS, window.left, window.right)
    val up = range(UP, window.bottom, window.top)
    val sliders = letters.map { letter ->
        val slider = start.slider(letter)
        range(letter.key, slider.from, slider.to)?.let { (from, to) -> letter.key to GraphSlider(slider.value.coerceIn(from, to), from, to) }
    }
    val spec = if (equation == null || across == null || up == null || sliders.any { it == null }) null
    else GraphSpec(typed.trim(), start.sliders + sliders.filterNotNull(), across.first, across.second, up.first, up.second)

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetTitle(stringResource(if (initial == null) Res.string.graph_new else Res.string.graph_edit))
        OutlinedTextField(
            typed, { typed = it.replace("\n", "") }, Modifier.fillMaxWidth().testTag(GRAPH_EQUATION_TAG),
            label = { Text(stringResource(Res.string.graph_equation)) },
            supportingText = { Text(stringResource(Res.string.graph_equation_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
        val problem = (reading as? GraphEquation.Reading.Bad)?.problem?.message() ?: Res.string.graph_range_wrong.takeIf { spec == null }
        if (problem != null) {
            Text(
                stringResource(problem), Modifier.testTag(GRAPH_PROBLEM_TAG).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            )
        }
        if (spec != null) Preview(spec, Modifier.align(Alignment.CenterHorizontally))
        if (equation != null) {
            Range(ACROSS, equation.across, shownRange(ACROSS, window.left, window.right), across == null) { ranges[ACROSS] = it }
            Range(UP, equation.up, shownRange(UP, window.bottom, window.top), up == null) { ranges[UP] = it }
            letters.forEachIndexed { i, letter ->
                val slider = start.slider(letter)
                Range(letter.key, letter.shown, shownRange(letter.key, slider.from, slider.to), sliders[i] == null) { ranges[letter.key] = it }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onDismiss) { Text(stringResource(Res.string.action_cancel)) }
            if (onPicture != null) {
                TextButton({ spec?.let(onPicture) }, Modifier.testTag(GRAPH_PICTURE_TAG), enabled = spec != null) { Text(stringResource(Res.string.graph_as_picture)) }
            }
            Button({ spec?.let(onSave) }, Modifier.testTag(GRAPH_SAVE_TAG), enabled = spec != null) {
                Text(stringResource(if (initial == null) Res.string.graph_add else Res.string.action_done))
            }
        }
    }
}

@Composable
private fun Preview(spec: GraphSpec, modifier: Modifier) {
    val worked = remember(spec) { WorkedGraph(spec) }
    val height = GraphLayout.heightFor(worked.letters.size)
    val name = stringResource(Res.string.graph_of, spec.equation)
    Canvas(modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(GraphLayout.WIDTH_POINTS / height).semantics { contentDescription = name }) {
        val scale = size.width / GraphLayout.WIDTH_POINTS
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            canvas.save()
            canvas.scale(scale, scale)
            GraphPainter().draw(canvas, RectPt(0f, 0f, GraphLayout.WIDTH_POINTS, height), worked)
            canvas.restore()
        }
    }
}

/** From where to where an axis or a slider goes. */
@Composable
private fun Range(key: String, name: String, shown: Pair<String, String>, isWrong: Boolean, onChange: (Pair<String, String>) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (isFrom in listOf(true, false)) {
            OutlinedTextField(
                if (isFrom) shown.first else shown.second,
                { onChange(if (isFrom) it to shown.second else shown.first to it) },
                Modifier.weight(1f).testTag(graphRangeTag(key, isFrom)),
                label = { Text(stringResource(if (isFrom) Res.string.graph_from else Res.string.graph_to, name)) },
                isError = isWrong, singleLine = true,
                // The number pads of some keyboards have no minus.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
            )
        }
    }
}

private fun plain(value: Double): String = GraphTicks.number(value, 9)
private fun numberOf(typed: String): Double? = typed.trim().replace(',', '.').replace('−', '-').toDoubleOrNull()?.takeIf { it.isFinite() && it in -1e9..1e9 }

private fun GraphEquation.Problem.message(): StringResource = when (this) {
    GraphEquation.Problem.EMPTY -> Res.string.graph_problem_empty
    GraphEquation.Problem.UNREADABLE -> Res.string.graph_problem_unreadable
    GraphEquation.Problem.NOT_ONE_EQUATION -> Res.string.graph_problem_not_one
    GraphEquation.Problem.NO_AXIS -> Res.string.graph_problem_no_axis
    GraphEquation.Problem.TOO_MANY_LETTERS -> Res.string.graph_problem_letters
    GraphEquation.Problem.CANNOT_DRAW -> Res.string.graph_problem_cannot
}

private const val FIRST_EQUATION = "y = ax + b"
// Not letters, for a letter of the equation could be called the same.
private const val ACROSS = "axis-across"
private const val UP = "axis-up"
