package com.example.noteapp.core.sync

import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.StoredOnlyDeflate
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.zip.FileByteRangeSource
import com.example.noteapp.core.format.zip.ZipReader
import com.example.noteapp.core.format.zip.ZipWriter
import com.example.noteapp.core.lock.NoteSeal
import com.example.noteapp.core.oplog.OpCodec
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.VersionVector
import com.example.noteapp.core.stats.SessionLog
import com.example.noteapp.core.stats.TimeSession
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import okio.Closeable
import okio.FileSystem
import okio.Path
import okio.Sink
import okio.buffer
import okio.use

class MalformedSegmentException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Written by a later version of the app than this one, in a way it cannot read. */
class NewerSegmentException(version: Int) : RuntimeException("segment format $version is newer than this app")

@Serializable
data class SegmentHeader(
    val formatVersion: Int = FORMAT_VERSION,
    /**
     * What a copy must have seen for this segment to complete it up to [after].
     *
     * The segment holds every change that is in [after] and not in this.
     */
    val before: VersionVector,
    val after: VersionVector,
    /** When the note was last edited, as of these changes. */
    val modifiedAtMillis: Long = 0L,
    /** What it is sealed with. The rest of it is then a segment like any other, inside this one. */
    val lock: SegmentLock? = null,
) {
    companion object {
        const val FORMAT_VERSION: Int = 1

        /** An app that knows nothing of locks must not take a sealed segment for a damaged one. */
        const val SEALED_FORMAT_VERSION: Int = 2
    }
}

/** Which key a segment is sealed with, for whoever has the vault's. */
@Serializable
data class SegmentLock(val vault: String, val salt: String)

/**
 * Some changes to one note (or to the library), with the strokes they name: what a device sends.
 *
 * A ZIP, like everything else here, holding `segment.json`, `changes.json`, `sessions.jsonl` and
 * `strokes/`. Written once and never changed.
 *
 * That of a locked note holds only `segment.json` and, in parts, `sealed/`: the whole of it as it
 * would otherwise have been, sealed.
 */
object SegmentFile {
    private const val HEADER = "segment.json"
    private const val CHANGES = "changes.json"
    private const val STROKES = "strokes/"
    private const val SEALED = "sealed/"

    /** A sealed segment is taken into memory this much at a time. */
    private const val PART = 1024 * 1024

    fun write(
        fileSystem: FileSystem,
        path: Path,
        deflate: Deflate,
        header: SegmentHeader,
        operations: List<Operation>,
        sessions: List<TimeSession> = emptyList(),
        strokeIds: Collection<String> = emptyList(),
        /** A stroke's stored form; null for one that is not here, which is left out. */
        stroke: (String) -> ByteArray? = { null },
        seal: NoteSeal? = null,
    ) {
        path.parent?.let { fileSystem.createDirectories(it) }
        if (seal == null) return write(fileSystem.sink(path), deflate, header, operations, sessions, strokeIds, stroke)
        val inside = bodyOf(path)
        try {
            write(seal.sink(fileSystem.sink(inside)), deflate, header, operations, sessions, strokeIds, stroke)
            val outside = header.copy(formatVersion = SegmentHeader.SEALED_FORMAT_VERSION, lock = SegmentLock(seal.vaultId, seal.salt))
            // What is sealed does not get any smaller.
            ZipWriter(fileSystem.sink(path).buffer(), StoredOnlyDeflate).use { zip ->
                zip.addFile(HEADER, NoteJson.encodeToString(SegmentHeader.serializer(), outside).encodeToByteArray())
                fileSystem.source(inside).buffer().use { from ->
                    var part = 0
                    while (!from.exhausted()) {
                        from.request(PART.toLong())
                        zip.addFile("$SEALED${part++}", from.readByteArray(minOf(PART.toLong(), from.buffer.size)))
                    }
                }
            }
        } finally {
            fileSystem.delete(inside, mustExist = false)
        }
    }

    private fun bodyOf(path: Path): Path = path.parent!! / "${path.name}.body"

