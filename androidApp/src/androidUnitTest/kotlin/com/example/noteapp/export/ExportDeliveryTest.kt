package com.example.noteapp.export

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import okio.Sink
import okio.sink
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class ExportDeliveryTest {

    private fun staged(name: String, content: String = name): StagedExport {
        val file = File.createTempFile("delivery", ".bin").also { it.deleteOnExit(); it.writeText(content) }
        return StagedExport(name, "text/plain", file)
    }

    private class Folder(val refuse: Set<String> = emptySet(), val failWhileWriting: Set<String> = emptySet()) : FolderSink {
        val files = LinkedHashMap<String, ByteArrayOutputStream>()
        override fun create(displayName: String, mimeType: String): Sink? {
            if (displayName in refuse) return null
            if (displayName in failWhileWriting) {
                return object : OutputStream() {
                    override fun write(b: Int) = throw java.io.IOException("disk full")
                }.sink()
            }
            return ByteArrayOutputStream().also { files[displayName] = it }.sink()
        }
    }

    @Test
    fun everyFileIsWrittenWithItsOwnContent() {
        val folder = Folder()
        val result = ExportDelivery.toFolder(listOf(staged("a.pdf", "AAA"), staged("b.pdf", "BBB")), folder)
        assertTrue(result.allWritten)
        assertEquals(listOf("a.pdf", "b.pdf"), result.written)
        assertEquals("AAA", folder.files.getValue("a.pdf").toString())
        assertEquals("BBB", folder.files.getValue("b.pdf").toString())
    }

    @Test
    fun oneFileFailingDoesNotStopTheRestAndIsNamed() {
        val folder = Folder(failWhileWriting = setOf("b.pdf"))
        val result = ExportDelivery.toFolder(listOf(staged("a.pdf"), staged("b.pdf"), staged("c.pdf")), folder)
        assertEquals(listOf("a.pdf", "c.pdf"), result.written)
        assertEquals("b.pdf", result.failed.single().first)
        assertTrue("disk full" in result.failed.single().second)
        assertFalse(result.allWritten)
    }

    @Test
    fun aFolderThatWillNotMakeAFileIsAFailureNotACrash() {
        val result = ExportDelivery.toFolder(listOf(staged("a.pdf")), Folder(refuse = setOf("a.pdf")))
        assertEquals(1, result.failed.size)
        assertTrue(result.written.isEmpty())
    }

    @Test
    fun theSummaryNamesWhatHappened() {
        val one = ExportDelivery.summary(ExportDelivery.Result(listOf("a.pdf"), emptyList()), emptyList())
        assertEquals("Saved a.pdf", one)
        val many = ExportDelivery.summary(ExportDelivery.Result(listOf("a", "b", "c"), emptyList()), listOf("Careful."))
        assertEquals("Saved 3 files. Careful.", many)
        val partly = ExportDelivery.summary(
            ExportDelivery.Result(listOf("a"), listOf("b.pdf" to "disk full")), emptyList(),
        )
        assertEquals("Saved a. Could not save b.pdf: disk full", partly)
        val none = ExportDelivery.summary(ExportDelivery.Result(emptyList(), listOf("b.pdf" to "no")), emptyList())
        assertEquals("Could not save b.pdf: no", none)
    }
}
