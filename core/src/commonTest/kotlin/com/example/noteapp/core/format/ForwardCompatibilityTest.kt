package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.FieldValueCodec
import com.example.noteapp.core.oplog.OpCodec
import com.example.noteapp.core.oplog.OpId
import com.example.noteapp.core.oplog.Operation
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Opening a note written by a *newer* build and saving it must not destroy anything that build
 * wrote.
 *
 * This is the requirement that shapes the file format more than any other. The spec asks for
 * "unknown fields preserved on save", which rules out generated serialisers that silently drop
 * what they do not recognise. Each layer - operations, field values, the manifest, the snapshot -
 * carries an explicit bag for the unexpected, and these tests are what hold that honest.
 */
class ForwardCompatibilityTest {

    @Test
    fun unknownOperationKindSurvivesEncodeDecode() {
        val raw = buildJsonObject {
            put("k", JsonPrimitive("summonDragon"))
            put("id", JsonPrimitive("12@${ACTOR_A.value}"))
            put("tx", JsonPrimitive("tx12"))
            put("breath", JsonPrimitive("fire"))
            put("nested", buildJsonObject { put("scales", JsonPrimitive(42)) })
        }

        val decoded = OpCodec.decode(raw)
        assertIs<Operation.Unsupported>(decoded)
        assertEquals("summonDragon", decoded.kind)
        assertEquals(OpId(12, ACTOR_A), decoded.id)
        assertEquals(raw, OpCodec.encode(decoded), "re-encoding must reproduce the original bytes")
    }

    @Test
    fun unknownKeysInsideAKnownOperationSurvive() {
        val raw = buildJsonObject {
            put("k", JsonPrimitive("set"))
            put("id", JsonPrimitive("3@${ACTOR_A.value}"))
            put("o", JsonPrimitive("obj0000000000001"))
            put("p", JsonPrimitive("title"))
            put("v", FieldValueCodec.encode(FieldValue.Text("hello")))
            put("confidence", JsonPrimitive(0.97))
            put("authoredBy", JsonPrimitive("ai"))
        }

        val decoded = OpCodec.decode(raw)
        assertIs<Operation.SetField>(decoded)
        assertEquals(FieldValue.Text("hello"), decoded.value)
        assertTrue(decoded.ext.containsKey("confidence"))
        assertEquals(raw, OpCodec.encode(decoded))
    }

    @Test
    fun unknownFieldValueTypeSurvives() {
        val exotic = buildJsonObject {
            put("t", JsonPrimitive("quaternion"))
            put("v", buildJsonArray { })
            put("units", JsonPrimitive("radians"))
        }

        val decoded = FieldValueCodec.decode(exotic)
        assertIs<FieldValue.Opaque>(decoded)
        assertEquals(exotic, FieldValueCodec.encode(decoded))
    }

    @Test
    fun knownFieldValuesRoundTripExactly() {
        val values = listOf(
            FieldValue.Absent,
            FieldValue.Bool(true),
            FieldValue.Bool(false),
            FieldValue.Integer(-9_007_199_254_740_991L),
            FieldValue.Decimal(1.5),
            FieldValue.Text(""),
            FieldValue.Text("ü – ✓ \n tab\t"),
            FieldValue.Ref(ObjectId("obj0000000000001")),
            FieldValue.Order(com.example.noteapp.core.oplog.FractionalIndex("4V")),
            FieldValue.Json(buildJsonObject { put("a", JsonPrimitive(1)) }),
        )
        for (value in values) {
            assertEquals(
                value,
                FieldValueCodec.decode(FieldValueCodec.encode(value)),
                "value $value did not round-trip",
            )
        }
    }

