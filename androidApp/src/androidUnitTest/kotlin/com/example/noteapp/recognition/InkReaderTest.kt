package com.example.noteapp.recognition

import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.core.recognition.StrokeGrouper
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The iPad's reader gets what Android's gets, and what it answers arrives. The reader itself is in Swift, and tried on a Mac. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class InkReaderTest {
    private class Stand : InkReader {
        val here = mutableSetOf<String>()
        var network = true
        var readings = listOf("hi", "hl")
        var trouble: String? = null
        var asked: InkLine? = null

        override fun isThere(language: String) = language in here
        override fun fetch(language: String, done: (Boolean) -> Unit) { if (network) here += language; done(network) }
        override fun delete(language: String, done: () -> Unit) { here -= language; done() }
        override fun read(line: InkLine, language: String, done: (List<String>, String?) -> Unit) { asked = line; done(readings, trouble) }
    }

    private val stand = Stand()
    private val recognizer = InkReaderRecognizer(stand, Dispatchers.Unconfined)
    private val group = StrokeGrouper.group(
        listOf(
            InkStroke("h", floatArrayOf(100f, 100f), floatArrayOf(200f, 220f), longArrayOf(0, 40)),
            InkStroke("i", floatArrayOf(110f, 110f), floatArrayOf(208f, 220f), longArrayOf(0, 30)),
        ),
    ).single()

    @Test
    fun theSameStrokesAreHandedOverAsOnAndroid() {
        runBlocking { recognizer.recognise(group, "cs") }
        val line = checkNotNull(stand.asked)
        val android = MlKitRecognizer()
        val theirs = android.inkOf(group).strokes.map { s -> s.points.map { Triple(it.x, it.y, it.timestamp) } }
        val ours = (0 until line.strokes).map { s -> (0 until line.points(s)).map { Triple(line.x(s, it), line.y(s, it), line.millis(s, it)) } }
        assertEquals(theirs, ours)
        val area = checkNotNull(android.contextOf(group).writingArea)
        assertEquals(area.width to area.height, line.width to line.height)
    }

    @Test
    fun theLikeliestReadingComesFirstAndNoneIsNothing() = runBlocking {
        val read = checkNotNull(recognizer.recognise(group, "en"))
        assertEquals("hi" to listOf("hl"), read.text to read.alternatives)
        stand.readings = emptyList()
        assertNull(recognizer.recognise(group, "en"))
    }

    @Test
    fun whatGoesWrongIsAFaultAndNotAScribble() {
        stand.trouble = "no model"
        assertEquals("no model", assertFailsWith<IllegalStateException> { runBlocking { recognizer.recognise(group, "en") } }.message)
    }

    @Test
    fun aModelIsFetchedAndDeletedAndAFailedDownloadIsSaid() = runBlocking {
        val state = RecognitionModelState(recognizer, CoroutineScope(Dispatchers.Unconfined))
        assertFalse(recognizer.isReady("cs"))
        stand.network = false
        assertFalse(state.obtain("cs"))
        assertEquals(ModelStatus.FAILED, state.statuses.value["cs"])
        stand.network = true
        assertTrue(state.obtain("cs"))
        assertTrue(recognizer.isReady("cs"))
        assertEquals(ModelStatus.DOWNLOADED, state.statuses.value["cs"])
        state.delete("cs")
        assertFalse(recognizer.isReady("cs"))
        assertEquals(ModelStatus.NOT_DOWNLOADED, state.statuses.value["cs"])
    }
}
