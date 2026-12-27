package com.example.noteapp.ui.note.text

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.text.TextEditor
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.platform.SystemClock
import com.example.noteapp.di.startApp
import com.example.noteapp.platform.DesktopFolders
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.koin.core.context.stopKoin

/** What is typed gets into the note once and whole, however the keyboard and the field are timed. */
class TypedTextTest {
    private val home: File = Files.createTempDirectory("typed").toFile()
    private val koin = startApp(DesktopFolders(false, home, { null })).koin
    private val note = koin.get<NoteStore>().create(NoteId("typed00000000000"), koin.get<SettingsStore>().actorId(), "Typed")
    private val block = note.document.addTextBlock(note.document.state.firstPage()!!)
    private val editor = TextEditor(note.document, block, SystemClock) {}
    private val typed = TypedText { editor }

    @AfterTest fun close() { note.close(); stopKoin() }

    private val text get() = note.document.state.richParagraphsOf(block).joinToString("\n") { it.text }

    private fun field(text: String, unfinished: IntRange? = null) =
        typed.changed(TextFieldValue(text, TextRange(text.length), unfinished?.let { TextRange(it.first, it.last + 1) }))

    @Test
    fun fastTypingBringsEachLetterOnce() {
        for (n in 1..5) field("Sinus".take(n))
        assertEquals("Sinus", text)
        // A letter with the same again before it, which has to be told from the same field shown twice.
        field("Sinuss"); field("Sinuss")
        assertEquals("Sinuss", text)
    }

    @Test
    fun afterARestTypingGoesOn() {
        field("ab")
        typed.rest()
        assertEquals("", typed.field.text)
        field("c")
        assertEquals("abc", text)
    }

    @Test
    fun aLetterMadeInTwoStrokesReplacesItsBeginning() {
        field("caf")
        field("caf´", unfinished = 3..3)
        assertEquals("caf´", text)
        field("café")
        assertEquals("café", text)
        field("café!")
        assertEquals("café!", text)
        // Some keyboards take back what they had finished.
        field("cafe")
        assertEquals("cafe", text)
    }

    @Test
    fun aKeyboardOnGlassCanAlwaysTakeALetterAway() {
        field("Sinus")
        typed.rest()
        val glass = TypedText("\n\n") { editor }
        fun show(text: String) = glass.changed(TextFieldValue(text, TextRange(text.length)))
        show("\n\nx"); show("\n\n"); show("\n")
        assertEquals("Sinu", text)
        show("")
        assertEquals("Sin", text)
        assertEquals("\n\n", glass.field.text, "something is there again for the next one")
        show("\n")
        glass.rest()
        show("\n\ne\nb")
        assertEquals("Sie\nb", text)
    }

    @Test
    fun aWordBeingWrittenIsNotLostWhenTheFieldGoes() {
        field("に", unfinished = 0..0)
        typed.rest()
        assertEquals("に", typed.field.text, "the keyboard is not done with it")
        field("にほ", unfinished = 0..1)
        typed.leave()
        field("x")
        assertEquals("にほx", text)
    }

    @Test
    fun aSelectionIsReplacedByWhatIsTyped() {
        field("old")
        editor.selectAll()
        field("oldn"); field("oldne")
        assertEquals("ne", text)
    }
}
