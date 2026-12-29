package com.example.noteapp.ui.note.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.text.TableSpec
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The menu over a selected table or text box: Edit, Lock, Export, Delete.
 *
 * It is plain Compose with no popup window, which is a decision as much as a convenience: a popup
 * is composed into a separate window that Robolectric does not put up, so a menu built on one
 * could only be tested by asserting that nothing appeared.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h900dp")
class TextObjectMenuTest {

    @get:Rule
    val compose = createComposeRule()

    private var edits = 0
    private var deletes = 0
    private var png = 0
    private var xlsx = 0
    private var locks = mutableListOf<Boolean>()
    private var colours = mutableListOf<com.example.noteapp.core.doc.ArgbColor>()
    private var copies = 0
    private var arranged = mutableListOf<String>()

    private fun menu(
        isTable: Boolean = true,
        locked: Boolean = false,
        editing: Boolean = false,
        isImage: Boolean = false,
        stickyColor: com.example.noteapp.core.doc.ArgbColor? = null,
        anchoredToText: Boolean = false,
        canAnchorToText: Boolean = true,
        isRecording: Boolean = false,
    ) {
        compose.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                TextObjectMenu(
                    isTable = isTable,
                    isImage = isImage,
                    isRecording = isRecording,
                    onTakeOffPage = { arranged += "off page" },
                    stickyColor = stickyColor,
                    onStickyColor = { colours += it },
                    onCopy = { copies += 1 },
                    onBringForward = { arranged += "forward" },
                    onSendBackward = { arranged += "backward" },
                    onTurn = { arranged += "turn" },
                    onCrop = { arranged += "crop" },
                    onDescribe = { arranged += "describe" },
                    onResetSize = { arranged += "reset" },
                    anchoredToText = anchoredToText,
                    canAnchorToText = canAnchorToText,
                    onAnchoredToTextChange = { arranged += if (it) "anchor-to-text" else "free" },
                    locked = locked,
                    editing = editing,
                    onEdit = { edits += 1 },
                    onLockedChange = { locks += it },
                    onExportPng = { png += 1 },
                    onExportSpreadsheet = { xlsx += 1 },
                    onDelete = { deletes += 1 },
                )
            }
        }
    }

    // ------------------------------------------------------------------ what it offers

    @Test
    fun aRecordingHasAPicturesActionsAColourAndAWayOffThePage() {
        menu(isTable = false, isImage = true, isRecording = true, stickyColor = com.example.noteapp.core.doc.AudioColors.DEFAULT)
        compose.onNodeWithTag(MENU_COPY_TAG).performClick()
        compose.onNodeWithTag(MENU_LOCK_TAG).performClick()
        compose.onNodeWithTag(MENU_COLOUR_TAG).performClick()
        // One more swatch than a sticky note has: back to the colour it came in.
        compose.onNodeWithTag(menuSwatchTag(com.example.noteapp.core.doc.StickyColors.ALL.size)).performClick()
        for (tag in listOf(MENU_FORWARD_TAG, MENU_BACKWARD_TAG, MENU_RESET_SIZE_TAG, MENU_OFF_PAGE_TAG)) {
            compose.onNodeWithTag(MENU_MORE_TAG).performClick()
            compose.onNodeWithTag(tag).performClick()
        }
        compose.onNodeWithTag(MENU_DELETE_TAG).performClick()
        assertEquals(1, copies)
        assertEquals(listOf(true), locks)
        assertEquals(listOf(com.example.noteapp.core.doc.AudioColors.DEFAULT), colours)
        assertEquals(listOf("forward", "backward", "reset", "off page"), arranged)
        assertEquals(1, deletes)
    }

    @Test
    fun aPictureHasNoWayOffThePageButDelete() {
        menu(isTable = false, isImage = true)
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_OFF_PAGE_TAG).assertDoesNotExist()
    }

    @Test
    fun aTableOffersEditLockExportAndDelete() {
        menu(isTable = true)

        compose.onNodeWithTag(MENU_EDIT_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_LOCK_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_EXPORT_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_DELETE_TAG).assertIsDisplayed()
    }

    /** There is no spreadsheet of a text box, so it is not offered one. */
    @Test
    fun aTextBoxHasNoExport() {
        menu(isTable = false)

        compose.onNodeWithTag(MENU_EDIT_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_LOCK_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_DELETE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_EXPORT_TAG).assertDoesNotExist()
    }

    /** There is nothing to type into a picture, so Edit is not offered and Export is not either. */
    @Test
    fun aPictureOffersOnlyLockAndDelete() {
        menu(isTable = false, isImage = true)

        compose.onNodeWithTag(MENU_LOCK_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_DELETE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_EDIT_TAG).assertDoesNotExist()
        compose.onNodeWithTag(MENU_EXPORT_TAG).assertDoesNotExist()
    }

    // ------------------------------------------------------------------ sticky note colour

    @Test
    fun onlyAStickyNoteIsOfferedColour() {
        menu(isTable = false, stickyColor = com.example.noteapp.core.doc.StickyColors.YELLOW)
        compose.onNodeWithTag(MENU_COLOUR_TAG).assertIsDisplayed()
    }

    @Test
    fun aPlainBoxAndATableAreNotOfferedColour() {
        menu(isTable = false)
        compose.onNodeWithTag(MENU_COLOUR_TAG).assertDoesNotExist()
    }

    @Test
    fun colourOpensTheSwatchesAndAPickedOneIsReportedAndCloses() {
        menu(isTable = false, stickyColor = com.example.noteapp.core.doc.StickyColors.YELLOW)
        compose.onNodeWithTag(menuSwatchTag(0)).assertDoesNotExist()

        compose.onNodeWithTag(MENU_COLOUR_TAG).performClick()
        for (index in com.example.noteapp.core.doc.StickyColors.ALL.indices) {
            compose.onNodeWithTag(menuSwatchTag(index)).assertIsDisplayed()
        }
        compose.onNodeWithTag(menuSwatchTag(3)).performClick()

        assertEquals(listOf(com.example.noteapp.core.doc.StickyColors.ALL[3]), colours)
        compose.onNodeWithTag(menuSwatchTag(0)).assertDoesNotExist()
    }

    @Test
    fun colourIsDisabledOnALockedNote() {
        menu(isTable = false, locked = true, stickyColor = com.example.noteapp.core.doc.StickyColors.PINK)
        compose.onNodeWithTag(MENU_COLOUR_TAG).assertIsNotEnabled()
    }

    @Test
    fun theItemsDoWhatTheySay() {
        menu()

        compose.onNodeWithTag(MENU_EDIT_TAG).performClick()
        compose.onNodeWithTag(MENU_LOCK_TAG).performClick()
        compose.onNodeWithTag(MENU_DELETE_TAG).performClick()

        assertEquals(1, edits)
        assertEquals(listOf(true), locks)
        assertEquals(1, deletes)
    }

    // ------------------------------------------------------------------ lock

    @Test
    fun aLockedObjectOffersUnlockInPlaceOfLock() {
        menu(locked = true)

        compose.onNodeWithContentDescription("Unlock").assertIsDisplayed()
        compose.onNodeWithTag(MENU_LOCK_TAG).performClick()
        assertEquals(listOf(false), locks)
    }

    /**
     * A locked object can be unlocked and exported, and nothing else.
     *
     * Edit and Delete are shown but inert: an item that disappears reads as a bug, and the reason
     * these two are inert is the "Unlock" two items along.
     */
    @Test
    fun aLockedObjectCannotBeEditedOrDeletedButCanBeExported() {
        menu(locked = true)

        compose.onNodeWithTag(MENU_EDIT_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(MENU_DELETE_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(MENU_EXPORT_TAG).assertIsEnabled()
        compose.onNodeWithTag(MENU_LOCK_TAG).assertIsEnabled()
    }

    @Test
    fun anInertItemDoesNothingWhenTapped() {
        menu(locked = true)

        compose.onNodeWithTag(MENU_EDIT_TAG).performClick()
        compose.onNodeWithTag(MENU_DELETE_TAG).performClick()

        assertEquals(0, edits)
        assertEquals(0, deletes)
    }

    /**
     * Edit is a toggle, so while typing is on it reads "Done" and is still pressable.
     *
     * It used to go inert the moment the caret was in, which left no way to switch typing off -
     * and no sign that it was on.
     */
    @Test
    fun whileTypingIsOnEditReadsDoneAndTurnsItOff() {
        menu(editing = true)

        compose.onNodeWithContentDescription("Done").assertIsDisplayed()
        compose.onNodeWithTag(MENU_EDIT_TAG).assertIsEnabled().performClick()

        assertEquals(1, edits)
        compose.onNodeWithContentDescription("Edit").assertDoesNotExist()
    }

    @Test
    fun whileTypingIsOffItReadsEdit() {
        menu(editing = false)

        compose.onNodeWithContentDescription("Edit").assertIsDisplayed()
        compose.onNodeWithContentDescription("Done").assertDoesNotExist()
    }

    // ------------------------------------------------------------------ export

    @Test
    fun exportOpensTwoChoicesAndNothingIsExportedYet() {
        menu()
        compose.onNodeWithTag(MENU_EXPORT_PNG_TAG).assertDoesNotExist()

        compose.onNodeWithTag(MENU_EXPORT_TAG).performClick()

        compose.onNodeWithTag(MENU_EXPORT_PNG_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_EXPORT_XLSX_TAG).assertIsDisplayed()
        assertEquals(0, png + xlsx, "opening the choices exported something")
    }

    @Test
    fun choosingPictureExportsAPictureAndClosesTheChoices() {
        menu()
        compose.onNodeWithTag(MENU_EXPORT_TAG).performClick()

        compose.onNodeWithTag(MENU_EXPORT_PNG_TAG).performClick()

        assertEquals(1, png)
        assertEquals(0, xlsx)
        compose.onNodeWithTag(MENU_EXPORT_PNG_TAG).assertDoesNotExist()
    }

    @Test
    fun choosingSpreadsheetExportsASpreadsheet() {
        menu()
        compose.onNodeWithTag(MENU_EXPORT_TAG).performClick()

        compose.onNodeWithTag(MENU_EXPORT_XLSX_TAG).performClick()

        assertEquals(1, xlsx)
        assertEquals(0, png)
    }

    @Test
    fun tappingExportAgainClosesTheChoices() {
        menu()
        compose.onNodeWithTag(MENU_EXPORT_TAG).performClick()
        compose.onNodeWithTag(MENU_EXPORT_TAG).performClick()

        compose.onNodeWithTag(MENU_EXPORT_PNG_TAG).assertDoesNotExist()
    }

    /** Choosing anything else puts the export choices away: they belong to one tap on Export. */
    @Test
    fun anotherItemClosesTheExportChoices() {
        menu()
        compose.onNodeWithTag(MENU_EXPORT_TAG).performClick()
        compose.onNodeWithTag(MENU_LOCK_TAG).performClick()

        compose.onNodeWithTag(MENU_EXPORT_PNG_TAG).assertDoesNotExist()
    }

    // ------------------------------------------------------------------ a picture's menu

    @Test
    fun aPictureOffersCopyAndMoreAndATextBoxDoesNot() {
        menu(isTable = false, isImage = true)
        compose.onNodeWithTag(MENU_COPY_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MENU_MORE_TAG).assertIsDisplayed()

        compose.onNodeWithTag(MENU_COPY_TAG).performClick()
        assertEquals(1, copies)
    }

    @Test
    fun moreRevealsForwardBackwardAndResetAndEachDoesWhatItSays() {
        menu(isTable = false, isImage = true)
        compose.onNodeWithTag(MENU_FORWARD_TAG).assertDoesNotExist()

        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_FORWARD_TAG).performClick()
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_BACKWARD_TAG).performClick()
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_RESET_SIZE_TAG).performClick()

        assertEquals(listOf("forward", "backward", "reset"), arranged)
        compose.onNodeWithTag(MENU_FORWARD_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "cs-w360dp-h800dp", fontScale = 2f)
    fun aPictureIsTurnedAsOftenAsNeededAndThenCutOrDescribed() {
        menu(isTable = false, isImage = true)
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        repeat(2) { compose.onNodeWithTag(MENU_TURN_TAG).performClick() }
        // All of them on a narrow phone with large letters, too.
        for (tag in listOf(MENU_TURN_TAG, MENU_CROP_TAG, MENU_DESCRIBE_TAG, MENU_RESET_SIZE_TAG)) compose.onNodeWithTag(tag).assertIsDisplayed()
        compose.onNodeWithTag(MENU_CROP_TAG).performClick()
        compose.onNodeWithTag(MENU_CROP_TAG).assertDoesNotExist()
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_DESCRIBE_TAG).performClick()
        assertEquals(listOf("turn", "turn", "crop", "describe"), arranged)
    }

    @Test
    fun onlyAPictureIsTurned() {
        menu(isTable = false, isImage = true, isRecording = true)
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_FORWARD_TAG).assertIsDisplayed()
        for (tag in listOf(MENU_TURN_TAG, MENU_CROP_TAG, MENU_DESCRIBE_TAG)) compose.onNodeWithTag(tag).assertDoesNotExist()
    }

    /** A anchored picture can still be copied, but not rearranged or resized. */
    @Test
    fun aLockedPictureCanBeCopiedButNotArranged() {
        menu(isTable = false, isImage = true, locked = true)

        compose.onNodeWithTag(MENU_COPY_TAG).assertIsEnabled()
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_FORWARD_TAG).assertIsNotEnabled()
        for (tag in listOf(MENU_TURN_TAG, MENU_CROP_TAG, MENU_DESCRIBE_TAG)) compose.onNodeWithTag(tag).assertIsNotEnabled()
        compose.onNodeWithTag(MENU_RESET_SIZE_TAG).assertIsNotEnabled()
    }

    @Test
    fun anchorToTextSaysWhatTappingItWillDo() {
        menu(isTable = false, isImage = true, anchoredToText = false)
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithContentDescription("Anchor to text").assertIsDisplayed()
        compose.onNodeWithTag(MENU_TEXT_ANCHOR_TAG).performClick()
        assertEquals(listOf("anchor-to-text"), arranged)
    }

    @Test
    fun aAnchoredToTextPictureOffersFreeMoving() {
        menu(isTable = false, isImage = true, anchoredToText = true)
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithContentDescription("Free moving").assertIsDisplayed()
        compose.onNodeWithTag(MENU_TEXT_ANCHOR_TAG).performClick()
        assertEquals(listOf("free"), arranged)
    }

    @Test
    fun withNoTextOnThePageAnchorToTextIsDisabled() {
        menu(isTable = false, isImage = true, canAnchorToText = false)
        compose.onNodeWithTag(MENU_MORE_TAG).performClick()
        compose.onNodeWithTag(MENU_TEXT_ANCHOR_TAG).assertIsNotEnabled()
    }

    @Test
    fun aTextBoxHasNoCopyOrMore() {
        menu(isTable = false)
        compose.onNodeWithTag(MENU_COPY_TAG).assertDoesNotExist()
        compose.onNodeWithTag(MENU_MORE_TAG).assertDoesNotExist()
    }
}

