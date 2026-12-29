package com.example.noteapp.core.live

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.referencedStrokeDataIds
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.OpCodec
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.VersionVector
import com.example.noteapp.core.sync.NoteHave

/**
 * What [note] has without a gap. The document only knows the last change it has of each device, and while it holds
 * something from the cloud whose predecessors have not come, that says nothing about those: see `SegmentLog.claim`.
 */
internal fun NoteStore.contiguousVersions(note: NoteStore.OpenNote): VersionVector = note.withDocumentLock {
    val have = runCatching { NoteJson.decodeFromString(NoteHave.serializer(), locks.fileSystem.read(noteDirectory(note.noteId) / NoteStore.SYNC_FILE) { readUtf8() }) }
        .getOrElse { NoteHave() }
    val all = note.state.versions()
    val actor = note.document.actor
    have.seen + if (have.loose.isEmpty()) all else VersionVector(mapOf(actor to all[actor]).filterValues { it > 0 })
}

/** What is in a note of [store] without a gap. */
suspend fun NoteSessions.contiguousVersions(store: NoteStore, id: NoteId): VersionVector = withNote(id) { store.contiguousVersions(it) }

/** Splits changes into messages of a bearable size, each complete up to its own `after`. */
internal fun changesMessages(
    note: NoteStore.OpenNote, operations: List<Operation>, before: VersionVector, after: VersionVector, perMessage: Int = 200, bytesPerMessage: Int = 256 * 1024,
): Sequence<LiveEnvelope> = sequence {
    val modified = note.manifest().modifiedAtMillis
    var from = before
    var at = 0
    do {
        val batch = ArrayList<Operation>()
        val strokes = LinkedHashMap<String, ByteArray>()
        var size = 0
        while (at < operations.size && batch.size < perMessage && size < bytesPerMessage) {
            val operation = operations[at++]
            batch += operation
            for (id in DocumentState().apply { apply(operation) }.referencedStrokeDataIds()) {
                note.strokeBytes(id)?.let { bytes -> if (strokes.put(id, bytes) == null) size += bytes.size }
            }
        }
        val last = at >= operations.size
        // They are in the order they were made in, so a part of them leaves out nothing before its end.
        val until = if (last) after else batch.fold(from) { seen, op -> seen + VersionVector(mapOf(op.id.actor to op.id.lamport)) }
        yield(LiveEnvelope(LiveMessage.Changes(from, until, modified, batch.map(OpCodec::encode), strokes.keys.toList(), more = !last), strokes.values.toList()))
        from = until
    } while (!last)
}

/** Why there is no connection. */
enum class LiveTrouble { NOT_REACHED, PASSWORD, NOBODY_THERE, FULL, NOT_A_SERVER }

data class LivePeer(val number: Int, val name: String)

data class LivePen(val page: ObjectId, val x: Float, val y: Float)

data class LiveStatus(
    val noteId: NoteId,
    val connected: Boolean = false,
    val peers: List<LivePeer> = emptyList(),
    val trouble: LiveTrouble? = null,
    /** Changes are on their way here that were made before this device came. */
    val catchingUp: Boolean = false,
    /** What was written here was turned away by whoever the note belongs to. */
    val isRefused: Boolean = false,
)
