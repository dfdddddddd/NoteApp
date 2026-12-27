package com.example.noteapp.ui.storage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.storage.LibraryMigration
import com.example.noteapp.core.storage.Placement
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.storage.LibraryLocation
import com.example.noteapp.storage.StorageStartup
import org.jetbrains.compose.resources.stringResource

const val GATE_ALLOW_TAG: String = "storage-allow"
const val GATE_DECLINE_TAG: String = "storage-decline"
const val GATE_CONTINUE_TAG: String = "storage-continue"
const val GATE_PROGRESS_TAG: String = "storage-progress"
const val GATE_TAKE_OVER_TAG: String = "storage-take-over"
const val GATE_LEAVE_TAG: String = "storage-leave"
const val GATE_TITLE_TAG: String = "storage-title"

/**
 * What the person sees instead of the app while the library's place is being settled.
 *
 * Four situations, each saying what happens and what it costs:
 *
 * * **Offer** - the visible folder, and the permission it needs, and that declining changes nothing.
 * * **Access lost** - their notes are in a folder the app can no longer read. The way out that does
 *   not risk anything is to allow access; the other way gives them an empty library and says so.
 * * **Used elsewhere** - another NoteApp has the notes. Two must not write to them, so it is one or the other.
 * * **Moving** - progress, and "keep the app open", with the reassurance that nothing is removed
 *   until its copy has been checked.
 */
@Composable
fun StorageGateContent(
    state: StorageStartup.State,
    onAllow: () -> Unit,
    onDecline: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    onTakeOver: () -> Unit = {},
    onLeave: () -> Unit = {},
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (state) {
                    is StorageStartup.State.AwaitingChoice -> Choice(state, onAllow, onDecline)
                    is StorageStartup.State.UsedElsewhere -> UsedElsewhere(state, onTakeOver, onLeave)
                    is StorageStartup.State.Moving -> Moving(state)
                    is StorageStartup.State.MoveReport -> Report(state, onContinue)
                    StorageStartup.State.Ready -> Unit
                }
            }
        }
    }
}

@Composable
private fun Choice(state: StorageStartup.State.AwaitingChoice, onAllow: () -> Unit, onDecline: () -> Unit) {
    val lost = state.reason == Placement.NeedsAccess.Reason.ACCESS_LOST
    Text(
        if (lost) stringResource(Res.string.gate_lost_title) else stringResource(Res.string.gate_title),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.testTag(GATE_TITLE_TAG),
    )
    if (lost) {
        Text(
            stringResource(Res.string.gate_lost_body, LibraryLocation.PUBLIC_FOLDER),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            stringResource(Res.string.gate_lost_without),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(
            stringResource(Res.string.gate_body, LibraryLocation.PUBLIC_FOLDER),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            stringResource(Res.string.gate_permission),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(4.dp))
    Button(onClick = onAllow, modifier = Modifier.fillMaxWidth().testTag(GATE_ALLOW_TAG)) {
        Text(stringResource(Res.string.gate_allow))
    }
    OutlinedButton(onClick = onDecline, modifier = Modifier.fillMaxWidth().testTag(GATE_DECLINE_TAG)) {
        Text(if (lost) stringResource(Res.string.gate_continue_without) else stringResource(Res.string.gate_not_now))
    }
}

@Composable
private fun UsedElsewhere(state: StorageStartup.State.UsedElsewhere, onTakeOver: () -> Unit, onLeave: () -> Unit) {
    Text(stringResource(Res.string.gate_other_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(GATE_TITLE_TAG))
    Text(stringResource(Res.string.gate_other_body, state.name, LibraryLocation.PUBLIC_FOLDER), style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(Res.string.gate_other_close), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    Button(onClick = onTakeOver, modifier = Modifier.fillMaxWidth().testTag(GATE_TAKE_OVER_TAG)) { Text(stringResource(Res.string.gate_other_take)) }
    OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth().testTag(GATE_LEAVE_TAG)) { Text(stringResource(Res.string.gate_other_leave)) }
}

@Composable
private fun Moving(state: StorageStartup.State.Moving) {
    Text(stringResource(Res.string.gate_moving_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(GATE_TITLE_TAG))
    Text(
        if (state.total == 0) stringResource(Res.string.gate_preparing) else stringResource(Res.string.gate_progress, minOf(state.done, state.total), state.total),
        style = MaterialTheme.typography.bodyLarge,
    )
    LinearProgressIndicator(
        progress = { if (state.total == 0) 0f else state.done.toFloat() / state.total },
        modifier = Modifier.fillMaxWidth().testTag(GATE_PROGRESS_TAG),
    )
    Text(
        stringResource(Res.string.gate_moving_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Report(state: StorageStartup.State.MoveReport, onContinue: () -> Unit) {
    val result: LibraryMigration.Result = state.result
    Text(stringResource(Res.string.gate_left_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(GATE_TITLE_TAG))
    Text(reportText(result), style = MaterialTheme.typography.bodyLarge)
    Text(
        stringResource(Res.string.gate_left_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().testTag(GATE_CONTINUE_TAG)) { Text(stringResource(Res.string.action_continue)) }
}

/** The report in words: what moved, and what did not and why. */
fun reportText(result: LibraryMigration.Result): String = buildList {
    add(appCount(Res.plurals.gate_report_moved, result.moved.size))
    if (result.conflicts.isNotEmpty()) add(appCount(Res.plurals.gate_report_conflicts, result.conflicts.size))
    if (result.failed.isNotEmpty()) add(appCount(Res.plurals.gate_report_failed, result.failed.size))
    if (result.keptFiles.isNotEmpty()) add(appText(Res.string.gate_report_kept, result.keptFiles.joinToString(", ")))
}.joinToString(" ")
