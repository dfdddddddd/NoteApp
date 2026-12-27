@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import com.example.noteapp.audio.ApplePlayer
import com.example.noteapp.core.audio.OggOpus
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.core.platform.toData
import com.example.noteapp.export.ApplePdfPagesWriter
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.readRow
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.platform.File
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.deviceFiles
import com.example.noteapp.ui.note.pdf.openPdf
import com.example.noteapp.ui.note.pdf.pdfTextSource
import kotlin.io.encoding.Base64
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import okio.Buffer
import okio.Path.Companion.toPath
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSError
import platform.Foundation.NSTemporaryDirectory

/** What only Apple's libraries can answer, so it runs on a Mac only: the same questions as `PdfOnComputersTest`. */
class AppleSystemTest {
    private fun file(name: String, bytes: ByteArray): File {
        val path = NSTemporaryDirectory().toPath() / name
        deviceFiles.write(path) { write(bytes) }
        return path.asFile()
    }

    private fun Bitmap.at(x: Int, y: Int): Int = IntArray(widthPx).also { readRow(y, it) }[x]
    private fun isRed(colour: Int) = (colour shr 16 and 0xFF) > 200 && (colour shr 8 and 0xFF) < 80 && (colour and 0xFF) < 80

    @Test
    fun whatIsDrawnOnAPageIsSeenWhenItIsOpened() {
        val red = Paint().apply { color = Color.Red }
        val writer = ApplePdfPagesWriter()
        writer.page(200, 100) { it.drawRect(Rect(10f, 60f, 30f, 80f), red) }
        writer.page(100, 300) { it.drawRect(Rect(70f, 10f, 90f, 30f), red) }
        openPdf(file("made.pdf", writer.finish())).use { pdf ->
            assertEquals(2, pdf.pageCount)
            assertEquals(listOf(200f to 100f, 100f to 300f), (0..1).map(pdf::size))
            val first = assertNotNull(pdf.render(0, 400, 200))
            assertTrue(isRed(first.at(40, 140)), "the right colour in the right place: ${first.at(40, 140).toUInt().toString(16)}")
            assertEquals(-1, first.at(100, 140), "paper is white")
            assertTrue(isRed(assertNotNull(pdf.render(1, 100, 300)).at(80, 20)))
            assertNull(pdf.render(2, 10, 10))
        }
        assertFails { openPdf(file("not.pdf", "nothing".encodeToByteArray())) }
    }

