package com.example.noteapp.ui.note.tools

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * Choosing a table's shape before it is made.
 *
 * The content rather than the sheet, because a modal bottom sheet composes into its own window
 * and Robolectric does not put one up - a test of the whole sheet can only assert that nothing
 * appeared. What is worth testing is here either way: the steppers, their limits, and that the
 * button reports the numbers on screen rather than the ones it was opened with.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class TableInsertSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private var inserted: Pair<Int, Int>? = null
    private var dismissed = 0

    private fun sheet(rows: Int = 3, columns: Int = 3) {
        compose.setContent {
            TableInsertSheetContent(
                onInsert = { r, c -> inserted = r to c },
                onDismiss = { dismissed += 1 },
                initialRows = rows,
                initialColumns = columns,
            )
        }
    }

    @Test
    fun theDefaultShapeIsInsertedWithoutTouchingAnything() {
        sheet()

        compose.onNodeWithTag(TABLE_INSERT_TAG).performClick()

        assertEquals(3 to 3, inserted)
    }

    @Test
    fun theSteppersChooseTheShape() {
        sheet()

        repeat(2) { compose.onNodeWithTag(TABLE_ROWS_MORE_TAG).performClick() }
        compose.onNodeWithTag(TABLE_COLUMNS_FEWER_TAG).performClick()
        compose.onNodeWithTag(TABLE_INSERT_TAG).performClick()

        assertEquals(5 to 2, inserted)
    }

    /** The button says what it is about to do, which is also how the sheet is read at a glance. */
    @Test
    fun theButtonNamesTheShape() {
        sheet(rows = 2, columns = 4)

        compose.onNodeWithText("Insert 2x4").assertExists()
    }

    @Test
    fun aTableCannotBeAskedForWithNoRowsOrNoColumns() {
        sheet(rows = 1, columns = 1)

        compose.onNodeWithTag(TABLE_ROWS_FEWER_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(TABLE_COLUMNS_FEWER_TAG).assertIsNotEnabled()

        compose.onNodeWithTag(TABLE_INSERT_TAG).performClick()
        assertEquals(1 to 1, inserted)
    }

    @Test
    fun cancellingInsertsNothing() {
        sheet()

        compose.onNodeWithText("Cancel").performClick()

        assertEquals(null, inserted)
        assertEquals(1, dismissed)
    }
}
