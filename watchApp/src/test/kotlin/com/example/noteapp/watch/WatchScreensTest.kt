package com.example.noteapp.watch

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.geometry.Offset
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** On the screen of a Galaxy Watch Ultra: round, 480 pixels across. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w240dp-h240dp-small-notlong-round-watch-xhdpi")
class WatchScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val folder: File = java.nio.file.Files.createTempDirectory("shelf").toFile()
    private val shelf = WatchShelf(folder)
    private var left = 0

    @AfterTest fun tearDown() { folder.deleteRecursively() }

    private val notes = LinkedHashMap<String, WatchNote>()
    private val pictures = HashMap<WatchPlace.Page, ByteArray>()
    private val post = object : Post {
        override suspend fun items() = notes.values.map { Post.Item.Note(it) } + pictures.keys.map { Post.Item.Page(it, "1") }
        override suspend fun picture(item: Post.Item.Page): InputStream = pictures.getValue(item.place).inputStream()
    }

    /** Each page is of one colour with a black square in its middle, so that a test can tell which is shown and how large. */
    private fun send(id: String, title: String, modified: Long, vararg pages: Int, isSent: Boolean = true) {
        notes[id] = WatchNote(id, title, modified, pages.mapIndexed { at, _ -> WatchPage("p$at", "1", 1428, 2020, 2.4f) })
        if (isSent) pages.forEachIndexed { at, color -> pictures[WatchPlace.Page(id, "p$at")] = drawn(color) }
        runBlocking { shelf.takeIn(post) }
    }

    private fun drawn(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(1428, 2020, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).run { drawColor(color); drawRect(614f, 910f, 814f, 1110f, Paint().apply { this.color = Color.BLACK }) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun start(sharp: (File, PageView.Region) -> Bitmap? = { _, _ -> null }) {
        compose.setContent { WatchApp(shelf, onLeave = { left++ }, sharp = sharp) }
        compose.waitForIdle()
    }

    private fun page() = compose.onNodeWithTag(PAGE_TAG)
    /** Drawn by hand: under Robolectric nothing is drawn by itself. */
    private fun shown(): Bitmap {
        compose.waitForIdle()
        return compose.runOnUiThread {
            val view = compose.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
    }

    private fun awaitColor(x: Int, y: Int, color: Int) = compose.waitUntil(10_000) { near(shown().getPixel(x, y), color) }
    private fun near(a: Int, b: Int) = listOf(Color.red(a) - Color.red(b), Color.green(a) - Color.green(b), Color.blue(a) - Color.blue(b)).all { it in -12..12 }
    private fun widthOfSquare(): Int = shown().let { map -> (0 until map.width).count { near(map.getPixel(it, 240), Color.BLACK) && it in 100..380 } }

    /** On the paper, but not on the square. */
    private val paperX = 200
    private val paperY = 120

    private fun open(title: String) { compose.onNodeWithText(title).performClick(); compose.waitForIdle() }

    // ---- the list ----

    @Test
    fun theLastChangedNoteIsAtTheTop() {
        send("a", "Older", 1, Color.RED); send("b", "Newer", 2, Color.RED)
        start()
        compose.onNodeWithText("Newer").assertIsDisplayed()
        assertTrue(compose.onNodeWithText("Newer").getUnclippedBoundsInRoot().top < compose.onNodeWithText("Older").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun anEmptyListSaysHowToGetANoteOntoTheWatch() {
        start()
        compose.onNodeWithText("Show on watch", substring = true).assertIsDisplayed()
    }

    @Test
    fun aNoteWithoutATitleCanBeOpenedToo() {
        send("a", "", 1, Color.RED)
        start()
        open("Untitled note")
        awaitColor(paperX, paperY, Color.RED)
    }

    @Test
    fun aNoteThatArrivesWhileTheListIsOpenAppears() {
        start()
        send("a", "Just sent", 1, Color.RED)
        compose.waitForIdle()
        compose.onNodeWithText("Just sent").assertIsDisplayed()
    }

    // ---- a page ----

    @Test
    fun aPageOpensWhole() {
        send("a", "Maths", 1, Color.RED)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        // 277 pixels of 480 are the page, 39 of them the square.
        assertTrue(widthOfSquare() in 36..42, "${widthOfSquare()}")
        assertTrue(near(shown().getPixel(80, 240), Color.BLACK), "beside the page")
    }

    @Test
    fun aTapZoomsInThereAndADoubleTapShowsAllAgain() {
        send("a", "Maths", 1, Color.RED)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performTouchInput { click(Offset(240f, 240f)) }
        compose.waitForIdle()
        assertTrue(widthOfSquare() in 160..174, "${widthOfSquare()}")
        awaitColor(20, 240, Color.RED)
        page().performTouchInput { doubleClick(Offset(240f, 240f)) }
        compose.waitForIdle()
        assertTrue(widthOfSquare() in 36..42, "${widthOfSquare()}")
    }

    /** The detail, made green here to tell it from the rest, lies exactly over what it is the detail of. */
    @Test
    fun zoomedInThePartThatIsSeenIsShownInFullDetail() {
        send("a", "Maths", 1, Color.RED)
        start(sharp = { file, part ->
            val all = android.graphics.BitmapFactory.decodeFile(file.path).copy(Bitmap.Config.ARGB_8888, true)
            for (y in 0 until all.height) for (x in 0 until all.width) if (all.getPixel(x, y) == Color.RED) all.setPixel(x, y, Color.GREEN)
            Bitmap.createBitmap(all, part.left, part.top, part.right - part.left, part.bottom - part.top)
        })
        open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performTouchInput { click(Offset(240f, 240f)) }
        awaitColor(20, 240, Color.GREEN)
        assertTrue(widthOfSquare() in 160..174, "${widthOfSquare()}")
        page().performTouchInput { doubleClick(Offset(240f, 240f)) }
        awaitColor(paperX, paperY, Color.RED)
    }

    @Test
    fun aDragMovesThePageAndDoesNotLeaveTheNote() {
        send("a", "Maths", 1, Color.RED)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performTouchInput { click(Offset(240f, 240f)) }
        compose.waitForIdle()
        page().performTouchInput { swipe(Offset(60f, 240f), Offset(420f, 240f), 300) }
        compose.waitForIdle()
        page().assertIsDisplayed()
        // The square, which was in the middle, is now off to the right.
        assertTrue(near(shown().getPixel(240, 240), Color.RED))
    }

    @Test
    fun theBezelGoesFromPageToPage() {
        send("a", "Maths", 1, Color.RED, Color.GREEN, Color.BLUE)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performRotaryScrollInput { rotateToScrollVertically(136f) }
        awaitColor(paperX, paperY, Color.GREEN)
        compose.onNodeWithContentDescription("Page 2 of 3").assertIsDisplayed()
        page().performRotaryScrollInput { rotateToScrollVertically(136f) }
        awaitColor(paperX, paperY, Color.BLUE)
        // There is none after the last.
        page().performRotaryScrollInput { rotateToScrollVertically(136f) }
        awaitColor(paperX, paperY, Color.BLUE)
        page().performRotaryScrollInput { rotateToScrollVertically(-136f) }
        awaitColor(paperX, paperY, Color.GREEN)
    }

    /** The touch bezel of a Galaxy Watch can be switched off. */
    @Test
    fun aSwipeUpGoesToTheNextPageToo() {
        send("a", "Maths", 1, Color.RED, Color.GREEN)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performTouchInput { swipe(Offset(240f, 360f), Offset(240f, 120f), 200) }
        awaitColor(paperX, paperY, Color.GREEN)
        page().performTouchInput { swipe(Offset(240f, 120f), Offset(240f, 360f), 200) }
        awaitColor(paperX, paperY, Color.RED)
    }

    @Test
    fun zoomedInTheBezelMovesDownThePageAndStaysOnIt() {
        send("a", "Maths", 1, Color.RED, Color.GREEN)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performTouchInput { click(Offset(240f, 240f)) }
        compose.waitForIdle()
        repeat(2) { page().performRotaryScrollInput { rotateToScrollVertically(136f) }; compose.waitForIdle() }
        awaitColor(240, 240, Color.RED)
        compose.onNodeWithContentDescription("Page 1 of 2").assertIsDisplayed()
    }

    /** Somebody writes on an endless note while it is open on the watch. */
    @Test
    fun aPageThatGrowsWhileItIsOpenCanStillBeZoomed() {
        send("a", "Maths", 1, Color.RED)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        notes["a"] = notes.getValue("a").let { note -> note.copy(pages = note.pages.map { it.copy(heightPx = 2400) }) }
        runBlocking { shelf.takeIn(post) }
        compose.waitForIdle()
        val whole = widthOfSquare()
        page().performTouchInput { click(Offset(240f, 240f)) }
        compose.waitForIdle()
        assertTrue(widthOfSquare() > whole * 2, "${widthOfSquare()} after $whole")
    }

    @Test
    fun aPageThatIsStillOnItsWaySaysSo() {
        send("a", "Maths", 1, Color.RED, isSent = false)
        start(); open("Maths")
        compose.onNodeWithText("on its way", substring = true).assertIsDisplayed()
        pictures[WatchPlace.Page("a", "p0")] = drawn(Color.RED)
        runBlocking { shelf.takeIn(post) }
        awaitColor(paperX, paperY, Color.RED)
    }

    // ---- back ----

    @Test
    fun aSwipeToTheRightGoesBackToTheListAndFromThereOutOfTheApp() {
        send("a", "Maths", 1, Color.RED)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performTouchInput { swipeRight() }
        compose.waitForIdle()
        page().assertDoesNotExist()
        compose.onNodeWithText("Maths").assertIsDisplayed()
        assertEquals(0, left)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(1, left)
    }

    @Test
    fun theBackButtonShowsTheWholePageFirstAndThenTheList() {
        send("a", "Maths", 1, Color.RED)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        page().performTouchInput { click(Offset(240f, 240f)) }
        compose.waitForIdle()
        back()
        assertTrue(widthOfSquare() in 36..42, "${widthOfSquare()}")
        back()
        page().assertDoesNotExist()
        compose.onNodeWithText("Maths").assertIsDisplayed()
    }

    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }

    /** It was switched off, thrown away or locked: what is on the screen goes too. */
    @Test
    fun anOpenNoteThatIsTakenOffIsClosed() {
        send("a", "Maths", 1, Color.RED); send("b", "Other", 2, Color.GREEN)
        start(); open("Maths")
        awaitColor(paperX, paperY, Color.RED)
        notes.remove("a"); pictures.remove(WatchPlace.Page("a", "p0"))
        runBlocking { shelf.takeIn(post) }
        compose.waitForIdle()
        page().assertDoesNotExist()
        compose.onNodeWithText("Other").assertIsDisplayed()
    }
}
