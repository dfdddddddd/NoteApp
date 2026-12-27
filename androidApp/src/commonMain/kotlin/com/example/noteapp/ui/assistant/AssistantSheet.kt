package com.example.noteapp.ui.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.noteapp.assistant.AssistantAbout
import com.example.noteapp.assistant.AssistantService
import com.example.noteapp.assistant.AssistantState
import com.example.noteapp.assistant.NoteAssistant
import com.example.noteapp.core.assistant.AnswerPart
import com.example.noteapp.core.assistant.AnswerText
import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.AssistantTask
import com.example.noteapp.core.assistant.AssistantTrouble
import com.example.noteapp.core.assistant.WordProblem
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.check.Step
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.toImageBitmap
import com.example.noteapp.platform.copyText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.components.SheetHeading
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.math.MathView
import com.example.noteapp.ui.math.SolutionSteps
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Null where there is no such thing, as in most tests. */
val LocalAssistant = staticCompositionLocalOf<AssistantService?> { null }

const val ASSISTANT_SHEET_TAG: String = "assistant-sheet"
const val ASSISTANT_SENT_TAG: String = "assistant-sent"
const val ASSISTANT_ANSWER_TAG: String = "assistant-answer"
const val ASSISTANT_QUESTION_TAG: String = "assistant-question"
const val ASSISTANT_STOP_TAG: String = "assistant-stop"
const val ASSISTANT_INSERT_TAG: String = "assistant-insert"
const val ASSISTANT_REST_TAG: String = "assistant-rest"
const val ASSISTANT_FAILED_TAG: String = "assistant-failed"
fun assistantTaskTag(task: AssistantTask): String = "assistant-task-$task"
fun assistantAboutTag(about: AssistantAbout): String = "assistant-about-$about"

/** What went wrong, and what the service said of it when that helps to put it right. */
@Composable
fun AssistantFailed.words(): String {
    val what = stringResource(
        when (trouble) {
            AssistantTrouble.NOT_REACHED -> Res.string.assistant_not_reached
            AssistantTrouble.KEY -> Res.string.assistant_wrong_key
            AssistantTrouble.CREDIT -> Res.string.assistant_no_credit
            AssistantTrouble.MODEL -> Res.string.assistant_wrong_model
            AssistantTrouble.BUSY -> Res.string.assistant_busy
            AssistantTrouble.TOO_LONG -> Res.string.assistant_too_long
            AssistantTrouble.REFUSED -> Res.string.assistant_refused
            AssistantTrouble.NOT_UNDERSTOOD -> Res.string.assistant_not_understood
        },
    )
    val isTechnical = trouble == AssistantTrouble.NOT_REACHED
    return if (said.isNullOrBlank() || isTechnical) what else "$what\n$said"
}

private fun nameOf(about: AssistantAbout): StringResource = when (about) {
    AssistantAbout.SELECTION -> Res.string.assistant_about_selection
    AssistantAbout.PAGE -> Res.string.assistant_about_page
    AssistantAbout.NOTE -> Res.string.assistant_about_note
}

private fun nameOf(task: AssistantTask): StringResource = when (task) {
    AssistantTask.SUMMARY -> Res.string.assistant_summary
    AssistantTask.EXPLAIN -> Res.string.assistant_explain
    AssistantTask.QUESTIONS -> Res.string.assistant_questions
    AssistantTask.TIDY -> Res.string.assistant_tidy
    AssistantTask.WORD_PROBLEM -> Res.string.assistant_word_problem
    AssistantTask.ASK -> Res.string.assistant_ask
}

