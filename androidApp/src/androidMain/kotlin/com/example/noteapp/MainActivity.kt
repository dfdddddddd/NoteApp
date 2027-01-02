package com.example.noteapp

import android.content.Context
import com.example.noteapp.language.AppLanguages
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.PairLink
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.di.inject
import com.example.noteapp.storage.LibraryLocation
import com.example.noteapp.storage.StorageStartup
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.LendingService
import com.example.noteapp.together.TogetherService
import com.example.noteapp.ui.note.ink.SPenEvents
import com.example.noteapp.ui.AppRoot
import com.example.noteapp.ui.storage.StorageGateContent
import com.example.noteapp.ui.system.FullscreenEffect
import com.example.noteapp.ui.system.LocalFullscreen
import com.example.noteapp.ui.theme.NoteAppTheme

class MainActivity : ComponentActivity() {

    /**
     * A `.inknote` the user tapped in Files, a mail client or a cloud app.
     *
     * Held as state rather than handled here, because importing needs the library and the note
     * store; the root composable passes it on to the view model that owns those.
     */
    private val pendingImport = mutableStateOf<Uri?>(null)

    /** An invitation to write together that was tapped or scanned outside the app. */
    private val pendingInvite = mutableStateOf<String?>(null)
    private fun isInvitation(uri: Uri) = listOf(LiveInvite.SCHEME, PairLink.SCHEME).any { it.startsWith("${uri.scheme}:") }

    // A note on a tablet that is put down is not time spent on it: sessions end when the app leaves
    // the foreground and begin again when it returns.
    override fun onStart() {
        super.onStart()
        runCatching { inject<com.example.noteapp.stats.NoteTimeTracker>().resumeAll() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { inject<com.example.noteapp.stats.NoteTimeTracker>().pauseAll() }
    }

    /** Closed for good, not turned round or left for a moment: then others no longer meet on this device. */
    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) runCatching { inject<TogetherService>().stopHosting() }
    }

    /** The language chosen in Settings, on the Androids that leave that to the app. */
    override fun attachBaseContext(newBase: Context) {
        AppLanguages.setDefaults(newBase)
        super.attachBaseContext(AppLanguages.localised(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The intent outlives the activity: one that is recreated is handed the same intent, and
        // must not import the same file a second time.
        pendingImport.value = if (savedInstanceState == null) {
            intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.takeUnless(::isInvitation)
        } else {
            savedInstanceState.getString(KEY_PENDING_IMPORT)?.let(Uri::parse)
        }
        pendingInvite.value = if (savedInstanceState == null) {
            intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.takeIf(::isInvitation)?.toString()
        } else {
            savedInstanceState.getString(KEY_PENDING_INVITE)
        }

        setContent {
            // The app does not exist until the library's place is settled - see StorageStartup. In
            // the usual case that is already true and the app is composed at once.
            val startup by StorageStartup.state.collectAsState()
            if (startup is StorageStartup.State.Ready) {
                AppContent()
            } else {
                NoteAppTheme {
                    StorageGateContent(
                        state = startup,
                        onAllow = { LibraryLocation.openAllFilesAccessSettings(this) },
                        onDecline = { StorageStartup.continueWithoutAccess(application) },
                        onContinue = { StorageStartup.finishAfterReport(application) },
                        onTakeOver = { StorageStartup.takeOver(application) },
                        onLeave = { finishAndRemoveTask() },
                    )
                }
            }
        }
    }

    @Composable
    private fun AppContent() {
        val settings: SettingsStore = remember { inject() }
        val current by settings.settings.collectAsState()
        // The window is the activity's, so fullscreen is decided here once, for the library,
        // the settings screen and every open note alike.
        FullscreenEffect(enabled = current.fullscreen)
        val together: TogetherService = remember { inject() }
        val isHosting by together.keepsAwake.collectAsState()
        val door by remember { inject<DeviceService>() }.door.collectAsState()
        val visits by remember { inject<LendingService>() }.visits.collectAsState()
        val keepsAwake = isHosting || door != null || visits.isNotEmpty()
        DisposableEffect(keepsAwake) {
            if (keepsAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }

        CompositionLocalProvider(LocalFullscreen provides current.fullscreen) {
            NoteAppTheme(
                themeMode = current.themeMode,
                dynamicColor = current.dynamicColor,
                density = current.uiDensity,
                textColor = current.textColor,
            ) {
                AppRoot(
                    pendingImport = pendingImport.value,
                    onImportHandled = { pendingImport.value = null },
                    pendingInvite = pendingInvite.value,
                    onInviteHandled = { pendingInvite.value = null },
                )
            }
        }
    }

    // Every file, photo or sign-in window that is opened to come back from goes through one of these.
    // Leaving the app for that is not leaving it, so locked notes stay open for a while.
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        expectBack()
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun startIntentSenderForResult(
        intent: IntentSender, requestCode: Int, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?,
    ) {
        expectBack()
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    private fun expectBack() {
        if (StorageStartup.state.value is StorageStartup.State.Ready) runCatching { inject<com.example.noteapp.lock.NoteLocking>().expectBack() }
    }

    /** A Samsung pen with its button held speaks its own dialect: see [SPenEvents]. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val standard = SPenEvents.standard(event) ?: return super.dispatchTouchEvent(event)
        return try {
            super.dispatchTouchEvent(standard)
        } finally {
            standard.recycle()
        }
    }

    // Android sorts touches from other pointer events by their action, so one it does not know may
    // be delivered here instead.
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val standard = SPenEvents.standard(event) ?: return super.dispatchGenericMotionEvent(event)
        return try {
            super.dispatchTouchEvent(standard)
        } finally {
            standard.recycle()
        }
    }

    /** Back from the permission screen, or from another NoteApp that may have taken the notes over meanwhile. */
    override fun onResume() {
        super.onResume()
        StorageStartup.recheck(application)
    }

    /** `singleTask` means a second tapped file arrives here rather than in a new activity. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val data = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW } ?: return
        if (isInvitation(data)) pendingInvite.value = data.toString() else pendingImport.value = data
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingImport.value?.let { outState.putString(KEY_PENDING_IMPORT, it.toString()) }
        pendingInvite.value?.let { outState.putString(KEY_PENDING_INVITE, it) }
    }

    private companion object {
        const val KEY_PENDING_IMPORT = "pendingImport"
        const val KEY_PENDING_INVITE = "pendingInvite"
    }
}
