package com.example.noteapp.recognition

import android.view.MotionEvent
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.NoteMaths
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.recognition.HandwritingRecognizer
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.recognition.RecognitionResult
import com.example.noteapp.core.recognition.StrokeGroup
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real strokes, drawn with real pointer events, read through a fake recogniser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class HandwritingServiceTest {

    private class Fake(var ready: Boolean = true, var text: String = "hello") : HandwritingRecognizer {
        var groups = 0
        override suspend fun isReady(language: String) = ready
        override suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult? {
            groups++
            return RecognitionResult(text)
        }
    }

    private fun CanvasInputFixture.write() {
        controller.stylusSeen = true
        // Three short strokes close together: one word.
        for (i in 0 until 3) {
            val from = screenOf(100f + i * 14f, 100f)
            val to = screenOf(108f + i * 14f, 114f)
            straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
        }
    }

    private fun service(f: CanvasInputFixture, fake: Fake, automatic: Boolean = true, language: String = "en") =
        HandwritingService(f.store, fake, { automatic }, { language })

    @Test
    fun writingIsReadAndRemembered() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val fake = Fake()
        val result = service(f, fake).update(f.note, f.cache)
        assertEquals("hello", result.recognition!!.text())
        assertEquals(1, fake.groups, "three strokes of one word are one group")
        assertEquals("hello", f.store.readRecognition(f.note.noteId)!!.text())
    }

    @Test
    fun unchangedWritingIsNotReadAgain() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val fake = Fake()
        val s = service(f, fake)
        s.update(f.note, f.cache)
        s.update(f.note, f.cache)
        assertEquals(1, fake.groups)
    }

    @Test
    fun whenOnlyAskedNothingIsReadAndEarlierReadingsStayAvailable() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        service(f, Fake(text = "earlier")).update(f.note, f.cache)
        // New writing since: with recognition off it must not be read.
        val from = f.screenOf(100f, 400f)
        val to = f.screenOf(120f, 420f)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
        val off = Fake()
        val kept = service(f, off, automatic = false).update(f.note, f.cache)
        assertEquals(0, off.groups)
        assertEquals("earlier", kept.recognition!!.text())
    }

    @Test
    fun aMissingModelReadsNothingAndIsNotAnError() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val fake = Fake(ready = false)
        assertNull(service(f, fake).update(f.note, f.cache).recognition)
        assertEquals(0, fake.groups)
    }

    @Test
    fun aNoteWithNoWritingHasNothingToRead() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        val fake = Fake()
        val result = service(f, fake).update(f.note, f.cache)
        assertEquals(0, fake.groups)
        assertTrue(result.recognition == null || result.recognition!!.isEmpty)
    }

    @Test
    fun whatMayBeAnEquationIsReadAsOneAndAgainOnceItIsPutRight() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val asked = mutableListOf<Int>()
        var said = "x+2=5"
        fun service(text: String) = HandwritingService(f.store, Fake(text = text), { true }, { "en" }) { ink, corrections -> asked += corrections.size; assertEquals(3, ink.size); MathReading(said) }
        // Words are not.
        service("hello").update(f.note, f.cache)
        assertEquals(emptyList(), asked)
        f.store.writeRecognition(f.note.noteId, NoteRecognition())
        val maths = service("x+2=5")
        val read = maths.update(f.note, f.cache)
        assertEquals("x + 2 = 5", read.recognition!!.equations())
        assertEquals(maths.methodNow(), read.method)
        assertEquals("x + 2 = 5", f.store.readRecognition(f.note.noteId)!!.equations())
        maths.update(f.note, f.cache)
        assertEquals(listOf(0), asked, "unchanged and read again")
        val ids = f.cache.strokesInDrawOrder(f.pageIds[0]).map { it.id.value }
        f.store.writeMaths(f.note.noteId, NoteMaths().with(SignCorrection(ids.take(1), "y")))
        said = "y+2=5"
        assertEquals("y + 2 = 5", maths.update(f.note, f.cache).recognition!!.equations())
        assertEquals(listOf(0, 1), asked)
        // Where maths is not read, notes are not thought out of date for it.
        assertTrue(service("a").methodNow() != service(f, Fake()).methodNow())
    }

    @Test
    fun changingTheLanguageReadsAgain() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val fake = Fake()
        service(f, fake, language = "en").update(f.note, f.cache)
        service(f, fake, language = "cs").update(f.note, f.cache)
        assertEquals(2, fake.groups)
    }

    @Test
    fun askingReadsEvenWhenNothingIsReadUnasked() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val fake = Fake()
        val read = service(f, fake, automatic = false).update(f.note, f.cache, asked = true)
        assertEquals("hello", read.recognition!!.text())
    }

    @Test
    fun inkThatIsNotInMemoryIsLoadedAndReadTheSame() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val fake = Fake()
        val s = service(f, fake)
        val fromFiles = s.update(f.note).recognition!!
        assertEquals("hello", fromFiles.text())
        assertEquals(fromFiles, s.update(f.note, f.cache).recognition)
        assertEquals(1, fake.groups, "the same ink from memory is not read again")
    }

    @Test
    fun aReadingSaysHowItWasDoneOnlyWhenItIsUpToDate() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val fake = Fake()
        val s = service(f, fake)
        assertEquals(s.methodNow(), s.update(f.note).method)
        assertTrue(s.methodNow().startsWith("en/"))
        fake.ready = false
        assertEquals("", s.methodNow())
        assertEquals("", s.update(f.note).method)
        assertEquals("", service(f, Fake(), automatic = false).methodNow())
    }

    @Test
    fun aRecogniserThatFailsIsReportedNotTakenForScribbles() = runBlocking {
        val f = CanvasInputFixture(pageCount = 1)
        f.write()
        val broken = object : HandwritingRecognizer {
            override suspend fun isReady(language: String) = true
            override suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult? = error("Missing required properties")
        }
        val read = HandwritingService(f.store, broken, { true }, { "en" }).update(f.note)
        assertEquals(1, read.failed)
        assertEquals("", read.method, "so that it is tried again")
    }
}
