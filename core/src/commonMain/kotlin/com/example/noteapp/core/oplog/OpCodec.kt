package com.example.noteapp.core.oplog

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.extrasOf
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class MalformedOperationException(message: String) : RuntimeException(message)

/**
 * JSON form of an [Operation].
 *
 * Written by hand rather than through `@Serializable` polymorphism for one reason: an operation
 * kind, or a key inside a known kind, that this build has never heard of has to come back out of
 * the file exactly as it went in. Generated polymorphic serialisers either reject the unknown
 * discriminator or quietly drop the extra keys, and both outcomes mean a user who opens a note on
 * an older device loses whatever a newer device wrote.
 *
 * Operations are stored as JSON rather than a packed binary form on purpose. They are small -
 * stroke geometry lives in `strokes/` and is referenced, not inlined - so the journal stays
 * compact anyway, and a corrupted note can be inspected and repaired with a text editor. See
 * FORMAT.md.
 */
object OpCodec {
    const val KEY_KIND = "k"
    const val KEY_ID = "id"
    const val KEY_TX = "tx"
    const val KEY_TARGET = "o"
    const val KEY_TYPE = "ty"
    const val KEY_FIELDS = "f"
    const val KEY_FIELD = "p"
    const val KEY_VALUE = "v"

    const val KIND_CREATE = "create"
    const val KIND_SET = "set"

    private val CREATE_KEYS = setOf(KEY_KIND, KEY_ID, KEY_TX, KEY_TARGET, KEY_TYPE, KEY_FIELDS)
    private val SET_KEYS = setOf(KEY_KIND, KEY_ID, KEY_TX, KEY_TARGET, KEY_FIELD, KEY_VALUE)

    fun encode(op: Operation): JsonObject = when (op) {
        is Operation.Unsupported -> op.raw

        is Operation.CreateObject -> buildJsonObject {
            put(KEY_KIND, JsonPrimitive(KIND_CREATE))
            put(KEY_ID, JsonPrimitive(op.id.encode()))
            op.tx?.let { put(KEY_TX, JsonPrimitive(it.value)) }
            put(KEY_TARGET, JsonPrimitive(op.target.value))
            put(KEY_TYPE, JsonPrimitive(op.type))
            if (op.fields.isNotEmpty()) {
                put(
                    KEY_FIELDS,
                    buildJsonObject {
                        for ((name, value) in op.fields) put(name, FieldValueCodec.encode(value))
                    },
                )
            }
            for ((key, value) in op.ext) put(key, value)
        }

        is Operation.SetField -> buildJsonObject {
            put(KEY_KIND, JsonPrimitive(KIND_SET))
            put(KEY_ID, JsonPrimitive(op.id.encode()))
            op.tx?.let { put(KEY_TX, JsonPrimitive(it.value)) }
            put(KEY_TARGET, JsonPrimitive(op.target.value))
            put(KEY_FIELD, JsonPrimitive(op.field))
            put(KEY_VALUE, FieldValueCodec.encode(op.value))
            for ((key, value) in op.ext) put(key, value)
        }
    }

    /**
     * @throws MalformedOperationException when the envelope itself is unreadable. Callers treat
     *   that as corruption and stop replaying - an operation with no usable [OpId] cannot be
     *   ordered, so it cannot be applied *or* safely carried forward.
     */
    fun decode(element: JsonElement): Operation {
        val obj = element as? JsonObject
            ?: throw MalformedOperationException("operation must be a JSON object, got $element")

        val id = obj.string(KEY_ID)?.let {
            runCatching { OpId.parse(it) }.getOrNull()
        } ?: throw MalformedOperationException("operation has no usable '$KEY_ID': $obj")

        val tx = obj.string(KEY_TX)?.let(::TxId)
        val kind = obj.string(KEY_KIND)
            ?: throw MalformedOperationException("operation has no '$KEY_KIND': $obj")

        return when (kind) {
            KIND_CREATE -> {
                val target = obj.string(KEY_TARGET)
                    ?: throw MalformedOperationException("create has no '$KEY_TARGET': $obj")
                val type = obj.string(KEY_TYPE)
                    ?: throw MalformedOperationException("create has no '$KEY_TYPE': $obj")
                val fields = (obj[KEY_FIELDS] as? JsonObject)
                    ?.mapValues { (_, value) -> FieldValueCodec.decode(value) }
                    ?: emptyMap()
                Operation.CreateObject(
                    id = id,
                    tx = tx,
                    target = ObjectId(target),
                    type = type,
                    fields = fields,
                    ext = extrasOf(obj, CREATE_KEYS),
                )
            }

            KIND_SET -> {
                val target = obj.string(KEY_TARGET)
                    ?: throw MalformedOperationException("set has no '$KEY_TARGET': $obj")
                val field = obj.string(KEY_FIELD)
                    ?: throw MalformedOperationException("set has no '$KEY_FIELD': $obj")
                val rawValue = obj[KEY_VALUE]
                    ?: throw MalformedOperationException("set has no '$KEY_VALUE': $obj")
                Operation.SetField(
                    id = id,
                    tx = tx,
                    target = ObjectId(target),
                    field = field,
                    value = FieldValueCodec.decode(rawValue),
                    ext = extrasOf(obj, SET_KEYS),
                )
            }

            // Readable envelope, unknown instruction: keep it, do not act on it.
            else -> Operation.Unsupported(id = id, tx = tx, kind = kind, raw = obj)
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.let { if (it.isString) it.content else null }
}
