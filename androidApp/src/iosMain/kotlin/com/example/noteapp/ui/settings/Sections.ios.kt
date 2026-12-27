package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
actual fun StorageSection() = Explained(stringResource(Res.string.storage_folder), stringResource(Res.string.storage_ipad_detail))

@Composable
actual fun SyncSetup() = Explained(stringResource(Res.string.sync_setup), stringResource(Res.string.sync_setup_ipad))

@Composable
private fun Explained(title: String, detail: String) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(detail, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