@Composable
fun AssistantSheet(assistant: NoteAssistant, onInsert: (String) -> Unit) {
    val state by assistant.state.collectAsState()
    state?.let { now ->
        AppSheet(assistant::close) { AssistantSheetContent(now, assistant::choose, assistant::ask, assistant::stop) { onInsert(it); assistant.close() } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantSheetContent(
    state: AssistantState,
    onAbout: (AssistantAbout) -> Unit,
    onAsk: (AssistantTask, String) -> Unit,
    onStop: () -> Unit,
    onInsert: (String) -> Unit,
) = Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp).testTag(ASSISTANT_SHEET_TAG),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    SheetTitle(stringResource(Res.string.assistant_title))
    if (state.choices.size > 1) Pills { for (about in state.choices) PillButton(stringResource(nameOf(about)), { onAbout(about) }, touched.testTag(assistantAboutTag(about)), active = about == state.about, onCard = true) }
    Sent(state)

    val canAsk = state.material != null && !state.isTooLong
    if (canAsk) {
        Pills {
            // Equations are found in what is selected, not in a whole note.
            for (task in AssistantTask.entries) if (task != AssistantTask.ASK && (task != AssistantTask.WORD_PROBLEM || state.about != AssistantAbout.NOTE)) {
                PillButton(stringResource(nameOf(task)), { onAsk(task, "") }, touched.testTag(assistantTaskTag(task)), active = state.asked == task, onCard = true)
            }
        }
        var question by rememberSaveable { mutableStateOf("") }
        OutlinedTextField(question, { question = it }, Modifier.fillMaxWidth().testTag(ASSISTANT_QUESTION_TAG), label = { Text(stringResource(Res.string.assistant_question)) }, maxLines = 5)
        if (question.isNotBlank()) PillButton(stringResource(Res.string.assistant_ask), { onAsk(AssistantTask.ASK, question) }, touched.testTag(assistantTaskTag(AssistantTask.ASK)), active = true)
    }
    Answer(state, onStop, onInsert)
}

/** Of a long text, enough to know it by. */
private const val EXCERPT = 240

private val touched = Modifier.heightIn(min = 44.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pills(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Exactly what would leave the device, and where to. */
@Composable
private fun Sent(state: AssistantState) {
    val material = state.material
    val small = MaterialTheme.typography.bodySmall
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), color = appColors.field) {
        Column(Modifier.padding(14.dp).testTag(ASSISTANT_SENT_TAG), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                state.isEmpty -> Text(stringResource(if (state.about == AssistantAbout.NOTE) Res.string.assistant_no_text else Res.string.assistant_nothing))
                material == null -> CircularProgressIndicator(Modifier.size(24.dp))
                else -> {
                    val picture = remember(material) { material.png?.let { runCatching { decodePicture(it, 2)?.toImageBitmap() }.getOrNull() } }
                    val said = stringResource(Res.string.assistant_picture)
                    if (picture != null) Image(picture, said, Modifier.heightIn(max = 170.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Fit)
                    material.text?.let { Text(if (it.length > EXCERPT) it.take(EXCERPT).trimEnd() + "…" else it, style = small) }
                    if (state.isTooLong) Text(stringResource(Res.string.assistant_too_long), color = MaterialTheme.colorScheme.error, style = small)
                    else Text(stringResource(if (material.png != null) Res.string.assistant_sends_picture else Res.string.assistant_sends_text, state.place), style = small, color = quiet)
                }
            }
        }
    }
}

@Composable
private fun Answer(state: AssistantState, onStop: () -> Unit, onInsert: (String) -> Unit) {
    if (state.asked == null) return
    SheetHeading(stringResource(nameOf(state.asked)))
    state.failed?.let { Text(it.words(), Modifier.testTag(ASSISTANT_FAILED_TAG), color = MaterialTheme.colorScheme.error) }
    val answer = state.answer?.text.orEmpty()
    val (seen, rest) = remember(answer) { AnswerText.split(answer) }
    var isRestShown by remember(state.asked, state.isBusy) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().semantics { if (!state.isBusy) liveRegion = LiveRegionMode.Polite }.testTag(ASSISTANT_ANSWER_TAG), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            state.problem != null -> Problem(state.problem)
            state.isNoProblem -> Text(stringResource(Res.string.assistant_no_problem))
            state.asked != AssistantTask.WORD_PROBLEM -> {
                Parts(seen)
                if (rest != null && !state.isBusy && rest.isNotEmpty()) {
                    if (isRestShown) Parts(rest) else PillButton(stringResource(Res.string.assistant_show_answers), { isRestShown = true }, touched.testTag(ASSISTANT_REST_TAG), onCard = true)
                }
            }
        }
    }
    if (state.isBusy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val waiting = stringResource(Res.string.assistant_waiting)
        CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription = waiting })
        PillButton(stringResource(Res.string.assistant_stop), onStop, touched.testTag(ASSISTANT_STOP_TAG), onCard = true)
    }
    if (state.answer?.isCutOff == true) Text(stringResource(Res.string.assistant_cut_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state.isBusy || answer.isBlank() || state.asked == AssistantTask.WORD_PROBLEM) return
    val plain = remember(answer) { AnswerText.plainText(answer) }
    val title = stringResource(Res.string.assistant_title)
    var isCopied by remember(answer) { mutableStateOf(false) }
    Pills {
        PillButton(stringResource(if (isCopied) Res.string.maths_copied else Res.string.action_copy), { copyText(title, plain); isCopied = true }, touched, icon = if (isCopied) Res.drawable.ic_check else Res.drawable.ic_content_copy, onCard = true)
        PillButton(stringResource(Res.string.assistant_insert), { onInsert(plain) }, touched.testTag(ASSISTANT_INSERT_TAG), icon = Res.drawable.ic_add, onCard = true)
    }
    Text(stringResource(Res.string.assistant_may_be_wrong), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Parts(answer: String) {
    val parts = remember(answer) { AnswerText.parts(answer) }
    for (part in parts) when (part) {
        is AnswerPart.Words -> SelectionContainer { Text(part.text, style = MaterialTheme.typography.bodyLarge) }
        is AnswerPart.Formula -> {
            val lines = remember(part) { MathParser().parseLines(part.latex).map { it.orNull() } }
            // Better as it came than not at all.
            if (lines.isNotEmpty() && lines.all { it != null }) MathView(lines.filterNotNull(), 20.sp) else SelectionContainer { Text(part.latex) }
        }
    }
}

/** The equations are the model's, the way to the solution the app's own. */
@Composable
private fun Problem(problem: WordProblem) {
    for ((letter, meaning) in problem.unknowns) Text("$letter = $meaning")
    MathView(problem.equations, 22.sp)
    Text(stringResource(Res.string.assistant_check_equations), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // A single equation stands there already.
    val steps = problem.solution?.let { all -> if (problem.equations.size == 1) all.dropWhile { it.step == Step.GIVEN } else all }
    if (steps == null) Text(stringResource(Res.string.maths_solve_unknown)) else SolutionSteps(steps)
}
