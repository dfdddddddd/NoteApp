package com.example.noteapp.ui.note.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PageSize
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The handles that move and resize a text box or a table.
 *
 * Composition and layout both run under Robolectric, so where a handle ends up and what a drag
 * reports are both measurable; how any of it looks is not. The arithmetic a drag turns into is in
 * `ObjectDrag` and tested there - what is tested here is the wiring: that the handle exists for
 * the right object, that a drag reaches the right call, and that the pixels a finger moves become
 * the points the document is written in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class TextObjectHandlesTest {

    @get:Rule
    val compose = createComposeRule()

    private val boxId = ObjectId("box00000000001")
    private val tableId = ObjectId("table00000001")

    private val page = PlacedPage(
        id = ObjectId("page000000001"),
        index = 0,
        size = PageSize.of(com.example.noteapp.core.doc.PaperFormat.A4),
        originX = 0f,
        originY = 0f,
        rect = RectPt(0f, 0f, 595f, 842f),
        background = BackgroundSpec.BLANK,
    )

    private var locks = mutableListOf<Pair<ObjectId, Boolean>>()
    private var optionsOpened = mutableListOf<ObjectId>()
    private var transforms = mutableListOf<Pair<ObjectId, Transform>>()
    private var columnWidths = mutableListOf<Triple<ObjectId, Int, Float>>()
    private var rowHeights = mutableListOf<Triple<ObjectId, Int, Float>>()
    private var dragKeys = mutableListOf<String>()

    private fun actions() = TextObjectActions(
        beginDrag = { "drag-${dragKeys.size}".also { dragKeys += it } },
        setTransform = { id, transform, _ -> transforms += id to transform },
        setColumnWidth = { id, column, points, _ -> columnWidths += Triple(id, column, points) },
        setRowMinHeight = { id, row, points, _ -> rowHeights += Triple(id, row, points) },
        setLocked = { id, locked -> locks += id to locked },
        openTableOptions = { optionsOpened += it },
    )

    private val box = Transform(x = 60f, y = 60f, width = 140f, height = 80f)

    private fun editedBox(locked: Boolean = false) = EditedTextObject(
        id = boxId,
        page = page,
        transform = box,
        outer = box.bounds,
        spec = null,
        rowHeightsPoints = emptyList(),
        locked = locked,
    )

    private fun editedTable(
        columns: Int = 2,
        rows: Int = 2,
        locked: Boolean = false,
    ) = EditedTextObject(
        id = tableId,
        page = page,
        transform = Transform(x = 40f, y = 40f),
        outer = RectPt(40f, 40f, 40f + 60f * columns, 40f + 30f * rows),
        spec = TableSpec(
            columnWidthsPoints = List(columns) { 60f },
            rowCount = rows,
        ),
        rowHeightsPoints = List(rows) { 30f },
        locked = locked,
    )

    /** Scale 1 and no offset, so a page point is a pixel and the arithmetic is readable. */
    private fun handles(edited: EditedTextObject?, scale: Float = 1f) {
        compose.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                TextObjectHandles(
                    edited = edited,
                    viewportOf = { Viewport(scale = scale, offsetXPx = 0f, offsetYPx = 0f) },
                    actions = actions(),
                )
            }
        }
    }

    @Test
    fun aPageBodyHasNoHandlesBecauseItIsThePage() {
        handles(null)

        compose.onNodeWithTag(MOVE_HANDLE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(RESIZE_HANDLE_TAG).assertDoesNotExist()
    }

    @Test
    fun aTextBoxGetsAMoveHandleAndAResizeHandle() {
        handles(editedBox())

        compose.onNodeWithTag(MOVE_HANDLE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(RESIZE_HANDLE_TAG).assertIsDisplayed()
        compose.onNodeWithTag("$COLUMN_HANDLE_TAG-0").assertDoesNotExist()
    }

    @Test
    fun draggingTheMoveHandleMovesTheBox() {
        handles(editedBox())

        compose.onNodeWithTag(MOVE_HANDLE_TAG).performTouchInput {
            down(center)
            moveBy(Offset(30f, 20f))
            moveBy(Offset(30f, 20f))
            up()
        }

        val last = assertNotNull(transforms.lastOrNull())
        assertEquals(boxId, last.first)
        assertTrue(last.second.x > box.x + 40f, "moved too little: ${last.second}")
        assertTrue(last.second.y > box.y + 25f, "moved too little: ${last.second}")
        assertEquals(box.width, last.second.width, "a move must not resize")
    }

    /**
     * A drag is reported in points, so the same finger travel moves a box further when zoomed out.
     *
     * The sign of this is easy to invert - dividing where you should multiply makes a zoomed-in
     * drag fly off the page - and it is invisible in a review.
     */
    @Test
    fun aDragAtHalfZoomMovesTwiceAsFarInThePage() {
        handles(editedBox(), scale = 0.5f)

        compose.onNodeWithTag(MOVE_HANDLE_TAG).performTouchInput {
            down(center)
            moveBy(Offset(50f, 0f))
            moveBy(Offset(50f, 0f))
            up()
        }

        val last = assertNotNull(transforms.lastOrNull())
        assertTrue(
            last.second.x > box.x + 150f,
            "100 px at half zoom is 200 points, got ${last.second.x - box.x}",
        )
    }

    @Test
    fun draggingTheResizeHandleWidensTheBoxWithoutMovingIt() {
        handles(editedBox())

        compose.onNodeWithTag(RESIZE_HANDLE_TAG).performTouchInput {
            down(center)
            moveBy(Offset(25f, 15f))
            moveBy(Offset(25f, 15f))
            up()
        }

        val last = assertNotNull(transforms.lastOrNull())
        assertEquals(box.x, last.second.x, "the top-left corner should not move")
        assertEquals(box.y, last.second.y)
        assertTrue(last.second.width > box.width + 30f, "did not widen: ${last.second}")
        assertTrue(last.second.height > box.height + 15f, "did not grow: ${last.second}")
    }

    @Test
    fun aTableGetsAHandlePerColumnAndRowBorder() {
        handles(editedTable(columns = 3, rows = 2))

        compose.onNodeWithTag("$COLUMN_HANDLE_TAG-0").assertIsDisplayed()
        compose.onNodeWithTag("$COLUMN_HANDLE_TAG-2").assertIsDisplayed()
        compose.onNodeWithTag("$COLUMN_HANDLE_TAG-3").assertDoesNotExist()
        compose.onNodeWithTag("$ROW_HANDLE_TAG-1").assertIsDisplayed()
        compose.onNodeWithTag("$ROW_HANDLE_TAG-2").assertDoesNotExist()
    }

    @Test
    fun draggingAColumnBorderSetsThatColumnsWidth() {
        handles(editedTable())

        // Generous, because the first few pixels of any drag are eaten by the touch slop.
        compose.onNodeWithTag("$COLUMN_HANDLE_TAG-0").performTouchInput {
            down(center)
            moveBy(Offset(40f, 0f))
            moveBy(Offset(40f, 0f))
            up()
        }

        val last = assertNotNull(columnWidths.lastOrNull())
        assertEquals(tableId, last.first)
        assertEquals(0, last.second)
        assertTrue(last.third > 100f, "the column should have grown from 60: ${last.third}")
    }

    @Test
    fun draggingARowBorderSetsThatRowsLeastHeight() {
        handles(editedTable())

        compose.onNodeWithTag("$ROW_HANDLE_TAG-1").performTouchInput {
            down(center)
            moveBy(Offset(0f, 40f))
            moveBy(Offset(0f, 40f))
            up()
        }

        val last = assertNotNull(rowHeights.lastOrNull())
        assertEquals(1, last.second)
        assertTrue(last.third > 70f, "the row should have grown from 30: ${last.third}")
    }

    /** Every drag gets its own coalesce key, so two moves are two undo steps. */
    @Test
    fun eachDragAsksForItsOwnUndoStep() {
        handles(editedBox())

        repeat(2) {
            compose.onNodeWithTag(MOVE_HANDLE_TAG).performTouchInput {
                down(center)
                moveBy(Offset(20f, 0f))
                moveBy(Offset(20f, 0f))
                up()
            }
        }

        assertEquals(2, dragKeys.size)
        assertEquals(dragKeys.distinct().size, dragKeys.size, "two drags shared one undo step")
    }

    // ------------------------------------------------------------------ locking

    /**
     * A locked object keeps its menu and loses its handles, so it can always be unlocked.
     *
     * The padlock used to be a chip of its own; it is the menu's Lock item now. What has not
     * changed is the reason it must stay reachable on a locked object: a lock you cannot undo from
     * the thing itself is a trap.
     */
    @Test
    fun aLockedObjectKeepsItsMenuButLosesEveryHandle() {
        handles(editedBox(locked = true))

        compose.onNodeWithTag(OBJECT_MENU_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MOVE_HANDLE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(RESIZE_HANDLE_TAG).assertDoesNotExist()
    }

    @Test
    fun aLockedTableHasNoColumnOrRowHandlesEither() {
        handles(editedTable(columns = 3, rows = 2, locked = true))

        compose.onNodeWithTag("$COLUMN_HANDLE_TAG-0").assertDoesNotExist()
        compose.onNodeWithTag("$ROW_HANDLE_TAG-0").assertDoesNotExist()
        compose.onNodeWithTag(TABLE_OPTIONS_TAG).assertIsDisplayed()
        compose.onNodeWithTag(OBJECT_MENU_TAG).assertIsDisplayed()
    }

    // ------------------------------------------------------------------ table options

    /** "Only lock on the text box": a box has nothing else to set, so it gets no options chip. */
    @Test
    fun onlyATableOffersOptions() {
        handles(editedBox())
        compose.onNodeWithTag(TABLE_OPTIONS_TAG).assertDoesNotExist()
    }

    @Test
    fun aTablesOptionsChipOpensItsOwnOptions() {
        handles(editedTable())

        compose.onNodeWithTag(TABLE_OPTIONS_TAG).performClick()

        assertEquals(listOf(tableId), optionsOpened)
    }

    // ------------------------------------------------------------------ a drag after a drag

    /**
     * The second drag starts where the first one ended.
     *
     * Every other test here feeds the handles one fixed object, which is exactly why this was
     * missed: the real editor re-reads the object after each write, and the handle's gesture used
     * the object it had been *first composed* with, so a second drag measured from the original
     * position and the box jumped back. The harness here does what the editor does - it applies
     * each reported transform to the object it then shows.
     */
    @Test
    fun aSecondDragContinuesFromWhereTheFirstEnded() {
        var shown by androidx.compose.runtime.mutableStateOf(editedBox())
        compose.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                TextObjectHandles(
                    edited = shown,
                    viewportOf = { Viewport(scale = 1f) },
                    actions = TextObjectActions(
                        beginDrag = { "drag-${dragKeys.size}".also { dragKeys += it } },
                        setTransform = { id, transform, _ ->
                            transforms += id to transform
                            shown = EditedTextObject(
                                id = id,
                                page = page,
                                transform = transform,
                                outer = transform.bounds,
                                spec = null,
                                rowHeightsPoints = emptyList(),
                            )
                        },
                        setColumnWidth = { _, _, _, _ -> },
                        setRowMinHeight = { _, _, _, _ -> },
                    ),
                )
            }
        }

        compose.onNodeWithTag(MOVE_HANDLE_TAG).performTouchInput {
            down(center); moveBy(Offset(40f, 0f)); moveBy(Offset(40f, 0f)); up()
        }
        val afterFirst = assertNotNull(transforms.lastOrNull()).second.x
        assertTrue(afterFirst > box.x + 50f, "the first drag did not move it: $afterFirst")

        compose.onNodeWithTag(MOVE_HANDLE_TAG).performTouchInput {
            down(center); moveBy(Offset(40f, 0f)); moveBy(Offset(40f, 0f)); up()
        }
        val afterSecond = transforms.last().second.x

        assertTrue(
            afterSecond > afterFirst + 50f,
            "the second drag started over: first ended at $afterFirst, second at $afterSecond",
        )
    }

    // ------------------------------------------------------------------ a picture's handles

    private val photo = Transform(x = 60f, y = 60f, width = 200f, height = 100f)

    private fun editedPicture(locked: Boolean = false) = EditedTextObject(
        id = ObjectId("img0000000001"),
        page = page,
        transform = photo,
        outer = photo.bounds,
        spec = null,
        rowHeightsPoints = emptyList(),
        locked = locked,
        isImage = true,
    )

    private fun drag(tag: String, dx: Float, dy: Float) {
        compose.onNodeWithTag(tag).performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(dx / 4f, dy / 4f)) }
            up()
        }
    }

    @Test
    fun aPictureHasACornerAndTwoSideHandles() {
        handles(editedPicture())

        compose.onNodeWithTag(RESIZE_HANDLE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(WIDTH_HANDLE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(HEIGHT_HANDLE_TAG).assertIsDisplayed()
    }

    @Test
    fun aTextBoxHasNoSideHandles() {
        handles(editedBox())

        compose.onNodeWithTag(WIDTH_HANDLE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(HEIGHT_HANDLE_TAG).assertDoesNotExist()
    }

    @Test
    fun pullingTheRightSideWidensAPictureOnly() {
        handles(editedPicture())

        drag(WIDTH_HANDLE_TAG, 80f, 30f)

        val last = assertNotNull(transforms.lastOrNull()).second
        assertTrue(last.width > photo.width + 40f, "did not widen: $last")
        assertEquals(photo.height, last.height, "the height changed")
        assertEquals(photo.x to photo.y, last.x to last.y)
    }

    @Test
    fun pullingTheBottomMakesAPictureTallerOnly() {
        handles(editedPicture())

        drag(HEIGHT_HANDLE_TAG, 30f, 80f)

        val last = assertNotNull(transforms.lastOrNull()).second
        assertTrue(last.height > photo.height + 40f, "did not grow: $last")
        assertEquals(photo.width, last.width, "the width changed")
    }

    @Test
    fun theCornerKeepsAPicturesProportions() {
        handles(editedPicture())

        drag(RESIZE_HANDLE_TAG, 100f, 10f)

        val last = assertNotNull(transforms.lastOrNull()).second
        assertTrue(last.width > photo.width + 40f)
        assertEquals(2f, last.width / last.height, 0.01f, "the corner stretched the picture: $last")
    }

    @Test
    fun aLockedPictureHasNoHandlesAtAll() {
        handles(editedPicture(locked = true))

        compose.onNodeWithTag(RESIZE_HANDLE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(WIDTH_HANDLE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(HEIGHT_HANDLE_TAG).assertDoesNotExist()
    }
}
