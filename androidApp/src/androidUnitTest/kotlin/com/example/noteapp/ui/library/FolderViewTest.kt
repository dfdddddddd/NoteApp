package com.example.noteapp.ui.library

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.library.LibraryView
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.ui.note.tools.colourChannelTag
import com.example.noteapp.ui.theme.NoteAppTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The library as folders, and what a folder can be made to look like. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1280dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FolderViewTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var library: LibraryFixture

    @Before
    fun setUp() {
        library = LibraryFixture()
    }

    @After
    fun tearDown() = library.close()

    private fun show(size: DpSize = DpSize(1280.dp, 800.dp), view: LibraryView = LibraryView.FOLDERS) {
        library.settings.update { it.copy(libraryView = view, previews = it.previews.copy(size = PreviewSize.OFF)) }
        compose.setContent {
            NoteAppTheme { Box(Modifier.requiredSize(size)) { LibraryScreen(library.viewModel, onOpenSettings = {}) } }
        }
        waitFor { !library.viewModel.state.value.loading }
    }

    /** The screen as it is; one pixel to the dp here. */
    private fun drawn(): Bitmap {
        val view = compose.activity.window.decorView
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(20_000) { library.idle(); condition() }
    private fun there(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun shows(id: NoteId) = there(noteTag(id))
    private fun shows(id: FolderId) = there(folderTileTag(id))

    // ------------------------------------------------------------------ the view

    @Test
    fun aPlaceIsShownAtATimeAndTheArrowLeadsBackOut() {
        val maths = library.folder("Maths")
        val algebra = library.folder("Algebra", maths)
        val loose = library.note(1, "Shopping")
        val inMaths = library.note(2, "Derivatives", maths)
        val inAlgebra = library.note(3, "Matrices", algebra)
        show()
        assertTrue(shows(loose) && shows(maths))
        assertTrue(!shows(inMaths) && !shows(algebra), "what is in a folder is listed outside it")
        // Everything below it, as the list on the left counts.
        compose.onAllNodesWithContentDescription("2 notes").assertCountEquals(1)

        compose.onNodeWithTag(folderTileTag(maths)).performClick()
        waitFor { shows(inMaths) && shows(algebra) && !shows(loose) && !shows(maths) }
        compose.onNodeWithTag(folderTileTag(algebra)).performClick()
        waitFor { shows(inAlgebra) && !shows(inMaths) }
        compose.onNodeWithTag(FOLDER_BACK_TAG).performClick()
        waitFor { shows(inMaths) }
        compose.onNodeWithTag(FOLDER_BACK_TAG).performClick()
        waitFor { shows(loose) && shows(maths) }
        assertTrue(!there(FOLDER_BACK_TAG))
    }

    @Test
    fun theFirstTileMakesThingsWhereOneIs() {
        val maths = library.folder("Maths")
        show()
        compose.onNodeWithTag(folderTileTag(maths)).performClick()
        waitFor { there(FOLDER_BACK_TAG) }
        compose.onAllNodesWithText("New note").assertCountEquals(0)
        compose.onNodeWithTag(CREATE_TILE_TAG).performClick()
        compose.onNodeWithText("New note").assertIsDisplayed()
        compose.onNodeWithText("New folder").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Algebra")
        compose.onNode(hasText("Create") and hasAnyAncestor(isDialog())).performClick()
        waitFor { library.repository.allFolders().any { it.name == "Algebra" && it.parentId == maths } }
    }

    @Test
    fun theFirstTileComesFirstThenFoldersThenNotes() {
        val note = library.note(1, "Shopping")
        val maths = library.folder("Maths")
        show()
        val lefts = listOf(CREATE_TILE_TAG, folderTileTag(maths), noteTag(note)).map { compose.onNodeWithTag(it).getUnclippedBoundsInRoot().left }
        assertEquals(lefts.sorted(), lefts)
        assertEquals(3, lefts.distinct().size)
    }

    /** "Select all" takes what is on screen; notes inside folders are not. */
    @Test
    fun selectingAllLeavesWhatIsInsideFoldersAlone() {
        val maths = library.folder("Maths")
        library.note(1, "Derivatives", maths)
        val loose = library.note(2, "Shopping")
        show()
        compose.onNodeWithTag(noteTag(loose)).performTouchInput { longClick() }
        waitFor { library.viewModel.state.value.selecting }
        compose.onNodeWithTag(SELECT_ALL_TAG).performClick()
        assertEquals(setOf(loose), library.viewModel.state.value.selected)
    }

    @Test
    fun aNoteIsDroppedOnAFolderTile() {
        val maths = library.folder("Maths")
        val id = library.note(1, "Derivatives")
        show()
        val from = compose.onNodeWithTag(noteTag(id)).getUnclippedBoundsInRoot()
        val folder = compose.onNodeWithTag(folderTileTag(maths)).getUnclippedBoundsInRoot()
        val to = Offset((folder.left + folder.right).value / 2 - from.left.value, (folder.top + folder.bottom).value / 2 - from.top.value)
        compose.onNodeWithTag(noteTag(id)).performTouchInput {
            down(center)
            advanceEventTime(1_000)
            moveTo(center + Offset(-40f, 0f))
            moveTo(to)
            up()
        }
        waitFor { library.repository.note(id)!!.folderId == maths }
    }

    @Test
    fun theListIsWhatOneStartsWithAndTheFoldersAreAButtonAway() {
        val maths = library.folder("Maths")
        assertEquals(LibraryView.LIST, library.settings.current.libraryView)
        show(view = LibraryView.LIST)
        assertTrue(!shows(maths))
        compose.onNodeWithContentDescription("Folder view").performClick()
        waitFor { shows(maths) }
        assertEquals(LibraryView.FOLDERS, library.settings.current.libraryView)
    }

    @Test
    fun aNarrowScreenHasTheArrowToo() {
        val maths = library.folder("Maths")
        show(DpSize(390.dp, 800.dp))
        compose.onNodeWithTag(folderTileTag(maths)).performClick()
        waitFor { there(FOLDER_BACK_TAG) }
        compose.onNodeWithTag(FOLDER_BACK_TAG).performClick()
        waitFor { shows(maths) }
    }

    // ------------------------------------------------------------------ colour and icon

    private fun askForLook(name: String) {
        compose.onNodeWithTag(folderTileTag(library.repository.allFolders().single { it.name == name }.id)).performTouchInput { longClick() }
        compose.onNodeWithText("Colour and icon").performClick()
    }

    @Test
    fun aFolderCanHaveAnyColour() {
        val maths = library.folder("Maths")
        show()
        askForLook("Maths")
        compose.onNodeWithTag(OWN_FOLDER_COLOUR_TAG).performClick()
        for ((name, value) in listOf("R" to "18", "G" to "52", "B" to "999")) {
            compose.onNodeWithTag(colourChannelTag(name)).performScrollTo().performTextReplacement(value)
        }
        compose.onNodeWithText("Done").performClick()
        waitFor { library.repository.folder(maths)?.color == ArgbColor.of(255, 18, 52, 255) }
    }

    private fun picture(width: Int, height: Int, format: Bitmap.CompressFormat, colour: Int = Color.RED): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
        return ByteArrayOutputStream().also { bitmap.compress(format, 100, it) }.toByteArray()
    }

    private fun resolver(bytes: ByteArray): Pair<Uri, ContentResolver> {
        val uri = Uri.parse("content://pictures/one")
        val resolver = ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver
        shadowOf(resolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        return uri to resolver
    }

    @Test
    fun aPictureBecomesAnIconInItsOwnColoursAndCanBeDeletedAgain() {
        val maths = library.folder("Maths")
        show()
        val (uri, resolver) = resolver(picture(300, 300, Bitmap.CompressFormat.PNG))
        var name: String? = null
        library.viewModel.addFolderIcon(uri, resolver) { name = it }
        waitFor { name != null }
        askForLook("Maths")
        compose.onNodeWithTag(folderIconTag(name!!)).performScrollTo().performClick()
        compose.onNodeWithText("Done").performClick()
        waitFor { library.viewModel.look.value.iconOf(maths) == name }
        // Red in the middle of a folder that is grey.
        waitFor {
            val tile = compose.onNodeWithTag(folderTileTag(maths)).getUnclippedBoundsInRoot()
            drawn().getPixel(((tile.left + tile.right) / 2).value.toInt(), (tile.top + (tile.bottom - tile.top) * 0.4f).value.toInt()) == Color.RED
        }

        askForLook("Maths")
        compose.onNodeWithText("Delete this icon").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        waitFor { library.viewModel.look.value.ownIcons.isEmpty() && library.viewModel.look.value.iconOf(maths) == null }
    }

    @Test
    fun somethingThatIsNotAPictureIsRefusedInWords() {
        show()
        val (uri, resolver) = resolver("not a picture".encodeToByteArray())
        library.viewModel.addFolderIcon(uri, resolver) { error("an icon of nothing") }
        waitFor { library.viewModel.state.value.message != null }
        assertTrue("PNG" in library.viewModel.state.value.message!!)
        assertTrue(library.viewModel.look.value.ownIcons.isEmpty())
    }

    @Suppress("DEPRECATION")
    @Test
    fun anIconKeepsItsShapeAndItsClearParts() {
        for (format in listOf(Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.WEBP)) {
            val png = assertNotNull(OwnFolderIcons.iconFrom(picture(400, 200, format)), "$format")
            val icon = BitmapFactory.decodeByteArray(png, 0, png.size)
            assertEquals(OwnFolderIcons.EDGE_PX to OwnFolderIcons.EDGE_PX, icon.width to icon.height)
            assertEquals(0, Color.alpha(icon.getPixel(128, 10)), "$format was stretched to a square")
            assertTrue(Color.red(icon.getPixel(128, 128)) > 240)
        }
        val clear = assertNotNull(OwnFolderIcons.iconFrom(picture(100, 100, Bitmap.CompressFormat.PNG, Color.TRANSPARENT)))
        assertEquals(0, BitmapFactory.decodeByteArray(clear, 0, clear.size).getPixel(128, 128))
        assertNull(OwnFolderIcons.readUpTo(okio.Buffer().write(ByteArray(200)), limit = 100))
    }
}
