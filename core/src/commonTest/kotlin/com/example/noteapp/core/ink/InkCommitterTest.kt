package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.AudioMark
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.audioMarkOf
import com.example.noteapp.core.doc.beginAudioTrack
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.addPdfPages
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.doc.brushOf
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

/**
 * The commit path, end to end: geometry on disk, operations in the journal, one undo step per
 * gesture. This is where an ordering mistake would corrupt a note, so it is tested against a real
 * (in-memory) filesystem rather than a mock.
 */
class InkCommitterTest {

    private class Fixture {
        val fileSystem = newFakeFileSystem()
        val clock = FakeClock()
        val store = NoteStore(fileSystem, TEST_LIBRARY_ROOT, clock, random = Random(7))
        val note: NoteStore.OpenNote =
            store.create(NoteId("note000000000001"), ACTOR_A, "Ink")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val page: ObjectId get() = note.state.pages().single()

        fun horizontalLine(y: Float = 0f, from: Float = 0f, to: Float = 100f): StrokePoints {
            val count = ((to - from) / 2f).toInt() + 1
            return StrokePoints(
                x = FloatArray(count) { from + it * 2f },
                y = FloatArray(count) { y },
                pressure = FloatArray(count) { 0.5f },
                timeOffsetsMillis = IntArray(count) { it * 8 },
                startTimeMillis = clock.nowMillis(),
            )
        }
    }

    @Test
    fun committingAStrokeStoresGeometryAndReferencesIt() {
        val fixture = Fixture()
        val strokeId = fixture.committer.commitStroke(
            pageId = fixture.page,
            points = fixture.horizontalLine(),
            brush = BrushSpec.DEFAULT_BALLPOINT,
        )
        assertNotNull(strokeId)

        val dataId = fixture.note.state.strokeDataIdOf(strokeId)
        assertNotNull(dataId, "the stroke object must reference its geometry")
        assertTrue(fixture.note.strokeDataExists(dataId), "geometry must be on disk")
        assertEquals(51, fixture.note.readStrokeData(dataId).size)
    }

    @Test
    fun anEmptyStrokeCommitsNothing() {
        val fixture = Fixture()
        val before = fixture.note.state.strokesOn(fixture.page).size
        val result = fixture.committer.commitStroke(
            pageId = fixture.page,
            points = StrokePoints(FloatArray(0), FloatArray(0)),
            brush = BrushSpec.DEFAULT_BALLPOINT,
        )
        assertNull(result)
        assertEquals(before, fixture.note.state.strokesOn(fixture.page).size)
    }

    @Test
    fun eraseWholeStrokesIsASingleUndoStep() {
        val fixture = Fixture()
        val ids = (0 until 5).map { index ->
            fixture.committer.commitStroke(
                fixture.page,
                fixture.horizontalLine(y = index * 20f),
                BrushSpec.DEFAULT_BALLPOINT,
            )!!
        }

        val outcome = fixture.committer.eraseWholeStrokes(fixture.page, ids)
        assertEquals(5, outcome.strokesRemoved)
        assertEquals(emptyList(), fixture.note.state.strokesOn(fixture.page))

        assertTrue(fixture.note.document.undo(), "one undo should restore the whole sweep")
        assertEquals(5, fixture.note.state.strokesOn(fixture.page).size)
    }