    /** One page of 200 by 100 points with a word on it. */
    private fun book(turned: Int): ByteArray {
        val said = "BT /F1 12 Tf 20 70 Td (Hello physics) Tj ET"
        val parts = listOf(
            "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 100]/Rotate $turned/Contents 4 0 R/Resources<</Font<</F1 5 0 R>>>>>>",
            "<</Length ${said.length}>>stream\n$said\nendstream", "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>",
        )
        val out = StringBuilder("%PDF-1.4\n")
        val at = parts.mapIndexed { i, part -> out.length.also { out.append("${i + 1} 0 obj\n$part\nendobj\n") } }
        val table = out.length
        out.append("xref\n0 6\n0000000000 65535 f \n")
        at.forEach { out.append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
        return out.append("trailer<</Size 6/Root 1 0 R>>\nstartxref\n$table\n%%EOF").toString().encodeToByteArray()
    }

    @Test
    fun theWordsOfAPageAreFoundWhereTheyAre() {
        val book = file("book.pdf", book(0))
        pdfTextSource { book }.use { source ->
            val line = source.linesOf(PdfPageRef("a", 0)).single()
            assertEquals("Hello physics", line.text.trim())
            assertTrue(abs(line.left[0] - 0.1f) < 0.02f && line.right[4] < 0.3f)
            assertTrue(line.top in 0.1f..0.32f && line.bottom in 0.28f..0.4f, "${line.top} ${line.bottom}")
            assertEquals(emptyList(), source.linesOf(PdfPageRef("a", 5)))
        }
    }

    @Test
    fun aPageLyingOnItsSideIsStoodUp() {
        openPdf(file("turned.pdf", book(90))).use { assertEquals(100f to 200f, it.size(0)) }
        val turned = file("turned.pdf", book(90))
        pdfTextSource { turned }.use { source ->
            // Turned to the right: what was 30 points under the top is now as far from the right.
            val line = source.linesOf(PdfPageRef("a", 0)).first()
            assertTrue(line.left.min() in 0.6f..0.75f && line.top in 0.05f..0.15f, "${line.left.min()} ${line.top}")
        }
    }

    /** What the player itself says to [bytes]: whether it takes them, how long they are, and whether they can start. */
    private fun answer(name: String, bytes: ByteArray): String = memScoped {
        val wrong = alloc<ObjCObjectVar<NSError?>>()
        val player = runCatching { AVAudioPlayer(data = bytes.toData(), error = wrong.ptr) }.getOrNull()
        "$name: taken ${player != null}, ${wrong.value?.localizedDescription ?: "no error"}, ${player?.duration} s, ready ${player?.prepareToPlay()}"
    }

    /** 0.4 seconds of silence, as plain as sound can be: a Mac that does not play this one has no loudspeaker. */
    private fun silence(): ByteArray = Buffer().apply {
        val sound = ByteArray(2 * 19_200)
        writeUtf8("RIFF").writeIntLe(36 + sound.size).writeUtf8("WAVEfmt ").writeIntLe(16).writeShortLe(1).writeShortLe(1)
        writeIntLe(48_000).writeIntLe(96_000).writeShortLe(2).writeShortLe(16).writeUtf8("data").writeIntLe(sound.size).write(sound)
    }.readByteArray()

    @Test
    fun aRecordingFromAndroidCanBePlayed() {
        println(answer("silence", silence()))
        println(answer("CAF", OggOpus.toCaf(FROM_ANDROID)!!))
        println(answer("Ogg", FROM_ANDROID))
        val player = ApplePlayer()
        assertTrue(OggOpus.isOgg(FROM_ANDROID))
        assertTrue(player.load(file("sound.ogg", FROM_ANDROID)), "the iPad does not take it")
        assertTrue(player.durationMillis in 350..450, "${player.durationMillis} ms")
        player.release()
        assertTrue(!player.load(file("sound.ogg", ByteArray(100))))
    }
}

/** 0.4 seconds of a tone, as Opus in Ogg. */
private val FROM_ANDROID = Base64.decode(
        "T2dnUwACAAAAAAAAAAB/VHsyAAAAADj9PG4BE09wdXNIZWFkAQE4AYC7AAAAAABPZ2dTAAAAAAAAAAAAAH9UezIBAAAA84b+awE+T3B1c1RhZ3MNAAAATGF2" +
        "ZjYwLjE2LjEwMAEAAAAdAAAAZW5jb2Rlcj1MYXZjNjAuMzEuMTAyIGxpYm9wdXNPZ2dTAAQ4TAAAAAAAAH9UezICAAAAwNUwVhVFLTI8NjcuNS0sMCwrMCws" +
        "LSgsNkN4ggG3bH5A5gAACr6ap77/toXXCnHg3Wug48bFwzLGZB5uY1I6RQyKU49EGLCMZKvsmJZ5bFRTMFVOguQWyllJ2McJXVl4oz/3rJiFA1dPztF2E5Yx" +
        "wGEgAOWM5a9HAbfKTi8lKVEQj79FpKyH2RDta1h4m6MSVs4jdnLtXAyLUVgo4LdjKazwtCQwtFvpHFbkw9IY9q7KYI2OqMPA0QBqOgfkoniboxG0HL+omxde" +
        "I0+ev0bNlyQtz4nPYKN4fdbCAe2EIl4KzKinbMRpuBn4yOCFfy1rridY11ztmgBJH3ibo191nPxF0MVRtPqRoyi2rSnqyqMdzM3yiJi/rXWEaWx0nTzShUn9" +
        "nTD5MTIomvNJyxYGWniboxdL3bAPf/xCMoso1IHDO5/TeItybqKL0C5tlcUUDl1TV3DV9cZq8o7eGkNX8msyVI+Nf9d4m6NfdZz8SUoicbjY12Hv8I9RcM4m" +
        "xH9+S5EO7hI4TtnyL5njGG8V8EhCOnhUeJujElbOI3Z7WcCCjRFvSeGoZ6chr01iNF/oh5eFW42VzLxo5O5nkl+FJnUl9jlGgEqXAMV4m6MSVs4f6hEZ+qFb" +
        "dmc/Ug/ol5YN3eOJhtGanPEGNFmf/CabVokzB8mwqhZImysfdZz8RdDGAi7prbKyTpHtS5tWemzgKvvMrAeB9fdwgh8OZRVfXIDcQEibKtJTqkS4HA0hLH1L" +
        "zogU0Ngms9QszP/PZJr8ZhRC2k/fC06BFayoc/RuDwzygEibKx91nPxJMr0BeP0Wq2x1vsf3eKHkOtbYpaGGArXuSwlRhrBS7XpGTBxgSJsq0lOqSE6g4wI4" +
        "GhnXutE7Sq7reCbhrcvXE3PLxqAHDiEFrlCCEbDjuEibKtG0HL9SKIeUBXqyu14xSi4zj9/GPJ/QsJz1JH8H1b47ZmtMOsvkodN12FhHoEibKx91nPxF0LOS" +
        "uPb2mmWTe+6MIUQsK3v/JLffnUalm5anJtwr4jVlHyueSJsq0lFE/cEUWONH27abJpwcQxRqqeR/xwBQboUI/LfI8mn59hSPd/y//lpImysfdZz8Re9NfiPJ" +
        "8hABQ0qMYLhsuJPsZbeWthfImLp+mE259oFIBBppkEBImyrSU6pITnzYO0dP7GxPL6U7hN1NgYh2zDfhIkcMOYx1jI4Ap3dgSJsq0bQcv6ibJGEwIf720oiM" +
        "IT3xwyZebDK1/+p6F8sR5q7Eg6n96lpRF0ZImysfdZz8SQ7Gf+N25f+S6dZyYA8vWaUirg/YFpPkY6oFKpFHzATGXieyOxds3+Rq4n/bCcjYficbbyc9JPW0" +
        "CWiwC89LV5+4FCkR9KByvKxkiZ3p3grPAy0Uix1ujPmpZrM52o7AR3Q1nevTp4BGhrkTtZUkiRN7",
)
