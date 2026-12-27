package com.example.noteapp.core.format

import com.example.noteapp.core.AppInfo
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.extrasOf
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.EMPTY_EXT
import com.example.noteapp.core.oplog.FieldValueCodec
import com.example.noteapp.core.oplog.OpCodec
import com.example.noteapp.core.oplog.OpId
import com.example.noteapp.core.oplog.Operation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class MalformedSnapshotException(message: String) : RuntimeException(message)

/**
 * `document.json` - the materialised document at a point in the operation log.
 *
 * ## Why a snapshot at all
 *
 * The operation log is the source of truth, but replaying every operation a note has ever
 * received would make opening a long-lived note slower the longer it has been used - and the
 * acceptance criterion is a flat two seconds for a 200-page note. A snapshot collapses the
 * history: load it, then replay only the journal written since.
 *
 * ## Why overlap is safe
 *
 * Each register is stored with the stamp that set it, so applying operations the snapshot already
 * contains changes nothing ([DocumentState] rejects a write whose stamp is not newer). The writer
 * therefore does not have to atomically swap the snapshot and the journal together: it writes the
 * snapshot, then trims the journal, and a crash in between simply means some operations get
 * replayed harmlessly.
 */
data class DocumentSnapshot(
    val noteId: NoteId,
    val objects: Map<ObjectId, DocumentState.ExportedObject>,
    val formatVersion: Int = AppInfo.FORMAT_VERSION,
    /** Greatest stamp folded into this snapshot. Diagnostics and sync use it. */
    val watermark: OpId? = null,
    val unsupportedOperations: List<Operation.Unsupported> = emptyList(),
    val ext: JsonObject = EMPTY_EXT,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put(KEY_FORMAT_VERSION, JsonPrimitive(formatVersion))
        put(KEY_NOTE_ID, JsonPrimitive(noteId.value))
        watermark?.let { put(KEY_WATERMARK, JsonPrimitive(it.encode())) }
        put(
            KEY_OBJECTS,
            buildJsonObject {
                for ((id, obj) in objects) {
                    put(
                        id.value,
                        buildJsonObject {
                            obj.type?.let { put(KEY_TYPE, JsonPrimitive(it)) }
                            obj.typeStamp?.let { put(KEY_TYPE_STAMP, JsonPrimitive(it.encode())) }
                            put(
                                KEY_FIELDS,
                                buildJsonObject {
                                    for ((name, register) in obj.fields) {
                                        put(
                                            name,
                                            buildJsonObject {
                                                put(
                                                    KEY_REGISTER_STAMP,
                                                    JsonPrimitive(register.stamp.encode()),
                                                )
                                                put(
                                                    KEY_REGISTER_VALUE,
                                                    FieldValueCodec.encode(register.value),
                                                )
                                            },
                                        )
                                    }
                                },
                            )
                        },
                    )
                }
            },
        )
        if (unsupportedOperations.isNotEmpty()) {
            put(KEY_UNSUPPORTED, JsonArray(unsupportedOperations.map { OpCodec.encode(it) }))
        }
        for ((key, value) in ext) put(key, value)
    }

    companion object {
        const val FILE_NAME: String = "document.json"

        private const val KEY_FORMAT_VERSION = "formatVersion"
        private const val KEY_NOTE_ID = "noteId"
        private const val KEY_WATERMARK = "watermark"
        private const val KEY_OBJECTS = "objects"
        private const val KEY_UNSUPPORTED = "unsupportedOps"
        private const val KEY_TYPE = "ty"
        private const val KEY_TYPE_STAMP = "tys"
        private const val KEY_FIELDS = "f"
        private const val KEY_REGISTER_VALUE = "v"
        private const val KEY_REGISTER_STAMP = "s"

        private val KNOWN_KEYS = setOf(
            KEY_FORMAT_VERSION, KEY_NOTE_ID, KEY_WATERMARK, KEY_OBJECTS, KEY_UNSUPPORTED,
        )

        /** Captures the current state of [state]. */
        fun of(noteId: NoteId, state: DocumentState): DocumentSnapshot = DocumentSnapshot(
            noteId = noteId,
            objects = state.export(),
            watermark = state.highestOpId,
            unsupportedOperations = state.unsupportedOperations,
        )

        fun fromJson(json: JsonObject): DocumentSnapshot {
            val noteId = json.string(KEY_NOTE_ID)
                ?: throw MalformedSnapshotException("snapshot has no '$KEY_NOTE_ID'")
            val objectsJson = json[KEY_OBJECTS] as? JsonObject
                ?: throw MalformedSnapshotException("snapshot has no '$KEY_OBJECTS' object")

            val objects = LinkedHashMap<ObjectId, DocumentState.ExportedObject>(objectsJson.size)
            for ((rawId, rawObject) in objectsJson) {
                val entry = rawObject as? JsonObject
                    ?: throw MalformedSnapshotException("object '$rawId' is not an object")
                val fieldsJson = entry[KEY_FIELDS] as? JsonObject ?: JsonObject(emptyMap())
                val fields = LinkedHashMap<String, DocumentState.Register>(fieldsJson.size)
                for ((name, rawRegister) in fieldsJson) {
                    val register = rawRegister as? JsonObject ?: continue
                    val stamp = register.string(KEY_REGISTER_STAMP)
                        ?.let { runCatching { OpId.parse(it) }.getOrNull() }
                        ?: throw MalformedSnapshotException(
                            "field '$name' of '$rawId' has no usable stamp",
                        )
                    val value = register[KEY_REGISTER_VALUE]
                        ?: throw MalformedSnapshotException(
                            "field '$name' of '$rawId' has no value",
                        )
                    fields[name] = DocumentState.Register(FieldValueCodec.decode(value), stamp)
                }
                objects[ObjectId(rawId)] = DocumentState.ExportedObject(
                    type = entry.string(KEY_TYPE),
                    typeStamp = entry.string(KEY_TYPE_STAMP)
                        ?.let { runCatching { OpId.parse(it) }.getOrNull() },
                    fields = fields,
                )
            }

            val unsupported = (json[KEY_UNSUPPORTED] as? JsonArray)
                ?.mapNotNull { element ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    runCatching { OpCodec.decode(obj) }.getOrNull() as? Operation.Unsupported
                }
                ?: emptyList()

            return DocumentSnapshot(
                noteId = NoteId(noteId),
                objects = objects,
                formatVersion = json.int(KEY_FORMAT_VERSION) ?: AppInfo.FORMAT_VERSION,
                watermark = json.string(KEY_WATERMARK)
                    ?.let { runCatching { OpId.parse(it) }.getOrNull() },
                unsupportedOperations = unsupported,
                ext = extrasOf(json, KNOWN_KEYS),
            )
        }

        /** Builds a fresh [DocumentState] from a snapshot. */
        fun restore(snapshot: DocumentSnapshot): DocumentState = DocumentState().apply {
            restore(
                objects = snapshot.objects,
                unsupported = snapshot.unsupportedOperations,
                highest = snapshot.watermark,
            )
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.let { if (it.isString) it.content else null }

        private fun JsonObject.int(key: String): Int? =
            (this[key] as? JsonPrimitive)?.content?.toIntOrNull()
    }
}
