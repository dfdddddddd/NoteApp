package com.example.noteapp.ui.note.text

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.LassoPath
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.ui.note.canvas.TextGestures
import com.example.noteapp.ui.note.canvas.TextLayerState

/**
 * The join between the canvas and the typed-text layer.
 *
 * The canvas knows about pointers and pixels; the controller knows about paragraphs and carets.
 * Neither should know the other, so this is the one object that does: it implements the pointer
 * contract the input handler asks for ([TextGestures]) and produces the bundle the painter needs
 * ([TextLayerState]).
 *
 * It holds no state of its own. Everything comes from the controller, which is what stops the
 * caret being drawn at the position it had before the last keystroke.
 */
class NoteTextBinding(
    val controller: NoteTextController,
    private val layoutOf: () -> CanvasLayout,
    /** Called after a gesture changed the text, so the canvas repaints and the toolbar follows. */
    private val onChanged: () -> Unit,
) : TextGestures {

    override fun isEditing(): Boolean = controller.isEditing

    override fun hitTest(pageId: ObjectId, pageX: Float, pageY: Float): Boolean {
        val frame = controller.frames.frameAt(pageId, pageX, pageY) ?: return false
        // Only the frame being edited counts as a hit: a tap on some *other* frame while one is
        // open should enter that one, which is what enterAt does, but a tap on nothing should
        // leave text editing rather than being swallowed.
        val active = controller.activeFrameId
        return frame.id == active || frame.container == controller.editor?.container
    }

    override fun enterAt(pageId: ObjectId, pageX: Float, pageY: Float): Boolean {
        val entered = controller.enterAt(pageId, pageX, pageY)
        if (entered) onChanged()
        return entered
    }

    override fun createAt(pageId: ObjectId, pageX: Float, pageY: Float) {
        controller.enterBody(pageId, pageX, pageY, layoutOf())
        onChanged()
    }

    override fun dragTo(pageId: ObjectId, pageX: Float, pageY: Float) {
        val editor = controller.editor ?: return
        val frame = controller.frames.frameAt(pageId, pageX, pageY)
            ?: controller.activeFrame()
            ?: return
        // Only within the frame being edited: dragging out of a text box and across the page
        // should not start selecting someone else's paragraphs.
        if (frame.container != editor.container) return
        editor.moveTo(frame.positionAtPagePoint(pageX, pageY), extend = true)
    }

    override fun exit() {
        controller.exit()
        onChanged()
    }

    override fun objectAt(pageId: ObjectId, pageX: Float, pageY: Float): Boolean =
        controller.objectAtPoint(pageId, pageX, pageY) != null

    override fun selectObjectAt(pageId: ObjectId, pageX: Float, pageY: Float) {
        val id = controller.objectAtPoint(pageId, pageX, pageY)
        if (id == null) {
            controller.clearObjectSelection()
            return
        }
        if (controller.selectedObjectId != id) {
            controller.selectObject(id)
            onChanged()
        }
    }

    override fun isEditModeAt(pageId: ObjectId, pageX: Float, pageY: Float): Boolean =
        controller.isEditModeAt(pageId, pageX, pageY)

    override fun selectObjectIn(pageId: ObjectId, lasso: LassoPath, wholly: Boolean): Boolean {
        val selected = controller.selectObjectIn(pageId, lasso, wholly)
        if (selected) onChanged()
        return selected
    }

    override fun takeErasableIn(pageId: ObjectId, loop: LassoPath): List<ObjectId> =
        controller.takeErasableIn(pageId, loop)

    override fun objectsIn(pageId: ObjectId, loop: LassoPath): List<ObjectId> = controller.objectsIn(pageId, loop)

    override fun objectsMoved() = objectsErased()

    override fun objectsErased() {
        controller.objectsErased()
        onChanged()
    }

    override fun actOnWordAt(
        pageId: ObjectId,
        pageX: Float,
        pageY: Float,
        action: GestureAction,
    ): Boolean = controller.actOnWordAt(pageId, pageX, pageY, action).also { if (it) onChanged() }

    override fun actOnTextIn(pageId: ObjectId, area: RectPt, action: GestureAction): Boolean =
        controller.actOnTextIn(pageId, area, action).also { if (it) onChanged() }

    override fun clearObjectSelection() {
        if (controller.selectedObjectId == null) return
        controller.clearObjectSelection()
        onChanged()
    }

    /** Brings the laid-out frames up to date. Cheap on an unchanged note. */
    fun sync() = controller.sync(layoutOf())

    /**
     * What the painter needs, or null when the note has no text at all.
     *
     * Returning null rather than an empty state is what makes a sketchbook pay nothing for the
     * text engine: the painter skips the layer entirely.
     */
    fun layerState(
        caretVisible: Boolean,
        selectionColor: ArgbColor,
    ): TextLayerState? {
        val layout = layoutOf()
        val hasAny = layout.pages.any { page ->
            controller.frames.framesOn(page.id).isNotEmpty() ||
                controller.frames.tablesOn(page.id).isNotEmpty() ||
                controller.images.hasImagesOn(page.id) ||
                controller.pdf.hasPdfOn(page.id) ||
                controller.recordingsOn(page.id).isNotEmpty() ||
                controller.graphsOn(page.id).isNotEmpty()
        }
        if (!hasAny) return null
        val editor = controller.editor
        return TextLayerState(
            cache = controller.frames,
            metrics = controller.metrics,
            activeFrame = controller.activeFrame(),
            selection = editor?.selection,
            composing = editor?.composingRange,
            caretVisible = caretVisible && editor != null,
            selectionColor = selectionColor,
            images = controller.images,
            pdf = controller.pdf,
            recordings = controller.recordings,
            graphs = controller.graphs,
            floatingOrder = controller::floatingOrder,
        )
    }
}
