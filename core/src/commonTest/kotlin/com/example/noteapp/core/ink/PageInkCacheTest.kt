package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setSpec
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The cache sits on the frame path: the renderer asks it for a page's strokes every time it draws.
 * Two properties therefore matter, and they pull against each other - it must not re-read the
 * document when nothing has changed, and it must never miss a change that did happen.
 */
class PageInkCacheTest {

    private class Fixture {
        val clock = FakeClock()
        val files = newFakeFileSystem()
        val store = NoteStore(files, TEST_LIBRARY_ROOT, clock, random = Random(31))
        val note: NoteStore.OpenNote = store.create(NoteId("note000000000004"), ACTOR_A, "Cache")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val page: ObjectId get() = note.state.pages().single()

        fun draw(y: Float): ObjectId {
            val points = StrokePoints(
                x = FloatArray(21) { it * 2f },
                y = FloatArray(21) { y },
                pressure = FloatArray(21) { 0.5f },
                timeOffsetsMillis = IntArray(21) { it * 8 },
            )
            return assertNotNull(committer.commitStroke(page, points, BrushSpec.DEFAULT_BALLPOINT))
        }
    }

    /**
     * A note with ten thousand strokes is asked for its contents sixty times a second. Walking
     * every live stroke per call is the difference between 60 fps and a slideshow, so an unchanged
     * document has to be answered without touching it.
     */
    @Test
    fun anUnchangedDocumentIsAnsweredFromTheSameList() {
        val fixture = Fixture()
        fixture.draw(y = 20f)

        val first = fixture.cache.strokesInDrawOrder(fixture.page)
        val second = fixture.cache.strokesInDrawOrder(fixture.page)

        assertSame(first, second, "the cache re-read a document that had not changed")
    }

    @Test
    fun aNewStrokeIsNoticed() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        assertEquals(1, fixture.cache.strokesInDrawOrder(fixture.page).size)

