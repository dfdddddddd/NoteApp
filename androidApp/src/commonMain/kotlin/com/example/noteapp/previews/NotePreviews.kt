package com.example.noteapp.previews

import androidx.compose.ui.graphics.ImageBitmap
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.library.LibraryLook
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.settings.PreviewPage
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.toImageBitmap
import com.example.noteapp.platform.File
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.SharedSet
import com.example.noteapp.platform.asPath
import com.example.noteapp.platform.deviceFiles
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.mapByUse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.Path

/** Which picture of a note is wanted. */
data class PreviewSpec(
    val page: PreviewPage = PreviewPage.FIRST,
    /** The page last viewed, when [page] asks for that one. */
    val lastPageId: String? = null,
    val darkPaper: Boolean = false,
) {
    companion object {
        /** The picture of [note] that the settings ask for. One place, so every list shows the same one. */
        fun of(note: NoteEntry, settings: AppSettings, look: LibraryLook, darkTheme: Boolean): PreviewSpec = PreviewSpec(
            page = settings.previews.page,
            lastPageId = if (settings.previews.page == PreviewPage.LAST_VIEWED) look.lastPageOf(note.id) else null,
            darkPaper = darkTheme && settings.invertPaperInDarkTheme && !settings.previews.alwaysLight,
        )
    }
}

/**
 * The small picture of each note in the library.
 *
 * ## Drawn once, then read
 *
 * Drawing one means opening the note, which for a long note is the slowest thing the app does - far
 * too slow for a row scrolling into view. So a picture is drawn once for each version of a note and
 * kept as a small file, and a row only ever reads that file. While a changed note is being drawn
 * again its previous picture is still there to show. One note is drawn at a time, and a row that
 * scrolls away stops waiting, so flinging through a long list does not queue it all up.
 *
 * The files are in the cache folder: the system may clear them, and they are then drawn again.
 */
class NotePreviews(
    folder: File,
    /** A locked note has no picture, however open it is right now. */
    private val isLocked: (NoteId) -> Boolean = { false },
    /** Draws a note afresh, or null when there is nothing to draw it from. */
    private val draw: suspend (NoteId, PreviewSpec) -> Bitmap?,
) {
    private val place = folder.asPath()
    private val held = HeldPictures(MAX_HELD)
    private val drawing = Mutex()

    /** Notes that could not be drawn as they are now; asked again only once they change. */
    private val hopeless = SharedSet<String>()

    /** What can be shown this instant, without waiting: the current picture, if it is in memory. */
    fun atHand(note: NoteEntry, spec: PreviewSpec): ImageBitmap? = if (isLocked(note.id)) null else held[nameOf(note, spec)]

    /** The note's last picture, whatever version it is of. For the moment before [current] answers. */
    suspend fun previous(note: NoteEntry): ImageBitmap? = withContext(ioDispatcher) {
        if (isLocked(note.id)) null else filesOf(note.id).maxByOrNull { deviceFiles.metadataOrNull(it)?.lastModifiedAtMillis ?: 0L }?.let(::read)
    }

    /** The picture of the note as it is now, drawn if there is none yet. Null when it cannot be. */
    suspend fun current(note: NoteEntry, spec: PreviewSpec): ImageBitmap? {
        if (isLocked(note.id)) return null
        val name = nameOf(note, spec)
        held[name]?.let { return it }
        val file = place / name
        withContext(ioDispatcher) { read(file) }?.let { return keep(name, it) }
        return drawing.withLock {
            // Another row may have drawn it while this one waited.
            held[name]?.let { return it }
            if (name in hopeless) return null
            val bitmap = try {
                draw(note.id, spec)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            if (bitmap == null) {
                hopeless += name
                return null
            }
            withContext(ioDispatcher) { write(note.id, file, bitmap) }
            // Locked while it was being drawn.
            if (isLocked(note.id)) { forget(note.id); return null }
            keep(name, shown(bitmap))
        }
    }

    /** Deletes the pictures of notes that are gone. A deleted note leaves no picture behind. */
    fun keepOnly(notes: Set<NoteId>) {
        val ids = notes.map { it.value }.toSet()
        deviceFiles.listOrNull(place).orEmpty().filter { it.name.substringBefore(SEPARATOR) !in ids }.forEach { file ->
            held.remove(file.name)
            deviceFiles.delete(file, mustExist = false)
        }
    }

    /** Deletes every picture of [id]. */
    fun forget(id: NoteId) {
        val prefix = id.value + SEPARATOR
        deviceFiles.listOrNull(place).orEmpty().filter { it.name.startsWith(prefix) }.forEach { deviceFiles.delete(it, mustExist = false) }
        held.names().filter { it.startsWith(prefix) }.forEach { held.remove(it) }
    }

    private fun keep(name: String, picture: ImageBitmap): ImageBitmap = picture.also { held[name] = it }

    private fun filesOf(id: NoteId): List<Path> =
        deviceFiles.listOrNull(place).orEmpty().filter { it.name.startsWith(id.value + SEPARATOR) && !it.name.endsWith(PARTIAL) }

    private fun read(file: Path): ImageBitmap? =
        if (deviceFiles.exists(file)) decodePicture(deviceFiles.read(file) { readByteArray() })?.let(::shown) else null

    /** Drawn at a quarter of its size in a row; without this, thin pen lines break up into dots. */
    private fun shown(bitmap: Bitmap): ImageBitmap = bitmap.toImageBitmap(manySizes = true)

    private fun write(id: NoteId, file: Path, bitmap: Bitmap) {
        runCatching {
            deviceFiles.createDirectories(place)
            val older = filesOf(id)
            val partial = place / (file.name + PARTIAL)
            deviceFiles.write(partial) { write(bitmap.encoded(PictureFormat.WEBP, QUALITY)) }
            deviceFiles.atomicMove(partial, file)
            older.filter { it != file }.forEach { deviceFiles.delete(it, mustExist = false) }
        }
    }

    private fun nameOf(note: NoteEntry, spec: PreviewSpec): String {
        val page = if (spec.page == PreviewPage.LAST_VIEWED) "at-${spec.lastPageId.orEmpty()}" else spec.page.name
        val paper = if (spec.darkPaper) "dark" else "light"
        return "${note.id.value}$SEPARATOR${note.modifiedAtMillis}-$page-$paper.webp"
    }

    private companion object {
        /** Not a character a note id can hold. */
        const val SEPARATOR = "@"
        const val PARTIAL = ".part"
        const val QUALITY = 80
        /** About 400 KB each at [NotePreviewDrawing.WIDTH_PX]; more than two screens of rows. */
        const val MAX_HELD = 48
    }
}

/** The last pictures looked at, up to [most]. Several threads ask. */
private class HeldPictures(private val most: Int) {
    private val guard = Guard()
    private val pictures = mapByUse<String, ImageBitmap>()

    operator fun get(name: String): ImageBitmap? = guard.hold { pictures[name] }
    operator fun set(name: String, picture: ImageBitmap) = guard.hold {
        pictures[name] = picture
        while (pictures.size > most) pictures.remove(pictures.keys.first())
    }
    fun remove(name: String) { guard.hold { pictures.remove(name) } }
    fun names(): List<String> = guard.hold { pictures.keys.toList() }
}
