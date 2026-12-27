package com.example.noteapp.ui.math

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrompts
import com.example.noteapp.language.appText
import com.example.noteapp.platform.Features
import com.example.noteapp.platform.create
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.rememberFileAccess
import com.example.noteapp.platform.rememberFileSaver
import com.example.noteapp.platform.rememberNotice
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.theme.appColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.buffer
import okio.use
import org.jetbrains.compose.resources.stringResource

const val MATH_PAD_TAG: String = "math-pad"
const val MATH_NEXT_TAG: String = "math-next"
const val MATH_PREVIOUS_TAG: String = "math-previous"
const val MATH_UNDO_TAG: String = "math-undo"
const val MATH_CLEAR_TAG: String = "math-clear"
const val MATH_COUNT_TAG: String = "math-count"
const val MATH_MORE_TAG: String = "math-more"
const val MATH_SHARE_TAG: String = "math-share"
const val MATH_SAVE_TAG: String = "math-save"
const val MATH_DELETE_TAG: String = "math-delete"

/**
 * An equation above, paper below, and on to the next. What is written here is for finding out which
 * recogniser reads this person's hand best, so it says at once where it is kept.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MathSamplesScreen(viewModel: MathSamplesViewModel, onBack: () -> Unit, onShare: (ByteArray) -> Unit) {
    val state by viewModel.state.collectAsState()
    val notice = rememberNotice()
    val files = rememberFileAccess()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    DisposableEffect(viewModel) { onDispose { viewModel.keepNow() } }
    LifecycleStartEffect(viewModel) { onStopOrDispose { viewModel.keepNow() } }
    LaunchedEffect(state.problem) {
        state.problem?.let { notice(appText(Res.string.export_failed, it)); viewModel.dismissProblem() }
    }
    val save = rememberFileSaver("application/json") { to ->
        if (to != null) scope.launch {
            val bytes = viewModel.file()
            val failure = withContext(ioDispatcher) {
                runCatching { checkNotNull(files.create(to)) { appText(Res.string.export_no_location) }.buffer().use { it.write(bytes) } }.exceptionOrNull()
            }
            notice(if (failure == null) appText(Res.string.maths_samples_saved) else appText(Res.string.export_failed, failure.message.orEmpty()))
        }
    }

    Surface(color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), onBack)
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(stringResource(Res.string.maths_samples), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(Res.string.maths_samples_count, state.done, MathPrompts.ALL.size), Modifier.testTag(MATH_COUNT_TAG),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconAction(Res.drawable.ic_more_vert, stringResource(Res.string.maths_samples_more), { menu = true }, Modifier.testTag(MATH_MORE_TAG))
                    AppMenu(menu, { menu = false }) {
                        fun ifAny(action: () -> Unit) {
                            menu = false
                            if (state.done > 0) action() else notice(appText(Res.string.maths_samples_none))
                        }
                        MenuRow(stringResource(if (Features.sharing) Res.string.action_share else Res.string.action_save_as), { ifAny { scope.launch { onShare(viewModel.file()) } } }, Modifier.testTag(MATH_SHARE_TAG), icon = Res.drawable.ic_share)
                        MenuRow(stringResource(Res.string.maths_samples_save), { ifAny { save(MATH_SAMPLES_FILE) } }, Modifier.testTag(MATH_SAVE_TAG), icon = Res.drawable.ic_download)
                        MenuRow(stringResource(Res.string.maths_samples_delete), { ifAny { deleting = true } }, Modifier.testTag(MATH_DELETE_TAG), icon = Res.drawable.ic_delete, danger = true)
                    }
                }
            }
            val lines = remember(state.index) { MathParser().parseLines(state.prompt.latex).mapNotNull { it.orNull() } }
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = appColors.card) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.maths_samples_write), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MathView(lines, 30.sp, Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 150.dp))
                }
            }
            // Always white with dark ink: what it is for does not depend on the theme.
            WritingPad(
                state.strokes, viewModel::add,
                Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(Color.White).testTag(MATH_PAD_TAG), ink = Color(0xFF1A1A1A),
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(Res.string.action_undo), viewModel::undo, Modifier.testTag(MATH_UNDO_TAG), icon = Res.drawable.ic_action_undo)
                PillButton(stringResource(Res.string.maths_samples_clear), viewModel::clear, Modifier.testTag(MATH_CLEAR_TAG), icon = Res.drawable.ic_delete)
                if (state.index > 0) PillButton(stringResource(Res.string.maths_samples_previous), viewModel::previous, Modifier.testTag(MATH_PREVIOUS_TAG))
                if (state.index < MathPrompts.ALL.lastIndex) {
                    PillButton(stringResource(if (state.strokes.isEmpty()) Res.string.maths_samples_skip else Res.string.maths_samples_next), viewModel::next, Modifier.testTag(MATH_NEXT_TAG), icon = Res.drawable.ic_keyboard_arrow_right, active = state.strokes.isNotEmpty())
                } else {
                    PillButton(stringResource(Res.string.action_done), onBack, Modifier.testTag(MATH_NEXT_TAG), icon = Res.drawable.ic_check, active = true)
                }
            }
        }
    }
    if (deleting) AppDialog(
        onDismissRequest = { deleting = false },
        containerColor = appColors.card,
        title = { Text(stringResource(Res.string.maths_samples_delete)) },
        text = { Text(stringResource(Res.string.maths_samples_delete_about)) },
        confirmButton = { TextButton({ deleting = false; viewModel.deleteAll() }) { Text(stringResource(Res.string.action_delete)) } },
        dismissButton = { TextButton({ deleting = false }) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

const val MATH_SAMPLES_FILE: String = "NoteApp-maths-samples.json"
