package com.example.noteapp.ui.note.canvas

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.InkTiles
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.ui.note.ink.InkPictures
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** That the canvas draws again when a picture is there for it, and holds none once it is gone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkPicturesOnSurfaceTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val waiting = ArrayDeque<Runnable>()
    private val pictures = InkPictures(
        painting = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += block }
        },
        limits = InkTiles.Limits(dense = 60, smooth = 59, few = 10, tilePixels = 64, smallestOverview = 32, largestOverview = 32, settleMillis = 0, restMillis = 0),
        tellOn = { it() },
    )

    @Test
    fun theCanvasDrawsAgainForItsPicturesAndLetsThemGo() {
        val f = CanvasInputFixture(pictures = pictures)
        repeat(80) { f.committer.commitStroke(f.pageIds[0], StrokePoints(FloatArray(9) { i -> 20f + i * 9 + it }, FloatArray(9) { _ -> 10f + it * 3 }), BrushSpec.DEFAULT_BALLPOINT) }
        var isOpen by mutableStateOf(true)
        val view = CanvasViewportState()
        compose.setContent {
            NoteAppTheme {
                if (isOpen) CanvasSurface(
                    f.layout, f.controller, f.selection, view, RulerState(), {}, AppSettings(), {}, {}, {}, modifier = Modifier.size(300.dp),
                )
            }
        }
        fun frame() {
            compose.runOnUiThread { compose.activity.window.decorView.let { it.draw(Canvas(Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888))) } }
            while (true) (waiting.removeFirstOrNull() ?: break).run()
            compose.waitForIdle()
        }
        frame()
        repeat(4) { frame() }
        assertTrue(pictures.bytes >= 64 * 64 * 4, "${pictures.bytes}")

        // Nothing changes now but that a picture is there.
        val canvas = compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0).let { (it as ViewGroup).getChildAt(0) }
        assertFalse(canvas.isDirty)
        compose.runOnUiThread { pictures.onReady() }
        compose.waitForIdle()
        assertTrue(canvas.isDirty, "the canvas is not drawn again for a picture that is there")

        compose.activity.application.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(0, pictures.bytes, "kept while the app is not looked at")

        pictures.onReady()
        repeat(4) { frame() }
        assertTrue(pictures.bytes > 0)
        isOpen = false
        compose.waitForIdle()
        assertEquals(0, pictures.bytes, "kept after the note was closed")
    }
}
