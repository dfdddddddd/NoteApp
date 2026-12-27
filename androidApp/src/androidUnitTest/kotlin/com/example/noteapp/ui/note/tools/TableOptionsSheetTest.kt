package com.example.noteapp.ui.note.tools

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.text.TableSpec
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A table's own options: the lock, the colours, the grid lines, the two exports.
 *
 * The content rather than the sheet, for the reason [TableInsertSheetTest] gives: a modal bottom
 * sheet composes into a window Robolectric does not put up.
 */
@RunWith(RobolectricTestRunner::class)
// A tall window: the sheet is a page of settings and two rows of swatches, and Robolectric's
// default 320x470 dp screen leaves the export buttons off the bottom of it.
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1400dp")
class TableOptionsSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private var changes = mutableListOf<TableSpec>()
    private var locks = mutableListOf<Boolean>()
    private var pngExports = 0
    private var sheetExports = 0
    private var dismissals = 0

    private fun sheet(spec: TableSpec = TableSpec.of(2, 3), locked: Boolean = false) {
        compose.setContent {
            TableOptionsSheetContent(
                spec = spec,
                locked = locked,
                onChange = { changes += it },
                onLockedChange = { locks += it },
                onExportPng = { pngExports += 1 },
                onExportSpreadsheet = { sheetExports += 1 },
                onDismiss = { dismissals += 1 },
            )
        }
    }

    @Test
    fun theLockSwitchReportsBothWays() {
        sheet(locked = false)
        compose.onNodeWithTag(TABLE_LOCK_SWITCH_TAG).assertIsOff().performClick()
        assertEquals(listOf(true), locks)
    }

    @Test
    fun aLockedTableShowsItsLockOn() {
        sheet(locked = true)

        compose.onNodeWithTag(TABLE_LOCK_SWITCH_TAG).assertIsOn()
    }

    /**
     * A locked table's other settings are visible but inert.
     *
     * Hiding them would read as a bug - the settings were there a moment ago - and the reason
     * they cannot be used is the switch directly above them.
     */
    @Test
    fun aLockedTablesOtherSettingsAreInert() {
        sheet(locked = true)

        compose.onNodeWithTag(TABLE_HEADER_SWITCH_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(TABLE_GRID_SWITCH_TAG).assertIsNotEnabled()
        assertTrue(changes.isEmpty())
    }

    @Test
    fun theHeaderRowAndGridLinesAreSettable() {
        sheet(TableSpec.of(2, 3).copy(headerRow = false, innerBorders = true))

        compose.onNodeWithTag(TABLE_HEADER_SWITCH_TAG).performClick()
        compose.onNodeWithTag(TABLE_GRID_SWITCH_TAG).performClick()

        assertEquals(2, changes.size)
        assertTrue(changes[0].headerRow, "the header row should have been turned on")
        assertTrue(!changes[1].innerBorders, "grid lines should have been turned off")
    }

    @Test
    fun aBorderColourCanBeChosenFromTheFullPalette() {
        sheet()

        // The second swatch in the row, whichever colour that is: what matters is that picking
        // one reports a border colour and changes nothing else.
        compose.onNodeWithTag("$TABLE_BORDER_SWATCHES_TAG-1").performClick()

        val change = assertNotNull(changes.lastOrNull())
        assertEquals(TableSpec.of(2, 3).columnWidthsPoints, change.columnWidthsPoints)
        assertTrue(change.borderColor != TableSpec().borderColor, "the border colour is unchanged")
    }

    /**
     * Choosing a header fill turns the header row on.
     *
     * A fill nobody can see is not a choice; without this the user picks a colour and nothing
     * happens, which reads as the swatch being broken.
     */
    @Test
    fun pickingAHeaderFillTurnsTheHeaderRowOn() {
        sheet(TableSpec.of(2, 3).copy(headerRow = false))

        // Index 0 is the "none" swatch, so index 1 is the first real colour.
        compose.onNodeWithTag("$TABLE_HEADER_SWATCHES_TAG-1").performClick()

        val change = assertNotNull(changes.lastOrNull())
        assertNotNull(change.headerFill)
        assertTrue(change.headerRow)
    }

    @Test
    fun theNoneSwatchClearsTheHeaderFill() {
        sheet(TableSpec.of(2, 3).copy(headerFill = ArgbColor.of(0xFF, 0x10, 0x20, 0x30)))

        compose.onNodeWithTag("$TABLE_HEADER_SWATCHES_TAG-0").performClick()

        assertNull(assertNotNull(changes.lastOrNull()).headerFill)
    }

    @Test
    fun theTableCanBeExportedAsAPicture() {
        sheet()

        compose.onNodeWithTag(TABLE_EXPORT_PNG_TAG).performClick()

        assertEquals(1, pngExports)
        // The share sheet is about to cover the screen, so this one gets out of the way first.
        assertEquals(1, dismissals)
    }

    @Test
    fun theTableCanBeExportedAsASpreadsheet() {
        sheet()

        compose.onNodeWithTag(TABLE_EXPORT_XLSX_TAG).performClick()

        assertEquals(1, sheetExports)
        assertEquals(1, dismissals)
    }

    @Test
    fun thePaletteIsLongerThanAHandfulOfSwatches() {
        sheet()

        // Reaching a late swatch at all is the assertion: a short row cannot scroll to it.
        compose.onNodeWithTag(TABLE_BORDER_SWATCHES_TAG).performScrollToIndex(40)
        compose.onNodeWithTag("$TABLE_BORDER_SWATCHES_TAG-40").performClick()

        assertNotNull(changes.lastOrNull())
    }
}
