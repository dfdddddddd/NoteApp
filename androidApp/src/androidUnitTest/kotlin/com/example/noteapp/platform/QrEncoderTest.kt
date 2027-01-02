package com.example.noteapp.platform

import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrEncoderTest {
    private fun matrixOf(code: QrSquares, spoil: (Int, Int) -> Boolean = { _, _ -> false }) = BitMatrix(code.size).apply {
        for (y in 0 until code.size) for (x in 0 until code.size) if (code.dark(x, y) != spoil(x, y)) set(x, y)
    }

    @Test
    fun `another reader reads every length, and has nothing to correct`() {
        val sizes = mutableSetOf<Int>()
        for (length in 1..666) {
            val text = (0 until length).joinToString("") { "${"noteapp-live://192.168.1.20:8474/a1Z"[(it * 7 + length) % 36]}" }
            val code = assertNotNull("$length", qrSquaresOf(text)).let { qrSquaresOf(text)!! }
            sizes += code.size
            val read = Decoder().decode(matrixOf(code))
            assertEquals(text, read.text)
            assertEquals("M", read.ecLevel)
            assertEquals("length $length", 0, read.errorsCorrected)
        }
        assertEquals((1..20).map { it * 4 + 17 }.toSet(), sizes)
        assertNull(qrSquaresOf("a".repeat(667)))
    }

    @Test
    fun `it is still read with a stain on it, and with letters of other languages`() {
        val text = "Příliš žluťoučký kůň, 手書きノート, нотатки"
        val code = qrSquaresOf(text)!!
        assertEquals(text, Decoder().decode(matrixOf(code) { x, y -> x in 12..15 && y in 12..15 }).text)
    }
}
