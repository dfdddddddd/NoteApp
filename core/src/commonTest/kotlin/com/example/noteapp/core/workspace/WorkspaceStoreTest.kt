package com.example.noteapp.core.workspace

import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileSystem

/**
 * Session restore.
 *
 * The acceptance question is "does the app come back where I left it", and the interesting half of
 * it is what happens when it cannot: a note deleted on another device, a file written by a build
 * that knew more, a file truncated by a crash. None of those may stop the app from starting, and
 * none of them is testable on a device - they are all testable here.
 */
class WorkspaceStoreTest {

    private val random = Random(11)
    private val policy = WorkspacePolicy()
    private val path = TEST_LIBRARY_ROOT / WorkspaceStore.FILE_NAME

    private fun note(n: Int) = NoteId("note00000000000$n")

    private fun store(fileSystem: FileSystem) = WorkspaceStore(fileSystem, path, policy)

    private fun Workspace.open(n: Int): Workspace =
        openNote(note(n), "Note $n", random = random, policy = policy)

    @Test
    fun aSessionComesBackWithItsTabsPanesAndViews() {
        val fileSystem = newFakeFileSystem()
        val saving = store(fileSystem)
        val built = saving.current
            .open(1)
            .open(2)
            .splitWithNote(note(3), "Note 3", SplitAxis.ROW, random = random, policy = policy)
        val anchored = built.withView(built.activeTab!!.id, ViewAnchor(40f, 2_000f, 1.25f))
        saving.setAndFlush(anchored)

        val restored = store(fileSystem).load { true }

        assertEquals(2, restored.leafCount)
        assertEquals(setOf(note(1), note(2), note(3)), restored.openNoteIds)
        assertEquals(note(3), restored.activeNoteId, "the focused pane should come back focused")
        assertEquals(ViewAnchor(40f, 2_000f, 1.25f), restored.activeTab?.view)
        assertEquals(anchored, restored)
    }

    @Test
    fun aFirstLaunchWithNoSessionFileIsAnEmptyWorkspace() {
        val restored = store(newFakeFileSystem()).load { true }
        assertTrue(restored.isEmpty)
        assertEquals(1, restored.leafCount)
    }

    /** Being unable to start is a far worse failure than losing the session. */
    @Test
    fun anUnreadableSessionFileIsReplacedRatherThanFatal() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(TEST_LIBRARY_ROOT)
        fileSystem.write(path) { writeUtf8("{ this is not json") }

        val restored = store(fileSystem).load { true }

