package com.example.noteapp.core.template

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.NoteJsonPretty
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import okio.FileSystem
import okio.Path

/**
 * The templates a person saved, as one small JSON file beside the settings.
 *
 * ## A file that cannot be read is kept, not replaced
 *
 * [com.example.noteapp.core.settings.SettingsStore] falls back to defaults over a broken file,
 * because lost preferences are cheap. A template is something a person made, so here a file that
 * does not parse is *moved aside* (`templates.json.damaged`) before an empty list is used, and a
 * single entry that does not decode is skipped without taking the others with it. Nothing is
 * deleted by a read.
 */
class TemplateStore(
    private val fileSystem: FileSystem,
    private val path: Path,
    private val random: Random = Random.Default,
) {
    private val state = MutableStateFlow<List<PageTemplate>>(emptyList())

    /** The templates the person saved, in the order they were saved. */
    val userTemplates: StateFlow<List<PageTemplate>> = state.asStateFlow()

    /** Everything the picker offers: the built-ins, then the person's own. */
    fun all(): List<PageTemplate> = BuiltInTemplates.ALL + state.value

    fun load(): List<PageTemplate> {
        val loaded = readFile()
        state.value = loaded
        return loaded
    }

    /**
     * Saves [template] as the person's own and returns it with the id it was stored under.
     *
     * Always a new entry with a new id: saving the current page twice makes two templates, which is
     * what a person who changed the page in between wants, and silently replacing one would not be.
     */
    fun save(template: PageTemplate): PageTemplate {
        val saved = template.copy(
            id = USER_PREFIX + Base62.random(ID_LENGTH, random),
            name = cleanName(template.name),
        )
        val updated = (state.value + saved).takeLast(MAX_USER_TEMPLATES)
        write(updated)
        state.value = updated
        return saved
    }

    fun rename(id: String, name: String): Boolean {
        val current = state.value
        if (current.none { it.id == id }) return false
        val updated = current.map { if (it.id == id) it.copy(name = cleanName(name)) else it }
        write(updated)
        state.value = updated
        return true
    }

    /** Removes a saved template. Built-ins cannot be removed. */
    fun delete(id: String): Boolean {
        val current = state.value
        if (current.none { it.id == id }) return false
        val updated = current.filterNot { it.id == id }
        write(updated)
        state.value = updated
        return true
    }

    private fun cleanName(name: String): String =
        name.trim().take(PageTemplate.MAX_NAME_LENGTH).ifBlank { DEFAULT_NAME }

    private fun readFile(): List<PageTemplate> {
        if (!fileSystem.exists(path)) return emptyList()
        val text = runCatching { fileSystem.read(path) { readUtf8() } }.getOrNull() ?: return emptyList()
        val entries: JsonArray = runCatching {
            NoteJson.parseToJsonElement(text).jsonObject[KEY_TEMPLATES]!!.jsonArray
        }.getOrElse {
            moveAside()
            return emptyList()
        }
        return entries.mapNotNull { element ->
            runCatching { NoteJson.decodeFromJsonElement(PageTemplate.serializer(), element) }
                .getOrNull()
                // Only ever the person's own: a file claiming a built-in id is not trusted to
                // shadow one of ours.
                ?.takeIf { it.id.startsWith(USER_PREFIX) }
        }
    }

    private fun moveAside() {
        runCatching {
            val damaged = path.parent!! / (path.name + DAMAGED_SUFFIX)
            if (fileSystem.exists(damaged)) fileSystem.delete(damaged)
            fileSystem.atomicMove(path, damaged)
        }
    }

    private fun write(templates: List<PageTemplate>) {
        val json: JsonObject = buildJsonObject {
            put(KEY_VERSION, 1)
            put(
                KEY_TEMPLATES,
                JsonArray(templates.map { NoteJson.encodeToJsonElement(PageTemplate.serializer(), it) }),
            )
        }
        path.parent?.let { fileSystem.createDirectories(it) }
        val temporary = path.parent!! / (path.name + ".tmp")
        fileSystem.write(temporary) { writeUtf8(NoteJsonPretty.encodeToString(JsonObject.serializer(), json)) }
        fileSystem.atomicMove(temporary, path)
    }

    companion object {
        const val FILE_NAME: String = "templates.json"
        const val USER_PREFIX: String = "user:"
        const val MAX_USER_TEMPLATES: Int = 100
        const val DEFAULT_NAME: String = "Untitled template"
        private const val ID_LENGTH = 12
        private const val KEY_TEMPLATES = "templates"
        private const val KEY_VERSION = "version"
        private const val DAMAGED_SUFFIX = ".damaged"
    }
}