        fixture.draw(y = 60f)
        assertEquals(2, fixture.cache.strokesInDrawOrder(fixture.page).size)
    }

    @Test
    fun anErasedStrokeIsDropped() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.cache.strokesInDrawOrder(fixture.page)

        fixture.committer.eraseWholeStrokes(fixture.page, listOf(stroke))
        assertTrue(fixture.cache.strokesInDrawOrder(fixture.page).isEmpty())
    }

    /** The three fields that can change under a stroke that keeps its identity. */
    @Test
    fun aTransformedStrokeIsReloadedWhereItNowIs() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.cache.strokesInDrawOrder(fixture.page)

        fixture.committer.transformStrokes(
            fixture.page,
            listOf(stroke),
            StrokeTransform.translate(0f, 300f),
        )

        val moved = fixture.cache.strokesInDrawOrder(fixture.page).single()
        assertEquals(320f, moved.points.y[0], absoluteTolerance = 0.01f)
    }

    @Test
    fun aRecolouredStrokeIsReloaded() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.cache.strokesInDrawOrder(fixture.page)
        val green = ArgbColor.of(0xFF, 0x38, 0x8E, 0x3C)

        fixture.committer.restyleStrokes(fixture.page, listOf(stroke), "Recolour") {
            it.copy(color = green)
        }

        assertEquals(green, fixture.cache.strokesInDrawOrder(fixture.page).single().brush.color)
    }

    /**
     * The case that slipped through at first: straightening rewrites a stroke's geometry while
     * leaving its transform and brush alone, so a cache that only watched those two kept drawing
     * the old samples.
     */
    @Test
    fun aStrokeWhoseGeometryWasReplacedIsReloaded() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.cache.strokesInDrawOrder(fixture.page)

        val replacement = StrokePoints(
            x = FloatArray(21) { it * 2f },
            y = FloatArray(21) { 500f },
            pressure = FloatArray(21) { 0.5f },
        )
        val dataId = fixture.note.writeStrokeData(replacement)
        fixture.note.document.edit("Replace") {
            setText(stroke, Fields.STROKE_DATA, dataId)
            setSpec(stroke, Fields.BOUNDS, replacement.bounds())
        }

        assertEquals(
            500f,
            fixture.cache.strokesInDrawOrder(fixture.page).single().points.y[0],
            absoluteTolerance = 0.01f,
        )
    }

    /** Highlighters sort under ink whenever they were drawn: compositing order, not a blend mode. */
    @Test
    fun highlightersSortBeneathInkWhicheverWayRoundTheyWereDrawn() {
        val fixture = Fixture()
        val ink = fixture.draw(y = 20f)
        val highlight = assertNotNull(
            fixture.committer.commitStroke(
                fixture.page,
                StrokePoints(x = FloatArray(11) { it * 4f }, y = FloatArray(11) { 20f }),
                BrushSpec.DEFAULT_HIGHLIGHTER,
            ),
        )

        val order = fixture.cache.strokesInDrawOrder(fixture.page).map { it.id }
        assertEquals(listOf(highlight, ink), order)
    }

    @Test
    fun contentBoundsCoverTheInkAndAreNullWhenThereIsNone() {
        val fixture = Fixture()
        assertNull(fixture.cache.contentBounds(fixture.page))

        fixture.draw(y = 20f)
        fixture.draw(y = 300f)
        val bounds = assertNotNull(fixture.cache.contentBounds(fixture.page))

        assertTrue(bounds.top < 21f && bounds.bottom > 299f, "got $bounds")
        assertTrue(bounds.right >= 40f)
    }

    /** They are known by their place at the end of the list, so nothing else may ever be there. */
    @Test
    fun theTapesAreAskedForByThemselves() {
        val fixture = Fixture()
        fun tape(y: Float) = assertNotNull(fixture.committer.commitStroke(fixture.page, StrokePoints(floatArrayOf(0f, 40f), floatArrayOf(y, y)), BrushSpec(PenKind.TAPE, ArgbColor(0xFF1565C0.toInt()), 20f)))
        fun tapes() = fixture.cache.tapesOn(fixture.page).map { it.id }
        assertEquals(emptyList(), tapes())
        fixture.draw(y = 20f)
        assertEquals(emptyList(), tapes())
        val first = tape(20f)
        fixture.draw(y = 40f)
        val second = tape(40f)
        fixture.draw(y = 60f)
        assertEquals(listOf(first, second), tapes())
        fixture.committer.eraseWholeStrokes(fixture.page, listOf(first))
        assertEquals(listOf(second), tapes())
    }

    @Test
    fun contentBoundsGrowWithTheInk() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        val before = assertNotNull(fixture.cache.contentBounds(fixture.page))
        fixture.draw(y = 900f)
        val after = assertNotNull(fixture.cache.contentBounds(fixture.page))

        assertTrue(after.bottom > before.bottom, "$before then $after")
    }

    @Test
    fun aMissingGeometryFileSkipsTheStrokeRatherThanTheWholePage() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        val orphan = fixture.note.document.edit("Orphan") {
            val stroke = create(
                type = com.example.noteapp.core.doc.ObjectTypes.STROKE,
                parent = fixture.page,
            )
            setText(stroke, Fields.STROKE_DATA, "doesnotexist")
            setSpec(stroke, Fields.BOUNDS, RectPt(0f, 0f, 10f, 10f))
            stroke
        }

        val strokes = fixture.cache.strokesInDrawOrder(fixture.page)
        assertEquals(1, strokes.size, "the readable stroke should still be drawn")
        assertTrue(orphan in fixture.cache.missingGeometry)
    }

    /** Bringing a drawing to the front changes nothing about it but its place, and that is what is asked for. */
    @Test
    fun aStrokeBroughtToTheFrontIsDrawnLast() {
        val fixture = Fixture()
        val (first, second, third) = List(3) { fixture.draw(y = 20f * it) }
        fun order() = fixture.cache.strokesInDrawOrder(fixture.page).map { it.id }
        assertEquals(listOf(first, second, third), order())

        fixture.committer.reorderStrokes(fixture.page, listOf(first), toFront = true)
        assertEquals(listOf(second, third, first), order())
        fixture.committer.reorderStrokes(fixture.page, listOf(third), toFront = false)
        assertEquals(listOf(third, second, first), order())
    }

    /** It lay under what was written over it, and has to lie there again. */
    @Test
    fun aStrokeBroughtBackByUndoIsWhereItWas() {
        val fixture = Fixture()
        val (first, second) = List(2) { fixture.draw(y = 20f * it) }
        fixture.committer.eraseWholeStrokes(fixture.page, listOf(first))
        assertEquals(listOf(second), fixture.cache.strokesInDrawOrder(fixture.page).map { it.id })

        fixture.note.document.undo()
        assertEquals(listOf(first, second), fixture.cache.strokesInDrawOrder(fixture.page).map { it.id })
    }

    /** Whoever keeps pictures of the ink tells by the instance what they have to draw again. */
    @Test
    fun aNewStrokeLeavesTheOthersAsTheyWere() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        val before = fixture.cache.strokesInDrawOrder(fixture.page).single()
        fixture.draw(y = 60f)
        assertSame(before, fixture.cache.strokesInDrawOrder(fixture.page).first())
    }

    /** Typing changes the document with every key, and none of the ink. */
    @Test
    fun aChangeToSomethingElseLeavesTheListAsItWas() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        val before = fixture.cache.strokesInDrawOrder(fixture.page)
        fixture.note.document.edit("Title") { setText(com.example.noteapp.core.oplog.DocumentState.ROOT, Fields.TITLE, "Another") }
        assertSame(before, fixture.cache.strokesInDrawOrder(fixture.page))
    }

    @Test
    fun contentBoundsShrinkWhenInkIsErasedOrMovedIn() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        val low = fixture.draw(y = 900f)
        fun bottom() = assertNotNull(fixture.cache.contentBounds(fixture.page)).bottom
        assertTrue(bottom() > 899f)

        fixture.committer.transformStrokes(fixture.page, listOf(low), StrokeTransform.translate(0f, -400f))
        assertTrue(bottom() in 499f..510f, "${bottom()} after it was moved up")
        fixture.draw(y = 600f)
        fixture.committer.eraseWholeStrokes(fixture.page, listOf(low))
        assertTrue(bottom() in 599f..610f)
        fixture.committer.eraseWholeStrokes(fixture.page, fixture.cache.strokesInDrawOrder(fixture.page).drop(1).map { it.id })
        assertTrue(bottom() in 19f..30f)
    }

    /** Whatever is done between two looks, it is what somebody opening the note now would see. */
    @Test
    fun whatIsKeptIsWhatAFreshCacheReads() {
        val fixture = Fixture()
        val random = Random(11)
        val brushes = listOf(BrushSpec.DEFAULT_BALLPOINT, BrushSpec.DEFAULT_BALLPOINT, BrushSpec.DEFAULT_HIGHLIGHTER, com.example.noteapp.core.tools.TapeSettings().brush)
        val all = mutableListOf<ObjectId>()
        repeat(400) { step ->
            repeat(1 + random.nextInt(2)) {
                when (random.nextInt(12)) {
                    0 -> all.randomOrNull(random)?.let { id -> fixture.note.document.edit("erase") { delete(id) } }
                    1 -> fixture.note.document.undo()
                    2 -> fixture.note.document.redo()
                    3 -> all.randomOrNull(random)?.let { id -> fixture.note.document.edit("move") { setSpec(id, Fields.TRANSFORM, StrokeTransform.translate(5f, random.nextInt(50).toFloat())) } }
                    4 -> all.randomOrNull(random)?.let { id ->
                        fixture.note.document.edit("restack") { setOrder(id, com.example.noteapp.core.oplog.FractionalIndex.ofOrdinal(random.nextLong(1, 400))) }
                    }
                    else -> {
                        val y = random.nextFloat() * 500
                        all += assertNotNull(fixture.committer.commitStroke(fixture.page, StrokePoints(FloatArray(3) { it * 4f }, FloatArray(3) { y }), brushes.random(random)))
                    }
                }
            }
            val fresh = PageInkCache(fixture.note)
            val expected = fresh.strokesInDrawOrder(fixture.page)
            val kept = fixture.cache.strokesInDrawOrder(fixture.page)
            assertEquals(expected.map { it.id }, kept.map { it.id }, "step $step")
            assertEquals(expected.map { it.bounds }, kept.map { it.bounds }, "step $step")
            assertEquals(fresh.contentBounds(fixture.page), fixture.cache.contentBounds(fixture.page), "step $step")
            val at = expected.randomOrNull(random)?.bounds ?: return@repeat
            assertEquals(
                fresh.candidatesNear(fixture.page, at.left, at.top, 3f).map { it.id }.toSet(),
                fixture.cache.candidatesNear(fixture.page, at.left, at.top, 3f).map { it.id }.toSet(), "step $step",
            )
        }
    }

    /**
     * On a tablet it took 43 ms to put a stroke into a note with 12 000, for walking all of them
     * several times. Here that is about 1 ms for every 3 000 strokes, so 20 000 would show.
     */
    @Test
    fun aStrokeGoesIntoAFullPageAsQuicklyAsIntoAnEmptyOne() {
        fun typical(already: Int): Double {
            val fixture = Fixture()
            val point = StrokePoints(FloatArray(2) { it * 4f }, FloatArray(2) { 9f })
            val data = fixture.note.writeStrokeData(point)
            fixture.note.document.edit("") {
                repeat(already) { setText(create(type = com.example.noteapp.core.doc.ObjectTypes.STROKE, parent = fixture.page), Fields.STROKE_DATA, data) }
            }
            fixture.cache.strokesInDrawOrder(fixture.page)
            return List(60) {
                kotlin.time.measureTime {
                    fixture.committer.commitStroke(fixture.page, point, BrushSpec.DEFAULT_BALLPOINT)
                    fixture.cache.strokesInDrawOrder(fixture.page)
                    fixture.cache.contentBounds(fixture.page)
                    with(com.example.noteapp.core.doc.ObjectTypes) { listOf(IMAGE, TABLE, TEXT_BOX) }.forEach { fixture.note.state.children(fixture.page, it) }
                    fixture.note.state.countLive(com.example.noteapp.core.doc.ObjectTypes.STROKE)
                }.inWholeMicroseconds / 1000.0
            }.sorted()[30]
        }
        typical(100)
        val empty = typical(100); val full = typical(20_000)
        // The lists are copied, which is next to nothing except where nothing is optimised: the tests on a Mac.
        val ids = List(20_000) { com.example.noteapp.core.common.ObjectId("s$it") }
        val copy = List(60) { kotlin.time.measureTime { ArrayList<Any>(ids.size + 1).addAll(ids) }.inWholeMicroseconds / 1000.0 }.sorted()[30]
        val said = "a stroke into 100: $empty ms, into 20 000: $full ms, copying a list as long: $copy ms"
        println(said)
        assertTrue(full < empty + maxOf(3.0, 12 * copy), said)
    }

    /** From another device the stroke can come before its points; then it is there with the next change. */
    @Test
    fun aStrokeWhosePointsArriveLaterIsShownThen() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        val late = fixture.note.writeStrokeData(StrokePoints(FloatArray(3) { it * 4f }, FloatArray(3) { 40f }))
        fixture.note.readStrokeData(late)
        val file = fixture.store.notesDirectory() / "note000000000004" / "strokes" / "$late.stroke"
        val elsewhere = fixture.store.root / "elsewhere"
        fixture.files.atomicMove(file, elsewhere)
        fixture.note.document.edit("") { setText(create(type = com.example.noteapp.core.doc.ObjectTypes.STROKE, parent = fixture.page), Fields.STROKE_DATA, late) }
        assertEquals(1, fixture.cache.strokesInDrawOrder(fixture.page).size)
        fixture.files.atomicMove(elsewhere, file)
        fixture.draw(y = 60f)
        assertEquals(listOf(20f, 40f, 60f), fixture.cache.strokesInDrawOrder(fixture.page).map { it.points.y[0] })
    }

    /** A note from a file someone else made need not have the directory while it has no ink. */
    @Test
    fun theFirstStrokeMakesItsDirectory() {
        val fixture = Fixture()
        fixture.files.deleteRecursively(fixture.store.notesDirectory() / "note000000000004" / "strokes")
        fixture.draw(y = 20f)
        assertEquals(1, PageInkCache(fixture.note).strokesInDrawOrder(fixture.page).size)
    }
}