    private fun write(
        into: Sink, deflate: Deflate, header: SegmentHeader, operations: List<Operation>,
        sessions: List<TimeSession>, strokeIds: Collection<String>, stroke: (String) -> ByteArray?,
    ) {
        ZipWriter(into.buffer(), deflate).use { zip ->
            zip.addFile(HEADER, NoteJson.encodeToString(SegmentHeader.serializer(), header).encodeToByteArray())
            val changes = JsonArray(operations.map(OpCodec::encode))
            zip.addFile(CHANGES, NoteJson.encodeToString(JsonArray.serializer(), changes).encodeToByteArray())
            if (sessions.isNotEmpty()) {
                zip.addFile(SessionLog.FILE_NAME, sessions.joinToString("") { SessionLog.encode(it) + "\n" }.encodeToByteArray())
            }
            for (id in strokeIds.toSortedSetOfNames()) {
                stroke(id)?.let { zip.addFile(STROKES + id + NoteStore.STROKE_EXTENSION, it) }
            }
        }
    }

    private fun Collection<String>.toSortedSetOfNames() = distinct().sorted()

    fun open(
        fileSystem: FileSystem, path: Path, deflate: Deflate,
        /** What opens a sealed one. May throw `NoteLockedException`. */
        sealFor: (SegmentLock) -> NoteSeal = { throw MalformedSegmentException("sealed, where nothing is") },
    ): Reader {
        val zip = reading { ZipReader.open(fileSystem, path, deflate) }
        val lock = zip.closedOnFailure { headerOf(zip).lock } ?: return zip.closedOnFailure { Reader(zip, "") }
        val inside = bodyOf(path)
        fun clearUp() = fileSystem.delete(inside, mustExist = false)
        try {
            val seal = zip.use {
                val seal = sealFor(lock)
                reading {
                    fileSystem.write(inside) {
                        var part = 0
                        while ("$SEALED$part" in zip) write(zip.read("$SEALED${part++}"))
                    }
                }
                seal
            }
            val opened = reading { ZipReader.open(FileByteRangeSource.of(seal.open(fileSystem.openReadOnly(inside))), deflate) }
            return opened.closedOnFailure { Reader(opened, seal.name, ::clearUp) }
        } catch (failure: Throwable) {
            clearUp()
            throw failure
        }
    }

    private inline fun <T> ZipReader.closedOnFailure(block: () -> T): T = try {
        block()
    } catch (failure: Throwable) {
        close()
        throw failure
    }

    private fun headerOf(zip: ZipReader): SegmentHeader {
        val header = reading { NoteJson.decodeFromString(SegmentHeader.serializer(), zip.readUtf8(HEADER)) }
        val known = if (header.lock == null) SegmentHeader.FORMAT_VERSION else SegmentHeader.SEALED_FORMAT_VERSION
        if (header.formatVersion > known) throw NewerSegmentException(header.formatVersion)
        return header
    }

    class Reader internal constructor(private val zip: ZipReader, lock: String, private val onClosed: () -> Unit = {}) : Closeable {
        val header: SegmentHeader = headerOf(zip)

        /** What it holds, and what it was sealed with. */
        val info: SegmentInfo = SegmentInfo(header.before, header.after, lock)

        val operations: List<Operation> = reading {
            (NoteJson.parseToJsonElement(zip.readUtf8(CHANGES)) as JsonArray).map(OpCodec::decode)
        }

        val sessions: List<TimeSession> = reading {
            if (SessionLog.FILE_NAME in zip) SessionLog.decode(zip.readUtf8(SessionLog.FILE_NAME)) else emptyList()
        }

        val strokeIds: List<String> = zip.entries.map { it.name }
            .filter { it.startsWith(STROKES) && !it.endsWith('/') }
            .map { name ->
                name.removePrefix(STROKES).removeSuffix(NoteStore.STROKE_EXTENSION).also {
                    if (!NoteStore.OpenNote.isSafeStrokeId(it)) throw MalformedSegmentException("not a stroke: '$name'")
                }
            }

        fun stroke(id: String): ByteArray = reading { zip.read(STROKES + id + NoteStore.STROKE_EXTENSION) }

        override fun close() = try { zip.close() } finally { onClosed() }
    }

    /** Whatever goes wrong reading a damaged file, it is one thing to the caller: a damaged file. */
    private inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (known: NewerSegmentException) {
        throw known
    } catch (failure: RuntimeException) {
        throw MalformedSegmentException("unreadable segment: ${failure.message}", failure)
    } catch (failure: okio.IOException) {
        throw MalformedSegmentException("unreadable segment: ${failure.message}", failure)
    }
}
