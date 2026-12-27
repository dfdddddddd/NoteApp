package com.example.noteapp.core

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

/** A clock the test drives by hand, so nothing depends on how fast the suite runs. */
class FakeClock(private var millis: Long = 1_700_000_000_000) : Clock {
    override fun nowMillis(): Long = millis

    fun advance(by: Long) {
        millis += by
    }

    fun set(to: Long) {
        millis = to
    }
}

fun newFakeFileSystem(): FakeFileSystem = FakeFileSystem().apply {
    // Snapshotting renames over a file the journal may still have open on some platforms.
    allowDeletingOpenFiles = true
    allowClobberingEmptyDirectories = true
}

val TEST_LIBRARY_ROOT: Path = "/library".toPath()

val ACTOR_A = ActorId("actorAAAAAAA")
val ACTOR_B = ActorId("actorBBBBBBB")
val ACTOR_C = ActorId("actorCCCCCCC")

/** Captures committed transactions so tests can assert on grouping and durability boundaries. */
class RecordingSink : com.example.noteapp.core.doc.NoteDocument.OperationSink {
    val transactions = mutableListOf<List<com.example.noteapp.core.oplog.Operation>>()

    val operations: List<com.example.noteapp.core.oplog.Operation>
        get() = transactions.flatten()

    override fun commit(operations: List<com.example.noteapp.core.oplog.Operation>) {
        transactions += operations
    }
}

/** A document wired to a recording sink, with deterministic ids and a hand-driven clock. */
fun testDocument(
    actor: ActorId = ACTOR_A,
    seed: Int = 1,
    clock: FakeClock = FakeClock(),
    sink: RecordingSink = RecordingSink(),
): Triple<com.example.noteapp.core.doc.NoteDocument, RecordingSink, FakeClock> {
    val document = com.example.noteapp.core.doc.NoteDocument(
        noteId = com.example.noteapp.core.common.NoteId("testnote00000001"),
        state = com.example.noteapp.core.oplog.DocumentState(),
        lamport = com.example.noteapp.core.oplog.LamportClock(actor),
        wallClock = clock,
        sink = sink,
        random = kotlin.random.Random(seed),
    )
    return Triple(document, sink, clock)
}
