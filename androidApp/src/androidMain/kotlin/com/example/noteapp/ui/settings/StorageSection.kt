package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.storage.Place
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.storage.LibraryLocation
import com.example.noteapp.storage.StorageStartup
import org.jetbrains.compose.resources.stringResource

const val STORAGE_PATH_TAG: String = "storage-path"
const val STORAGE_MOVE_TAG: String = "storage-move-to-documents"

/**
 * Where the notes are on the device, in words and as a path, and a way to move them somewhere
 * visible. The path is shown because "where do my notes live" is a question people have.
 */
@Composable
actual fun StorageSection() {
    val context = LocalContext.current
    val place = StorageStartup.current
    val path = place?.let { LibraryLocation.root(context, it)?.absolutePath }
    var asked by remember { mutableStateOf(false) }

    StorageSectionContent(
        place = place,
        path = path,
        canOfferPublic = LibraryLocation.canOfferPublic(),
        asked = asked,
        onMoveToDocuments = {
            // Forget an earlier "Not now", then let the person grant access. The move itself
            // happens the next time the app starts, which is where the library is chosen.
            LibraryLocation.setPublicDeclined(context, false)
            LibraryLocation.openAllFilesAccessSettings(context)
            asked = true
        },
    )
}

@Composable
fun StorageSectionContent(
    place: Place?,
    path: String?,
    canOfferPublic: Boolean,
    asked: Boolean,
    onMoveToDocuments: () -> Unit,
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(stringResource(Res.string.storage_folder), style = MaterialTheme.typography.bodyLarge)
        Text(
            path ?: stringResource(Res.string.storage_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(STORAGE_PATH_TAG),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                place == Place.PUBLIC ->
                    stringResource(Res.string.storage_public_detail, LibraryLocation.PUBLIC_FOLDER)
                canOfferPublic ->
                    stringResource(Res.string.storage_private_detail, LibraryLocation.PUBLIC_FOLDER)
                else ->
                    stringResource(Res.string.storage_old_android_detail)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (place != Place.PUBLIC && canOfferPublic) {
            OutlinedButton(
                onClick = onMoveToDocuments,
                modifier = Modifier.padding(top = 8.dp).testTag(STORAGE_MOVE_TAG),
            ) { Text(stringResource(Res.string.storage_move, LibraryLocation.PUBLIC_FOLDER)) }
            if (asked) {
                Text(
                    stringResource(Res.string.storage_move_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