    @Test
    fun strokesTouchingNarrowsToWhatTheEraserActuallyCovers() {
        val fixture = Fixture()
        fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(y = 0f), BrushSpec.DEFAULT_BALLPOINT)
        fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(y = 200f), BrushSpec.DEFAULT_BALLPOINT)

        val touching = fixture.committer.strokesTouching(
            fixture.page,
            EraserPath.of(50f, 0f, radiusPoints = 10f),
        )
        assertEquals(1, touching.size, "only the stroke under the eraser should be reported")
    }

    @Test
    fun partialEraseSplitsAStrokeIntoFragments() {
        val fixture = Fixture()
        val original = fixture.committer.commitStroke(
            fixture.page,
            fixture.horizontalLine(),
            BrushSpec.DEFAULT_BALLPOINT,
        )!!

        val outcome = fixture.committer.erasePartial(
            fixture.page,
            EraserPath.of(50f, 0f, radiusPoints = 10f),
        )

        assertEquals(1, outcome.strokesRemoved)
        assertEquals(2, outcome.fragmentsCreated)

        val live = fixture.note.state.strokesOn(fixture.page)
        assertEquals(2, live.size)
        assertTrue(original !in live, "the original must be tombstoned")

        // Each fragment's geometry must exist, and be its own file.
        val dataIds = live.map { fixture.note.state.strokeDataIdOf(it)!! }
        assertEquals(2, dataIds.distinct().size, "fragments must not share one geometry file")
        for (dataId in dataIds) {
            assertTrue(fixture.note.strokeDataExists(dataId))
            assertTrue(fixture.note.readStrokeData(dataId).size >= 2)
        }
    }

    @Test
    fun partialEraseIsASingleUndoStep() {
        val fixture = Fixture()
        val original = fixture.committer.commitStroke(
            fixture.page,
            fixture.horizontalLine(),
            BrushSpec.DEFAULT_BALLPOINT,
        )!!

        fixture.committer.erasePartial(fixture.page, EraserPath.of(50f, 0f, radiusPoints = 10f))
        assertEquals(2, fixture.note.state.strokesOn(fixture.page).size)

        assertTrue(fixture.note.document.undo())
        assertEquals(listOf(original), fixture.note.state.strokesOn(fixture.page))
    }

    @Test
    fun partialEraseKeepsTheBrushOnEachFragment() {
        val fixture = Fixture()
        val brush = BrushSpec.of(PenKind.FOUNTAIN).copy(sizePoints = 3.5f)
        fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), brush)

        fixture.committer.erasePartial(fixture.page, EraserPath.of(50f, 0f, radiusPoints = 10f))

        for (strokeId in fixture.note.state.strokesOn(fixture.page)) {
            val fragmentBrush = fixture.note.state.brushOf(strokeId)
            assertEquals(PenKind.FOUNTAIN, fragmentBrush.pen)
            assertEquals(3.5f, fragmentBrush.sizePoints)
        }
    }

    /** Cleaning up highlighting must never risk the writing underneath. */
    @Test
    fun highlighterOnlyErasingLeavesInkAlone() {
        val fixture = Fixture()
        val ink = fixture.committer.commitStroke(
            fixture.page,
            fixture.horizontalLine(),
            BrushSpec.of(PenKind.BALLPOINT),
        )!!
        fixture.committer.commitStroke(
            fixture.page,
            fixture.horizontalLine(y = 1f),
            BrushSpec.of(PenKind.HIGHLIGHTER),
        )

        val outcome = fixture.committer.erasePartial(
            fixture.page,
            EraserPath.of(50f, 0f, radiusPoints = 200f),
            target = com.example.noteapp.core.tools.EraserTarget.HIGHLIGHTER,
        )

        assertEquals(1, outcome.strokesRemoved, "only the highlighter should have gone")
        assertTrue(ink in fixture.note.state.strokesOn(fixture.page), "the ink must survive")
    }

    @Test
    fun anEraserMissingEverythingChangesNothing() {
        val fixture = Fixture()
        fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)
        val hashBefore = fixture.note.state.contentHash()

        val outcome = fixture.committer.erasePartial(
            fixture.page,
            EraserPath.of(500f, 500f, radiusPoints = 10f),
        )

        assertTrue(!outcome.changedAnything)
        assertEquals(hashBefore, fixture.note.state.contentHash())
    }

    @Test
    fun erasingAcrossAStrokeEndRemovesItEntirely() {
        val fixture = Fixture()
        fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)

        val outcome = fixture.committer.erasePartial(
            fixture.page,
            EraserPath.of(50f, 0f, radiusPoints = 300f),
        )
        assertEquals(1, outcome.strokesRemoved)
        assertEquals(0, outcome.fragmentsCreated)
        assertEquals(emptyList(), fixture.note.state.strokesOn(fixture.page))
    }

    @Test
    fun clearPageRemovesEverythingInOneStep() {
        val fixture = Fixture()
        repeat(6) { index ->
            fixture.committer.commitStroke(
                fixture.page,
                fixture.horizontalLine(y = index * 10f),
                BrushSpec.DEFAULT_BALLPOINT,
            )
        }

        val outcome = fixture.committer.clearPage(fixture.page)
        assertEquals(6, outcome.strokesRemoved)
        assertEquals(emptyList(), fixture.note.state.strokesOn(fixture.page))

        assertTrue(fixture.note.document.undo())
        assertEquals(6, fixture.note.state.strokesOn(fixture.page).size)
    }

    /** Clearing wipes what was written on an imported document, not the document. */
    @Test
    fun clearPageLeavesTheImportedPdf() {
        val fixture = Fixture()
        val asset = "a".repeat(64) + ".pdf"
        val page = fixture.note.document.addPdfPages(asset, listOf(PageSize.DEFAULT)).single()
        fixture.committer.commitStroke(page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)

        assertEquals(1, fixture.committer.clearPage(page).strokesRemoved)

        assertEquals(emptyList(), fixture.note.state.strokesOn(page))
        assertEquals(asset, fixture.note.state.pdfPageOf(page)?.asset)
    }

    @Test
    fun whatIsLeftOfAPartlyErasedStrokeIsStillTiedToItsRecording() {
        val fixture = Fixture()
        val track = fixture.note.document.beginAudioTrack(0L)
        fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)
            .also { stroke ->
                fixture.note.document.edit("mark") {
                    set(stroke!!, Fields.AUDIO_REF, FieldValue.Ref(track))
                    setLong(stroke, Fields.AUDIO_AT, 4_200L)
                }
            }

        fixture.committer.erasePartial(fixture.page, EraserPath.of(50f, 0f, radiusPoints = 10f))

        val fragments = fixture.note.state.strokesOn(fixture.page)
        assertEquals(2, fragments.size)
        fragments.forEach { assertEquals(AudioMark(track, 4_200L), fixture.note.state.audioMarkOf(it)) }
    }

    /**
     * Fragments must survive a reopen, which is the real test of the write-ordering rule: the
     * geometry has to be durable before the operation that names it.
     */
    @Test
    fun fragmentsSurviveClosingAndReopeningTheNote() {
        val fixture = Fixture()
        fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)
        fixture.committer.erasePartial(fixture.page, EraserPath.of(50f, 0f, radiusPoints = 10f))
        fixture.note.close()

        fixture.store.open(NoteId("note000000000001"), ACTOR_A).use { reopened ->
            val page = reopened.state.pages().single()
            val strokes = reopened.state.strokesOn(page)
            assertEquals(2, strokes.size)
            for (strokeId in strokes) {
                val dataId = reopened.state.strokeDataIdOf(strokeId)!!
                assertTrue(
                    reopened.strokeDataExists(dataId),
                    "a fragment's geometry did not survive the reopen",
                )
            }
        }
    }

    @Test
    fun theCacheTracksCommitsAndErases() {
        val fixture = Fixture()
        assertEquals(0, fixture.cache.strokeCount(fixture.page))

        val id = fixture.committer.commitStroke(
            fixture.page,
            fixture.horizontalLine(),
            BrushSpec.DEFAULT_BALLPOINT,
        )!!
        assertEquals(1, fixture.cache.strokeCount(fixture.page))
        assertNotNull(fixture.cache.get(fixture.page, id))

        fixture.committer.eraseWholeStrokes(fixture.page, listOf(id))
        assertEquals(0, fixture.cache.strokeCount(fixture.page))
        assertNull(fixture.cache.get(fixture.page, id))
    }

    /** Highlighter strokes composite below ink however late they were drawn. */
    @Test
    fun drawOrderPutsHighlighterUnderneath() {
        val fixture = Fixture()
        val ink = fixture.committer.commitStroke(
            fixture.page,
            fixture.horizontalLine(),
            BrushSpec.of(PenKind.BALLPOINT),
        )!!
        val highlight = fixture.committer.commitStroke(
            fixture.page,
            fixture.horizontalLine(y = 1f),
            BrushSpec.of(PenKind.HIGHLIGHTER),
        )!!

        val order = fixture.cache.strokesInDrawOrder(fixture.page).map { it.id }
        assertEquals(listOf(highlight, ink), order, "the highlighter must be drawn first")
    }

    // ---- audio marks -------------------------------------------------------------------------

    @Test
    fun aStrokeWrittenWhileRecordingIsMarkedWithWhereItBeganNotWhereItEnded() {
        val fixture = Fixture()
        val track = fixture.note.document.beginAudioTrack(0)
        // The pen has just lifted at 10 s into the recording; the stroke took 400 ms to write.
        fixture.committer.audioPosition = { AudioMark(track, 10_000) }
        val line = fixture.horizontalLine(to = 100f) // 51 samples, 8 ms apart: 400 ms
        val id = fixture.committer.commitStroke(fixture.page, line, BrushSpec.DEFAULT_BALLPOINT)!!
        assertEquals(AudioMark(track, 10_000 - 400), fixture.note.state.audioMarkOf(id))
    }

    @Test
    fun aStrokeWrittenWithNoRecordingHasNoMark() {
        val fixture = Fixture()
        val id = fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)!!
        assertNull(fixture.note.state.audioMarkOf(id))
    }

    @Test
    fun aStrokeThatTookLongerThanTheRecordingHasBeenRunningIsMarkedAtTheStartNotBeforeIt() {
        val fixture = Fixture()
        val track = fixture.note.document.beginAudioTrack(0)
        fixture.committer.audioPosition = { AudioMark(track, 100) }
        val id = fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)!!
        assertEquals(0L, fixture.note.state.audioMarkOf(id)!!.atMillis)
    }

    @Test
    fun aRecordingThatStoppedMakesTheHookAnswerNullAndNothingIsMarked() {
        val fixture = Fixture()
        val track = fixture.note.document.beginAudioTrack(0)
        var recording = true
        fixture.committer.audioPosition = { if (recording) AudioMark(track, 5_000) else null }
        recording = false
        val id = fixture.committer.commitStroke(fixture.page, fixture.horizontalLine(), BrushSpec.DEFAULT_BALLPOINT)!!
        assertNull(fixture.note.state.audioMarkOf(id))
    }
}
