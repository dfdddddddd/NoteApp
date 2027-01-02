package com.example.noteapp

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.di.inject
import com.example.noteapp.di.startApp
import com.example.noteapp.language.AppLanguage
import com.example.noteapp.language.InChosenLanguage
import com.example.noteapp.platform.BackStack
import com.example.noteapp.platform.DesktopFolders
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.OnlyOne
import com.example.noteapp.platform.isWindows
import com.sun.jna.Function
import com.example.noteapp.platform.PathRef
import com.example.noteapp.resources.*
import com.example.noteapp.backup.BackupService
import com.example.noteapp.sync.SyncService
import java.awt.Dimension
import java.io.File
import javax.swing.UIManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** NoteApp on Windows and Linux. A `.inknote` that is opened with it is its only argument. */
fun main(arguments: Array<String>) {
    val folders = DesktopFolders.ofThisComputer()
    val opened = arguments.firstOrNull()?.let(::File)?.takeIf { it.isFile }?.absoluteFile
    // Two at once would write to the same notes. The second hands over its file and leaves.
    val alone = OnlyOne(File(folders.kept, "running"))
    if (!alone.begin(opened)) return
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    AppLanguage.startWith(File(folders.kept, "language").toOkioPath())
    startApp(folders)

    application(exitProcessOnExit = false) {
        var isClosing by remember { mutableStateOf(false) }
        var isHidden by remember { mutableStateOf(false) }
        val window = rememberWindowState(size = DpSize(1280.dp, 860.dp))
        var pending by remember { mutableStateOf<FileRef?>(opened?.let(::PathRef)) }
        // Out here, because what is in a hidden window is not kept up to date, and this has to go on without it.
        if (isClosing) {
            LaunchedEffect(Unit) {
                // Every note is let go of when its screen goes away; that is what writes it down. Only then is the window hidden.
                withContext(Dispatchers.IO) { finishNotes() }
                isHidden = true
                // What is not sent by then is sent the next time.
                withContext(Dispatchers.IO) { withTimeoutOrNull(LAST_SYNC_MILLIS) {
                    val backup = inject<BackupService>().request(all = true)
                    inject<SyncService>().now()
                    backup?.join()
                } }
                exitApplication()
            }
        }
        Window(
            onCloseRequest = { isClosing = true }, state = window, visible = !isHidden, title = stringResource(Res.string.app_name), icon = painterResource(Res.drawable.app_icon),
            onKeyEvent = { event ->
                when {
                    event.isPressed(Key.F11) -> {
                        window.placement = if (window.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
                        true
                    }
                    event.isPressed(Key.Escape) -> BackStack.goBack()
                    else -> false
                }
            },
        ) {
            LaunchedEffect(Unit) { this@Window.window.minimumSize = Dimension(480, 480) }
            LaunchedEffect(Unit) {
                alone.others { file ->
                    // Started again while the last notes are still on their way to the cloud: it stays after all.
                    isClosing = false
                    isHidden = false
                    this@Window.window.toFront()
                    if (file != null) pending = PathRef(file)
                }
            }
            if (!isClosing) {
                InChosenLanguage { AppWindow(pending, onImportHandled = { pending = null }) }
            }
        }
    }
    end()
}

/**
 * Everything is written down by now. On Linux the graphics library tidies up when a program ends, and can wait for ever
 * for a lock when the window went away just before; the app would then stay, unseen, and could not be started
 * again. So it is told to end without tidying up.
 */
private fun end() {
    if (!isWindows) runCatching { Function.getFunction("c", "_exit").invoke(arrayOf(0)) }
    kotlin.system.exitProcess(0)
}

private fun KeyEvent.isPressed(key: Key) = type == KeyEventType.KeyDown && this.key == key

private const val LAST_SYNC_MILLIS = 30_000L

/** Waits for the notes to be put away by their screens, and puts away any that is left. */
private suspend fun finishNotes() {
    val sessions: NoteSessions = inject()
    withTimeoutOrNull(5_000) { while (sessions.openNoteIds().isNotEmpty()) delay(30) }
    withTimeoutOrNull(5_000) { sessions.closeAll() }
    // What follows a closed note: its copy beside it, and its time.
    delay(300)
}