/**
 * Where the menu sits: centred over the object, above it, or below it when there is no room.
 *
 * Through the whole overlay, at scale 1 and no offset so a page point is a pixel, on a window wide
 * and tall enough that the object can be put in each of the three places.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h900dp")
class TextObjectMenuPlacementTest {

    @get:Rule
    val compose = createComposeRule()

    private val page = PlacedPage(
        id = ObjectId("page000000001"),
        index = 0,
        size = PageSize.of(PaperFormat.A4),
        originX = 0f,
        originY = 0f,
        rect = RectPt(0f, 0f, 595f, 842f),
        background = BackgroundSpec.BLANK,
    )

    private fun place(box: Transform) {
        val edited = EditedTextObject(
            id = ObjectId("box00000000001"),
            page = page,
            transform = box,
            outer = box.bounds,
            spec = null,
            rowHeightsPoints = emptyList(),
        )
        compose.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                TextObjectHandles(
                    edited = edited,
                    viewportOf = { Viewport(scale = 1f) },
                    actions = TextObjectActions(
                        beginDrag = { "k" },
                        setTransform = { _, _, _ -> },
                        setColumnWidth = { _, _, _, _ -> },
                        setRowMinHeight = { _, _, _, _ -> },
                    ),
                )
            }
        }
    }

    @Test
    fun theMenuSitsAboveTheObjectWhenThereIsRoom() {
        place(Transform(x = 200f, y = 300f, width = 160f, height = 60f))

        val bounds = compose.onNodeWithTag(OBJECT_MENU_TAG).getUnclippedBoundsInRoot()

        assertTrue(bounds.bottom <= 300.dp, "the menu is not above the object: ${bounds.bottom}")
    }

    @Test
    fun theMenuIsCentredOverTheObject() {
        place(Transform(x = 200f, y = 300f, width = 160f, height = 60f))

        val bounds = compose.onNodeWithTag(OBJECT_MENU_TAG).getUnclippedBoundsInRoot()

        val menuCentre = (bounds.left + bounds.right).value / 2f
        assertEquals(280f, menuCentre, absoluteTolerance = 1.5f, message = "object centre is 280")
    }

    /** At the top of the view there is nothing above, and a menu off-screen is no menu. */
    @Test
    fun theMenuDropsBelowTheObjectWhenThereIsNoRoomAbove() {
        place(Transform(x = 200f, y = 20f, width = 160f, height = 60f))

        val bounds = compose.onNodeWithTag(OBJECT_MENU_TAG).getUnclippedBoundsInRoot()

        assertTrue(bounds.top >= 80.dp, "the menu is not below the object: ${bounds.top}")
        assertTrue(bounds.top >= 0.dp)
    }

    @Test
    fun theMenuStaysOnScreenForAnObjectAtTheLeftEdge() {
        place(Transform(x = 0f, y = 300f, width = 40f, height = 60f))

        val bounds = compose.onNodeWithTag(OBJECT_MENU_TAG).getUnclippedBoundsInRoot()

        assertTrue(bounds.left >= 0.dp, "the menu hangs off the left: ${bounds.left}")
    }

    @Test
    fun theMenuStaysOnScreenForAnObjectAtTheRightEdge() {
        place(Transform(x = 560f, y = 300f, width = 35f, height = 60f))

        val bounds = compose.onNodeWithTag(OBJECT_MENU_TAG).getUnclippedBoundsInRoot()

        assertTrue(bounds.right <= 600.dp, "the menu hangs off the right: ${bounds.right}")
    }
}
