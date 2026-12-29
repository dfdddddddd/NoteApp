package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.search.NoteSearchText
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.RichParagraph
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Turning pictures, cutting their edges off, and saying what is on them. */
class PictureShapeTest {
    private val page = RectPt(0f, 0f, 600f, 800f)

    private fun assertNear(expected: RectPt, actual: RectPt) {
        for ((a, b) in listOf(expected.left to actual.left, expected.top to actual.top, expected.right to actual.right, expected.bottom to actual.bottom)) {
            assertTrue(kotlin.math.abs(a - b) < 0.01f, "expected $expected but was $actual")
        }
    }

    @Test
    fun aPictureTurnsAboutItsMiddleAndFourTurnsBringItBack() {
        val from = Transform(200f, 300f, 200f, 100f)
        val once = PictureShape.turned(from, page)
        assertEquals(90f, once.rotationDegrees)
        assertNear(RectPt(250f, 250f, 350f, 450f), once.asShown().bounds)
        // It is still stored as it was before the turn, which is what every version draws it from.
        assertEquals(200f to 100f, once.width to once.height)
        assertEquals(from, (1..3).fold(once) { at, _ -> PictureShape.turned(at, page) })
    }

    @Test
    fun aTurnedPictureStaysOnThePage() {
        assertNear(RectPt(500f, 0f, 600f, 200f), PictureShape.turned(Transform(450f, 20f, 200f, 100f), page).asShown().bounds)
        // Wider than the page is once it lies: made smaller, in proportion.
        val tall = PictureShape.turned(Transform(10f, 20f, 380f, 760f), page).asShown()
        assertNear(RectPt(0f, 250f, 600f, 550f), tall.bounds)
        // No page, no edge.
        assertNear(RectPt(-50f, 50f, 50f, 250f), PictureShape.turned(Transform(-100f, 100f, 200f, 100f), null).asShown().bounds)
    }

    @Test
    fun seenAndStoredAreEachOthersWayBack() {
        for (degrees in listOf(0f, 90f, 180f, 270f, 30f)) {
            val from = Transform(12f, 34f, 200f, 90f, degrees)
            assertEquals(from, from.asShown().asStored(), "$degrees")
            assertEquals(if (degrees % 180f == 90f) 90f else 200f, from.asShown().width, "$degrees")
        }
    }

    @Test
    fun whatIsLeftOfAPictureStaysWhereItWas() {
        val from = Transform(100f, 100f, 200f, 100f)
        val part = ImageCrop(left = 0.25f, top = 0.5f, right = 0.75f, bottom = 1f)
        val cut = PictureShape.cropped(from, ImageCrop.WHOLE, part)
        assertNear(RectPt(150f, 150f, 250f, 200f), cut.bounds)
        // And the rest comes back round it.
        assertNear(from.bounds, PictureShape.cropped(cut, part, ImageCrop.WHOLE).bounds)
    }

    @Test
    fun aTurnedPictureIsCutWhereItIsSeen() {
        // On its side it is seen at 150..250 across and 50..250 down. Its own top edge is now at the right.
        val from = Transform(100f, 100f, 200f, 100f, 90f)
        val part = ImageCrop(top = 0.5f)
        assertEquals(ImageCrop(right = 0.5f), part.turned(1))
        val cut = PictureShape.cropped(from, ImageCrop.WHOLE, part)
        assertNear(RectPt(150f, 50f, 200f, 250f), cut.asShown().bounds)
        assertEquals(200f to 50f, cut.width to cut.height)
        assertEquals(part, part.turned(1).turned(3))
    }

