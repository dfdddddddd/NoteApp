package com.example.noteapp.watch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.GraphSpec
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addGraph
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.deletePage
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setGraph
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.ui.library.LibraryFixture
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What is sent to the watch, and when. The line to it is a stand-in that keeps what it is given, as the real one does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchSenderTest {
    private class FakeLine : WatchLine {
        var isPaired = true
        val notes = LinkedHashMap<String, WatchNote>()
        val pages = LinkedHashMap<WatchPlace.Page, Pair<String, ByteArray>>()

        /** What went over it since it was last looked at. */
        val sent = mutableListOf<String>()
        var beforePage: () -> Unit = {}

        override suspend fun hasWatch() = isPaired
        override suspend fun there() = WatchLine.There(notes.toMap(), pages.mapValues { it.value.first })
        override suspend fun put(note: WatchNote) { notes[note.id] = note; sent += "note ${note.title}" }
        override suspend fun put(note: String, page: WatchPage, picture: ByteArray) {
            beforePage()
            val place = WatchPlace.Page(note, page.id)
            assertEquals(place, WatchPlace.parse(place.path), "the watch can make a file of its name")
            pages[place] = page.mark to picture
            sent += "page"
        }
        override suspend fun remove(place: WatchPlace) {
            when (place) {
                is WatchPlace.Note -> { notes.remove(place.note); pages.keys.removeAll { it.note == place.note } }
                is WatchPlace.Page -> pages.remove(place)
            }
            sent += "remove"
        }
        fun news() = sent.toList().also { sent.clear() }
    }

    private val library = LibraryFixture()
    private val line = FakeLine()
    private val locks: NoteLocks = library.koin.get()
    private val sender = WatchSender(library.repository, line, WatchDrawing(library.koin.get(), library.koin.get()), locks::isLocked)

    @After fun tearDown() = library.close()

    private fun run() = runBlocking { sender.run() }

    private fun NoteStore.OpenNote.scribble(page: Int = 0, x: Float = 100f, y: Float = 100f) {
        val points = StrokePoints(FloatArray(30) { x + 4 * it }, FloatArray(30) { y + 4 * it })
        document.addStroke(state.pages()[page], writeStrokeData(points), BrushSpec(), points.bounds())
    }

    private fun chosen(n: Int, title: String, pages: Int = 1): NoteId = library.note(n, title) { note ->
        repeat(pages - 1) { note.document.addPage() }
        note.scribble()
    }.also { library.repository.setOnWatch(it, true) }

    private fun edit(id: NoteId, change: NoteStore.OpenNote.() -> Unit) = runBlocking {
        Thread.sleep(2) // so that the time of the last change is another
        library.koin.get<NoteSessions>().withNote(id) { it.change() }
        library.repository.registerNote(library.store.readManifest(id))
    }

    private fun lock(id: NoteId) = runBlocking {
        val locking: NoteLocking = library.koin.get()
        if (!locking.hasPassword) locking.keep(locking.preparePassword("password", RecoveryWords.Language.ENGLISH))
        locking.lock(id)
    }

    private fun picture(id: NoteId, page: Int = 0): Bitmap {
        val about = line.notes.getValue(id.value).pages[page]
        val bytes = line.pages.getValue(WatchPlace.Page(id.value, about.id)).second
        return assertNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)).also {
            assertEquals(about.widthPx to about.heightPx, it.width to it.height)
        }
    }

    private fun Bitmap.isDarkNear(x: Int, y: Int) = (-6..6).any { dx -> (-6..6).any { dy -> Color.red(getPixel(x + dx, y + dy)) < 120 } }

    @Test
    fun onlyWhatWasChosenIsSentEveryPageOfIt() {
        library.note(1, "Not this")
        val id = chosen(2, "Kinematics", pages = 3)
        assertTrue(run())
        assertEquals(setOf(id.value), line.notes.keys)
        val note = line.notes.getValue(id.value)
        assertEquals("Kinematics", note.title)
        assertEquals(library.repository.note(id)!!.modifiedAtMillis, note.modifiedAtMillis)
        assertTrue(note.isWhole)
        assertEquals(3, note.pages.size)
        assertEquals(note.pages.associate { WatchPlace.Page(id.value, it.id) to it.mark }, line.pages.mapValues { it.value.first })
        // The stroke is where it is on the page.
        val scale = note.pages[0].pxPerPoint
        assertTrue(picture(id).isDarkNear((140 * scale).toInt(), (140 * scale).toInt()))
        assertFalse(picture(id, page = 1).isDarkNear((140 * scale).toInt(), (140 * scale).toInt()))
    }

    @Test
    fun aGraphIsInThePictureAndAMovedSliderSendsItAgain() {
        val id = chosen(1, "Parabola")
        run(); line.news()
        fun darkInGraph() = picture(id).let { map -> (260 until 340).sumOf { x -> (260 until 340).count { y ->
            val at = map.getPixel((x * 2.4f).toInt(), (y * 2.4f).toInt()); Color.red(at) + Color.green(at) + Color.blue(at) < 600 } } }
        assertEquals(0, darkInGraph())
        edit(id) { document.addGraph(state.pages()[0], GraphSpec("y = x^2"), Transform(200f, 200f, 200f, 200f)) }
        run()
        assertTrue("page" in line.news())
        assertTrue(darkInGraph() > 20, "${darkInGraph()}")
        edit(id) { document.setGraph(state.children(state.pages()[0]).last { state.typeOf(it) == com.example.noteapp.core.doc.ObjectTypes.GRAPH }, GraphSpec("y = 2x^2")) }
        run()
        assertTrue("page" in line.news())
    }

    @Test
    fun nothingIsSentTwice() {
        chosen(1, "Kinematics", pages = 2)
        run(); line.news()
        run()
        assertEquals(emptyList(), line.news())
    }

    @Test
    fun onlyThePageThatChangedIsSentAgain() {
        val id = chosen(1, "Kinematics", pages = 3)
        run(); line.news()
        val before = line.pages.mapValues { it.value.first }
        edit(id) { scribble(page = 1) }
        run()
        assertEquals(listOf("page", "note Kinematics"), line.news())
        assertEquals(1, line.pages.count { it.value.first != before[it.key] })
    }

    @Test
    fun aNewTitleSendsNoPicture() {
        val id = chosen(1, "Kinematics", pages = 2)
        run(); line.news()
        edit(id) { document.setTitle("Dynamics") }
        run()
        assertEquals(listOf("note Dynamics"), line.news())
    }

    @Test
    fun aDeletedPageGoes() {
        val id = chosen(1, "Kinematics", pages = 3)
        run(); line.news()
        edit(id) { document.deletePage(state.pages()[1]) }
        run()
        assertEquals(listOf("note Kinematics", "remove"), line.news())
        assertEquals(line.notes.getValue(id.value).pages.map { it.id }.toSet(), line.pages.keys.map { it.page }.toSet())
    }

    /** The watch need not be near for that: it hears of it when it is. */
    @Test
    fun whatIsTakenOffOrThrownAwayOrLockedGoesFromTheWatch() {
        val (off, trashed, locked, stays) = listOf("Off", "Trashed", "Locked", "Stays").mapIndexed { n, title -> chosen(n + 1, title) }
        run()
        assertEquals(4, line.notes.size)
        library.repository.setOnWatch(off, false)
        library.repository.trashNote(trashed)
        lock(locked)
        line.isPaired = false
        run()
        assertEquals(setOf(stays.value), line.notes.keys)
        assertEquals(setOf(stays.value), line.pages.keys.map { it.note }.toSet())
    }

    /** Chosen on one device while it was being locked on another. */
    @Test
    fun aLockedNoteIsNeverSentWhateverWasChosen() {
        val id = chosen(1, "Diary")
        lock(id)
        library.repository.setOnWatch(id, true)
        assertTrue(locks.canOpen(id), "the password has been given, and still")
        run()
        assertEquals(emptyList(), line.news())
    }

    @Test
    fun aNoteLockedWhileItIsBeingSentLeavesNothingBehind() {
        val id = chosen(1, "Diary", pages = 3)
        var isLocked = false
        line.beforePage = { isLocked = true }
        runBlocking { WatchSender(library.repository, line, WatchDrawing(library.koin.get(), library.koin.get())) { isLocked }.run() }
        assertEquals(1, line.sent.count { it == "page" }, "it stops there")
        assertTrue(line.notes.isEmpty() && line.pages.isEmpty())
        assertTrue(library.repository.note(id)!!.onWatch)
    }

    @Test
    fun withoutAWatchNothingIsDrawnUntilOneAsks() {
        chosen(1, "Kinematics")
        line.isPaired = false
        assertTrue(run())
        assertEquals(emptyList(), line.news())
        runBlocking { sender.run(isAsked = true) }
        assertEquals(listOf("page", "note Kinematics"), line.news())
    }

    @Test
    fun aNoteThatCannotBeReadKeepsTheOthersFromNothing() {
        val bad = chosen(1, "Damaged")
        val good = chosen(2, "Good")
        library.store.noteDirectory(bad).toFile().listFiles()!!.filter { it.isFile }.forEach { it.writeText("nonsense") }
        assertFalse(run(), "it is to be tried again")
        assertEquals(setOf(good.value), line.notes.keys)
    }

    @Test
    fun anEndlessNoteShowsAllThatIsOnIt() {
        val id = NoteId("note000000000009")
        library.store.create(id, ActorId("actorAAAAAAA"), "Canvas", canvasMode = CanvasMode.INFINITE_CANVAS).use { note ->
            note.scribble(x = -3000f, y = -200f)
            note.scribble(x = 2500f, y = 4000f)
            library.repository.registerNote(note.manifest())
        }
        library.repository.setOnWatch(id, true)
        assertTrue(run())
        val picture = picture(id)
        val scale = line.notes.getValue(id.value).pages.single().pxPerPoint
        assertTrue(picture.width.toLong() * picture.height <= WatchDrawing.MOST_PIXELS)
        // Both, each a margin from its corner.
        val near = ((WatchDrawing.MARGIN_POINTS + 58) * scale).toInt()
        assertTrue(picture.isDarkNear(near, near), "the first")
        assertTrue(picture.isDarkNear(picture.width - near, picture.height - near), "the last")
    }

    @Test
    fun anEmptyEndlessNoteIsAnEmptySheet() {
        val id = NoteId("note000000000009")
        library.store.create(id, ActorId("actorAAAAAAA"), "Empty", canvasMode = CanvasMode.INFINITE_SCROLL).use { library.repository.registerNote(it.manifest()) }
        library.repository.setOnWatch(id, true)
        assertTrue(run())
        assertTrue(picture(id).width > 100)
    }

    /** Big files come from the cloud after the note does, and their coming changes nothing in the note. */
    @Test
    fun aPictureThatHasYetToArriveIsLookedForAgain() {
        val id = chosen(1, "Photo")
        var file = ""
        edit(id) {
            file = writeAsset(png(), "png")
            document.addImage(state.pages().first(), file, RectPt(300f, 300f, 500f, 500f))
        }
        val there = library.store.noteDirectory(id).toFile().walk().single { it.name == file }
        val bytes = there.readBytes()
        there.delete()
        run()
        assertFalse(line.notes.getValue(id.value).isWhole)
        line.news()
        run()
        assertEquals(emptyList(), line.news(), "still nothing new")
        there.writeBytes(bytes)
        run()
        assertEquals(listOf("page", "note Photo"), line.news())
        assertTrue(line.notes.getValue(id.value).isWhole)
        val scale = line.notes.getValue(id.value).pages.single().pxPerPoint
        val pixel = picture(id).getPixel((400 * scale).toInt(), (400 * scale).toInt())
        assertTrue(Color.blue(pixel) > 180 && Color.red(pixel) < 90, "the photograph is blue")
    }

    private fun png(): ByteArray = java.io.ByteArrayOutputStream().also { out ->
        Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }.compress(Bitmap.CompressFormat.PNG, 100, out)
    }.toByteArray()
}
