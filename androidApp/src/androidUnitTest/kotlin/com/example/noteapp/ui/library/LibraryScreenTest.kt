package com.example.noteapp.ui.library

import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.SyncService
import com.example.noteapp.sync.MapStorage
import com.example.noteapp.sync.FakeCloudProvider
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.settings.CloudService
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.library.NoteGroupKey
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.ui.theme.NoteAppTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The library as it is used: found, opened, chosen, moved, thrown away and brought back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1280dp-h800dp-mdpi")
// Real graphics: whether a touch is inside a card rounded on one side only is asked of a path, and
// the stand-in ones answer that nothing ever is.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var library: LibraryFixture
    private val cloud = MapStorage()
    private val opened = mutableListOf<NoteId>()

    @Before
    fun setUp() {
        library = LibraryFixture(clouds = listOf(FakeCloudProvider(cloud)))
    }

    @After
    fun tearDown() = library.close()

    private fun show(size: DpSize = DpSize(1280.dp, 800.dp)) {
        // The pictures have tests of their own, and drawing them here only slows these down.
        library.settings.update { it.copy(previews = it.previews.copy(size = PreviewSize.OFF)) }
        compose.setContent {
            NoteAppTheme { Box(Modifier.requiredSize(size)) { LibraryScreen(library.viewModel, onOpenSettings = {}) } }
        }
        settle()
    }

    private fun settle() = waitFor { !library.viewModel.state.value.loading }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(20_000) { library.idle(); condition() }

    private fun shows(id: NoteId) = compose.onAllNodesWithTag(noteTag(id)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun everyNoteIsListedWhicheverFolderItIsInAndAFolderListsItsOwn() {
        val maths = library.folder("Maths")
        val inFolder = library.note(1, "Derivatives", maths)
        val loose = library.note(2, "Shopping")
        show()
        compose.onNodeWithTag(noteTag(inFolder)).assertIsDisplayed()
        compose.onNodeWithTag(noteTag(loose)).assertIsDisplayed()

        compose.onNodeWithTag(folderTag(maths)).performClick()
        waitFor { shows(inFolder) && !shows(loose) }
    }

    @Test
    fun favouritesAreAtTheTopAndAHeadingFoldsAway() {
        val plain = library.note(1, "Plain")
        val starred = library.note(2, "Starred")
        library.repository.setFavourite(starred, true)
        show()
        assertTrue(
            compose.onNodeWithTag(noteTag(starred)).getUnclippedBoundsInRoot().top < compose.onNodeWithTag(noteTag(plain)).getUnclippedBoundsInRoot().top,
        )
        compose.onNodeWithTag(groupTag(NoteGroupKey.Today)).performClick()
        waitFor { !shows(plain) && shows(starred) }
        compose.onNodeWithText("Today (1)").assertIsDisplayed()
    }

    @Test
    fun aLongPressChoosesANoteAndDoesNotOpenIt() {
        val first = library.note(1, "One")
        val second = library.note(2, "Two")
        show()
        compose.onNodeWithTag(noteTag(first)).performTouchInput { longClick() }
        waitFor { library.viewModel.state.value.selected == setOf(first) }
        compose.onNodeWithTag(noteTag(second)).performClick()
        waitFor { library.viewModel.state.value.selected == setOf(first, second) }
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        assertEquals(null, library.repository.note(first)!!.openedAtMillis, "it was opened as well")
    }

    /** A tablet held upright, in Czech: the title went one letter to a line and "select all" off the side. */
    @Test
    @Config(qualifiers = "cs-w880dp-h800dp-mdpi")
    fun theBarForChosenNotesFitsBesideTheFolders() = theBarForChosenNotesFits(880)

    @Test
    @Config(qualifiers = "cs-w720dp-h800dp-mdpi")
    fun theBarForChosenNotesFitsTheNarrowestWideLibrary() = theBarForChosenNotesFits(720)

    @Test
    @Config(qualifiers = "cs-w1280dp-h800dp-mdpi")
    fun theBarForChosenNotesHasItsWordsWhereTheyFit() {
        theBarForChosenNotesFits(1280)
        compose.onNodeWithText("Přesunout").assertIsDisplayed()
    }

    private fun theBarForChosenNotesFits(width: Int) {
        val first = library.note(1, "One")
        show(DpSize(width.dp, 800.dp))
        compose.onNodeWithTag(noteTag(first)).performTouchInput { longClick() }
        waitFor { library.viewModel.state.value.selected == setOf(first) }
        val title = compose.onNodeWithText("Vybrána 1").getUnclippedBoundsInRoot()
        assertTrue(title.bottom - title.top < 40.dp, "the title is ${title.bottom - title.top} high")
        val move = compose.onNodeWithTag(MOVE_SELECTED_TAG).getUnclippedBoundsInRoot()
        val delete = compose.onNodeWithTag(DELETE_SELECTED_TAG).getUnclippedBoundsInRoot()
        val all = compose.onNodeWithTag(SELECT_ALL_TAG).getUnclippedBoundsInRoot()
        assertTrue(title.right <= move.left && delete.right <= all.left && all.right <= width.dp, "$title $move $delete $all")
    }

    @Test
    fun whatIsDeletedTogetherComesBackTogether() {
        val ids = listOf(library.note(1, "One"), library.note(2, "Two"))
        val kept = library.note(3, "Three")
        show()
        compose.onNodeWithTag(noteTag(ids[0])).performTouchInput { longClick() }
        compose.onNodeWithTag(noteTag(ids[1])).performClick()
        compose.onNodeWithTag(DELETE_SELECTED_TAG).performClick()
        waitFor { ids.none(::shows) && shows(kept) }
        assertTrue(ids.all { library.repository.note(it)!!.isTrashed })

        compose.onNodeWithText("Undo").performClick()
        waitFor { ids.all(::shows) }
        assertTrue(ids.none { library.repository.note(it)!!.isTrashed })
    }

    @Test
    fun swipingLeftDeletesAndUndoBringsTheRowBackInPlace() {
        val id = library.note(1, "One")
        library.note(2, "Two")
        show()
        val before = compose.onNodeWithTag(noteTag(id)).getUnclippedBoundsInRoot().left
        compose.onNodeWithTag(noteTag(id)).performTouchInput { swipeLeft() }
        waitFor { library.repository.note(id)!!.isTrashed && !shows(id) }
        compose.onNodeWithText("Undo").performClick()
        waitFor { shows(id) }
        compose.waitForIdle()
        assertEquals(before, compose.onNodeWithTag(noteTag(id)).getUnclippedBoundsInRoot().left, "still swiped away")
    }

    @Test
    fun swipingRightStarsANoteAndLeavesItThere() {
        val id = library.note(1, "One")
        show()
        compose.onNodeWithTag(noteTag(id)).performTouchInput { swipeRight() }
        waitFor { library.repository.note(id)!!.favourite }
        waitFor { shows(id) }
    }

    /** One swipe is one change, though the row goes to another group and is drawn anew while it is still away. */
    @Test
    fun aSwipeStarsOnceAndTheRowStaysPut() {
        val starred = library.note(1, "Starred")
        library.repository.setFavourite(starred, true)
        val others = (2..5).map { library.note(it, "Note $it") }
        val id = others[2]
        show()
        val left = compose.onNodeWithTag(noteTag(id)).getUnclippedBoundsInRoot().left
        for (wanted in listOf(true, false)) {
            compose.onNodeWithTag(noteTag(id)).performTouchInput { swipeRight() }
            waitFor { library.viewModel.state.value.notes.single { it.id == id }.favourite == wanted }
            val until = System.currentTimeMillis() + 1_500
            while (System.currentTimeMillis() < until) {
                library.idle()
                compose.waitForIdle()
                assertEquals(wanted, library.repository.note(id)!!.favourite, "changed again by itself")
                Thread.sleep(5)
            }
            assertEquals(left, compose.onNodeWithTag(noteTag(id)).getUnclippedBoundsInRoot().left, "still swiped away")
        }
        assertTrue(library.repository.note(starred)!!.favourite)
    }

    @Test
    fun aNoteHeldAndDraggedOntoAFolderGoesIntoItAndCanBeTakenBack() {
        val maths = library.folder("Maths")
        val id = library.note(1, "Derivatives")
        show()
        val row = compose.onNodeWithTag(noteTag(id)).getUnclippedBoundsInRoot()
        val folder = compose.onNodeWithTag(folderTag(maths)).getUnclippedBoundsInRoot()
        // One pixel to the dp here, so bounds are positions.
        val to = Offset((folder.left + folder.right).value / 2 - row.left.value, (folder.top + folder.bottom).value / 2 - row.top.value)
        compose.onNodeWithTag(noteTag(id)).performTouchInput {
            down(center)
            advanceEventTime(1_000)
            moveTo(center + Offset(-40f, 0f))
            moveTo(to)
        }
        compose.onNodeWithTag(DRAGGED_NOTES_TAG).assertExists()
        compose.onNodeWithTag(noteTag(id)).performTouchInput { up() }
        waitFor { library.repository.note(id)!!.folderId == maths }
        compose.onAllNodesWithTag(DRAGGED_NOTES_TAG).assertCountEquals(0)

        waitFor { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Undo").performClick()
        waitFor { library.repository.note(id)!!.folderId == null }
    }

    @Test
    fun aFolderIsMadeFromWhatIsChosen() {
        val ids = listOf(library.note(1, "One"), library.note(2, "Two"))
        show()
        val notes = library.viewModel.state.value.notes
        library.viewModel.createFolderWith("Trip", notes, null)
        waitFor { library.repository.allFolders().any { it.name == "Trip" } && ids.all { library.repository.note(it)!!.folderId != null } }
        val folder: FolderId = library.repository.allFolders().single().id
        assertTrue(ids.all { library.repository.note(it)!!.folderId == folder })
    }

    @Test
    fun aNarrowScreenKeepsTheFoldersBehindAButton() {
        val maths = library.folder("Maths")
        library.note(1, "Derivatives", maths)
        show(DpSize(390.dp, 800.dp))
        compose.onAllNodesWithTag(scopeTag(LibraryScope.TRASH)).fetchSemanticsNodes().let { hidden ->
            assertTrue(hidden.all { it.boundsInRoot.right <= 0f || it.boundsInRoot.isEmpty }, "the places are on screen")
        }
        compose.onNodeWithTag(LIBRARY_PLACES_TAG).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(scopeTag(LibraryScope.TRASH)).performClick()
        waitFor { library.viewModel.state.value.scope == LibraryScope.TRASH }
    }

    @Test
    fun backUndoesOneThingAtATime() {
        val maths = library.folder("Maths")
        val id = library.note(1, "Derivatives", maths)
        show()
        compose.onNodeWithTag(folderTag(maths)).performClick()
        waitFor { library.viewModel.state.value.scope == LibraryScope.FOLDER && !library.viewModel.state.value.loading }
        library.viewModel.pickUp(library.viewModel.state.value.notes.single { it.id == id })
        assertTrue(library.viewModel.navigateUp())
        assertEquals(LibraryScope.FOLDER, library.viewModel.state.value.scope)
        assertTrue(library.viewModel.navigateUp())
        assertEquals(LibraryScope.ALL, library.viewModel.state.value.scope)
        assertEquals(false, library.viewModel.navigateUp())
    }

    @Test
    fun aNoteIsMarkedUntilItIsInTheCloud() {
        library.note(1, "Shopping")
        show()
        compose.onNodeWithTag(SYNC_BUTTON_TAG).assertDoesNotExist()
        compose.onAllNodesWithContentDescription("Not synced yet").assertCountEquals(0)

        cloud.onRun = { throw SyncProblem.StorageFull() }
        val sync: SyncService = library.koin.get()
        sync.signIn(CloudService.GOOGLE_DRIVE) {}
        waitFor { sync.status.value.trouble == SyncTrouble.StorageFull && !sync.status.value.running }
        compose.onAllNodesWithContentDescription("Not synced yet").assertCountEquals(1)

        cloud.onRun = {}
        // One touch, and it says how it went.
        compose.onNodeWithTag(SYNC_BUTTON_TAG).performClick()
        waitFor { sync.status.value.lastGoodMillis != null && !sync.status.value.running }
        waitFor { compose.onAllNodesWithContentDescription("Not synced yet").fetchSemanticsNodes().isEmpty() }
        waitFor { library.viewModel.state.value.message == "Up to date" }
    }

    private fun turnSyncOn() = library.settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE)) }

    @Test
    fun oneNoteIsSyncedFromItsMenu() {
        turnSyncOn()
        val (one, two) = library.note(1, "Physics") to library.note(2, "Maths")
        show()
        compose.onNodeWithTag(noteMenuTag(one)).performClick()
        compose.onNodeWithText("Sync this note").performClick()
        waitFor { library.viewModel.state.value.message == "This note is up to date" }
        assertTrue(cloud.paths.any { one.value in it })
        assertTrue(cloud.paths.none { two.value in it })
        compose.onAllNodesWithContentDescription("Not synced yet").assertCountEquals(1)
    }

    @Test
    fun aNoteIsChosenForTheWatchInItsMenuAndTakenOffThere() {
        val (one, two) = library.note(1, "Physics") to library.note(2, "Maths")
        show()
        fun choose() {
            compose.onNodeWithTag(noteMenuTag(one)).performClick()
            compose.onNodeWithTag(noteWatchTag(one)).performClick()
        }
        choose()
        waitFor { library.repository.note(one)!!.onWatch && library.viewModel.state.value.notes.any { it.id == one && it.onWatch } }
        assertTrue(!library.repository.note(two)!!.onWatch)
        choose()
        waitFor { !library.repository.note(one)!!.onWatch }
    }

    @Test
    fun withoutSyncTheMenusSayNothingOfIt() {
        val id = library.note(1, "Physics")
        show(DpSize(400.dp, 800.dp))
        compose.onNodeWithTag(noteMenuTag(id)).performClick()
        compose.onNodeWithText("Version history").assertExists()
        compose.onNodeWithText("Sync this note").assertDoesNotExist()
        compose.onNodeWithText("Version history").performClick()
        compose.onNodeWithTag(LIBRARY_MENU_TAG).performClick()
        compose.onNodeWithTag(SYNC_MENU_TAG).assertDoesNotExist()
    }

    /** No room for a button there while all is well. */
    @Test
    fun aPhoneSyncsFromTheLibrarysMenu() {
        turnSyncOn()
        val id = library.note(1, "Physics")
        show(DpSize(400.dp, 800.dp))
        compose.onNodeWithTag(SYNC_BUTTON_TAG).assertDoesNotExist()
        compose.onNodeWithTag(LIBRARY_MENU_TAG).performClick()
        compose.onNodeWithTag(SYNC_MENU_TAG).performClick()
        waitFor { library.viewModel.state.value.message == "Up to date" }
        assertTrue(cloud.paths.any { id.value in it })
    }
}
