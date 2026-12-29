package com.example.noteapp.ui.note.image

import android.graphics.Bitmap
import android.graphics.Color
import android.view.MotionEvent
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.imageContent
import com.example.noteapp.core.doc.imagesOn
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A picture is an object like a text box: tapped, looped, moved, resized, locked and deleted
 * through the same controller, so these are the places a picture could quietly behave differently.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageObjectTest {

    private fun fixture() = CanvasInputFixture(withText = true)

    private fun png(): ByteArray {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
    }

    /** A 200 x 100 picture at (100, 200) on the first page. */
    private fun CanvasInputFixture.addPicture(): ObjectId {
        val asset = note.writeAsset(png(), "png")
        val id = note.document.addImage(pageIds.first(), asset, RectPt(100f, 200f, 300f, 300f))
        syncText()
        return id
    }

    private fun CanvasInputFixture.tap(x: Float, y: Float) {
        val (sx, sy) = screenOf(x, y)
        val p = CanvasInputFixture.Pointer(0, sx, sy, MotionEvent.TOOL_TYPE_FINGER)
        send(MotionEvent.ACTION_DOWN, listOf(p))
        send(MotionEvent.ACTION_UP, listOf(p))
    }

    private fun CanvasInputFixture.loop(path: List<Pair<Float, Float>>) {
        controller.tool = Tool.Lasso
        syncText()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        val screen = path.map { (x, y) -> screenOf(x, y) }
        fun at(point: Pair<Float, Float>) =
            listOf(CanvasInputFixture.Pointer(0, point.first, point.second, finger))
        send(MotionEvent.ACTION_DOWN, at(screen.first()))
        for (point in screen.drop(1).dropLast(1)) send(MotionEvent.ACTION_MOVE, at(point))
        send(MotionEvent.ACTION_UP, at(screen.last()))
    }

    // ------------------------------------------------------------------ selecting

    @Test
    fun aFingerTapOnAPictureSelectsItAndDoesNotDraw() {
        val f = fixture()
        val picture = f.addPicture()
        f.controller.tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)

        f.tap(200f, 250f)

        assertEquals(picture, f.textController!!.selectedObjectId)
        assertEquals(0, f.totalStrokes, "a tap on a picture drew a dot")
    }

    @Test
    fun aTapBesideAPictureDropsTheSelection() {
        val f = fixture()
        f.addPicture()
        f.tap(200f, 250f)

        f.tap(600f, 700f)

        assertNull(f.textController!!.selectedObjectId)
    }

    @Test
    fun aLoopOverACornerOfAPictureSelectsIt() {
        val f = fixture()
        val picture = f.addPicture()

        f.loop(listOf(60f to 160f, 140f to 160f, 140f to 230f, 60f to 230f, 60f to 160f))

        assertEquals(picture, f.textController!!.selectedObjectId)
    }

    @Test
    fun aPictureIsNotSomethingToTypeInto() {
        val f = fixture()
        val picture = f.addPicture()
        f.textController!!.selectObject(picture)

        assertFalse(f.textController!!.editSelected(), "Edit on a picture started a caret")
        assertFalse(f.textController!!.isEditing)
    }

    @Test
    fun aTextBoxOverAPictureIsTheOneTapped() {
        val f = fixture()
        f.addPicture()
        val box = f.note.document.addTextBox(
            f.pageIds.first(), RectPt(150f, 220f, 250f, 260f),
        )
        f.syncText()

        f.tap(160f, 230f)

        assertEquals(box, f.textController!!.selectedObjectId, "the smaller object should win")
    }

    // ------------------------------------------------------------------ resize and move

    /** Proportions are the handle's decision, not the controller's: a side handle stretches. */
    @Test
    fun aStretchedPictureIsWrittenAsAsked() {
        val f = fixture()
        val picture = f.addPicture() // 200 x 100
        val controller = f.textController!!

        controller.moveObject(picture, Transform(100f, 200f, 300f, 100f), f.layout, "drag")

        val after = f.note.state.imageContent(picture)!!.transform
        assertEquals(300f to 100f, after.width to after.height)
    }

    @Test
    fun movingAPictureLeavesItsSize() {
        val f = fixture()
        val picture = f.addPicture()

        f.textController!!.moveObject(picture, Transform(10f, 20f, 200f, 100f), f.layout, "m")

        val after = f.note.state.imageContent(picture)!!.transform
        assertEquals(10f to 20f, after.x to after.y)
        assertEquals(200f to 100f, after.width to after.height)
    }

    // ------------------------------------------------------------------ lock and delete

    @Test
    fun aLockedPictureDoesNotMoveOrDelete() {
        val f = fixture()
        val picture = f.addPicture()
        f.note.document.setObjectLocked(picture, true)

        f.textController!!.moveObject(picture, Transform(400f, 400f, 200f, 100f), f.layout, "m")
        val deleted = f.textController!!.deleteObject(picture)

        assertFalse(deleted)
        assertEquals(100f, f.note.state.imageContent(picture)!!.transform.x)
        assertEquals(listOf(picture), f.note.state.imagesOn(f.pageIds.first()))
    }

    @Test
    fun deletingAPictureClearsTheSelectionAndCanBeUndone() {
        val f = fixture()
        val picture = f.addPicture()
        f.textController!!.selectObject(picture)

        assertTrue(f.textController!!.deleteObject(picture))
        assertNull(f.textController!!.selectedObjectId)
        assertTrue(f.note.state.imagesOn(f.pageIds.first()).isEmpty())

        f.note.document.undo()
        assertEquals(listOf(picture), f.note.state.imagesOn(f.pageIds.first()))
        // and its file was never at risk
        assertNotNull(f.note.readAsset(f.note.state.imageContent(picture)!!.asset))
    }

    @Test
    fun theHandlesAreDescribedForAPicture() {
        val f = fixture()
        val picture = f.addPicture()
        val info = f.textController!!.describe(picture, f.layout)!!

        assertTrue(info.isImage)
        assertFalse(info.isTable)
        assertEquals(RectPt(100f, 200f, 300f, 300f), info.outer)
    }

    // ------------------------------------------------------------------ with ink

    private fun CanvasInputFixture.draw(fromX: Float, y: Float, toX: Float) {
        controller.tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)
        straightDrag(MotionEvent.TOOL_TYPE_STYLUS, fromX, y, toX, y)
    }

    @Test
    fun circlingWordsOnAPictureSelectsTheWordsAndNotThePicture() {
        val f = fixture()
        val picture = f.addPicture()
        f.draw(130f, 250f, 180f)

        // With the pen: a finger that starts on a picture picks the picture up.
        fun penLoop(vararg path: Pair<Float, Float>) {
            f.controller.tool = Tool.Lasso
            f.drag(MotionEvent.TOOL_TYPE_STYLUS, path.toList())
        }
        penLoop(120f to 235f, 190f to 235f, 190f to 265f, 120f to 265f, 120f to 236f)
        assertEquals(1, f.selection.count)
        assertNull(f.textController!!.selectedObjectId, "the picture under the words was taken too")

        // Gone round, it is meant.
        penLoop(80f to 180f, 320f to 180f, 320f to 320f, 80f to 320f, 80f to 184f)
        assertEquals(picture, f.textController.selectedObjectId)
    }

    private fun CanvasInputFixture.eraseRound(path: List<Pair<Float, Float>>) {
        controller.tool = Tool.Eraser(com.example.noteapp.core.tools.EraserSettings(com.example.noteapp.core.tools.EraserMode.CIRCLE))
        syncText()
        drag(MotionEvent.TOOL_TYPE_STYLUS, path)
        syncText()
    }

    @Test
    fun circlingToEraseTakesInkPicturesAndBoxesAndUndoBringsAllBack() {
        val f = fixture()
        val picture = f.addPicture()
        val box = f.note.document.addTextBox(f.pageIds.first(), RectPt(120f, 320f, 280f, 360f))
        f.draw(130f, 250f, 180f)
        f.syncText()
        f.textController!!.selectObject(picture)

        f.eraseRound(listOf(80f to 180f, 320f to 180f, 320f to 380f, 80f to 380f, 80f to 184f))

        assertEquals(0, f.totalStrokes)
        assertTrue(f.note.state.isDeleted(picture))
        assertTrue(f.note.state.isDeleted(box))
        assertNull(f.textController.selectedObjectId, "handles were left round nothing")

        f.note.document.undo()
        assertEquals(1, f.totalStrokes)
        assertFalse(f.note.state.isDeleted(picture))
        assertFalse(f.note.state.isDeleted(box))
    }

    @Test
    fun circlingToEraseLeavesWhatIsLockedAndWhatIsOnlyPartlyInside() {
        val f = fixture()
        val picture = f.addPicture()
        f.eraseRound(listOf(80f to 180f, 200f to 180f, 200f to 320f, 80f to 320f, 80f to 184f))
        assertFalse(f.note.state.isDeleted(picture), "half a picture was enough to erase it")

        f.note.document.setObjectLocked(picture, true)
        f.eraseRound(listOf(80f to 180f, 320f to 180f, 320f to 320f, 80f to 320f, 80f to 184f))
        assertFalse(f.note.state.isDeleted(picture), "a locked picture was erased")
    }

    // ------------------------------------------------------------------ turned and cut

    @Test
    fun aTurnedPictureIsHeldMovedAndTappedWhereItIsSeen() {
        val f = fixture()
        val picture = f.addPicture() // 200 x 100 at 100, 200
        val controller = f.textController!!
        controller.turnPicture(picture, RectPt(0f, 0f, 595f, 842f))
        f.syncText()

        val info = controller.describe(picture, f.layout)!!
        assertEquals(RectPt(150f, 150f, 250f, 350f), info.outer)
        controller.moveObject(picture, info.transform.copy(x = 300f, y = 400f), f.layout, "m")
        assertEquals(RectPt(300f, 400f, 400f, 600f), controller.describe(picture, f.layout)!!.outer)
        val stored = f.note.state.imageContent(picture)!!.transform
        assertEquals(listOf(200f, 100f, 90f), listOf(stored.width, stored.height, stored.rotationDegrees))

        f.syncText()
        f.controller.tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)
        f.tap(350f, 580f)
        assertEquals(picture, controller.selectedObjectId, "it was not found where it is seen")
        f.tap(260f, 500f)
        assertNull(controller.selectedObjectId, "it was found where it was before the turn")
    }

    @Test
    fun aCutIsOneStepToUndo() {
        val f = fixture()
        val picture = f.addPicture()
        val half = com.example.noteapp.core.doc.ImageCrop(left = 0.5f)
        f.textController!!.cropPicture(picture, half)
        assertEquals(RectPt(200f, 200f, 300f, 300f), f.textController.describe(picture, f.layout)!!.outer)
        assertEquals(half, f.note.state.imageContent(picture)!!.crop)
        f.note.document.undo()
        assertEquals(RectPt(100f, 200f, 300f, 300f), f.textController.describe(picture, f.layout)!!.outer)
    }
}
