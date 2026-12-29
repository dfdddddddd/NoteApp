package com.example.noteapp.platform

import androidx.compose.runtime.Composable
import com.example.noteapp.export.FolderSink
import com.example.noteapp.export.ShareRequest
import okio.Sink
import okio.Source
import okio.buffer
import okio.use

/** A file or a folder that somebody chose, or that another app handed over. An address on Android, a path elsewhere. */
expect abstract class FileRef {
    /** The address or the path. */
    abstract override fun toString(): String
}

/** What [FileRef]s are read and written through. */
expect abstract class FileAccess

/** Null when it cannot be read. */
expect fun FileAccess.open(file: FileRef): Source?

/** The whole of it, or null when it cannot be read. Not on the main thread. */
fun FileAccess.readAll(file: FileRef): ByteArray? = runCatching { open(file)?.buffer()?.use { it.readByteArray() } }.getOrNull()

/** What the file is called, ending and all, or null when that cannot be told. */
expect fun FileAccess.nameOf(file: FileRef): String?

/** Null when it cannot be written. */
expect fun FileAccess.create(file: FileRef): Sink?

/** The folder as a place to put files in. */
expect fun FileAccess.sinkInto(folder: FileRef): FolderSink

@Composable
expect fun rememberFileAccess(): FileAccess

/**
 * Asks for a file of certain kinds, given as `image/png`. What came of it is null when nothing was chosen.
 * [anySource] also offers what other apps have, such as a gallery, where the platform knows the difference.
 */
@Composable
expect fun rememberFilePicker(anySource: Boolean = false, onPicked: (FileRef?) -> Unit): (types: List<String>) -> Unit

@Composable
expect fun rememberFolderPicker(onPicked: (FileRef?) -> Unit): () -> Unit

/** Asks where to save a file, for which a name is suggested. */
@Composable
expect fun rememberFileSaver(mimeType: String, onPicked: (FileRef?) -> Unit): (name: String) -> Unit

/** Hands files to another app, or lets them be saved where there is no such thing. */
@Composable
expect fun rememberSharing(): (ShareRequest) -> Unit

/** Takes a photo; null for one that was not taken. Null where there is no camera app to ask. */
@Composable
expect fun rememberCamera(onPhoto: (ByteArray?) -> Unit): Camera?

fun interface Camera {
    /** False when it could not be opened after all. */
    fun open(): Boolean
}

/** Does [then] once the microphone may be used, which may have to be asked for first. */
@Composable
expect fun rememberMicrophone(then: () -> Unit): () -> Unit
