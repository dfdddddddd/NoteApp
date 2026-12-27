package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.noteapp.di.inject
import com.example.noteapp.resources.*
import com.example.noteapp.sync.Registrations
import java.awt.Desktop
import java.io.File
import org.jetbrains.compose.resources.stringResource

@Composable
actual fun SyncSetup() {
    val folder = remember { inject<Registrations>().folder }
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(stringResource(Res.string.sync_setup), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(Res.string.sync_setup_detail), Modifier.padding(vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer { Text(folder.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        OutlinedButton(onClick = { showFolder(folder) }) { Text(stringResource(Res.string.storage_open)) }
    }
}

/** Shows a folder in the computer's own window for files. */
internal fun showFolder(folder: File) {
    Thread {
        folder.mkdirs()
        runCatching { Desktop.getDesktop().open(folder) }
    }.start()
}
