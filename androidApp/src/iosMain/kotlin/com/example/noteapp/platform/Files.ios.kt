@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.example.noteapp.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.example.noteapp.core.platform.toBytes
import com.example.noteapp.export.FolderSink
import com.example.noteapp.export.ShareRequest
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source
import platform.AVFAudio.AVAudioSession
import platform.Foundation.NSData
import platform.Foundation.NSItemProvider
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCompatible
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.UniformTypeIdentifiers.loadDataRepresentationForContentType
import platform.darwin.NSObject

actual abstract class FileRef {
    actual abstract override fun toString(): String
}

/**
 * A file or a folder. One outside the app's own may be used only between asking for it and giving it back,
 * and [scope] is what is asked for: the thing itself, or the folder that was chosen.
 */
class UrlRef(val url: NSURL, private val scope: NSURL = url) : FileRef() {
    val path: Path get() = checkNotNull(url.path).toPath()
    override fun toString(): String = url.absoluteString.orEmpty()

    fun <T> using(block: () -> T): T {
        val asked = scope.startAccessingSecurityScopedResource()
        try {
            return block()
        } finally {
            if (asked) scope.stopAccessingSecurityScopedResource()
        }
    }

    fun ask(): Boolean = scope.startAccessingSecurityScopedResource()
    fun giveBack() = scope.stopAccessingSecurityScopedResource()
}

actual abstract class FileAccess

private object AppleFiles : FileAccess()

private val FileRef.ref get() = this as UrlRef

actual fun FileAccess.open(file: FileRef): Source? {
    val ref = file.ref
    val asked = ref.ask()
    return try {
        val source = deviceFiles.source(ref.path)
        object : Source by source {
            override fun close() { source.close(); if (asked) ref.giveBack() }
        }
    } catch (_: okio.IOException) {
        if (asked) ref.giveBack()
        null
    }
}

actual fun FileAccess.nameOf(file: FileRef): String? = file.ref.url.lastPathComponent

actual fun FileAccess.create(file: FileRef): Sink? = file.ref.writing()

private fun UrlRef.writing(): Sink? {
    val asked = ask()
    return try {
        val sink = deviceFiles.sink(path)
        object : Sink by sink {
            override fun close() { sink.close(); if (asked) giveBack() }
        }
    } catch (_: okio.IOException) {
        if (asked) giveBack()
        null
    }
}

actual fun FileAccess.sinkInto(folder: FileRef): FolderSink = object : FolderSink {
    override fun create(displayName: String, mimeType: String): Sink? = (folder as UrlRef).newFile(displayName)?.writing()
}

/** A name in this folder that nothing has yet: `Notes.pdf`, `Notes (2).pdf`. */
private fun UrlRef.newFile(name: String): UrlRef? = using {
    val stem = name.substringBeforeLast('.', name)
    val ending = name.removePrefix(stem)
    val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$stem ($it)$ending" }.first { !deviceFiles.exists(path / it) }
    url.URLByAppendingPathComponent(free)?.let { UrlRef(it, scope = url) }
}

@Composable
actual fun rememberFileAccess(): FileAccess = AppleFiles

private class DocumentPicked(private val then: (NSURL?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) = done(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = done(null)
    private fun done(url: NSURL?) { Listeners.letGo(this); then(url) }
}

private fun askForDocument(types: List<UTType>, asCopy: Boolean, then: (NSURL?) -> Unit) {
    val listener = DocumentPicked(then)
    val window = UIDocumentPickerViewController(forOpeningContentTypes = types, asCopy = asCopy)
    window.delegate = listener
    Listeners.hold(listener)
    if (!AppScreen.show(window)) { Listeners.letGo(listener); then(null) }
}

private fun typesOf(names: List<String>): List<UTType> =
    names.mapNotNull { if (it == "image/*") UTTypeImage else if (it == "*/*") UTTypeItem else UTType.typeWithMIMEType(it) }.ifEmpty { listOf(UTTypeItem) }

/** Pictures as an iPhone takes them (HEIC) can be read by nothing else here, so they are made into JPEGs. */
private fun asReadable(bytes: NSData, extension: String): NSData {
    if (extension.lowercase() !in setOf("heic", "heif", "avif", "tiff", "tif")) return bytes
    return UIImage.imageWithData(bytes)?.let { UIImageJPEGRepresentation(it, PHOTO_QUALITY) } ?: bytes
}

/** A file of our own with [bytes] in it, for whoever reads a [FileRef]. The system empties this folder. */
private fun fileOf(bytes: NSData, extension: String): UrlRef? {
    val url = NSURL.fileURLWithPath(NSTemporaryDirectory() + "picked-" + NSUUID().UUIDString + "." + extension)
    return if (bytes.writeToURL(url, atomically = true)) UrlRef(url) else null
}

private class PhotoPicked(private val then: (FileRef?) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        Listeners.letGo(this)
        picker.dismissViewControllerAnimated(true, completion = null)
        val provider: NSItemProvider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return then(null)
        provider.loadDataRepresentationForContentType(UTTypeImage) { data, _ ->
            // Whatever kind it says it is, the system may hand over HEIC. A JPEG or a PNG says so in its first bytes.
            val file = data?.let { found -> fileOf(if (found.isWeb()) found else asReadable(found, "heic"), "jpg") }
            onMainThread { then(file) }
        }
    }
}

