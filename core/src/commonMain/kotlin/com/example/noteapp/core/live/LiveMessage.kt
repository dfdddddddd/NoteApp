package com.example.noteapp.core.live

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.oplog.OpCodec
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.VersionVector
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okio.Buffer

/** What those who write together say to each other. The server passes it on and cannot read it. */
@Serializable
internal sealed interface LiveMessage {
    /** Said on coming, to everyone, and back to whoever came. */
    @Serializable
    @SerialName("hello")
    data class Hello(
        val name: String,
        /** What of the note the speaker has. */
        val has: VersionVector,
        val title: String = "",
        val answer: Boolean = false,
    ) : LiveMessage

    /** Asks for what is missing. */
    @Serializable
    @SerialName("ask")
    data class Ask(val since: VersionVector) : LiveMessage

    /** Changes to the note, for whoever has [before]. The strokes they name are the parts of the message. */
    @Serializable
    @SerialName("changes")
    data class Changes(
        val before: VersionVector,
        val after: VersionVector,
        val modifiedAtMillis: Long,
        val operations: List<JsonElement>,
        val strokes: List<String> = emptyList(),
        /** The answer to an [Ask] can take several. */
        val more: Boolean = false,
    ) : LiveMessage {
        fun decoded(): List<Operation> = operations.map(OpCodec::decode)
    }

    /** Asks for pictures and other files that changes named. */
    @Serializable
    @SerialName("need")
    data class Need(val files: List<String>) : LiveMessage

    /** One of [count] parts of a file. */
    @Serializable
    @SerialName("file")
    data class FilePart(val name: String, val index: Int, val count: Int) : LiveMessage

    /** Said by whoever lent the note: it has all of this now, with the pictures. */
    @Serializable
    @SerialName("got")
    data class Got(val has: VersionVector) : LiveMessage

    /** Said by whoever lent the note: changes that came were not taken in, for they were not allowed. */
    @Serializable
    @SerialName("refused")
    data object Refused : LiveMessage

    /** Where the pen is, or nowhere. */
    @Serializable
    @SerialName("pen")
    data class Pen(val page: ObjectId? = null, val x: Float = 0f, val y: Float = 0f) : LiveMessage
}

/** A message with the bytes that go with it. */
internal class LiveEnvelope(val message: LiveMessage, val parts: List<ByteArray> = emptyList()) {
    fun encode(): ByteArray {
        val json = NoteJson.encodeToString(LiveMessage.serializer(), message).encodeToByteArray()
        val buffer = Buffer().writeInt(json.size).write(json).writeInt(parts.size)
        for (part in parts) buffer.writeInt(part.size).write(part)
        return buffer.readByteArray()
    }

    companion object {
        /** Null for what is not one, or is of a kind a later version of the app has added. */
        fun decode(bytes: ByteArray): LiveEnvelope? = try {
            val buffer = Buffer().write(bytes)
            fun block(): ByteArray {
                val size = buffer.readInt()
                require(size in 0..buffer.size) { "a part of $size bytes" }
                return buffer.readByteArray(size.toLong())
            }
            val message = NoteJson.decodeFromString(LiveMessage.serializer(), block().decodeToString())
            val count = buffer.readInt()
            require(count in 0..bytes.size / Int.SIZE_BYTES) { "$count parts" }
            LiveEnvelope(message, List(count) { block() })
        } catch (_: RuntimeException) {
            null
        } catch (_: okio.IOException) {
            null
        }
    }
}

/** Seals messages for one meeting. */
internal class LiveSeal(private val crypto: Crypto, private val meeting: MeetingKey) {
    fun seal(envelope: LiveEnvelope): ByteArray = meeting.seal(crypto, envelope.encode())

    /** Null when it was not sealed by somebody with the invitation. */
    fun open(sealed: ByteArray): LiveEnvelope? = meeting.open(crypto, sealed)?.let(LiveEnvelope::decode)
}
