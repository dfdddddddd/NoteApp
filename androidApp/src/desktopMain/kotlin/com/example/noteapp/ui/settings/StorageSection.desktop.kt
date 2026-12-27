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
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.di.inject
import com.example.noteapp.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
actual fun StorageSection() {
    val folder = remember { inject<NoteStore>().root.toFile() }
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(stringResource(Res.string.storage_folder), style = MaterialTheme.typography.bodyLarge)
        SelectionContainer { Text(folder.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(
            stringResource(Res.string.storage_computer_detail), Modifier.padding(vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { showFolder(folder) }) { Text(stringResource(Res.string.storage_open)) }
    }
}
