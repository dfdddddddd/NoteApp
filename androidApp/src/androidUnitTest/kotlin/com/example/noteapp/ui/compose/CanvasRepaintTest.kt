package com.example.noteapp.ui.compose

import android.view.MotionEvent
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.GestureSettings
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.canvas.CanvasViewportState
import com.example.noteapp.ui.note.canvas.NoteCanvas
import com.example.noteapp.ui.theme.NoteAppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What reaches the canvas when the text changes, and what does not.
 *
 * ## The bug this exists for, and the correction it forced
 *
 * Reported from a device: typing worked perfectly and was invisible. The letters appeared the
 * moment any toolbar button was toggled - either direction, which is the tell.
 *
 * The first explanation was that Compose *skipped* the canvas on a keystroke, every argument it
 * took being unchanged. These tests say that is **wrong**: the canvas is composed again whenever
 * its parent is, and the parent recomposes on every keystroke because the view model's state
 * changed. So composition was never what was missing.
 *
 * What was missing is one level further in. `Canvas { ... }` is a draw lambda hung on the modifier
 * chain, and Compose memoises a lambda whose captures have not changed - which leaves the draw
 * node untouched and the drawing never invalidated. The surfaces recomposed, re-read nothing, and
 * drew nothing. A toolbar toggle changed `settings` or `ruler`, both captured by that lambda, so
 * it was rebuilt and the whole backlog of letters appeared at once.
 *
 * That is why the fix reads `textRevision` *inside* the draw block rather than merely taking it as
 * a parameter. The parameter makes the composition happen; the read inside the lambda is what
 * makes the drawing happen, and it was the part written as belt-and-braces that turned out to be
 * load-bearing.
 *
 * ## What can be observed here, and what cannot
 *
 * Robolectric runs composition and layout but **never the draw phase** - `captureToImage` times
 * out waiting for a frame no display produces, and forcing `View.draw` would redraw everything
 * regardless of invalidation, which is exactly the distinction that matters. So these tests pin
 * the composition half of the mechanism; `TextLayerDrawTest` goes at the drawing directly, without
 * Compose, where it can be looked at.
 *
 * Both surfaces bring the text layer up to date once per composition pass, and
 * `NoteTextController.syncPasses` counts that - the same kind of counter the ink path cache has
 * carried for its hits and misses since milestone 2.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
