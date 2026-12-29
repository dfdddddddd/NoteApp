package com.example.noteapp.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.example.noteapp.export.FolderSink
import com.example.noteapp.export.ShareRequest
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.io.File
import javax.swing.JFileChooser
import okio.Sink
import okio.Source
import okio.sink
import okio.source

actual abstract class FileRef {
    actual abstract override fun toString(): String
}

/** A file on this computer. */
class PathRef(val file: File) : FileRef() {
    override fun toString(): String = file.path
}

actual abstract class FileAccess

private object ComputerFiles : FileAccess()

private val FileRef.file get() = (this as PathRef).file

actual fun FileAccess.open(file: FileRef): Source? = file.file.takeIf { it.isFile }?.source()
actual fun FileAccess.create(file: FileRef): Sink? = file.file.sink()
actual fun FileAccess.nameOf(file: FileRef): String? = file.file.name
actual fun FileAccess.sinkInto(folder: FileRef): FolderSink = PlainFolderSink(folder.file)

/** Puts files in a folder, never over one that is there: `Notes.pdf`, `Notes (2).pdf`. */
class PlainFolderSink(private val folder: File) : FolderSink {
    override fun create(displayName: String, mimeType: String): Sink? {
        if (!folder.isDirectory && !folder.mkdirs()) return null
        return freeName(folder, displayName).sink()
    }

    companion object {
        fun freeName(folder: File, name: String): File {
            val stem = name.substringBeforeLast('.', name)
            val ending = name.removePrefix(stem)
            return generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) name else "$stem ($it)$ending") }.first { !it.exists() }
        }
    }
}

@Composable
actual fun rememberFileAccess(): FileAccess = ComputerFiles

private fun window(): Frame? = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame ?: Frame.getFrames().firstOrNull { it.isShowing }

/** What files of a kind end in. Empty for any file. */
internal fun endingsOf(types: List<String>): List<String> = types.flatMap {
    when (it) {
        "image/*" -> listOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
        "image/png" -> listOf("png")
        "image/jpeg" -> listOf("jpg", "jpeg")
        "image/webp" -> listOf("webp")
        "application/pdf" -> listOf("pdf")
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> listOf("xlsx")
        "application/vnd.openxmlformats-officedocument.spreadsheetml.template" -> listOf("xltx")
        "application/vnd.ms-excel.sheet.macroEnabled.12" -> listOf("xlsm")
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> listOf("pptx")
        "application/vnd.openxmlformats-officedocument.presentationml.slideshow" -> listOf("ppsx")
        "application/vnd.openxmlformats-officedocument.presentationml.template" -> listOf("potx")
        "application/vnd.ms-powerpoint.presentation.macroEnabled.12" -> listOf("pptm")
        else -> emptyList()
    }
}

private fun askForFile(types: List<String>): File? {
    val endings = endingsOf(types)
    val dialog = FileDialog(window(), "", FileDialog.LOAD)
    if (endings.isNotEmpty()) {
        // Windows goes by the pattern, the others by the filter.
        dialog.file = endings.joinToString(";") { "*.$it" }
        dialog.setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in endings }
    }
    dialog.isVisible = true
    return dialog.files.firstOrNull()
}

private fun askWhereToSave(name: String): File? {
    val dialog = FileDialog(window(), "", FileDialog.SAVE)
    dialog.file = name
    dialog.isVisible = true
    val chosen = dialog.files.firstOrNull() ?: return null
    // Somebody who types another name seldom types the ending.
    return if ('.' in chosen.name || '.' !in name) chosen else File(chosen.path + "." + name.substringAfterLast('.'))
}

private fun askForFolder(): File? {
    val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
    return if (chooser.showOpenDialog(window()) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

@Composable
actual fun rememberFilePicker(anySource: Boolean, onPicked: (FileRef?) -> Unit): (types: List<String>) -> Unit {
    val picked by rememberUpdatedState(onPicked)
    return { types -> onMainThread { picked(askForFile(types)?.let(::PathRef)) } }
}

@Composable
actual fun rememberFolderPicker(onPicked: (FileRef?) -> Unit): () -> Unit {
    val picked by rememberUpdatedState(onPicked)
    return { onMainThread { picked(askForFolder()?.let(::PathRef)) } }
}

@Composable
actual fun rememberFileSaver(mimeType: String, onPicked: (FileRef?) -> Unit): (name: String) -> Unit {
    val picked by rememberUpdatedState(onPicked)
    return { name -> onMainThread { picked(askWhereToSave(name)?.let(::PathRef)) } }
}

/** A computer has no share sheet: what is handed over is saved where the person says. */
@Composable
actual fun rememberSharing(): (ShareRequest) -> Unit = { request ->
    onMainThread {
        if (request.more.isEmpty()) {
            askWhereToSave(request.file.name)?.let { request.file.copyTo(it, overwrite = true) }
        } else {
            askForFolder()?.let { folder -> (listOf(request.file) + request.more).forEach { it.copyTo(PlainFolderSink.freeName(folder, it.name)) } }
        }
    }
}

@Composable
actual fun rememberCamera(onPhoto: (ByteArray?) -> Unit): Camera? = null

@Composable
actual fun rememberMicrophone(then: () -> Unit): () -> Unit = then