    @Test
    fun unknownManifestKeysSurvive() {
        val raw = buildJsonObject {
            put("formatVersion", JsonPrimitive(1))
            put("noteId", JsonPrimitive("note000000000001"))
            put("title", JsonPrimitive("Physics"))
            put("canvasMode", JsonPrimitive("PAGED"))
            put("createdAt", JsonPrimitive(100L))
            put("modifiedAt", JsonPrimitive(200L))
            put("collaborators", buildJsonArray { add(JsonPrimitive("alice")) })
            put("inkEngineHint", JsonPrimitive("metal"))
        }

        val manifest = NoteManifest.fromJson(raw)
        assertEquals("Physics", manifest.title)
        val reEncoded = manifest.toJson()
        assertEquals(raw["collaborators"], reEncoded["collaborators"])
        assertEquals(raw["inkEngineHint"], reEncoded["inkEngineHint"])
    }

    /** A canvas mode we do not know must degrade, not fail the open. */
    @Test
    fun unknownCanvasModeDegradesGracefully() {
        val raw = buildJsonObject {
            put("formatVersion", JsonPrimitive(1))
            put("noteId", JsonPrimitive("note000000000001"))
            put("canvasMode", JsonPrimitive("HOLOGRAPHIC"))
        }
        val manifest = NoteManifest.fromJson(raw)
        assertEquals(com.example.noteapp.core.doc.CanvasMode.PAGED, manifest.canvasMode)
    }

    @Test
    fun newerFormatVersionIsFlaggedButStillReadable() {
        val raw = buildJsonObject {
            put("formatVersion", JsonPrimitive(99))
            put("noteId", JsonPrimitive("note000000000001"))
        }
        val manifest = NoteManifest.fromJson(raw)
        assertTrue(manifest.isFromNewerFormat)
        assertEquals(99, manifest.formatVersion)
    }

    @Test
    fun snapshotRoundTripsStampsAndUnknownContent() {
        val state = DocumentState()
        val page = ObjectId("page000000000001")
        state.apply(
            Operation.CreateObject(
                OpId(1, ACTOR_A),
                null,
                DocumentState.ROOT,
                "note",
                mapOf("title" to FieldValue.Text("Chemistry")),
            ),
        )
        state.apply(
            Operation.CreateObject(
                OpId(2, ACTOR_A),
                null,
                page,
                // An object type from the future must survive a save.
                "holoPage",
                mapOf(
                    com.example.noteapp.core.oplog.StructuralFields.PARENT to FieldValue.Ref(DocumentState.ROOT),
                    "shimmer" to FieldValue.Opaque(buildJsonObject { put("t", JsonPrimitive("spectral")) }),
                ),
            ),
        )
        val unknownOperation = Operation.Unsupported(
            id = OpId(3, ACTOR_A),
            tx = null,
            kind = "refract",
            raw = buildJsonObject {
                put("k", JsonPrimitive("refract"))
                put("id", JsonPrimitive("3@${ACTOR_A.value}"))
                put("index", JsonPrimitive(1.33))
            },
        )
        state.apply(unknownOperation)

        val noteId = NoteId("note000000000001")
        val encoded = DocumentSnapshot.of(noteId, state).toJson()
        val text = NoteJson.encodeToString(JsonObject.serializer(), encoded)
        val restored = DocumentSnapshot.restore(
            DocumentSnapshot.fromJson(NoteJson.parseToJsonElement(text) as JsonObject),
        )

        assertEquals(state.export(), restored.export(), "snapshot did not round-trip exactly")
        assertEquals(state.contentHash(), restored.contentHash())
        assertEquals("holoPage", restored.typeOf(page))
        assertEquals(listOf(unknownOperation), restored.unsupportedOperations)
        assertEquals(state.highestOpId, restored.highestOpId)
    }

    @Test
    fun snapshotPreservesUnknownTopLevelKeys() {
        val raw = buildJsonObject {
            put("formatVersion", JsonPrimitive(1))
            put("noteId", JsonPrimitive("note000000000001"))
            put("objects", buildJsonObject { })
            put("vectorIndex", buildJsonObject { put("dims", JsonPrimitive(768)) })
        }
        val snapshot = DocumentSnapshot.fromJson(raw)
        assertEquals(raw["vectorIndex"], snapshot.toJson()["vectorIndex"])
    }
}
