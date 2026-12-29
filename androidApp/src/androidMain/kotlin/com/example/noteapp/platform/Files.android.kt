package com.example.noteapp.platform

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.noteapp.export.FolderSink
import com.example.noteapp.export.SafFolderSink
import com.example.noteapp.export.ShareRequest
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Sink
import okio.Source
import okio.sink
import okio.source

actual typealias FileRef = android.net.Uri
actual typealias FileAccess = android.content.ContentResolver

actual fun FileAccess.open(file: FileRef): Source? = openInputStream(file)?.source()
actual fun FileAccess.create(file: FileRef): Sink? = openOutputStream(file)?.sink()
actual fun FileAccess.nameOf(file: FileRef): String? = runCatching {
    query(file, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull()
actual fun FileAccess.sinkInto(folder: FileRef): FolderSink = SafFolderSink(this, folder)

@Composable
actual fun rememberFileAccess(): FileAccess = LocalContext.current.contentResolver

@Composable
actual fun rememberFilePicker(anySource: Boolean, onPicked: (FileRef?) -> Unit): (types: List<String>) -> Unit {
    if (anySource) {
        val content = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { onPicked(it) }
        return { content.launch(it.single()) }
    }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { onPicked(it) }
    return { document.launch(it.toTypedArray()) }
}

@Composable
actual fun rememberFolderPicker(onPicked: (FileRef?) -> Unit): () -> Unit {
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { onPicked(it) }
    return { tree.launch(null) }
}

@Composable
actual fun rememberFileSaver(mimeType: String, onPicked: (FileRef?) -> Unit): (name: String) -> Unit {
    val document = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { onPicked(it) }
    return { document.launch(it) }
}

@Composable
actual fun rememberSharing(): (ShareRequest) -> Unit {
    val context = LocalContext.current
    return { context.share(it) }
}

/** Hands the exported files to the share sheet: one with ACTION_SEND, several with SEND_MULTIPLE. */
internal fun Context.share(request: ShareRequest) {
    val files = listOf(request.file) + request.more
    val uris = files.map { FileProvider.getUriForFile(this, "$packageName.fileprovider", it) }
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = request.mimeType
            putExtra(Intent.EXTRA_STREAM, uris.single())
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = request.mimeType
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(intent, appText(Res.string.action_share)))
}

internal fun Context.shareableUri(file: File) = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)

/** The camera writes into a file of the app's own cache, which is deleted the moment it has been read. */
@Composable
actual fun rememberCamera(onPhoto: (ByteArray?) -> Unit): Camera? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Saveable, because the camera is another app: Android often ends this one while it is open,
    // and the photo would come back to nobody.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = pending?.let(::File)
        pending = null
        if (file != null) scope.launch {
            onPhoto(withContext(ioDispatcher) { runCatching { if (taken) file.readBytes() else null }.getOrNull().also { file.delete() } })
        }
    }
    return Camera {
        val file = File(File(context.cacheDir, "scans").apply { mkdirs() }, "scan-${System.currentTimeMillis()}.jpg")
        pending = file.path
        try {
            take.launch(context.shareableUri(file))
            true
        } catch (_: ActivityNotFoundException) {
            pending = null
            false
        }
    }
}

@Composable
actual fun rememberMicrophone(then: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) then() }
    return {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) then() else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
}
