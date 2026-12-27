package com.example.noteapp.core.format

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.FieldValueCodec
import com.example.noteapp.core.oplog.OpId
import com.example.noteapp.core.oplog.StructuralFields
import com.example.noteapp.core.oplog.stringOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * What was in a note at one moment, and nothing about how it came to be there.
 *
 * No stamps, since going back to it is a new change with stamps of its own, and nothing that had
 * been deleted by then. So two moments with the same things in them are equal however they were
 * reached, and a version is a fraction of the size of `document.json`.
 */
class VersionContent(val objects: Map<ObjectId, Thing>) {
    data class Thing(val type: String, val fields: Map<String, FieldValue>)

    /** Names of the stroke and asset files it cannot be drawn without. */
    val strokeIds: Set<String> get() = objects.values.mapNotNullTo(mutableSetOf()) { it.fields[Fields.STROKE_DATA].stringOrNull() }
    val assetNames: Set<String> get() = objects.values.mapNotNullTo(mutableSetOf()) { it.fields[Fields.ASSET].stringOrNull() }

    /** Whether anybody has put anything in it: more than the note and its pages. */
    val isEmpty: Boolean get() = objects.values.all { it.type == ObjectTypes.NOTE || it.type == ObjectTypes.PAGE }

    /** The same text for the same content, whatever order it was made in. */
    fun encode(): String {
        val json = buildJsonObject {
            for ((id, thing) in objects.entries.sortedBy { it.key.value }) {
                put(id.value, buildJsonObject {
                    put(KEY_TYPE, JsonPrimitive(thing.type))
                    put(KEY_FIELDS, buildJsonObject {
                        for ((name, value) in thing.fields.entries.sortedBy { it.key }) put(name, FieldValueCodec.encode(value))
                    })
                })
            }
        }
        return NoteJson.encodeToString(JsonObject.serializer(), json)
    }

    /** A document with this in it, as if [actor] had just made all of it. */
    fun toState(actor: ActorId): DocumentState = DocumentState().apply {
        var number = 0L
        restore(
            objects.mapValues { (_, thing) ->
                val stamp = OpId(++number, actor)
                DocumentState.ExportedObject(thing.type, stamp, thing.fields.mapValues { DocumentState.Register(it.value, stamp) })
            },
        )
    }

    /** Makes the document this again, writing only what is different. */
    internal fun restoreInto(editor: NoteDocument.Editor) {
        val state = editor.state
        val nowhere = state.objectIds().filter { id ->
            id !in objects && state.exists(id) && !state.isDeleted(id) &&
                // What is in something that goes, goes with it.
                state.parentOf(id).let { it == null || it in objects } &&
                // Still being recorded: its sound is on no page yet, and would be lost.
                !(state.typeOf(id) == ObjectTypes.AUDIO_TRACK && state.field(id, Fields.ASSET) == null)
        }
        for ((id, thing) in objects) {
            if (!state.exists(id)) {
                editor.create(thing.type, fields = thing.fields, id = id)
                continue
            }
            for ((name, value) in thing.fields) if (state.field(id, name) != value) editor.set(id, name, value)
            for (name in state.fieldNames(id).toList()) {
                if (name !in thing.fields && isSaid(name, state.field(id, name))) editor.clear(id, name)
            }
        }
        nowhere.forEach(editor::delete)
    }

    companion object {
        private const val KEY_TYPE = "ty"
        private const val KEY_FIELDS = "f"

        /** Not cleared, and not a tombstone that has been lifted: the same as if it had never been written. */
        private fun isSaid(name: String, value: FieldValue?): Boolean =
            value != null && !value.isAbsent && !(name == StructuralFields.DELETED && value == FieldValue.Bool(false))

        fun of(state: DocumentState): VersionContent {
            val shown = HashMap<ObjectId, Boolean>()
            fun isShown(id: ObjectId): Boolean {
                shown[id]?.let { return it }
                // Said before asking the parent, so that a ring of parents ends.
                shown[id] = false
                val yes = state.exists(id) && !state.isDeleted(id) && (state.parentOf(id)?.let(::isShown) ?: true)
                shown[id] = yes
                return yes
            }
            return VersionContent(
                state.objectIds().filter(::isShown).associateWith { id ->
                    Thing(
                        state.typeOf(id)!!,
                        state.fieldNames(id).mapNotNull { name -> state.field(id, name)?.takeIf { isSaid(name, it) }?.let { name to it } }.toMap(),
                    )
                },
            )
        }

        fun decode(text: String): VersionContent {
            val json = NoteJson.parseToJsonElement(text) as JsonObject
            return VersionContent(
                json.entries.associate { (id, thing) ->
                    thing as JsonObject
                    ObjectId(id) to Thing(
                        (thing.getValue(KEY_TYPE) as JsonPrimitive).content,
                        (thing.getValue(KEY_FIELDS) as JsonObject).mapValues { FieldValueCodec.decode(it.value) },
                    )
                },
            )
        }
    }
}
