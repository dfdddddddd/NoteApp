package com.example.noteapp.export

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.export.ExportFormat
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class BatchExporterTest {

    private fun note(n: Int, title: String = "Note $n") = BatchNote(NoteId("note${n.toString().padStart(12, '0')}"), title)

    private fun staged(name: String) = StagedExport(name, "application/pdf", File("/tmp/$name"))

    private fun batch(vararg behaviours: Pair<NoteId, () -> ExportOutcome>): Pair<BatchExporter, MutableList<ExportOptions>> {
        val table = behaviours.toMap()
        val seen = mutableListOf<ExportOptions>()
        return BatchExporter { id, options, _ ->
            seen += options
            table.getValue(id)()
        } to seen
    }

    private fun run(exporter: BatchExporter, notes: List<BatchNote>, progress: (Int, Int, String) -> Unit = { _, _, _ -> }) =
        runBlocking { exporter.run(notes, ExportOptions(ExportFormat.PDF), progress) }

    @Test
    fun everyNoteContributesItsFiles() {
        val (exporter, _) = batch(
            note(1).id to { ExportOutcome(listOf(staged("A.pdf"))) },
            note(2).id to { ExportOutcome(listOf(staged("B-1.png"), staged("B-2.png"))) },
        )
        val outcome = run(exporter, listOf(note(1), note(2)))
        assertEquals(listOf("A.pdf", "B-1.png", "B-2.png"), outcome.files.map { it.fileName })
    }

    @Test
    fun twoNotesWithTheSameTitleGetDistinctNames() {
        val (exporter, _) = batch(
            note(1).id to { ExportOutcome(listOf(staged("Lecture.pdf"))) },
            note(2).id to { ExportOutcome(listOf(staged("Lecture.pdf"))) },
        )
        val outcome = run(exporter, listOf(note(1), note(2)))
        assertEquals(listOf("Lecture.pdf", "Lecture (2).pdf"), outcome.files.map { it.fileName })
    }

    @Test
    fun eachNoteStagesInItsOwnFolderSoOneCannotReplaceAnother() {
        val (exporter, seen) = batch(
            note(1).id to { ExportOutcome(listOf(staged("x.pdf"))) },
            note(2).id to { ExportOutcome(listOf(staged("x.pdf"))) },
        )
        run(exporter, listOf(note(1), note(2)))
        assertEquals(2, seen.map { it.stagingGroup }.toSet().size)
        assertTrue(seen.all { it.stagingGroup.isNotEmpty() })
    }

    @Test
    fun oneNoteFailingDoesNotStopTheOthersAndIsNamed() {
        val (exporter, _) = batch(
            note(1).id to { ExportOutcome(listOf(staged("A.pdf"))) },
            note(2).id to { error("the file is damaged") },
            note(3).id to { ExportOutcome(listOf(staged("C.pdf"))) },
        )
        val outcome = run(exporter, listOf(note(1), note(2), note(3)))
        assertEquals(listOf("A.pdf", "C.pdf"), outcome.files.map { it.fileName })
        assertEquals(listOf("Note 2" to "the file is damaged"), outcome.failed)
        assertTrue("Note 2" in BatchExporter.problems(outcome))
        assertTrue("damaged" in BatchExporter.problems(outcome))
    }

    @Test
    fun aNoteWithNothingToExportIsSkippedAndSaidSo() {
        val (exporter, _) = batch(
            note(1).id to { ExportOutcome(emptyList(), nothingToExport = "nothing typed") },
            note(2).id to { ExportOutcome(listOf(staged("B.pdf"))) },
        )
        val outcome = run(exporter, listOf(note(1), note(2)))
        assertEquals(listOf("Note 1"), outcome.skipped)
        assertEquals(1, outcome.files.size)
        assertTrue("Nothing to export from Note 1" in BatchExporter.problems(outcome))
    }

    @Test
    fun warningsAreKeptAndSaySoWhichNoteTheyCameFrom() {
        val (exporter, _) = batch(note(1).id to { ExportOutcome(listOf(staged("A.pdf")), warnings = listOf("Drawn smaller.")) })
        val outcome = run(exporter, listOf(note(1)))
        assertEquals(listOf("Note 1: Drawn smaller."), outcome.warnings)
    }

    @Test
    fun cancellingStopsTheBatchInsteadOfBeingCountedAsAFailure() {
        val (exporter, _) = batch(
            note(1).id to { throw CancellationException("the person left") },
            note(2).id to { ExportOutcome(listOf(staged("B.pdf"))) },
        )
        assertFailsWith<CancellationException> { run(exporter, listOf(note(1), note(2))) }
    }

    @Test
    fun progressCountsNotesAndEndsAtTheTotal() {
        val (exporter, _) = batch(
            note(1).id to { ExportOutcome(listOf(staged("A.pdf"))) },
            note(2).id to { ExportOutcome(listOf(staged("B.pdf"))) },
        )
        val seen = mutableListOf<Triple<Int, Int, String>>()
        run(exporter, listOf(note(1), note(2))) { i, n, t -> seen += Triple(i, n, t) }
        assertEquals(listOf(Triple(0, 2, "Note 1"), Triple(1, 2, "Note 2"), Triple(2, 2, "")), seen)
    }

    @Test
    fun nothingSelectedIsAnEmptyBatch() {
        val (exporter, _) = batch()
        val outcome = run(exporter, emptyList())
        assertTrue(outcome.files.isEmpty() && outcome.failed.isEmpty())
        assertEquals("", BatchExporter.problems(outcome))
    }
}
