package com.example.noteapp.core.format

import com.example.noteapp.core.AppInfo
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.extrasOf
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.oplog.EMPTY_EXT
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class MalformedManifestException(message: String) : RuntimeException(message)

/**
 * `manifest.json` - the small, cheap-to-read header of a note package.
 *
 * It exists so that the library screen can list a thousand notes without opening a single
 * document: title, canvas mode, page and stroke counts and timestamps are all here, and reading
 * them costs one small file rather than replaying an operation log.
 *
 * `modifiedAtMillis` lives here rather than in the document because wall-clock time has no place
 * in the operation log - two devices with disagreeing clocks must not be able to make an older
 * edit win. Ordering inside a document is the Lamport clock's job; this timestamp is for humans
 * and for sorting the library.
 */
data class NoteManifest(
    val noteId: NoteId,
    val formatVersion: Int = AppInfo.FORMAT_VERSION,
    val writerApp: String = AppInfo.NAME,
    val writerVersion: String = AppInfo.VERSION,
    val title: String = "",
    val canvasMode: CanvasMode = CanvasMode.PAGED,
    val createdAtMillis: Long = 0L,
    val modifiedAtMillis: Long = 0L,
    val pageCount: Int = 0,
    val strokeCount: Int = 0,
    val lastWriterActor: ActorId? = null,
    /** Unrecognised keys from a newer writer, preserved on save. */
    val ext: JsonObject = EMPTY_EXT,
) {
    /** True when this file was written by a build newer than ours. Readable, but handle with care. */
    val isFromNewerFormat: Boolean get() = formatVersion > AppInfo.FORMAT_VERSION

    fun toJson(): JsonObject = buildJsonObject {
        put(KEY_FORMAT_VERSION, JsonPrimitive(formatVersion))
        put(KEY_WRITER_APP, JsonPrimitive(writerApp))
        put(KEY_WRITER_VERSION, JsonPrimitive(writerVersion))
        put(KEY_NOTE_ID, JsonPrimitive(noteId.value))
        put(KEY_TITLE, JsonPrimitive(title))
        put(KEY_CANVAS_MODE, JsonPrimitive(canvasMode.name))
        put(KEY_CREATED_AT, JsonPrimitive(createdAtMillis))
        put(KEY_MODIFIED_AT, JsonPrimitive(modifiedAtMillis))
        put(KEY_PAGE_COUNT, JsonPrimitive(pageCount))
        put(KEY_STROKE_COUNT, JsonPrimitive(strokeCount))
        lastWriterActor?.let { put(KEY_LAST_WRITER, JsonPrimitive(it.value)) }
        for ((key, value) in ext) put(key, value)
    }

    companion object {
        const val FILE_NAME: String = "manifest.json"

        private const val KEY_FORMAT_VERSION = "formatVersion"
        private const val KEY_WRITER_APP = "writerApp"
        private const val KEY_WRITER_VERSION = "writerVersion"
        private const val KEY_NOTE_ID = "noteId"
        private const val KEY_TITLE = "title"
        private const val KEY_CANVAS_MODE = "canvasMode"
        private const val KEY_CREATED_AT = "createdAt"
        private const val KEY_MODIFIED_AT = "modifiedAt"
        private const val KEY_PAGE_COUNT = "pageCount"
        private const val KEY_STROKE_COUNT = "strokeCount"
        private const val KEY_LAST_WRITER = "lastWriterActor"

        private val KNOWN_KEYS = setOf(
            KEY_FORMAT_VERSION, KEY_WRITER_APP, KEY_WRITER_VERSION, KEY_NOTE_ID, KEY_TITLE,
            KEY_CANVAS_MODE, KEY_CREATED_AT, KEY_MODIFIED_AT, KEY_PAGE_COUNT, KEY_STROKE_COUNT,
            KEY_LAST_WRITER,
        )

        fun fromJson(json: JsonObject): NoteManifest {
            val noteId = json.string(KEY_NOTE_ID)
                ?: throw MalformedManifestException("manifest has no '$KEY_NOTE_ID'")
            // The id names a directory, and a manifest may have come from an imported package -
            // i.e. from anyone. An id like ".." resolves to the library root, which import would
            // then delete and overwrite. Refusing here closes that for every reader of the file.
            if (!Ids.isSafeNoteId(noteId)) {
                throw MalformedManifestException(
                    "manifest noteId is not a safe directory name: '$noteId'",
                )
            }
            val formatVersion = json.int(KEY_FORMAT_VERSION)
                ?: throw MalformedManifestException("manifest has no '$KEY_FORMAT_VERSION'")
            if (formatVersion < AppInfo.MIN_SUPPORTED_FORMAT_VERSION) {
                throw MalformedManifestException(
                    "format version $formatVersion is older than the minimum supported " +
                        "(${AppInfo.MIN_SUPPORTED_FORMAT_VERSION})",
                )
            }
            // A canvas mode we have never heard of degrades to paged rather than failing the open.
            val canvasMode = json.string(KEY_CANVAS_MODE)
                ?.let { name -> CanvasMode.entries.firstOrNull { it.name == name } }
                ?: CanvasMode.PAGED

            return NoteManifest(
                noteId = NoteId(noteId),
                formatVersion = formatVersion,
                writerApp = json.string(KEY_WRITER_APP) ?: "",
                writerVersion = json.string(KEY_WRITER_VERSION) ?: "",
                title = json.string(KEY_TITLE) ?: "",
                canvasMode = canvasMode,
                createdAtMillis = json.long(KEY_CREATED_AT) ?: 0L,
                modifiedAtMillis = json.long(KEY_MODIFIED_AT) ?: 0L,
                pageCount = json.int(KEY_PAGE_COUNT) ?: 0,
                strokeCount = json.int(KEY_STROKE_COUNT) ?: 0,
                lastWriterActor = json.string(KEY_LAST_WRITER)?.let(::ActorId),
                ext = extrasOf(json, KNOWN_KEYS),
            )
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.let { if (it.isString) it.content else null }

        private fun JsonObject.int(key: String): Int? =
            (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

        private fun JsonObject.long(key: String): Long? =
            (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
    }
}
