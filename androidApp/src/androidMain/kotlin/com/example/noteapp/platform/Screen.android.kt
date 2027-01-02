package com.example.noteapp.platform

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.di.inject
import com.example.noteapp.language.appContext
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.ui.performance.PerformanceScreen
import java.io.File
import kotlinx.coroutines.withContext

actual object Features {
    /** Material You exists from Android 12 (API 31); older devices get the fixed palette. */
    actual val systemColours: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    actual val handwriting: Boolean = true
    actual val playServices: Boolean = true
    actual val fullscreen: Boolean = true
    actual val recording: Boolean = true
    actual val sync: Boolean = true
    actual val mobileData: Boolean = true
    actual val browserBeside: Boolean = false
    actual val sharing: Boolean = true
    actual val mouse: Boolean = false
    actual val speedTest: Boolean = true
    actual val pencil: Boolean = false
}

@Composable
actual fun systemColours(dark: Boolean): ColorScheme? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val context = LocalContext.current
    return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
}

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

@Composable
actual fun rememberNotice(): (text: String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
}

@Composable
actual fun rememberIsLeaving(): () -> Boolean {
    val activity = LocalActivity.current
    return remember(activity) { { activity?.isChangingConfigurations != true } }
}

@Composable
actual fun SpeedTest(onBack: () -> Unit) {
    val context = LocalContext.current
    PerformanceScreen(clock = remember { inject() }, library = remember { inject<NoteStore>().root.toFile() }, onBack = onBack, onShare = { report ->
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
        context.startActivity(Intent.createChooser(send, null))
    })
}

private val clipboard get() = appContext().getSystemService(ClipboardManager::class.java)

/** The name of `ClipDescription.EXTRA_IS_SENSITIVE`, which Samsung and others read before Android 13 too. */
private const val SENSITIVE = "android.content.extra.IS_SENSITIVE"

actual fun copyText(label: String, text: String, secret: Boolean) {
    val clip = ClipData.newPlainText(label, text)
    // The keyboard and Android's own notice then do not show what was copied.
    if (secret) clip.description.extras = PersistableBundle().apply { putBoolean(SENSITIVE, true) }
    clipboard?.setPrimaryClip(clip)
}

internal fun isMarkedSecret(clip: ClipDescription): Boolean = clip.extras?.getBoolean(SENSITIVE) == true

@Composable
actual fun rememberPictureBoard(): PictureBoard {
    val context = LocalContext.current
    return remember(context) { AndroidPictureBoard(context) }
}

/** A picture is on Android's clipboard as the address of a file, so that is what tells one from another. */
private class AndroidPictureBoard(private val context: Context) : PictureBoard {
    private val manager = context.getSystemService(ClipboardManager::class.java)
    private val address get() = runCatching { manager?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri }.getOrNull()

    override val hasPicture: Boolean get() = runCatching { manager?.primaryClipDescription?.hasMimeType("image/*") == true }.getOrDefault(false)
    override val token: String? get() = address?.toString()
    override suspend fun picture(): ByteArray? = address?.let { withContext(ioDispatcher) { context.contentResolver.readAll(it) } }

    override suspend fun offer(bytes: ByteArray, extension: String): String? {
        val uri = withContext(ioDispatcher) {
            runCatching {
                val directory = File(context.cacheDir, "clipboard")
                directory.deleteRecursively() // only the latest copy is kept
                directory.mkdirs()
                val file = File(directory, "picture-${System.currentTimeMillis()}.$extension")
                file.writeBytes(bytes)
                context.shareableUri(file)
            }.getOrNull()
        } ?: return null
        return runCatching {
            manager?.setPrimaryClip(ClipData.newUri(context.contentResolver, appText(Res.string.picture), uri))
            uri.toString()
        }.getOrNull()
    }
}
