package com.example.noteapp.export

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.export.ExportNaming
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlin.coroutines.cancellation.CancellationException

/** A note in a batch: its id, and the title to call it by when saying what went wrong. */
class BatchNote(val id: NoteId, val title: String)

/** Exports one note; [NoteExportRunner.run] in production. */
fun interface NoteExportFn {
    suspend fun run(noteId: NoteId, options: ExportOptions, onProgress: (Int, Int) -> Unit): ExportOutcome
}

/** What a batch produced, and what it did not. */
class BatchOutcome(
    val files: List<StagedExport>,
    /** Notes that could not be exported, with why. */
    val failed: List<Pair<String, String>>,
    /** Notes with nothing to put in the file asked for - a text export of pure handwriting. */
    val skipped: List<String>,
    val warnings: List<String>,
) {
    val noteCount: Int get() = files.size
}

/**
 * Exports several notes in one go.
 *
 * Each note is its own job: one that cannot be opened, or has nothing to export, is reported and
 * the rest carry on. A batch that stopped at the first problem would make the person find and
 * remove it by hand, which is the very work a batch is for.
 *
 * Files come out named for their notes and made distinct across the whole batch - two notes called
 * "Lecture" become `Lecture.pdf` and `Lecture (2).pdf` - and each note stages into its own folder
 * so one cannot overwrite the other on the way.
 */
class BatchExporter(private val export: NoteExportFn) {

    suspend fun run(
        notes: List<BatchNote>,
        options: ExportOptions,
        onProgress: (noteIndex: Int, noteCount: Int, title: String) -> Unit = { _, _, _ -> },
    ): BatchOutcome {
        val produced = mutableListOf<StagedExport>()
        val failed = mutableListOf<Pair<String, String>>()
        val skipped = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        for ((index, note) in notes.withIndex()) {
            onProgress(index, notes.size, note.title)
            val outcome = try {
                export.run(note.id, options.copy(stagingGroup = "batch-${index + 1}"), { _, _ -> })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed += note.title to (error.message ?: error::class.simpleName.orEmpty())
                continue
            }
            if (outcome.nothingToExport != null) {
                skipped += note.title
                continue
            }
            produced += outcome.files
            outcome.warnings.forEach { warnings += "${note.title}: $it" }
        }
        onProgress(notes.size, notes.size, "")

        val names = ExportNaming.unique(produced.map { it.fileName })
        val renamed = produced.mapIndexed { i, file -> StagedExport(names[i], file.mimeType, file.file) }
        return BatchOutcome(renamed, failed, skipped, warnings)
    }

    companion object {
        /** What to tell the person about everything that was not exported. */
        fun problems(outcome: BatchOutcome): String = buildString {
            if (outcome.failed.isNotEmpty()) {
                append(appText(Res.string.export_problem_failed, outcome.failed.joinToString { "${it.first} (${it.second})" }))
                append(' ')
            }
            if (outcome.skipped.isNotEmpty()) {
                append(appText(Res.string.export_problem_skipped, outcome.skipped.joinToString()))
                append(' ')
            }
            if (outcome.warnings.isNotEmpty()) append(outcome.warnings.joinToString(" "))
        }.trim()
    }
}