        assertTrue(restored.isEmpty)
    }

    @Test
    fun aSessionFileFromANewerBuildKeepsWhateverItCanRead() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(TEST_LIBRARY_ROOT)
        // A leaf with a field this build has never heard of, which must not stop the tab loading.
        fileSystem.write(path) {
            writeUtf8(
                """
                {
                  "root": {
                    "type": "leaf",
                    "id": "pane1",
                    "tabs": [
                      { "id": "tab1", "noteId": "note000000000001", "title": "Note 1",
                        "pinned": true }
                    ],
                    "activeTabId": "tab1"
                  },
                  "focusedPaneId": "pane1",
                  "mysteryField": 7
                }
                """.trimIndent(),
            )
        }

        val restored = store(fileSystem).load { true }

        assertEquals(setOf(note(1)), restored.openNoteIds)
        assertEquals("Note 1", restored.activeTab?.title)
    }

    /** A note deleted while the app was closed leaves a tab that must not open an editor. */
    @Test
    fun tabsForNotesTheLibraryNoLongerHasAreDroppedOnLoad() {
        val fileSystem = newFakeFileSystem()
        val saving = store(fileSystem)
        saving.setAndFlush(saving.current.open(1).open(2))

        val restored = store(fileSystem).load { it == note(2) }

        assertEquals(setOf(note(2)), restored.openNoteIds)
        assertEquals(note(2), restored.activeNoteId)
    }

    @Test
    fun aSessionOfNothingButMissingNotesRestoresAsEmpty() {
        val fileSystem = newFakeFileSystem()
        val saving = store(fileSystem)
        saving.setAndFlush(saving.current.open(1))

        val restored = store(fileSystem).load { false }

        assertTrue(restored.isEmpty)
        assertEquals(1, restored.leafCount)
    }

    // ---------------------------------------------------------------- when it writes

    /**
     * A pan changes a tab's view anchor, and a pan is continuous. If that wrote a file, writing in
     * a note would write the session several times a second for the whole gesture.
     */
    @Test
    fun aViewChangeDoesNotWriteUntilSomethingFlushes() {
        val fileSystem = newFakeFileSystem()
        val saving = store(fileSystem)
        saving.setAndFlush(saving.current.open(1))
        val tab = saving.current.activeTab!!.id

        saving.update { it.withView(tab, ViewAnchor(0f, 500f, 2f)) }
        assertTrue(saving.isDirty)
        assertEquals(
            null,
            store(fileSystem).load { true }.activeTab?.view,
            "the pan should not have reached the disk yet",
        )

        assertTrue(saving.flush(), "flushing with changes pending should write")
        assertEquals(
            ViewAnchor(0f, 500f, 2f),
            store(fileSystem).load { true }.activeTab?.view,
        )
    }

    @Test
    fun flushingWithNothingPendingWritesNothing() {
        val fileSystem = newFakeFileSystem()
        val saving = store(fileSystem)
        saving.setAndFlush(saving.current.open(1))

        assertFalse(saving.isDirty)
        assertFalse(saving.flush())
    }

    /** A load is not a change, so the first flush after starting must not rewrite the file. */
    @Test
    fun loadingDoesNotLeaveTheStoreDirty() {
        val fileSystem = newFakeFileSystem()
        val saving = store(fileSystem)
        saving.setAndFlush(saving.current.open(1))

        val reading = store(fileSystem)
        reading.load { true }

        assertFalse(reading.isDirty)
        assertFalse(reading.flush())
    }

    /**
     * A repairing load does not rewrite the file by itself; the next real change does.
     *
     * Which is the behaviour to want. A load that dropped a tab writes nothing, so the stored
     * session is left as the user left it - and a note that was missing only because it was
     * trashed and then restored still has its tab when the app next starts. The stale entry cannot
     * accumulate either, because the first edit writes the whole workspace as it then stands.
     */
    @Test
    fun aRepairingLoadLeavesTheFileAloneAndTheNextChangeSettlesIt() {
        val fileSystem = newFakeFileSystem()
        val saving = store(fileSystem)
        saving.setAndFlush(saving.current.open(1).open(2))

        val reading = store(fileSystem)
        reading.load { it == note(1) }
        assertFalse(reading.isDirty, "a repair is not a user change")
        assertEquals(
            setOf(note(1), note(2)),
            store(fileSystem).load { true }.openNoteIds,
            "the file should still hold what was written",
        )

        reading.updateAndFlush { it.open(3) }

        assertEquals(setOf(note(1), note(3)), store(fileSystem).load { true }.openNoteIds)
    }

    @Test
    fun theStoreExposesTheWorkspaceAsStateForTheUiToFollow() {
        val saving = store(newFakeFileSystem())
        assertTrue(saving.workspace.value.isEmpty)
        saving.set(saving.current.open(1))
        assertEquals(note(1), saving.workspace.value.activeNoteId)
    }

    /** Every edit goes through the invariants, so nothing can store a tree that will not render. */
    @Test
    fun whatGoesInIsNormalisedOnTheWayThrough() {
        val saving = store(newFakeFileSystem())
        saving.set(
            Workspace(
                root = Pane.Split(
                    id = PaneId("split"),
                    axis = SplitAxis.ROW,
                    first = Pane.Leaf(PaneId("left"), listOf(Tab(TabId("t"), note(1)))),
                    second = Pane.Leaf(PaneId("right")),
                    fraction = 9f,
                ),
                focusedPaneId = PaneId("missing"),
            ),
        )

        // The empty half stays - a pane on the library is a pane - and the two things that were
        // actually broken are fixed: a fraction out of range, and a focus naming nothing.
        assertEquals(2, saving.current.leafCount)
        assertEquals(PaneId("left"), saving.current.focusedPaneId)
        val split = saving.current.root as Pane.Split
        assertEquals(1f - WorkspacePolicy().minFraction, split.fraction)
    }
}
