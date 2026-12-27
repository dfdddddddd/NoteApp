package com.example.noteapp.export

import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.platform.asPath
import com.example.noteapp.platform.deviceFiles
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import okio.Sink
import okio.buffer
import okio.use

/** Somewhere files can be created by name: a folder the person picked. */
interface FolderSink {
    /** A new, empty file, or null when the folder will not make one. */
    fun create(displayName: String, mimeType: String): Sink?
}

/**
 * Puts finished exports where the person asked: into a folder they chose.
 *
 * One file failing does not stop the rest - an export of forty notes that loses the fortieth to a
 * full disk should still have delivered thirty-nine, and say which one it lost.
 */
object ExportDelivery {

    class Result(
        val written: List<String>,
        /** File name and why it was not written. */
        val failed: List<Pair<String, String>>,
    ) {
        val allWritten: Boolean get() = failed.isEmpty()
    }

    fun toFolder(files: List<StagedExport>, sink: FolderSink): Result {
        val written = mutableListOf<String>()
        val failed = mutableListOf<Pair<String, String>>()
        for (file in files) {
            val outcome = runCatching {
                val place = sink.create(file.fileName, file.mimeType)
                    ?: error(appText(Res.string.export_folder_refused))
                place.buffer().use { out -> deviceFiles.read(file.file.asPath()) { out.writeAll(this) } }
            }
            outcome.fold(
                onSuccess = { written += file.fileName },
                onFailure = { failed += file.fileName to (it.message ?: it::class.simpleName.orEmpty()) },
            )
        }
        return Result(written, failed)
    }

    /** What to tell the person once it is done. */
    fun summary(result: Result, warnings: List<String>): String = buildString {
        val count = result.written.size
        if (count > 0) append(if (count == 1) appText(Res.string.export_saved_one, result.written.single()) else appCount(Res.plurals.export_saved_files, count))
        if (result.failed.isNotEmpty()) {
            if (isNotEmpty()) append(". ")
            append(appText(Res.string.export_not_saved, result.failed.joinToString { it.first }, result.failed.first().second))
        }
        if (warnings.isNotEmpty()) {
            if (isNotEmpty()) append(". ")
            append(warnings.joinToString(" "))
        }
    }
}
