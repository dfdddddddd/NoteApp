package com.example.noteapp.core.oplog

import com.example.noteapp.core.common.ObjectId
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * The value side of a document field.
 *
 * Deliberately small. Scalars cover almost everything; anything compound - a brush, a page size,
 * a transform, a background - is carried as [Json] and given a typed façade in
 * `com.example.noteapp.core.doc`. That has two payoffs: the operation schema never has to change
 * when a new kind of object appears, and unknown properties *inside* a compound value survive a
 * round trip for free, because the raw [JsonElement] is what gets stored.
 */
sealed interface FieldValue {

    /** Field explicitly cleared. Distinct from "never set", and used as the inverse of a create. */
    data object Absent : FieldValue

    data class Bool(val value: Boolean) : FieldValue

    data class Integer(val value: Long) : FieldValue

    data class Decimal(val value: Double) : FieldValue

    data class Text(val value: String) : FieldValue

    /** A pointer to another object in the same document, e.g. `parent`. */
    data class Ref(val value: ObjectId) : FieldValue

    /** A position key. See [FractionalIndex]. */
    data class Order(val value: FractionalIndex) : FieldValue

    /** A compound value. Typed accessors decode it; edits merge into it. */
    data class Json(val value: JsonElement) : FieldValue

    /**
     * A value whose type tag this build does not recognise, kept exactly as it was read so that
     * saving a note on an older build cannot destroy data a newer build wrote.
     */
    data class Opaque(val raw: JsonElement) : FieldValue

    val isAbsent: Boolean get() = this is Absent
}

// ---------------------------------------------------------------------------
// Readers. All total: a field of the wrong type reads as "not there" rather
// than throwing, because a document may legitimately come from a newer build.
// ---------------------------------------------------------------------------

fun FieldValue?.boolOr(default: Boolean): Boolean = (this as? FieldValue.Bool)?.value ?: default

fun FieldValue?.longOrNull(): Long? = when (this) {
    is FieldValue.Integer -> value
    is FieldValue.Decimal -> value.toLong()
    else -> null
}

fun FieldValue?.doubleOrNull(): Double? = when (this) {
    is FieldValue.Decimal -> value
    is FieldValue.Integer -> value.toDouble()
    else -> null
}

fun FieldValue?.floatOr(default: Float): Float = doubleOrNull()?.toFloat() ?: default

fun FieldValue?.stringOrNull(): String? = (this as? FieldValue.Text)?.value

fun FieldValue?.refOrNull(): ObjectId? = (this as? FieldValue.Ref)?.value

fun FieldValue?.orderOrNull(): FractionalIndex? = (this as? FieldValue.Order)?.value

fun FieldValue?.jsonOrNull(): JsonElement? = (this as? FieldValue.Json)?.value

// ---------------------------------------------------------------------------
// Codec. Hand-written so that an unrecognised type tag round-trips byte-for-byte.
// ---------------------------------------------------------------------------

/**
 * `{"t": <tag>, "v": <payload>}`. See FORMAT.md section "Field values".
 */
object FieldValueCodec {
    private const val KEY_TYPE = "t"
    private const val KEY_VALUE = "v"

    const val TAG_ABSENT = "nil"
    const val TAG_BOOL = "bool"
    const val TAG_INT = "int"
    const val TAG_DECIMAL = "num"
    const val TAG_TEXT = "str"
    const val TAG_REF = "ref"
    const val TAG_ORDER = "ord"
    const val TAG_JSON = "json"

    fun encode(value: FieldValue): JsonElement = when (value) {
        FieldValue.Absent -> tagged(TAG_ABSENT, null)
        is FieldValue.Bool -> tagged(TAG_BOOL, JsonPrimitive(value.value))
        is FieldValue.Integer -> tagged(TAG_INT, JsonPrimitive(value.value))
        is FieldValue.Decimal -> tagged(TAG_DECIMAL, JsonPrimitive(value.value))
        is FieldValue.Text -> tagged(TAG_TEXT, JsonPrimitive(value.value))
        is FieldValue.Ref -> tagged(TAG_REF, JsonPrimitive(value.value.value))
        is FieldValue.Order -> tagged(TAG_ORDER, JsonPrimitive(value.value.key))
        is FieldValue.Json -> tagged(TAG_JSON, value.value)
        // Re-emitted exactly as read, including any sibling keys we never understood.
        is FieldValue.Opaque -> value.raw
    }

    fun decode(element: JsonElement): FieldValue {
        val obj = element as? JsonObject ?: return FieldValue.Opaque(element)
        val tag = (obj[KEY_TYPE] as? JsonPrimitive)?.contentOrNullSafe()
            ?: return FieldValue.Opaque(element)
        val payload = obj[KEY_VALUE]
        return when (tag) {
            TAG_ABSENT -> FieldValue.Absent
            TAG_BOOL -> payload?.asBool()?.let(FieldValue::Bool) ?: FieldValue.Opaque(element)
            TAG_INT -> payload?.asLong()?.let(FieldValue::Integer) ?: FieldValue.Opaque(element)
            TAG_DECIMAL -> payload?.asDouble()?.let(FieldValue::Decimal) ?: FieldValue.Opaque(element)
            TAG_TEXT -> payload?.asString()?.let(FieldValue::Text) ?: FieldValue.Opaque(element)
            TAG_REF -> payload?.asString()?.let { FieldValue.Ref(ObjectId(it)) }
                ?: FieldValue.Opaque(element)
            TAG_ORDER -> payload?.asString()?.let { FieldValue.Order(FractionalIndex(it)) }
                ?: FieldValue.Opaque(element)
            TAG_JSON -> payload?.let(FieldValue::Json) ?: FieldValue.Opaque(element)
            else -> FieldValue.Opaque(element)
        }
    }

    private fun tagged(tag: String, payload: JsonElement?): JsonObject = buildJsonObject {
        put(KEY_TYPE, JsonPrimitive(tag))
        if (payload != null && payload != JsonNull) put(KEY_VALUE, payload)
    }

    private fun JsonPrimitive.contentOrNullSafe(): String? = if (isString) content else null

    private fun JsonElement.asBool(): Boolean? =
        (this as? JsonPrimitive)?.content?.let { if (it == "true") true else if (it == "false") false else null }

    private fun JsonElement.asLong(): Long? = (this as? JsonPrimitive)?.content?.toLongOrNull()

    private fun JsonElement.asDouble(): Double? = (this as? JsonPrimitive)?.content?.toDoubleOrNull()

    private fun JsonElement.asString(): String? =
        (this as? JsonPrimitive)?.let { if (it.isString) it.content else null }
}
