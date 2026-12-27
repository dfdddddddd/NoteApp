package com.example.noteapp.ui.note.text

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPdfPages
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.background
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setPageBackground
import com.example.noteapp.core.doc.withPaperColor
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** Typed text nobody coloured can be read on whatever paper it is on, page by page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextOnPaperTest {
    private val f = CanvasInputFixture(withText = true)
    private val text = f.textController!!
    private val navy = PaperColors.PRESETS.single { it.name == "Navy" }.color

    private fun layout() = CanvasLayout.of(
        mode = CanvasMode.PAGED,
        pages = f.note.state.pages().map { PageDescriptor(it, f.pageSize, f.note.state.background(it)) },
        navigation = PageNavigation.CONTINUOUS_VERTICAL,
    )

    private fun type(page: ObjectId): ObjectId =
        f.note.document.addTextBox(page, RectPt(50f, 50f, 300f, 100f), initial = RichParagraph.of("Words"))

    private fun colourOn(page: ObjectId): ArgbColor {
        val frame = text.frames.framesOn(page).single()
        assertEquals(frame.ink, frame.layout.lines.first().segments.first().style.color, "the caret is not the colour of the text")
        return frame.ink
    }

    @Test
    fun eachPageIsReadableOnItsOwnPaper() {
        val (white, dark) = f.pageIds
        type(white)
        type(dark)
        f.note.document.setPageBackground(dark, BackgroundSpec.BLANK.withPaperColor(navy))
        text.sync(layout())
        assertEquals(ArgbColor.BLACK, colourOn(white))
        assertEquals(PaperColors.TEXT_ON_DARK, colourOn(dark))

        text.setDarkPaper(true)
        text.sync(layout())
        assertEquals(PaperColors.TEXT_ON_DARK, colourOn(white), "white paper is dark in a dark theme")

        f.note.document.setPageBackground(white, BackgroundSpec.BLANK.withPaperColor(ArgbColor.parse("#FFF3B0")))
        text.sync(layout())
        assertEquals(ArgbColor.BLACK, colourOn(white), "yellow paper is yellow in a dark theme")
    }

    @Test
    fun anImportedPdfPageIsWhiteInADarkThemeAndSoItsTextIsDark() {
        val page = f.note.document.addPdfPages("a.pdf", listOf(f.pageSize)).single()
        type(page)
        text.setDarkPaper(true)
        text.sync(layout())
        assertEquals(ArgbColor.BLACK, colourOn(page))
    }

    @Test
    fun theHeadingRowOfATableIsReadOnItsOwnFill() {
        val page = f.pageIds.first()
        f.note.document.addTable(page, RectPt(50f, 200f, 350f, 300f), TableSpec.DEFAULT.copy(headerRow = true))
        text.setDarkPaper(true)
        text.sync(layout())
        val cells = text.frames.tablesOn(page).single().cells
        assertEquals(ArgbColor.BLACK, cells.first { it.position.row == 0 }.frame.ink)
        assertEquals(PaperColors.TEXT_ON_DARK, cells.first { it.position.row == 1 }.frame.ink)
    }

    @Test
    fun aPictureOfATableIsOnThePaperOfItsPageWhateverTheTheme() {
        val (white, dark) = f.pageIds
        val table = f.note.document.addTable(white, RectPt(50f, 200f, 350f, 300f))
        val onNavy = f.note.document.addTable(dark, RectPt(50f, 200f, 350f, 300f))
        f.note.document.setPageBackground(dark, BackgroundSpec.BLANK.withPaperColor(navy))
        text.setDarkPaper(true)
        text.sync(layout())

        val (placed, paper) = text.tableOnItsPaper(table, layout())!!
        assertEquals(ArgbColor.WHITE, paper)
        assertEquals(ArgbColor.BLACK, placed.cells.last().frame.ink)
        val (placedDark, darkPaper) = text.tableOnItsPaper(onNavy, layout())!!
        assertEquals(navy, darkPaper)
        assertEquals(PaperColors.TEXT_ON_DARK, placedDark.cells.last().frame.ink)
    }
}
