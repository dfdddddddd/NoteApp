package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.cloud.NasAccount
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.words
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.IconAction
import org.jetbrains.compose.resources.stringResource

const val NAS_ADDRESS_TAG: String = "nas-address"
const val NAS_FOLDER_TAG: String = "nas-folder"
const val NAS_USER_TAG: String = "nas-user"
const val NAS_PASSWORD_TAG: String = "nas-password"
const val NAS_CONNECT_TAG: String = "nas-connect"
const val NAS_TROUBLE_TAG: String = "nas-trouble"
const val NAS_FINGERPRINT_TAG: String = "nas-fingerprint"

/** Where the NAS is and who the person is there. [last] is what was typed the last time; its password is not shown. */
@Composable
fun NasDialog(last: NasAccount?, connecting: Boolean, trouble: SyncTrouble?, onChange: () -> Unit, onConnect: (NasAccount) -> Unit, onDismiss: () -> Unit, usualFolder: String = "home/NoteApp") {
    var address by rememberSaveable { mutableStateOf(last?.address.orEmpty()) }
    var folder by rememberSaveable { mutableStateOf(last?.folder ?: usualFolder) }
    var user by rememberSaveable { mutableStateOf(last?.user.orEmpty()) }
    // Not saveable: that would write it down where it is not kept as a secret.
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val certificate = (trouble as? SyncTrouble.Server)?.takeIf { it.fault == ServerFault.CERTIFICATE }?.detail
    val keepsPassword = last != null && last.address == address.trim() && last.user == user.trim()
    val ready = !connecting && address.isNotBlank() && folder.isNotBlank() && user.isNotBlank() && (password.isNotEmpty() || keepsPassword)

    @Composable
    fun field(value: String, label: String, tag: String, type: KeyboardType, hint: String? = null, about: String? = null, set: (String) -> Unit) = OutlinedTextField(
        value, { set(it); onChange() }, Modifier.fillMaxWidth().testTag(tag), enabled = !connecting, singleLine = true,
        label = { Text(label) }, placeholder = hint?.let { { Text(it) } }, supportingText = about?.let { { Text(it) } },
        visualTransformation = if (type == KeyboardType.Password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = type),
        trailingIcon = if (type != KeyboardType.Password) null else {
            {
                IconAction(
                    if (shown) Res.drawable.ic_visibility_off else Res.drawable.ic_visibility,
                    stringResource(if (shown) Res.string.lock_hide_password else Res.string.lock_show_password), { shown = !shown },
                )
            }
        },
    )

    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.sync_nas_use)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.sync_nas_about), style = MaterialTheme.typography.bodyMedium)
                field(
                    address, stringResource(Res.string.sync_nas_address), NAS_ADDRESS_TAG, KeyboardType.Uri, "https://192.168.1.20:5006",
                    if (address.trim().startsWith("http://", ignoreCase = true)) stringResource(Res.string.sync_nas_plain) else null,
                ) { address = it }
                field(folder, stringResource(Res.string.sync_nas_folder), NAS_FOLDER_TAG, KeyboardType.Uri, about = stringResource(Res.string.sync_nas_folder_about)) { folder = it }
                field(user, stringResource(Res.string.sync_nas_user), NAS_USER_TAG, KeyboardType.Text) { user = it }
                field(password, stringResource(Res.string.sync_nas_password), NAS_PASSWORD_TAG, KeyboardType.Password, about = if (keepsPassword) stringResource(Res.string.sync_nas_password_kept) else null) { password = it }
                if (certificate != null) {
                    Text(stringResource(Res.string.sync_nas_certificate), Modifier.testTag(NAS_TROUBLE_TAG), style = MaterialTheme.typography.bodyMedium)
                    Text("SHA-256", style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(certificate, Modifier.testTag(NAS_FINGERPRINT_TAG), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                } else if (trouble != null) {
                    Text(trouble.words(), Modifier.testTag(NAS_TROUBLE_TAG), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (connecting) CircularProgressIndicator(Modifier.padding(horizontal = 16.dp).size(24.dp), strokeWidth = 2.dp)
            else TextButton(
                {
                    // What was agreed to for this address goes on being so, until the NAS shows another.
                    val agreed = certificate ?: last?.certificate?.takeIf { last.address == address.trim() }
                    onConnect(NasAccount(address.trim(), folder.trim(), user.trim(), password, agreed))
                },
                Modifier.testTag(NAS_CONNECT_TAG), enabled = ready,
            ) { Text(stringResource(if (certificate != null) Res.string.sync_nas_trust else Res.string.sync_nas_connect)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