    @Test
    fun theFrameIsHeldByAnEdgeOrACorner() {
        val crop = ImageCrop(0.2f, 0.2f, 0.8f, 0.8f)
        fun at(x: Float, y: Float) = CropFrame.gripAt(crop, x, y, 0.1f, 0.1f)
        assertEquals(CropFrame.Grip(left = true, top = true), at(0.15f, 0.25f))
        assertEquals(CropFrame.Grip(right = true), at(0.82f, 0.5f))
        assertEquals(null, at(0.5f, 0.5f))
        assertEquals(null, at(0.5f, 0.05f))
        val corner = CropFrame.Grip(right = true, bottom = true)
        assertEquals(ImageCrop(0.2f, 0.2f, 1f, 0.7f), CropFrame.dragged(crop, corner, 0.5f, -0.1f))
        // It never closes, and never turns inside out.
        val least = CropFrame.dragged(crop, corner, -5f, -5f)
        assertTrue(least.width > 0.04f && least.height > 0.04f && least.right > least.left)
    }

    // ------------------------------------------------------------- in a note

    private val document = testDocument().first.also { it.initialiseNewNote("Note") }
    private val sheet = document.state.firstPage()!!
    private fun picture(alt: String = "", top: Float = 0f) = document.addImage(sheet, "a.png", RectPt(0f, top, 200f, top + 100f), alt)

    @Test
    fun aCutIsOneStepAndAPageCopiedWithItKeepsIt() {
        val id = picture()
        val crop = ImageCrop(right = 0.5f)
        document.reshapeImage(id, Transform(0f, 0f, 100f, 100f), crop)
        assertEquals(crop, document.state.imageContent(id)!!.crop)
        val copy = document.state.imagesOn(document.duplicatePage(sheet)).single()
        assertEquals(crop, document.state.cropOf(copy))
        document.undo(); document.undo()
        val back = document.state.imageContent(id)!!
        assertEquals(ImageCrop.WHOLE to Transform(0f, 0f, 200f, 100f), back.crop to back.transform)
    }

    @Test
    fun aLockedPictureKeepsItsShape() {
        val id = picture()
        document.setObjectLocked(id, true)
        document.reshapeImage(id, Transform(5f, 5f, 5f, 5f), ImageCrop(right = 0.5f))
        document.setImageAltText(id, "a cat")
        val content = document.state.imageContent(id)!!
        assertEquals(Transform(0f, 0f, 200f, 100f) to ImageCrop.WHOLE, content.transform to content.crop)
        assertEquals("", content.altText)
    }

    @Test
    fun aCutThatMakesNoSenseShowsTheWholePicture() {
        val id = picture()
        for (json in listOf("""{"left":0.8,"right":0.2}""", """{"bottom":7}""", """"x"""")) {
            document.edit("x") { set(id, Fields.CROP, FieldValue.Json(kotlinx.serialization.json.Json.parseToJsonElement(json))) }
            assertEquals(ImageCrop.WHOLE, document.state.cropOf(id), json)
        }
    }

    @Test
    fun aDescriptionIsFoundByTheSearch() {
        picture("a pendulum", top = 300f)
        val above = picture()
        document.setImageAltText(above, " the cell ")
        picture("  ")
        document.addTextBox(sheet, RectPt(0f, 0f, 10f, 10f), initial = RichParagraph.of("typed"))
        assertEquals(listOf("the cell", "a pendulum"), document.state.describedImagesOn(sheet).map { it.altText })
        assertEquals("typed\nthe cell\na pendulum", NoteSearchText.of(document.state))
    }

    @Test
    fun resettingTheSizeKeepsTheTurnAndTheCut() {
        val stretched = Transform(40f, 70f, 90f, 500f, 270f)
        val reset = ImageFit.reset(stretched, pixelWidth = 800, pixelHeight = 600, maxWidth = 300f, maxHeight = 700f, crop = ImageCrop(right = 0.5f))
        // 400 x 600 pixels are left of it, and lying on their side they are wider than they are high.
        assertEquals(270f, reset.rotationDegrees)
        val shown = reset.asShown()
        assertEquals(stretched.asShown().x to stretched.asShown().y, shown.x to shown.y)
        assertEquals(300f to 200f, shown.width to shown.height)
    }
}
