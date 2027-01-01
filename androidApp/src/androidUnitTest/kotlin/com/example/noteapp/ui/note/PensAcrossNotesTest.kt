package com.example.noteapp.ui.note

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.library.LibraryFixture
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** There is one set of pens for every open note, and what is set stays set. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class PensAcrossNotesTest {
    private val library = LibraryFixture()

    @After
    fun close() = library.close()

    private fun waitFor(what: String, condition: () -> Boolean) {
        repeat(1_000) {
            library.idle()
            if (condition()) return
            Thread.sleep(5)
        }
        error("never: $what")
    }

    private fun open(n: Int) = library.editor(library.note(n, "Note $n")).also { editor -> waitFor("note $n open") { editor.inkController != null && !editor.state.value.loading } }

    /** As the app finds them when it is started again. */
    private fun kept() = SettingsStore(FileSystem.SYSTEM, library.directory.toOkioPath() / SettingsStore.FILE_NAME).load().tools

    private fun NoteEditorViewModel.write() {
        val brush = (state.value.tool as Tool.Pen).brush
        val page = state.value.pages.first().id
        inkController!!.committer.commitStroke(page, com.example.noteapp.core.format.StrokePoints(FloatArray(20) { it * 3f }, FloatArray(20) { 50f }), brush)
        inkController!!.onCommitted()
    }

    @Test
    fun aPenSetInOneNoteIsNotPutBackByAnother() {
        val first = open(1)
        val second = open(2)
        waitFor("pages") { second.state.value.pages.isNotEmpty() }
        first.updateActiveBrush(first.state.value.activeBrush.copy(pressureResponse = 0.9f, tiltResponse = 0.4f, sizePoints = 7f))
        waitFor("kept") { kept().activePen.pressureResponse == 0.9f }

        // Only a colour just used is new here.
        second.write()
        waitFor("colour kept") { kept().recentColors.isNotEmpty() }

        assertEquals(listOf(0.9f, 0.4f, 7f), kept().activePen.let { listOf(it.pressureResponse, it.tiltResponse, it.sizePoints) })
    }

    @Test
    fun aPenSetInOneNoteIsSetInEveryOpenOneAtOnce() {
        val first = open(1)
        val second = open(2)
        first.updateActiveBrush(first.state.value.activeBrush.copy(pressureResponse = 0.9f))
        waitFor("told") { second.state.value.activeBrush.pressureResponse == 0.9f }
        assertEquals(0.9f, (second.inkController!!.tool as Tool.Pen).brush.pressureResponse)
        first.updateEraser(first.state.value.palette.eraser.copy(sizePoints = 70f))
        first.updateTape(first.state.value.palette.tape.copy(widthPoints = 44f))
        waitFor("told of both") { second.inkController!!.palette.let { it.eraser.sizePoints == 70f && it.tape.widthPoints == 44f } }
    }

    @Test
    fun whichPenIsInHandStaysEachNotesOwn() {
        val first = open(1)
        val second = open(2)
        first.selectPen("default2")
        library.idle()
        second.updateEraser(second.state.value.palette.eraser.copy(sizePoints = 70f))
        waitFor("told") { first.state.value.palette.eraser.sizePoints == 70f }
        assertEquals(PenKind.FOUNTAIN, first.state.value.activeBrush.pen)
        assertEquals(PenKind.BALLPOINT, second.state.value.activeBrush.pen)
    }

    @Test
    fun aSliderDraggedQuicklyEndsWhereItWasLetGo() {
        val editor = open(1)
        repeat(300) { editor.updateActiveBrush(editor.state.value.activeBrush.copy(pressureResponse = it / 299f)) }
        editor.updateActiveBrush(editor.state.value.activeBrush.copy(color = ArgbColor.of(0xFF, 1, 2, 3)))
        waitFor("kept") { kept().activePen.color == ArgbColor.of(0xFF, 1, 2, 3) }
        Thread.sleep(200)
        library.idle()
        assertEquals(1f, kept().activePen.pressureResponse)
        assertEquals(1f, editor.state.value.activeBrush.pressureResponse)
    }

    @Test
    fun aPenThatWasAnotherKindComesBackAsItWas() {
        val editor = open(1)
        editor.updateActiveBrush(editor.state.value.activeBrush.copy(sizePoints = 5f, pressureResponse = 0.8f, smoothing = 0.1f))
        editor.changePenKind(PenKind.PENCIL)
        assertEquals(BrushSpec.of(PenKind.PENCIL), editor.state.value.activeBrush)
        editor.updateActiveBrush(editor.state.value.activeBrush.copy(tiltResponse = 0.7f))
        editor.changePenKind(PenKind.BALLPOINT)
        assertEquals(listOf(5f, 0.8f, 0.1f), editor.state.value.activeBrush.let { listOf(it.sizePoints, it.pressureResponse, it.smoothing) })
        waitFor("kept") { kept().activePen.sizePoints == 5f }
        editor.changePenKind(PenKind.PENCIL)
        assertEquals(0.7f, editor.state.value.activeBrush.tiltResponse)
        editor.resetPen()
        assertEquals(BrushSpec.of(PenKind.PENCIL), editor.state.value.activeBrush)
        assertTrue(editor.state.value.tool is Tool.Pen)
    }
}