private fun NSData.isWeb(): Boolean {
    if (length < 12u) return false
    val start = toBytes()
    fun at(index: Int) = start[index].toInt() and 0xFF
    return at(0) == 0xFF && at(1) == 0xD8 || at(0) == 0x89 && at(1) == 0x50 || at(0) == 0x47 && at(1) == 0x49 || at(0) == 0x52 && at(8) == 0x57
}

private fun askForPhoto(then: (FileRef?) -> Unit) {
    val listener = PhotoPicked(then)
    val how = PHPickerConfiguration().apply {
        filter = PHPickerFilter.imagesFilter
        selectionLimit = 1
        preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCompatible
    }
    val window = PHPickerViewController(how)
    window.delegate = listener
    Listeners.hold(listener)
    if (!AppScreen.show(window)) { Listeners.letGo(listener); then(null) }
}

private fun askForFile(types: List<String>, then: (FileRef?) -> Unit) = askForDocument(typesOf(types), asCopy = true) { url ->
    val ending = url?.pathExtension.orEmpty()
    val picture = types.any { it.startsWith("image/") }
    then(if (url == null) null else if (!picture) UrlRef(url) else NSData.dataWithContentsOfURL(url)?.let { found ->
        val readable = asReadable(found, ending)
        fileOf(readable, if (readable === found) ending.ifEmpty { "jpg" } else "jpg")
    })
}

/** Pictures are in Photos or in Files, which on an iPad have nothing to do with each other. */
private fun askWhere(photos: () -> Unit, files: () -> Unit, neither: () -> Unit) {
    val question = UIAlertController.alertControllerWithTitle(appText(Res.string.pick_picture_from), message = null, preferredStyle = UIAlertControllerStyleAlert)
    fun offer(text: String, style: Long, then: () -> Unit) = question.addAction(UIAlertAction.actionWithTitle(text, style = style) { then() })
    offer(appText(Res.string.pick_from_photos), UIAlertActionStyleDefault, photos)
    offer(appText(Res.string.pick_from_files), UIAlertActionStyleDefault, files)
    offer(appText(Res.string.action_cancel), UIAlertActionStyleCancel, neither)
    if (!AppScreen.show(question)) neither()
}

@Composable
actual fun rememberFilePicker(anySource: Boolean, onPicked: (FileRef?) -> Unit): (types: List<String>) -> Unit {
    val picked by rememberUpdatedState(onPicked)
    return remember(anySource) {
        { types ->
            onMainThread {
                val then: (FileRef?) -> Unit = { picked(it) }
                if (anySource && types.any { it.startsWith("image/") }) askWhere({ askForPhoto(then) }, { askForFile(types, then) }, { then(null) }) else askForFile(types, then)
            }
        }
    }
}

@Composable
actual fun rememberFolderPicker(onPicked: (FileRef?) -> Unit): () -> Unit {
    val picked by rememberUpdatedState(onPicked)
    return remember { { onMainThread { askForDocument(listOf(UTTypeFolder), asCopy = false) { picked(it?.let(::UrlRef)) } } } }
}

/** iOS lets a folder be chosen, or a finished file be put away, but not a name for one that is still to be written. So: the folder. */
@Composable
actual fun rememberFileSaver(mimeType: String, onPicked: (FileRef?) -> Unit): (name: String) -> Unit {
    val picked by rememberUpdatedState(onPicked)
    return remember { { name -> onMainThread { askForDocument(listOf(UTTypeFolder), asCopy = false) { folder -> picked(folder?.let { UrlRef(it).newFile(name) }) } } } }
}

@Composable
actual fun rememberSharing(): (ShareRequest) -> Unit = { request ->
    onMainThread {
        val files = (listOf(request.file) + request.more).map { NSURL.fileURLWithPath(it.path.toString()) }
        AppScreen.show(UIActivityViewController(files, applicationActivities = null), small = true)
    }
}

private class PhotoTaken(private val then: (ByteArray?) -> Unit) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) =
        done(picker, didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) = done(picker, null)

    private fun done(picker: UIImagePickerController, photo: UIImage?) {
        Listeners.letGo(this)
        picker.dismissViewControllerAnimated(true, completion = null)
        then(photo?.let { UIImageJPEGRepresentation(it, PHOTO_QUALITY) }?.toBytes())
    }
}

@Composable
actual fun rememberCamera(onPhoto: (ByteArray?) -> Unit): Camera? {
    val taken by rememberUpdatedState(onPhoto)
    if (!UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera)) return null
    return remember {
        Camera {
            val listener = PhotoTaken { taken(it) }
            val window = UIImagePickerController().apply { sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera; delegate = listener }
            Listeners.hold(listener)
            AppScreen.show(window).also { if (!it) Listeners.letGo(listener) }
        }
    }
}

@Composable
actual fun rememberMicrophone(then: () -> Unit): () -> Unit {
    val allowed by rememberUpdatedState(then)
    val notice = rememberNotice()
    return {
        AVAudioSession.sharedInstance().requestRecordPermission { yes ->
            onMainThread { if (yes) allowed() else notice(appText(Res.string.microphone_refused)) }
        }
    }
}

private const val PHOTO_QUALITY = 0.92
