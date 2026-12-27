package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.ImageFit
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.assetNameOf
import com.example.noteapp.core.doc.deleteImage
import com.example.noteapp.core.doc.imageContent
import com.example.noteapp.core.doc.imagesOn
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setImageAltText
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.doc.setObjectTransform
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.newFakeFileSystem
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

/** Assets in the store, and the image objects that reference them. */
class NoteAssetsTest {

    private val noteId = NoteId("note000000000001")
    private val fileSystem = newFakeFileSystem()
    private val store = NoteStore(fileSystem, TEST_LIBRARY_ROOT, FakeClock(), random = Random(7))
    private val photo = ByteArray(5_000) { (it * 31).toByte() }
    private val box = RectPt(10f, 20f, 110f, 90f)

    // ---------------------------------------------------------------- storing

    @Test
    fun anAssetReadsBackByteForByte() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val name = note.writeAsset(photo, "png")
            assertContentEquals(photo, note.readAsset(name))
        }
    }

    @Test
    fun theSamePhotoAddedTwiceIsOneFile() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val first = note.writeAsset(photo, "jpg")
            val second = note.writeAsset(photo.copyOf(), "jpg")

            assertEquals(first, second)
            val files = fileSystem.list(note.directory / NoteStore.ASSETS_DIRECTORY)
            assertEquals(1, files.size, "the duplicate was stored again")
        }
    }

    @Test
    fun noPartialFileIsLeftBehind() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            note.writeAsset(photo, "png")
            val names = fileSystem.list(note.directory / NoteStore.ASSETS_DIRECTORY).map { it.name }
            assertTrue(names.none { it.endsWith(".part") }, "left a .part file: $names")
        }
    }

    @Test
    fun anAssetNameThatIsNotOneIsRefusedNotTreatedAsAPath() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            // A file outside assets/ that a traversal would reach.
            fileSystem.write(note.directory / "secret.txt") { writeUtf8("secret") }
            for (name in listOf("../secret.txt", "..", "/etc/passwd", "")) {
                assertFailsWith<NoteNotFoundException>("'$name' was read") { note.readAsset(name) }
                assertFalse(note.assetExists(name))
            }
        }
    }

    @Test
    fun readingAMissingAssetSaysSoRatherThanReturningNothing() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            assertFailsWith<NoteNotFoundException> {
                note.readAsset("a".repeat(64) + ".png")
            }
        }
    }

    // ---------------------------------------------------------------- garbage collection

    @Test
    fun anUnreferencedAssetIsCollectedAndAReferencedOneIsNot() {
        lateinit var kept: String
        lateinit var orphan: String
        store.create(noteId, ACTOR_A, "n").use { note ->
            kept = note.writeAsset(photo, "png")
            orphan = note.writeAsset(byteArrayOf(1, 2, 3), "png")
            note.document.addImage(note.state.pages().single(), kept, box)
        }
        // Opened again, because a file is left alone for as long as it might still be about to be used.
        store.open(noteId, ACTOR_A).use { note ->
            assertEquals(1, note.collectGarbage())

            assertTrue(note.assetExists(kept))
            assertFalse(note.assetExists(orphan))
        }
    }

    /** The reason deleted objects count: a photograph cannot be redrawn. */
    @Test
    fun aDeletedImageKeepsItsFileSoUndoCanBringItBack() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val name = note.writeAsset(photo, "png")
            val image = note.document.addImage(page, name, box)
            note.document.deleteImage(image)
            assertTrue(note.state.imagesOn(page).isEmpty())

            note.collectGarbage()
            note.document.undo()

            assertEquals(listOf(image), note.state.imagesOn(page))
            assertContentEquals(photo, note.readAsset(note.state.assetNameOf(image)!!))
        }
    }

    @Test
    fun twoImagesOfOneFileShareItAndNeitherDeletionCollectsIt() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val name = note.writeAsset(photo, "png")
            val a = note.document.addImage(page, name, box)
            note.document.addImage(page, name, box)
            note.document.deleteImage(a)

            assertEquals(0, note.collectGarbage())
            assertTrue(note.assetExists(name))
        }
    }

    // ---------------------------------------------------------------- the image object

    @Test
    fun anImageHoldsItsAssetPlacementAndDescription() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val name = note.writeAsset(photo, "png")
            val image = note.document.addImage(page, name, box, altText = "A whiteboard")

            val content = assertNotNull(note.state.imageContent(image))
            assertEquals(name, content.asset)
            assertEquals(Transform(10f, 20f, 100f, 70f), content.transform)
            assertEquals("A whiteboard", content.altText)
            assertFalse(content.locked)
        }
    }

    @Test
    fun anObjectNamingNoAssetIsNotAnImage() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val image = note.document.addImage(page, "x".repeat(64) + ".png", box)
            // Reads fine: whether the file exists is the renderer's question, not the model's.
            assertNotNull(note.state.imageContent(image))
            assertNull(note.state.imageContent(page))
        }
    }

    @Test
    fun movingAndResizingAnImageIsOneUndoStepPerDrag() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val image = note.document.addImage(page, note.writeAsset(photo, "png"), box)

            repeat(5) { step ->
                note.document.setObjectTransform(
                    image,
                    Transform(10f + step, 20f, 100f, 70f, rotationDegrees = 3f * step),
                    coalesceKey = "drag-1",
                )
            }
            assertEquals(Transform(14f, 20f, 100f, 70f, 12f), note.state.imageContent(image)!!.transform)

            note.document.undo()
            assertEquals(Transform(10f, 20f, 100f, 70f), note.state.imageContent(image)!!.transform)
        }
    }

    @Test
    fun aLockedImageCannotBeMovedOrDeleted() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val image = note.document.addImage(page, note.writeAsset(photo, "png"), box)
            note.document.setObjectLocked(image, true)

            note.document.setObjectTransform(image, Transform(500f, 500f, 10f, 10f))
            note.document.deleteImage(image)

            assertEquals(Transform(10f, 20f, 100f, 70f), note.state.imageContent(image)!!.transform)
            assertEquals(listOf(image), note.state.imagesOn(page), "a locked image was deleted")
            assertTrue(note.state.imageContent(image)!!.locked)
        }
    }

    @Test
    fun altTextCanBeChangedAndUndone() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val image = note.document.addImage(page, note.writeAsset(photo, "png"), box)
            note.document.setImageAltText(image, "Receipt")
            assertEquals("Receipt", note.state.imageContent(image)!!.altText)
            note.document.undo()
            assertEquals("", note.state.imageContent(image)!!.altText)
        }
    }

    // ---------------------------------------------------------------- persistence

    @Test
    fun anImageSurvivesReopeningAndPackaging() {
        var name = ""
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            name = note.writeAsset(photo, "png")
            note.document.addImage(page, name, box, altText = "kept")
        }

        val packagePath = "/exports/with-image.inknote".toPath()
        store.pack(noteId, packagePath)
        val restored = NoteId("note000000000002")
        store.unpack(packagePath, asNoteId = restored)

        store.open(restored, ACTOR_B).use { note ->
            val page = note.state.pages().single()
            val content = assertNotNull(note.state.imageContent(note.state.imagesOn(page).single()))
            assertEquals("kept", content.altText)
            assertContentEquals(photo, note.readAsset(content.asset), "the file did not travel")
        }
    }

    // ---------------------------------------------------------------- sizing

    @Test
    fun aBigPictureIsScaledDownToFitKeepingItsShape() {
        val (w, h) = ImageFit.size(4000, 3000, maxWidth = 400f, maxHeight = 400f)
        assertEquals(400f, w, 0.01f)
        assertEquals(300f, h, 0.01f)
    }

    @Test
    fun aSmallPictureIsNotBlownUp() {
        val (w, h) = ImageFit.size(100, 50, maxWidth = 400f, maxHeight = 400f, pointsPerPixel = 1f)
        assertEquals(100f, w, 0.01f)
        assertEquals(50f, h, 0.01f)
    }

    @Test
    fun aTallPictureIsLimitedByHeight() {
        val (w, h) = ImageFit.size(1000, 4000, maxWidth = 400f, maxHeight = 200f, pointsPerPixel = 1f)
        assertEquals(50f, w, 0.01f)
        assertEquals(200f, h, 0.01f)
    }

    @Test
    fun aPictureWithNoPixelsIsRefused() {
        assertFailsWith<IllegalArgumentException> { ImageFit.size(0, 10, 100f, 100f) }
    }

    @Test
    fun resettingAPictureRestoresItsShapeAndUnturnsItWithoutMovingIt() {
        val stretched = Transform(x = 40f, y = 70f, width = 500f, height = 90f, rotationDegrees = 30f)

        val reset = ImageFit.reset(stretched, pixelWidth = 800, pixelHeight = 600, maxWidth = 400f, maxHeight = 700f)

        assertEquals(40f to 70f, reset.x to reset.y, "reset moved the picture")
        assertEquals(400f, reset.width, 0.01f)
        assertEquals(300f, reset.height, 0.01f, "the original 4:3 should be back")
        assertEquals(0f, reset.rotationDegrees)
    }
}
