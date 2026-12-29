package com.example.noteapp.ui.note.find

import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Replaced
import com.example.noteapp.core.doc.TextPlace
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.replaceText
import com.example.noteapp.core.doc.richParagraph
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.recognition.RecognisedBlock
import com.example.noteapp.core.search.FindInNote
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.pdf.PdfTextLine
import com.example.noteapp.ui.note.pdf.PdfTextSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class NoteFinderTest {

    private class FakeNote(val f: CanvasInputFixture) : NoteFinder.Note {
        var read: NoteRecognition? = null
        var pdfs: Map<ObjectId, List<Pair<PdfPageRef, RectPt>>> = emptyMap()
        val lines = HashMap<PdfPageRef, List<PdfTextLine>>()
        val asked = ArrayList<PdfPageRef>()
        var pictures: Map<ObjectId, List<Pair<String, RectPt>>> = emptyMap()
        var opened = 0
        var closed = 0

        override fun pages(): List<PlacedPage> = f.layout.pages
        override fun framesOn(page: ObjectId) = f.textController!!.also { it.sync(f.layout) }.frames.editableFramesOn(page)
        override fun paragraphsOf(container: ObjectId) = f.note.state.paragraphIdsOf(container)
        override suspend fun replace(places: List<TextPlace>, find: FindInNote, with: String) = f.note.document.replaceText(places, find, with)
        override fun picturesOn(page: ObjectId) = pictures[page].orEmpty()
        override fun hasInk() = f.totalStrokes > 0
        override fun typedOn(page: PlacedPage) = "typed on ${page.index}\n"
        override suspend fun recognition() = read
        override fun boundsOf(page: ObjectId, strokes: List<ObjectId>) =
            f.cache.strokesInDrawOrder(page).filter { it.id in strokes }.map { it.bounds }.reduceOrNull { a, b -> a.union(b) }
        override fun pdfsOn(page: PlacedPage) = pdfs[page.id].orEmpty()
        override fun openPdfs() = object : PdfTextSource {
            init { opened++ }
            override fun linesOf(ref: PdfPageRef): List<PdfTextLine> { asked += ref; return lines[ref].orEmpty() }
            override fun close() { closed++ }
        }
    }

    private val f = CanvasInputFixture(pageCount = 3, withText = true)
    private val note = FakeNote(f)
    private fun TestScope.finder() = NoteFinder(this, note, StandardTestDispatcher(testScheduler))

    private fun type(page: Int, text: String, at: RectPt = RectPt(40f, 40f, 500f, 200f)) =
        f.note.document.addTextBox(f.pageIds[page], at, initial = RichParagraph.of(text))

    private fun TestScope.search(finder: NoteFinder, query: String): FindState {
        finder.setQuery(query)
        advanceUntilIdle()
        return finder.state.value
    }

    private fun pdfLine(text: String) = PdfTextLine(
        text, FloatArray(text.length) { it / 100f }, FloatArray(text.length) { (it + 1) / 100f }, top = 0.5f, bottom = 0.52f,
    )

    @Test
    fun typedTextIsFoundInTheOrderOfThePagesAndDownEachOne() = runTest {
        type(1, "law two", RectPt(40f, 300f, 500f, 400f))
        type(1, "Law one, law again")
        type(0, "The first LAW")
        val finder = finder()
        finder.open(fromPage = 0)
        val found = search(finder, "law")
        assertEquals(listOf(0, 1, 1, 1), found.places.map { f.pageIds.indexOf(it.page) })
        assertEquals(0, found.current)
        val (first, again, below) = found.places.drop(1).map { it.bounds }
        assertTrue(first.top == again.top && first.right < again.left && below.top > again.bottom, "$first $again $below")
        assertTrue(first.left >= 40f && first.width in 10f..40f, "$first")

        finder.previous()
        assertEquals(3, finder.state.value.current)
        finder.next()
        assertEquals(0, finder.state.value.current)
        assertEquals(found.moves + 2, finder.state.value.moves)
        assertTrue(search(finder, "nowhere").places.isEmpty())
        assertEquals(-1, finder.state.value.current)
    }

    @Test
    fun everythingOnAPageIsReadOutPrintedThenTypedThenWritten() = runTest {
        val (one, two) = f.layout.pages
        val ref = PdfPageRef("a".repeat(64) + ".pdf", 0)
        note.pdfs = mapOf(one.id to listOf(ref to RectPt(0f, 0f, 100f, 100f)))
        note.lines[ref] = listOf(pdfLine("printed"), pdfLine("below"))
        fun line(text: String, top: Float) = RecognisedBlock(listOf("s$top"), RectPt(0f, top, 50f, top + 20f), text, language = "en", stamp = "s")
        note.read = NoteRecognition(pages = mapOf(one.id.value to listOf(line("second", 200f), line("first", 100f)), "other" to listOf(line("elsewhere", 0f))))
        val finder = finder()
        assertEquals("printed\nbelow\ntyped on 0\nfirst\nsecond", finder.wordsOn(one))
        assertEquals("printed\nbelow\ntyped on 0\nfirst\nsecond", finder.wordsOn(one))
        assertEquals(listOf(ref), note.asked, "the PDF was read again")
        assertEquals(note.opened, note.closed)
        assertEquals("typed on 1", finder.wordsOn(two))
    }

    @Test
    fun itStartsAtThePageBeingLookedAtAndGoesBackToEarlierOnesWhenThereIsNothingAfter() = runTest {
        type(0, "force")
        type(2, "force")
        type(0, "mass")
        val finder = finder()
        finder.open(fromPage = 1)
        assertEquals(1, search(finder, "force").current)
        assertEquals(0, search(finder, "mass").current)
    }

    @Test
    fun anEquationIsMarkedWholeAndOnce() = runTest {
        val page = f.pageIds[0]
        val strokes = listOf(100f, 200f).map { x -> f.committer.commitStroke(page, StrokePoints(floatArrayOf(x, x + 50f), floatArrayOf(400f, 420f)), BrushSpec.DEFAULT_BALLPOINT)!!.value }
        fun block(text: String, strokes: List<String>) = RecognisedBlock(strokes, RectPt(0f, 0f, 50f, 20f), text, language = "en", stamp = "s")
        note.read = NoteRecognition(pages = mapOf(page.value to listOf(block("X = 42", strokes))), maths = mapOf(page.value to listOf(block("x = 4^2", strokes), block("", listOf("none")))))
        val finder = finder()
        finder.open(0)
        for (query in listOf("x=4²", "x = 4")) {
            val at = search(finder, query).places.single().bounds
            assertTrue(at.left in 95f..100f && at.right in 250f..255f, "$query $at")
        }
        // What only the words say is still found.
        assertEquals(1, search(finder, "42").places.size)
        assertTrue(search(finder, "x=5").places.isEmpty())
    }

    @Test
    fun handwritingIsMarkedWhereItIsNowAndNotOnceItIsErased() = runTest {
        val page = f.pageIds[0]
        val stroke = f.committer.commitStroke(page, StrokePoints(floatArrayOf(100f, 300f), floatArrayOf(400f, 420f)), BrushSpec.DEFAULT_BALLPOINT)!!
        note.read = null
        val finder = finder()
        finder.open(0)
        assertTrue(search(finder, "energy").unread, "nobody is told that the handwriting was not read")

        // Read when it was somewhere else on the page.
        val block = RecognisedBlock(listOf(stroke.value), RectPt(0f, 0f, 50f, 20f), "energy", language = "en", stamp = "s")
        note.read = NoteRecognition(pages = mapOf(page.value to listOf(block)))
        finder.refresh()
        advanceUntilIdle()
        val found = finder.state.value
        assertFalse(found.unread)
        val at = found.places.single().bounds
        assertTrue(at.left in 95f..100f && at.right in 300f..305f && at.top in 395f..400f, "$at")

        f.committer.eraseWholeStrokes(page, listOf(stroke))
        finder.refresh()
        advanceUntilIdle()
        assertTrue(finder.state.value.places.isEmpty())
    }

    @Test
    fun aPdfsWordsAreFoundOnItsPageAndWhereItWasPlaced() = runTest {
        val whole = PdfPageRef("book.pdf", 4)
        val placed = PdfPageRef("other.pdf", 0)
        note.pdfs = mapOf(
            f.pageIds[1] to listOf(whole to RectPt(0f, 0f, 600f, 800f)),
            f.pageIds[2] to listOf(placed to RectPt(100f, 50f, 300f, 250f)),
        )
        note.lines[whole] = listOf(pdfLine("the law of gravity"))
        note.lines[placed] = listOf(pdfLine("law"))
        val finder = finder()
        finder.open(0)
        val found = search(finder, "law")
        assertEquals(listOf(RectPt(24f, 400f, 42f, 416f), RectPt(100f, 150f, 106f, 154f)), found.places.map { it.bounds })
        assertFalse(found.searching)
        assertEquals(1 to 1, note.opened to note.closed)

        // What was read is kept: another word needs no file.
        assertEquals(1, search(finder, "gravity").places.size)
        assertEquals(listOf(whole, placed), note.asked)
        assertEquals(1, note.opened)
        finder.close()
        advanceUntilIdle()
        finder.open(0)
        search(finder, "law")
        assertEquals(2, note.opened)
    }

    @Test
    fun aChangeOfTheNoteKeepsThePlaceAndDoesNotMoveTheView() = runTest {
        type(1, "law")
        val last = type(2, "law")
        val finder = finder()
        finder.open(0)
        search(finder, "law")
        finder.next()
        val before = finder.state.value
        type(0, "law")
        finder.refresh()
        advanceUntilIdle()
        val after = finder.state.value
        assertEquals(3, after.places.size)
        assertEquals(before.currentPlace, after.currentPlace)
        assertEquals(before.moves, after.moves)

        // What it stood on is written over: another is chosen, and whoever is typing is left where they are.
        f.note.document.setParagraph(f.note.state.paragraphIdsOf(last).single(), RichParagraph.of("mower"))
        finder.refresh()
        advanceUntilIdle()
        assertEquals(1, finder.state.value.current)
        assertEquals(before.moves, finder.state.value.moves)
    }

    @Test
    fun aChangeWhileTheFirstPlaceIsStillBeingLookedForDoesNotLoseTheMove() = runTest {
        type(1, "law")
        val finder = finder()
        finder.open(0)
        finder.setQuery("law")
        finder.refresh()
        advanceUntilIdle()
        assertEquals(1, finder.state.value.moves)
    }

    private fun textsOf(box: ObjectId) = f.note.state.paragraphIdsOf(box).map { f.note.state.richParagraph(it).text }

    @Test
    fun replacingGoesOnToTheNextPlaceAlsoWhenTheNewWordHasTheOldOneInIt() = runTest {
        val box = type(0, "law and law")
        val other = type(1, "law")
        val finder = finder()
        finder.open(0)
        val moves = search(finder, "law").moves
        finder.replaceCurrent("laws of law")
        // A second press before the page was looked through again does nothing: it would hit what was just written.
        finder.replaceCurrent("laws of law")
        advanceUntilIdle()
        assertEquals(listOf("laws of law and law"), textsOf(box))
        var now = finder.state.value
        assertEquals(4, now.places.size)
        assertEquals(2, now.current)
        assertEquals(moves + 1, now.moves)

        finder.replaceCurrent("rule")
        advanceUntilIdle()
        assertEquals(listOf("laws of law and rule"), textsOf(box))
        finder.replaceCurrent("rule")
        advanceUntilIdle()
        assertEquals(listOf("rule"), textsOf(other))
        // After the last comes the first again.
        now = finder.state.value
        assertEquals(2 to 0, now.places.size to now.current)
    }

    @Test
    fun allAreReplacedInOneStepAndHandwritingIsLeftAlone() = runTest {
        val box = type(0, "law and Law")
        val page = f.pageIds[2]
        val stroke = f.committer.commitStroke(page, StrokePoints(floatArrayOf(100f, 300f), floatArrayOf(400f, 420f)), BrushSpec.DEFAULT_BALLPOINT)!!
        note.read = NoteRecognition(pages = mapOf(page.value to listOf(RecognisedBlock(listOf(stroke.value), RectPt(0f, 0f, 50f, 20f), "law", language = "en", stamp = "s"))))
        val finder = finder()
        finder.open(0)
        assertEquals(3, search(finder, "law").places.size)
        var said: Replaced? = null
        finder.replaceAll("rule") { said = it }
        advanceUntilIdle()
        assertEquals(Replaced(2, 0), said)
        assertEquals(listOf("rule and rule"), textsOf(box))
        val left = finder.state.value
        assertEquals(1, left.places.size)
        assertFalse(left.canReplace || left.canReplaceAll, "handwriting is offered for replacing")
        f.note.document.undo()
        assertEquals(listOf("law and Law"), textsOf(box))
    }

    /** What stands on the second page is counted from the start of the text, not of the page. */
    @Test
    fun textThatRunsOnOverThePagesIsReplacedWhereItIs() = runTest {
        val head = f.note.document.addTextBlock(f.pageIds[0])
        f.note.document.addTextBlock(f.pageIds[1], continuesFrom = head)
        val long = "word ".repeat(900) + "law"
        f.note.document.setParagraph(f.note.state.paragraphIdsOf(head).single(), RichParagraph.of(long))
        f.note.document.addParagraph(head, RichParagraph.of("the law"))
        val finder = finder()
        finder.open(0)
        val found = search(finder, "law")
        assertEquals(listOf(f.pageIds[1], f.pageIds[1]), found.places.map { it.page }, "the text does not reach the second page")
        finder.replaceCurrent("rule")
        advanceUntilIdle()
        assertEquals(listOf("word ".repeat(900) + "rule", "the law"), textsOf(head))
        finder.replaceCurrent("rule")
        advanceUntilIdle()
        assertEquals("the rule", textsOf(head).last())
    }

    @Test
    fun beingExactCountsOnlyWhileItCanBeSeen() = runTest {
        type(0, "čas cas Cas")
        val finder = finder()
        finder.open(0)
        assertEquals(3, search(finder, "cas").places.size)
        finder.setReplacing(true)
        finder.setExact(true)
        advanceUntilIdle()
        assertEquals(1, finder.state.value.places.size)
        finder.setReplacing(false)
        advanceUntilIdle()
        assertEquals(3, finder.state.value.places.size)
    }

    @Test
    fun aClosedSearchIsEmptyAndStaysSo() = runTest {
        type(1, "law")
        val finder = finder()
        finder.open(0)
        search(finder, "law")
        finder.setQuery("la")
        finder.close()
        finder.refresh()
        advanceUntilIdle()
        assertEquals(FindState(), finder.state.value)
    }

    @Test
    fun aPictureIsFoundByItsDescriptionAndReadOut() = runTest {
        val one = f.layout.pages.first()
        val at = RectPt(10f, 20f, 110f, 220f)
        note.pictures = mapOf(one.id to listOf("A pendulum on a string" to at, "a cat" to RectPt(0f, 0f, 1f, 1f)))
        val finder = finder()
        finder.open(fromPage = 0)
        val place = search(finder, "PENDULUM").places.single()
        assertEquals(one.id to listOf(at), place.page to place.areas)
        // It is nothing that could be replaced.
        finder.setReplacing(true)
        advanceUntilIdle()
        assertFalse(finder.state.value.canReplaceAll)
        assertEquals("typed on 0\nPicture: A pendulum on a string\nPicture: a cat", finder.wordsOn(one))
    }
}
