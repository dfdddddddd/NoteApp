package com.example.noteapp.platform

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Keeps NoteApp from running twice for one person, by a lock on a file in [folder].
 *
 * The one that comes second leaves a note there of what it was to open, and the first one finds it.
 */
class OnlyOne(private val folder: File) {
    private var lock: FileLock? = null

    /** False when another one is running. It has then been told to open [file]. */
    fun begin(file: File?): Boolean {
        folder.mkdirs()
        lock = runCatching { RandomAccessFile(File(folder, "lock"), "rw").channel.tryLock() }.getOrNull()
        if (lock != null) {
            requests().forEach { it.delete() }
            return true
        }
        // Several files opened together start several at the same moment.
        val name = "${System.currentTimeMillis()}-${UUID.randomUUID()}"
        val partial = File(folder, "$name.part")
        partial.writeText(file?.path.orEmpty())
        partial.renameTo(File(folder, name + REQUEST))
        return false
    }

    /** Tells of every other one that was started, for as long as this runs. */
    suspend fun others(onStarted: (file: File?) -> Unit) {
        while (true) {
            for (request in withContext(ioDispatcher) { requests() }) {
                val path = withContext(ioDispatcher) { request.readText().also { request.delete() } }
                onStarted(path.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isFile })
            }
            delay(EVERY_MILLIS)
        }
    }

    private fun requests(): List<File> = folder.listFiles { file -> file.name.endsWith(REQUEST) }.orEmpty().sortedBy { it.name }

    private companion object {
        const val REQUEST = ".request"
        const val EVERY_MILLIS = 700L
    }
}
