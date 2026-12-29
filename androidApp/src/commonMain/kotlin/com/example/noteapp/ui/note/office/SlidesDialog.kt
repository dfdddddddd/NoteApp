package com.example.noteapp.ui.note.office

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

/** Asks how slides are to come into a note of pages. */
@Composable
fun SlidesDialog(onDismiss: () -> Unit, onChosen: (asPictures: Boolean) -> Unit) = AppDialog(
    onDismissRequest = onDismiss,
    containerColor = appColors.card,
    title = { Text(stringResource(Res.string.slides_how)) },
    text = {
        Column {
            SettingRow(
                title = stringResource(Res.string.slides_as_pages),
                detail = stringResource(Res.string.slides_as_pages_about),
                modifier = Modifier.clickable(role = Role.Button) { onChosen(false) },
            )
            SettingRow(
                title = stringResource(Res.string.slides_as_pictures),
                detail = stringResource(Res.string.slides_as_pictures_about),
                modifier = Modifier.clickable(role = Role.Button) { onChosen(true) },
            )
        }
    },
    confirmButton = {
        TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
    },
)