// Real Skia, so the text layer measures and draws rather than quietly doing nothing.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CanvasRepaintTest {

    @get:Rule
    val compose = createComposeRule()

    /** A note with a page, one stroke to draw, and the typed-text stack wired up. */
    private fun fixture(): CanvasInputFixture {
        val f = CanvasInputFixture(withText = true)
        // One committed stroke, so the ink path cache is asked for something on every draw.
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, 100f, 100f, 300f, 260f)
        return f
    }

    /** Composition passes the canvas has been through. See the class comment. */
    private val CanvasInputFixture.canvasPasses: Int
        get() = textController!!.syncPasses

    @Test
    fun aTextRevisionChangeReachesTheCanvas() {
        val f = fixture()
        var revision by mutableIntStateOf(0)
        val viewportState = CanvasViewportState()

        compose.setContent {
            NoteAppTheme {
                NoteCanvas(
                    layout = f.layout,
                    controller = f.controller,
                    selection = f.selection,
                    viewportState = viewportState,
                    ruler = RulerState(),
                    onRulerChange = {},
                    settings = AppSettings(),
                    // The Compose path: the front-buffered one needs a real surface.
                    lowLatency = false,
                    onMultiFingerTap = {},
                    onStylusCommand = {},
                    onGestureActive = {},
                    onLowLatencyUnavailable = {},
                    text = f.textBinding,
                    textRevision = revision,
                    modifier = Modifier.size(400.dp),
                )
            }
        }
        compose.waitForIdle()
        val afterFirstPass = f.canvasPasses
        assertTrue(afterFirstPass > 0, "the canvas should have composed at least once")

        // Exactly what a keystroke does: the view model bumps this, and nothing else changes.
        revision += 1
        compose.waitForIdle()

        assertTrue(
            f.canvasPasses > afterFirstPass,
            "a text change must reach the canvas; it stayed at $afterFirstPass passes",
        )
    }

    /**
     * A parent recomposing for its own reasons reaches the canvas too.
     *
     * Which is the correction. If the canvas were skipped here - as the first diagnosis had it -
     * this count would not move, and the fix would have been complete at the parameter list. It
     * does move, once per parent pass, so composition was never the thing that stopped. The
     * drawing was, and nothing that runs here can see the drawing.
     *
     * Kept as a test rather than a comment because it is the assumption the fix rests on: if a
     * future Compose version makes this canvas skippable, this test fails, and whoever sees it
     * needs to know that the `textRevision` parameter then starts carrying weight it does not
     * carry today.
     */
    @Test
    fun aParentRecompositionAlsoReachesTheCanvas() {
        val f = fixture()
        var unrelated by mutableIntStateOf(0)
        val viewportState = CanvasViewportState()

        compose.setContent {
            NoteAppTheme {
                // A sibling that recomposes on its own, deliberately not passed to the canvas:
                // a parent changing for reasons the canvas has no stake in, which is what every
                // tap on the toolbar is.
                Text(text = "unrelated $unrelated")
                NoteCanvas(
                    layout = f.layout,
                    controller = f.controller,
                    selection = f.selection,
                    viewportState = viewportState,
                    ruler = RulerState(),
                    onRulerChange = {},
                    settings = AppSettings(),
                    lowLatency = false,
                    onMultiFingerTap = {},
                    onStylusCommand = {},
                    onGestureActive = {},
                    onLowLatencyUnavailable = {},
                    text = f.textBinding,
                    textRevision = 0,
                    modifier = Modifier.size(400.dp),
                )
            }
        }
        compose.waitForIdle()
        val settled = f.canvasPasses

        unrelated += 1
        compose.waitForIdle()

        assertTrue(
            f.canvasPasses > settled,
            "the canvas is expected to compose with its parent; it stayed at $settled",
        )
    }

    /**
     * The gesture handler is built once, with the canvas. It must act on the pages the note has
     * now, not the ones it had then: a double tap on a page added since used to throw the view
     * back to the pages that were there at the start.
     */
    @Test
    fun aDoubleTapOnAPageAddedSinceTheNoteWasOpenedStaysOnThatPage() {
        val f = CanvasInputFixture(pageCount = 6)
        f.controller.stylusSeen = true // so a finger scrolls and taps rather than draws
        val all = f.layout
        val atFirst = CanvasLayout.of(
            CanvasMode.PAGED,
            listOf(PageDescriptor(f.pageIds.first(), f.pageSize, BackgroundSpec.BLANK)),
        )
        var layout by mutableStateOf(atFirst)
        val viewportState = CanvasViewportState()
        compose.setContent {
            NoteAppTheme {
                NoteCanvas(
                    layout = layout,
                    controller = f.controller,
                    selection = f.selection,
                    viewportState = viewportState,
                    ruler = RulerState(),
                    onRulerChange = {},
                    settings = AppSettings(gestures = GestureSettings(doubleTap = GestureAction.OFF)),
                    lowLatency = false,
                    onMultiFingerTap = {},
                    onStylusCommand = {},
                    onGestureActive = {},
                    onLowLatencyUnavailable = {},
                    modifier = Modifier.size(400.dp).testTag("canvas"),
                )
            }
        }
        compose.waitForIdle()
        layout = all
        compose.waitForIdle()
        val last = all.pages.last()
        compose.runOnIdle {
            viewportState.apply(all) { it.translatedBy(0f, -it.toScreenY(last.rect.top) + 20f) }
        }
        val pageInTheMiddle = {
            val v = viewportState.viewport!!
            all.pageForInput(v.toPageX(viewportState.widthPx / 2), v.toPageY(viewportState.heightPx / 2))?.id
        }
        compose.runOnIdle { assertEquals(last.id, pageInTheMiddle(), "the test did not get to the last page") }

        compose.onNodeWithTag("canvas").performTouchInput { doubleClick(center) }
        compose.waitForIdle()

        compose.runOnIdle { assertEquals(last.id, pageInTheMiddle()) }
    }
}
