package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.OpId
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.TxId
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.use

/**
 * The journal is the mechanism behind "force-closing the app mid-stroke loses at most that
 * stroke", so the interesting cases here are all about damage: torn writes, flipped bits and
 * garbage tails.
 */
class JournalTest {

    private val path = "/library/notes/n1/journal.oplog".toPath()

    private fun operation(lamport: Long, field: String, value: String) = Operation.SetField(
        id = OpId(lamport, ACTOR_A),
        tx = TxId("tx$lamport"),
        target = ObjectId("obj0000000000001"),
        field = field,
        value = FieldValue.Text(value),
    )

    @Test
    fun appendedTransactionsReplayInOrder() {
        val fileSystem = newFakeFileSystem()
        Journal(fileSystem, path).use { journal ->
            journal.append(listOf(operation(1, "a", "one")))
            journal.append(listOf(operation(2, "b", "two"), operation(3, "c", "three")))
        }

        val result = Journal.read(fileSystem, path)
        assertEquals(2, result.transactionCount)
        assertEquals(3, result.operations.size)
        assertFalse(result.wasTruncated)
        assertEquals(
            listOf("one", "two", "three"),
            result.operations.map { ((it as Operation.SetField).value as FieldValue.Text).value },
        )
    }

    @Test
    fun emptyTransactionWritesNothing() {
        val fileSystem = newFakeFileSystem()
        Journal(fileSystem, path).use { it.append(emptyList()) }
        assertEquals(0, Journal.read(fileSystem, path).transactionCount)
    }

    @Test
    fun missingJournalReadsAsEmpty() {
        val result = Journal.read(newFakeFileSystem(), path)
        assertEquals(0, result.transactionCount)
        assertTrue(result.operations.isEmpty())
        assertFalse(result.wasTruncated)
    }

    @Test
    fun reopeningAppendsRatherThanOverwriting() {
        val fileSystem = newFakeFileSystem()
        Journal(fileSystem, path).use { it.append(listOf(operation(1, "a", "one"))) }
        Journal(fileSystem, path).use { it.append(listOf(operation(2, "b", "two"))) }

        assertEquals(2, Journal.read(fileSystem, path).transactionCount)
    }

    /**
     * The force-close case: the process died partway through writing a frame. Everything before it
     * must still be readable, and the damaged tail must be reported so it can be cut off.
     */
    @Test
    fun tornFinalFrameLosesOnlyThatTransaction() {
        val fileSystem = newFakeFileSystem()
        Journal(fileSystem, path).use { journal ->
            journal.append(listOf(operation(1, "a", "one")))
            journal.append(listOf(operation(2, "b", "two")))
            journal.append(listOf(operation(3, "c", "three")))
        }

        val whole = fileSystem.read(path) { readByteArray() }
        // Cut the file mid-way through the last frame.
        val torn = whole.copyOf(whole.size - 12)
        fileSystem.write(path) { write(torn) }

        val result = Journal.read(fileSystem, path)
        assertEquals(2, result.transactionCount, "only the in-flight transaction should be lost")
        assertTrue(result.wasTruncated)
        assertTrue(result.damagedTailBytes > 0)

        Journal.truncateTo(fileSystem, path, result.validBytes)
        val afterRepair = Journal.read(fileSystem, path)
        assertEquals(2, afterRepair.transactionCount)
        assertFalse(afterRepair.wasTruncated, "repair should leave a clean file")
    }

    @Test
    fun appendAfterRepairIsReadable() {
        val fileSystem = newFakeFileSystem()
        Journal(fileSystem, path).use { journal ->
            journal.append(listOf(operation(1, "a", "one")))
            journal.append(listOf(operation(2, "b", "two")))
        }
        val whole = fileSystem.read(path) { readByteArray() }
        fileSystem.write(path) { write(whole.copyOf(whole.size - 7)) }

        val damaged = Journal.read(fileSystem, path)
        Journal.truncateTo(fileSystem, path, damaged.validBytes)

        Journal(fileSystem, path).use { it.append(listOf(operation(9, "d", "nine"))) }

        val result = Journal.read(fileSystem, path)
        assertEquals(2, result.transactionCount)
        assertFalse(result.wasTruncated)
        assertEquals("nine", ((result.operations.last() as Operation.SetField).value as FieldValue.Text).value)
    }

    @Test
    fun flippedBitInsideAFrameStopsReplayThere() {
        val fileSystem = newFakeFileSystem()
        Journal(fileSystem, path).use { journal ->
            journal.append(listOf(operation(1, "a", "one")))
            journal.append(listOf(operation(2, "b", "two")))
        }
        val bytes = fileSystem.read(path) { readByteArray() }
        // Corrupt a byte inside the first frame's payload, past the 12-byte header.
        val index = Journal.MAGIC.length + 4 + 8 + 5
        bytes[index] = (bytes[index].toInt() xor 0x7F).toByte()
        fileSystem.write(path) { write(bytes) }

        val result = Journal.read(fileSystem, path)
        assertEquals(0, result.transactionCount, "a frame failing its checksum must not be applied")
        assertTrue(result.wasTruncated)
    }

    @Test
    fun garbageFileReadsAsEmptyRatherThanThrowing() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) { writeUtf8("this is not a journal at all") }

        val result = Journal.read(fileSystem, path)
        assertEquals(0, result.transactionCount)
        assertTrue(result.wasTruncated)
    }

    @Test
    fun unknownOperationKindsSurviveAReplay() {
        val fileSystem = newFakeFileSystem()
        val unknown = Operation.Unsupported(
            id = OpId(4, ACTOR_A),
            tx = TxId("tx4"),
            kind = "applyGravity",
            raw = kotlinx.serialization.json.buildJsonObject {
                put("k", kotlinx.serialization.json.JsonPrimitive("applyGravity"))
                put("id", kotlinx.serialization.json.JsonPrimitive("4@${ACTOR_A.value}"))
                put("tx", kotlinx.serialization.json.JsonPrimitive("tx4"))
                put("strength", kotlinx.serialization.json.JsonPrimitive(9.8))
            },
        )
        Journal(fileSystem, path).use { it.append(listOf(unknown)) }

        val replayed = Journal.read(fileSystem, path).operations.single()
        assertTrue(replayed is Operation.Unsupported)
        assertEquals("applyGravity", (replayed as Operation.Unsupported).kind)
        assertEquals(unknown.raw, replayed.raw, "the raw operation must come back byte-identical")
    }

    @Test
    fun largeJournalReplaysCompletely() {
        val fileSystem = newFakeFileSystem()
        Journal(fileSystem, path).use { journal ->
            repeat(2_000) { journal.append(listOf(operation(it.toLong() + 1, "f$it", "v$it"))) }
        }
        val result = Journal.read(fileSystem, path)
        assertEquals(2_000, result.transactionCount)
        assertFalse(result.wasTruncated)
    }
}
