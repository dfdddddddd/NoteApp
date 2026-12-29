package com.example.noteapp.ui.system

import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.AppSheet
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class KeepFullscreenTest {

    @get:Rule
    val compose = createComposeRule()

    /** Which bars the window last opened asks Android to show while it has the focus. */
    private fun barsWantedBy(fullscreen: Boolean, content: @Composable () -> Unit): Int {
        compose.setContent { CompositionLocalProvider(LocalFullscreen provides fullscreen) { content() } }
        compose.waitForIdle()
        // One that cannot have the focus has no say: the tooltip of a sheet's handle is such a one.
        val windows: List<View> = compose.runOnIdle { WindowInspector.getGlobalWindowViews() }.filter {
            (it.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0
        }
        assertEquals(2, windows.size, "it did not open a window of its own")
        val wanted: Int = ReflectionHelpers.callInstanceMethod(windows.last().windowInsetsController, "getRequestedVisibleTypes")
        return wanted and WindowInsets.Type.systemBars()
    }

    @Composable private fun Sheet() = AppSheet(onDismiss = {}) { Text("eraser") }
    @Composable private fun Dialog() = AppDialog(onDismissRequest = {}, confirmButton = { Text("ok") })
    @Composable private fun Menu() = AppMenu(expanded = true, onDismiss = {}) { Text("row") }

    @Test
    fun aSheetKeepsTheBarsHidden() = assertEquals(0, barsWantedBy(true) { Sheet() })

    @Test
    fun aDialogKeepsTheBarsHidden() = assertEquals(0, barsWantedBy(true) { Dialog() })

    @Test
    fun aMenuKeepsTheBarsHidden() = assertEquals(0, barsWantedBy(true) { Menu() })

    @Test
    fun croppingAPictureKeepsTheBarsHidden() = assertEquals(0, barsWantedBy(true) {
        com.example.noteapp.ui.note.image.CropPictureDialog(com.example.noteapp.core.doc.ImageCrop.WHOLE, 0, { null }, {}, {})
    })

    @Test
    fun withFullscreenOffTheBarsStay() = assertEquals(WindowInsets.Type.systemBars(), barsWantedBy(false) { Sheet() })

    /** Anything that opens a window has to say so itself, and one that forgets looks fine in every other test. */
    @Test
    fun everythingThatOpensAWindowKeepsItFullscreen() {
        val opens = Regex("""(?<![A-Za-z])(ModalBottomSheet|BasicAlertDialog|AlertDialog|Dialog|DropdownMenu|ExposedDropdownMenu|Popup|DatePickerDialog)\(""")
        val keeps = Regex("""KeepFullscreen\(\)""")
        val sources = File("src").walk().filter { "Test" !in it.path }.filter { it.extension == "kt" && it.name !in setOf("FullscreenEffect.kt", "SystemWindow.kt") && !Regex("skikoMain|desktopMain").containsMatchIn(it.path) }.toList()
        assertTrue(sources.size > 50)
        val opened = sources.associate { it.name to opens.findAll(it.readText()).count() }.filterValues { it > 0 }
        val kept = sources.associate { it.name to keeps.findAll(it.readText()).count() }.filterValues { it > 0 }
        assertEquals(opened, kept)
        assertEquals(6, opened.values.sum(), "a new kind of window: open it here too")
    }
}
