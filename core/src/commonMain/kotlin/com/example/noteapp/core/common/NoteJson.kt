package com.example.noteapp.core.common

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/**
 * The single JSON configuration used for everything the app writes to disk.
 *
 * `ignoreUnknownKeys` keeps an older build from crashing on a file written by a newer one. It
 * does *not* on its own preserve those keys - dropping them silently would corrupt a user's note
 * the first time an old build saved it. Preservation is handled separately: every envelope the
 * format defines carries an explicit `ext` bag ([extrasOf]), and operations and field values are
 * encoded by hand so unrecognised shapes survive verbatim. See FORMAT.md.
 */
val NoteJson: Json = Json {
    encodeDefaults = false
    explicitNulls = false
    ignoreUnknownKeys = true
    isLenient = false
    allowSpecialFloatingPointValues = false
}

/** Same rules, indented. For tests, `FORMAT.md` examples and debugging only. */
val NoteJsonPretty: Json = Json(NoteJson) { prettyPrint = true }

/**
 * As [NoteJson], but writing every property even when it holds its declared default.
 *
 * Used for the *update* side of [jsonMergeInto], and only there. The two settings have to differ
 * because they answer different questions. On the way out of a whole file, omitting defaults keeps
 * the file small and readable. On the way into a merge, omitting them is a silent bug: an absent
 * key means "leave whatever is stored" to the merge, so a property set *back* to its default would
 * be dropped from the update and the old value would survive. Setting a page's background from
 * lined to blank, or a graph paper's major-line interval from four back to five, would appear to do
 * nothing.
 *
 * Writing every known property keeps the merge's actual purpose intact: the stored object's
 * unknown keys - ones a newer build wrote - are copied first and are not touched, because this
 * writer never produces a key for them.
 */
val NoteJsonComplete: Json = Json(NoteJson) { encodeDefaults = true }

/** Keys an envelope owns; anything else found alongside them is unknown and must be kept. */
fun extrasOf(source: JsonObject, knownKeys: Set<String>): JsonObject =
    buildJsonObject {
        for ((key, value) in source) {
            if (key !in knownKeys) put(key, value)
        }
    }

/**
 * Deep-merges [updates] over [base], returning a new object.
 *
 * This is how a structured field value is edited. Decoding a value to a typed class, changing one
 * property and re-encoding would drop any property this build does not know about - so a user who
 * edits a background on an old device would wipe settings written by a newer one. Merging over the
 * stored JSON keeps them.
 */
fun jsonMergeInto(base: JsonElement?, updates: JsonElement): JsonElement {
    if (base !is JsonObject || updates !is JsonObject) return updates
    return buildJsonObject {
        for ((key, value) in base) put(key, value)
        for ((key, value) in updates) {
            val existing = base[key]
            put(key, if (existing != null) jsonMergeInto(existing, value) else value)
        }
    }
}
