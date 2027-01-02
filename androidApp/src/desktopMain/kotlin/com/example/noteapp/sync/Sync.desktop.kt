package com.example.noteapp.sync

import androidx.compose.runtime.Composable
import com.example.noteapp.backup.BackupService
import com.example.noteapp.backup.BackupStatus
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.di.inject
import com.example.noteapp.language.appText
import com.example.noteapp.platform.isWindows
import com.example.noteapp.resources.*
import java.awt.Desktop
import java.net.URI

/** Not used: a computer's browser answers to [BrowserProvider] itself. */
actual class SignInQuestion
actual class SignInAnswer

@Composable
actual fun rememberSignInWindow(onAnswer: (SignInAnswer?) -> Unit): (SignInQuestion) -> Unit = {}

/** A computer is taken to be connected. When it is not, a run finds out at once, and the next one tries again. */
actual class DeviceConnection {
    actual fun now(): Connection = Connection(connected = true, metered = false)
    actual fun watch(onChange: () -> Unit) = Unit
    actual fun stop() = Unit
}

/** The window was put away. When it is closed, the app waits for a last run itself: see `Main.kt`. */
actual fun syncAfterLeaving(status: SyncStatus, backup: BackupStatus, network: SyncNetwork) {
    inject<SyncService>().request()
    inject<BackupService>().request(all = true)
}

/** Opens [address] in the person's browser, by whichever way this computer has. */
fun openInBrowser(address: String): Boolean {
    fun java() = runCatching { Desktop.getDesktop().browse(URI(address)) }.isSuccess
    fun command(vararg words: String) = runCatching { ProcessBuilder(*words).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }.isSuccess
    return if (isWindows) java() || command("rundll32", "url.dll,FileProtocolHandler", address) else command("xdg-open", address) || java()
}

/** What the browser shows when it has come back. */
fun signInPage(allowed: Boolean): String {
    val text = appText(if (allowed) Res.string.sync_signed_in_page else Res.string.sync_not_signed_in_page)
    return """<!doctype html><meta charset="utf-8"><title>NoteApp</title><body style="font:20px system-ui,sans-serif;margin:20vh auto;max-width:30em;text-align:center">$text"""
}
