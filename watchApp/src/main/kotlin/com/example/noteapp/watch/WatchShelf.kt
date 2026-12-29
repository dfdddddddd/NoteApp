package com.example.noteapp.watch

import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the phone has sent, as the watch reads it. In the app it is the Wearable Data Layer. */
interface Post {
    suspend fun items(): List<Item>

    /** The picture of a page. Null while it is not here yet. */
    suspend fun picture(item: Item.Page): InputStream?

    sealed interface Item {
        data class Note(val note: WatchNote) : Item
        data class Page(val place: WatchPlace.Page, val mark: String) : Item
    }
}

/**
 * The notes kept on the watch, as files, so that they can be read with the phone away: a folder for each note,
 * in it `note.txt` and for each page `<page>@<mark>`.
 */
class WatchShelf(private val folder: File) {
    private val oneAtATime = Mutex()
    private val count = MutableStateFlow(0)

    /** Another number each time something has changed. */
    val changes: StateFlow<Int> = count.asStateFlow()

    /** The last changed first. */
    fun notes(): List<WatchNote> = folder.list().orEmpty().mapNotNull(::note).sortedByDescending { it.modifiedAtMillis }

    fun note(id: String): WatchNote? = textOf(id)?.let { WatchNote.decode(id, it) }

    /** The picture of a page, or the one before it while the new one is on its way. Null when there is none yet. */
    fun picture(note: String, page: String): File? = pictures(note).filter { pageOf(it) == page }.maxByOrNull { it.lastModified() }

    /** Makes the shelf the same as what the phone has sent. */
    suspend fun takeIn(post: Post): Unit = oneAtATime.withLock {
        // First of all, and whole: were it to fail halfway, notes would seem to have been taken away.
        val items = post.items()
        val notes = items.filterIsInstance<Post.Item.Note>().associate { it.note.id to it.note }
        val pages = items.filterIsInstance<Post.Item.Page>().associateBy { it.place }

        // What is to go goes before anything is fetched, which can take long.
        for (id in folder.list().orEmpty()) {
            if (id !in notes && pages.keys.none { it.note == id }) changing { File(folder, id).deleteRecursively() }
            else {
                if (id !in notes && noteFile(id).exists()) changing { noteFile(id).delete() }
                for (file in File(folder, id).listFiles().orEmpty()) {
                    if (file.name.endsWith(PART)) file.delete()
                    else if (file.name != NOTE && WatchPlace.Page(id, pageOf(file)) !in pages) changing { file.delete() }
                }
            }
        }
        for ((id, note) in notes) if (textOf(id) != note.encode()) changing { noteFile(id).write(note.encode().byteInputStream()) }
        for (page in pages.values) fetch(post, page)
    }

    private suspend fun fetch(post: Post, page: Post.Item.Page) {
        val (note, id) = page.place
        val file = File(File(folder, note), "$id@${page.mark}")
        if (file.exists() || !MARK.matches(page.mark)) return
        try {
            val picture = post.picture(page) ?: return
            changing {
                picture.use { file.write(it) }
                pictures(note).filter { pageOf(it) == id && it != file }.forEach { it.delete() }
            }
        } catch (_: IOException) {
            // The one before stays, and this one is fetched the next time.
        }
    }

    private fun noteFile(id: String) = File(File(folder, id), NOTE)
    private fun textOf(id: String): String? = try { noteFile(id).takeIf { it.isFile }?.readText() } catch (_: IOException) { null }
    private fun pictures(note: String) = File(folder, note).listFiles().orEmpty().filter { '@' in it.name && !it.name.endsWith(PART) }
    private fun pageOf(picture: File) = picture.name.substringBefore('@')

    /** All of it or nothing, also when the watch is switched off in the middle. */
    private fun File.write(from: InputStream) {
        parentFile!!.mkdirs()
        val part = File(path + PART)
        part.outputStream().use { from.copyTo(it); it.fd.sync() }
        if (!part.renameTo(this)) throw IOException("Could not write $name")
    }

    private inline fun changing(change: () -> Unit) {
        change()
        count.update { it + 1 }
    }

    private companion object {
        const val NOTE = "note.txt"
        const val PART = ".part"
        val MARK = Regex("[A-Za-z0-9_-]+")
    }
}
