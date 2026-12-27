package com.example.noteapp.core.math.reading

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.math.MathSample
import com.example.noteapp.core.math.MathSampleSet
import com.example.noteapp.core.math.SampleStroke
import com.example.noteapp.core.recognition.InkStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The files are made by `tools/maths-model/make_fixture.py`, with PyTorch and the code given to whoever trains. */
class SymbolModelTest {
    private fun bytes(name: String) = checkNotNull(javaClass.getResourceAsStream("/maths/$name")) { name }.use { it.readBytes() }
    private val file = bytes("tiny-symbols.safetensors")
    private val model = SymbolModel.read(file)
    private val headerEnd = 8 + (file[0].toInt() and 0xff) + ((file[1].toInt() and 0xff) shl 8)

    /** The same file with its header changed, and padded to the length it had. */
    private fun changed(from: String, to: String): ByteArray {
        val header = file.decodeToString(8, headerEnd)
        check(from in header) { from }
        val text = header.replaceFirst(from, to).trimEnd().encodeToByteArray()
        val length = text.size
        return ByteArray(8) { if (it < 4) (length shr (8 * it)).toByte() else 0 } + text + file.copyOfRange(headerEnd, file.size)
    }

    private fun refused(file: ByteArray, why: String) = assertTrue(why in assertFailsWith<IllegalArgumentException> { SymbolModel.read(file) }.message!!, why)

    @Test
    fun itComputesWhatTheTrainingComputed() {
        val check = SymbolCheck(bytes("tiny-symbols-check.json").decodeToString())
        assertEquals(44, check.drawings.size)
        val difference = check.difference(model)
        assertTrue(difference < 1e-4f, "$difference")
    }

    @Test
    fun theReportSaysWhetherANetworkCanBeUsedAndHowWellItReads() {
        val check = bytes("tiny-symbols-check.json").decodeToString()
        val ink = listOf(SampleStroke(listOf(0f, 40f), listOf(0f, 1f), listOf(0, 9)))
        val samples = NoteJson.encodeToString(MathSampleSet.serializer(), MathSampleSet(samples = listOf(MathSample("a01", "-", ink))))
        val report = mathReport(file, check, samples)
        assertTrue("${model.labels.size} labels. Made-up drawings only." in report, report)
        assertTrue("computes what the training computed" in report && "of its 44 drawings" in report, report)
        assertTrue(Regex("all +1 ").containsMatchIn(report), report)
        // The last weight is another one: the answers no longer agree.
        val other = file.copyOf().also { it[file.size - 1] = 0x42 }
        assertTrue("SOMETHING ELSE" in mathReport(other, check, null))
    }

    @Test
    fun theLikeliestComesFirstAndAllTogetherAreOne() {
        val guesses = model.classify(listOf(InkStroke("a", floatArrayOf(0f, 50f), floatArrayOf(0f, 1f), LongArray(2))))
        assertEquals("-", guesses.first().label)
        assertEquals(guesses.map { it.chance }.sortedDescending(), guesses.map { it.chance })
        assertEquals(1f, guesses.sumOf { it.chance.toDouble() }.toFloat(), 1e-4f)
        assertEquals("Made-up drawings only. For tests.", model.attribution)
    }

    @Test
    fun nothingWrittenIsNoCrash() {
        assertEquals(model.labels.size, model.classify(emptyList()).size)
        assertEquals(model.labels.size, model.classify(listOf(InkStroke("a", floatArrayOf(), floatArrayOf(), longArrayOf()))).size)
    }

    @Test
    fun aFileThatCannotBeUsedIsRefusedWithAReason() {
        refused(ByteArray(0), "not a safetensors")
        refused(ByteArray(100) { -1 }, "not a safetensors")
        refused(file.copyOf(file.size - 4), "dense2.bias has the wrong size")
        refused(file.copyOf().also { it[file.size - 1] = 0x7f; it[file.size - 2] = 0xc0.toByte() }, "dense2.bias has values that are not numbers")
        refused(changed("noteapp-maths-symbols", "something"), "something else")
        refused(changed("\"version\": \"1\"", "\"version\": \"2\""), "version 2")
        refused(changed("\"temperature\": \"1.3\"", "\"temperature\": \"0\""), "temperature")
        refused(changed("conv3.weight", "conv9.weight"), "conv3.weight is missing")
        refused(changed("[8, 6, 3, 3]", "[6, 8, 3, 3]"), "conv2 has the shape")
        refused(changed("\\\"junk\\\"", "\\\"rest\\\""), "labels")
        refused(changed("\\\"z\\\", ", ""), "outputs")
        refused(changed("F32", "F64"), "not F32")
    }
}
