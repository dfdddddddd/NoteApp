package com.example.noteapp.core.recognition

import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HandwritingIndexerTest {

    private class Fake(val reads: MutableMap<String, String> = mutableMapOf()) : HandwritingRecognizer {
        val calls = mutableListOf<List<String>>()
        var failFor: String? = null
        override suspend fun isReady(language: String) = true
        override suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult? {
            calls += group.strokeIds
            if (failFor != null && failFor in group.strokeIds) error("recogniser fault")
            val text = reads[group.strokeIds.first()] ?: return null
            return RecognitionResult(text, listOf(text, "alt-$text"))
        }
    }

    private fun stroke(id: String, x: Float, y: Float) =
        InkStroke(id, floatArrayOf(x, x + 10), floatArrayOf(y, y + 14), longArrayOf(0, 10))

    /** Pages from their strokes, stamped as the app stamps them: by everything about each stroke. */
    private suspend fun update(
        strokes: Map<String, List<InkStroke>>, previous: NoteRecognition?, recognizer: HandwritingRecognizer, language: String,
        whole: Boolean = true, beforeEach: suspend () -> Unit = {}, onProgress: suspend (NoteRecognition) -> Unit = {},
    ) = HandwritingIndexer.update(
        strokes.map { (id, inks) ->
            val stamp = HandwritingIndexer.pageStampOf(inks.map { "${it.id} ${it.x.toList()} ${it.y.toList()}" })
            HandwritingIndexer.PageInk(id, stamp) { loaded += id; HandwritingIndexer.PageInk.Ink(inks, whole) }
        },
        previous, recognizer, language, beforeEach, onProgress,
    )

    private val loaded = mutableListOf<String>()

    private fun page(vararg strokes: InkStroke) = strokes.toList()

    @Test
    fun aFirstReadingReadsEveryGroupAndKeepsTheStrokesBehindIt() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello", "c" to "world"))
        val outcome = update(
            mapOf("p1" to page(stroke("a", 100f, 100f), stroke("b", 112f, 100f), stroke("c", 100f, 400f))),
            null, fake, "en",
        )
        assertEquals(2, outcome.recognised)
        assertEquals(0, outcome.reused)
        val blocks = outcome.recognition.pages.getValue("p1")
        assertEquals(listOf("hello", "world"), blocks.map { it.text })
        assertEquals(listOf("a", "b"), blocks.first().strokeIds)
        assertEquals("en", blocks.first().language)
        assertEquals(listOf("alt-hello"), blocks.first().alternatives, "the reading itself is not its own alternative")
    }

    @Test
    fun unchangedWritingIsNotReadAgain() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val strokes = mapOf("p1" to page(stroke("a", 100f, 100f)))
        val first = update(strokes, null, fake, "en")
        fake.calls.clear()
        val second = update(strokes, first.recognition, fake, "en")
        assertTrue(fake.calls.isEmpty(), "reread: ${fake.calls}")
        assertEquals(1, second.reused)
        assertEquals("hello", second.recognition.text())
    }

    @Test
    fun onlyTheGroupThatChangedIsReadAgain() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello", "c" to "world", "d" to "world!"))
        val first = update(
            mapOf("p1" to page(stroke("a", 100f, 100f), stroke("c", 100f, 400f))), null, fake, "en",
        )
        fake.calls.clear()
        // A stroke added to the second group.
        val second = update(
            mapOf("p1" to page(stroke("a", 100f, 100f), stroke("c", 100f, 400f), stroke("d", 112f, 400f))),
            first.recognition, fake, "en",
        )
        assertEquals(listOf(listOf("c", "d")), fake.calls)
        assertEquals(1, second.reused)
    }

    @Test
    fun aMovedStrokeIsReadAgainEvenWithTheSameId() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val first = update(mapOf("p" to page(stroke("a", 100f, 100f))), null, fake, "en")
        fake.calls.clear()
        update(mapOf("p" to page(stroke("a", 300f, 100f))), first.recognition, fake, "en")
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun anotherLanguageReadsEverythingAgain() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val strokes = mapOf("p" to page(stroke("a", 100f, 100f)))
        val first = update(strokes, null, fake, "en")
        fake.calls.clear()
        val second = update(strokes, first.recognition, fake, "cs")
        assertEquals(1, fake.calls.size)
        assertEquals("cs", second.recognition.pages.getValue("p").single().language)
    }

    @Test
    fun strokesThatWereErasedLoseTheirReading() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello", "c" to "world"))
        val first = update(
            mapOf("p" to page(stroke("a", 100f, 100f), stroke("c", 100f, 400f))), null, fake, "en",
        )
        val second = update(mapOf("p" to page(stroke("a", 100f, 100f))), first.recognition, fake, "en")
        assertEquals("hello", second.recognition.text())
    }

    @Test
    fun aPageThatWasClearedDisappears() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val first = update(mapOf("p" to page(stroke("a", 100f, 100f))), null, fake, "en")
        val second = update(mapOf("p" to emptyList()), first.recognition, fake, "en")
        assertTrue(second.recognition.isEmpty)
        assertTrue(second.recognition.pages.isEmpty(), "an empty page is not kept as an empty entry")
    }

    @Test
    fun aStrokeCutShorterByTheEraserIsReadAgainEvenFromTheSameStartingPoint() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val whole = InkStroke("a", floatArrayOf(100f, 105f, 110f), floatArrayOf(100f, 105f, 114f), longArrayOf(0, 5, 10))
        val cut = InkStroke("a", floatArrayOf(100f, 105f), floatArrayOf(100f, 105f), longArrayOf(0, 5))
        val first = update(mapOf("p" to listOf(whole)), null, fake, "en")
        fake.calls.clear()
        update(mapOf("p" to listOf(cut)), first.recognition, fake, "en")
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun aScribbleTheRecogniserCannotReadIsCountedAndLeftOut() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val outcome = update(
            mapOf("p" to page(stroke("a", 100f, 100f), stroke("z", 100f, 500f))), null, fake, "en",
        )
        assertEquals(1, outcome.unreadable)
        assertEquals("hello", outcome.recognition.text())
    }

    @Test
    fun aRecogniserFaultOnOneGroupDoesNotLoseTheOthers() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello", "c" to "world"))
        fake.failFor = "a"
        val outcome = update(
            mapOf("p" to page(stroke("a", 100f, 100f), stroke("c", 100f, 400f))), null, fake, "en",
        )
        assertEquals("world", outcome.recognition.text())
        assertEquals(1, outcome.unreadable)
    }

    @Test
    fun aBlankReadingIsNotKept() = runTest {
        val fake = Fake(mutableMapOf("a" to "   "))
        val outcome = update(mapOf("p" to page(stroke("a", 100f, 100f))), null, fake, "en")
        assertTrue(outcome.recognition.isEmpty)
    }

    // ---- reading order -----------------------------------------------------------------------

    private fun block(text: String, left: Float, top: Float) = RecognisedBlock(
        listOf(text), com.example.noteapp.core.doc.RectPt(left, top, left + 50, top + 14), text, emptyList(), "en", text,
    )

    @Test
    fun textReadsTopToBottomAndLeftToRightWithinARow() {
        val r = NoteRecognition(pages = mapOf("p" to listOf(
            block("third", 100f, 300f), block("second", 300f, 100f), block("first", 100f, 105f),
        )))
        assertEquals("first\nsecond\nthird", r.text())
    }

    @Test
    fun pagesReadInOrderAndAnEmptyNoteIsEmptyText() {
        val r = NoteRecognition(pages = linkedMapOf("p1" to listOf(block("one", 0f, 0f)), "p2" to listOf(block("two", 0f, 0f))))
        assertEquals("one\ntwo", r.text())
        assertEquals("", NoteRecognition().text())
    }

    // ---- storage -----------------------------------------------------------------------------

    @Test
    fun aReadingSurvivesBeingStoredInTheNoteAndAMangledFileIsNoReading() {
        val fs = newFakeFileSystem()
        val store = NoteStore(fs, "/library".toPath(), FakeClock(), random = Random(1))
        val id = NoteId("note00000000000a")
        store.create(id, ActorId("actorAAAAAAA"), "T").close()
        assertEquals(null, store.readRecognition(id))
        val r = NoteRecognition(pages = mapOf("p" to listOf(block("hello", 10f, 20f))))
        store.writeRecognition(id, r)
        assertEquals(r, store.readRecognition(id))
        fs.write("/library/notes/${id.value}/index/recognised.json".toPath()) { writeUtf8("{ torn") }
        assertEquals(null, store.readRecognition(id))
    }

    // ---- not doing the work twice ------------------------------------------------------------

    @Test
    fun aPageThatDidNotChangeIsNotEvenLoaded() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello", "c" to "world", "d" to "again"))
        val first = update(mapOf("p1" to page(stroke("a", 100f, 100f)), "p2" to page(stroke("c", 100f, 100f))), null, fake, "en")
        loaded.clear()
        val second = update(
            mapOf("p1" to page(stroke("a", 100f, 100f)), "p2" to page(stroke("c", 100f, 100f), stroke("d", 100f, 400f))),
            first.recognition, fake, "en",
        )
        assertEquals(listOf("p2"), loaded)
        assertEquals("hello\nworld\nagain", second.recognition.text())
    }

    @Test
    fun aPageTheRecogniserFailedOnIsTriedAgainAndAScribbleIsNot() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val strokes = mapOf("p" to page(stroke("a", 100f, 100f)), "scribble" to page(stroke("z", 100f, 100f)))
        fake.failFor = "a"
        val first = update(strokes, null, fake, "en")
        assertEquals(1, first.failed)
        assertEquals(2, first.unreadable)
        fake.failFor = null
        loaded.clear()
        val second = update(strokes, first.recognition, fake, "en")
        assertEquals(listOf("p"), loaded)
        assertEquals("hello", second.recognition.text())
        assertEquals(0, second.failed)
    }

    @Test
    fun aPageWithInkMissingIsLookedAtAgain() = runTest {
        val fake = Fake(mutableMapOf("a" to "hello"))
        val strokes = mapOf("p" to page(stroke("a", 100f, 100f)))
        val first = update(strokes, null, fake, "en", whole = false)
        assertEquals("hello", first.recognition.text(), "what is there is read meanwhile")
        loaded.clear()
        update(strokes, first.recognition, fake, "en")
        assertEquals(listOf("p"), loaded)
    }

    @Test
    fun aLongReadingCutShortKeepsWhatItHadGotTo() = runTest {
        val fake = Fake(mutableMapOf("a" to "one", "b" to "two"))
        val strokes = mapOf("p1" to page(stroke("a", 100f, 100f)), "p2" to page(stroke("b", 100f, 100f)))
        val saved = mutableListOf<NoteRecognition>()
        update(strokes, null, fake, "en", onProgress = { saved += it })
        assertEquals(listOf("one", "one\ntwo"), saved.map { it.text() })
        fake.calls.clear()
        val resumed = update(strokes, saved.first(), fake, "en")
        assertEquals(listOf(listOf("b")), fake.calls)
        assertEquals("one\ntwo", resumed.recognition.text())
    }

    @Test
    fun progressKeepsTheOlderReadingOfPagesNotReachedYet() = runTest {
        val fake = Fake(mutableMapOf("a" to "one", "b" to "two", "c" to "three"))
        val first = update(mapOf("p1" to page(stroke("a", 100f, 100f)), "p2" to page(stroke("b", 100f, 100f))), null, fake, "en")
        val saved = mutableListOf<NoteRecognition>()
        update(
            mapOf("p1" to page(stroke("a", 100f, 100f), stroke("c", 100f, 400f)), "p2" to page(stroke("b", 100f, 100f))),
            first.recognition, fake, "en", onProgress = { saved += it },
        )
        assertEquals("one\nthree\ntwo", saved.single().text())
    }

    @Test
    fun theCallerIsAskedBeforeEveryLineThatHasToBeRead() = runTest {
        val fake = Fake(mutableMapOf("a" to "one", "b" to "two"))
        val strokes = mapOf("p" to page(stroke("a", 100f, 100f), stroke("b", 100f, 400f)))
        var asked = 0
        val first = update(strokes, null, fake, "en", beforeEach = { assertEquals(asked, fake.calls.size); asked++ })
        assertEquals(2, asked)
        update(strokes, first.recognition, fake, "en", beforeEach = { asked++ })
        assertEquals(2, asked)
    }

    // ---- searching ---------------------------------------------------------------------------

    private fun reading(vararg readings: String) = NoteRecognition(
        pages = mapOf("p" to listOf(block(readings.first(), 0f, 0f).copy(alternatives = readings.drop(1)))),
    )

    @Test
    fun linesOfSmallWritingStayInOrder() {
        // Ten points apart and the second starts further left: a fixed row height swapped them.
        val r = NoteRecognition(pages = mapOf("p" to listOf(
            block("first", 100f, 100f).copy(bounds = com.example.noteapp.core.doc.RectPt(100f, 100f, 150f, 107f)),
            block("second", 60f, 110f).copy(bounds = com.example.noteapp.core.doc.RectPt(60f, 110f, 150f, 117f)),
        )))
        assertEquals("first\nsecond", r.text())
    }

    @Test
    fun otherReadingsAreOfferedForSearchingOnly() {
        val r = reading("H i", "Hi", "Hj")
        assertEquals("H i", r.text())
        assertEquals("Hi\nHj", r.otherReadings())
        assertEquals("", reading("hello").otherReadings())
    }
}
