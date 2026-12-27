package com.example.noteapp.sync

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.example.noteapp.core.sync.cloud.CloudUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

actual data class SignInQuestion(val sender: IntentSender? = null, val intent: Intent? = null)
actual typealias SignInAnswer = Intent

@Composable
actual fun rememberSignInWindow(onAnswer: (SignInAnswer?) -> Unit): (SignInQuestion) -> Unit {
    val sheet = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { onAnswer(it.data) }
    val browser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onAnswer(it.data) }
    return { ask ->
        ask.sender?.let { sheet.launch(IntentSenderRequest.Builder(it).build()) }
        ask.intent?.let { browser.launch(it) }
    }
}

/** Who is signed in where, in storage that no other app and no backup sees. */
class SignedIn(context: Context, private val key: String) {
    private val stored = context.getSharedPreferences("cloud-accounts", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        stored.getString("$key.id", null)?.let { CloudUser(it, stored.getString("$key.label", null).orEmpty()) },
    )
    val user: StateFlow<CloudUser?> = state.asStateFlow()

    fun set(user: CloudUser?) {
        stored.edit().putString("$key.id", user?.id).putString("$key.label", user?.label).apply()
        state.value = user
    }
}
