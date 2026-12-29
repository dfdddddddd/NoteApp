package com.example.noteapp.core.sync

import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.format.NoteManifest
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.lock.LockFile
import com.example.noteapp.core.lock.NoteLockKey
import com.example.noteapp.core.lock.VaultInfo
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.LamportClock
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.boolOr
import com.example.noteapp.core.oplog.longOrNull
import com.example.noteapp.core.oplog.stringOrNull
import kotlinx.serialization.json.JsonObject

/**
 * Folders, favourites, the trash and icons as a document: the same kind notes are, so that they
 * merge the same way.
 *
 * The database stays what the app reads and writes. This is compared with it to find out what was
 * changed here, and written back to it to show what was changed elsewhere.
 */
class LibraryDocument(val state: DocumentState, private val clock: LamportClock) {
    private fun create(id: ObjectId, type: String) {
        if (!state.exists(id)) state.apply(Operation.CreateObject(clock.tick(), null, id, type))
    }

    private fun set(id: ObjectId, field: String, value: FieldValue) {
        val now = state.register(id, field)?.value ?: FieldValue.Absent
        if (now != value) state.apply(Operation.SetField(clock.tick(), null, id, field, value))
    }

    fun merge(others: List<Operation>) {
        others.forEach { clock.observe(it.id); state.apply(it) }
    }

    // -------------------------------------------------------------- folders

    fun knows(id: FolderId): Boolean = state.typeOf(id.asObject()) == FOLDER
    fun isGone(id: FolderId): Boolean = state.field(id.asObject(), GONE).boolOr(false)
    val folders: List<FolderId> get() = state.objectIds().filter { state.typeOf(it) == FOLDER }.map { FolderId(it.value) }

    private fun isAlive(id: FolderId) = knows(id) && !isGone(id)
    private fun trashedAt(id: ObjectId): Long? = state.field(id, TRASHED).longOrNull()
    private fun parentAsSaid(id: FolderId): FolderId? = state.field(id.asObject(), INSIDE).stringOrNull()?.let(::FolderId)

    /**
     * Where a folder is shown. Not always where the changes say: two devices can each move one
     * folder into the other, and one of them has to be let out for either to be reachable.
     */
    fun parentOf(id: FolderId): FolderId? {
        val parent = parentAsSaid(id)?.takeIf(::isAlive) ?: return null
        if (trashedAt(id.asObject()) == null && trashedAt(parent.asObject()) != null) return null
        val ring = mutableListOf(id)
        var above: FolderId? = parent
        while (above != null && above !in ring) {
            ring += above
            above = parentAsSaid(above)?.takeIf(::isAlive)
        }
        // Only a ring this folder is itself on, and then the same one of them on every device.
        return if (above == id && ring.minOf { it.value } == id.value) null else parent
    }

    fun takeFolder(row: FolderEntry, icon: String?) {
        val id = row.id.asObject()
        if (isGone(row.id)) return
        create(id, FOLDER)
        set(id, NAME, FieldValue.Text(row.name))
        set(id, ORDER, FieldValue.Text(row.orderKey))
        set(id, CREATED, FieldValue.Integer(row.createdAtMillis))
        set(id, COLOUR, text(row.color?.toHex()))
        set(id, TRASHED, number(row.trashedAtMillis))
        set(id, ICON, text(icon))
        if (parentOf(row.id) != row.parentId) set(id, INSIDE, text(row.parentId?.value))
    }

    /** The folder as it should be in the database, given how it is there now. */
    fun folder(id: FolderId, now: FolderEntry?): FolderEntry {
        val o = id.asObject()
        val created = state.field(o, CREATED).longOrNull() ?: 0L
        return FolderEntry(
            id = id,
            name = state.field(o, NAME).stringOrNull() ?: "",
            parentId = parentOf(id),
            color = colour(o, COLOUR),
            orderKey = state.field(o, ORDER).stringOrNull() ?: "",
            createdAtMillis = created,
            modifiedAtMillis = now?.modifiedAtMillis ?: created,
            trashedAtMillis = trashedAt(o),
        )
    }

    fun iconOf(id: FolderId): String? = state.field(id.asObject(), ICON).stringOrNull()

    fun purge(id: FolderId) {
        if (knows(id)) set(id.asObject(), GONE, FieldValue.Bool(true))
    }

    // -------------------------------------------------------------- notes

    fun knows(id: NoteId): Boolean = state.typeOf(id.asObject()) == NOTE
    fun isGone(id: NoteId): Boolean = state.field(id.asObject(), GONE).boolOr(false)
    val notes: List<NoteId> get() = state.objectIds().filter { state.typeOf(it) == NOTE }.map { NoteId(it.value) }

    fun folderOf(id: NoteId): FolderId? {
        val o = id.asObject()
        val folder = state.field(o, INSIDE).stringOrNull()?.let(::FolderId)?.takeIf(::isAlive) ?: return null
        return folder.takeUnless { trashedAt(o) == null && trashedAt(it.asObject()) != null }
    }

    fun takeNote(row: NoteEntry) {
        val id = row.id.asObject()
        if (isGone(row.id)) return
        create(id, NOTE)
        if ((state.field(id, FAVOURITE).boolOr(false)) != row.favourite) set(id, FAVOURITE, FieldValue.Bool(row.favourite))
        if (isOnWatch(row.id) != row.onWatch) set(id, WATCH, FieldValue.Bool(row.onWatch))
        set(id, COLOUR, text(row.coverColor?.toHex()))
        set(id, TRASHED, number(row.trashedAtMillis))
        if (folderOf(row.id) != row.folderId) set(id, INSIDE, text(row.folderId?.value))
    }

    /** Chosen for the watch. A locked note is not, whatever was said before it was locked. */
    private fun isOnWatch(id: NoteId): Boolean = state.field(id.asObject(), WATCH).boolOr(false) && lockOf(id) == null

    fun note(id: NoteId, now: NoteEntry): NoteEntry = now.copy(
        folderId = folderOf(id),
        favourite = state.field(id.asObject(), FAVOURITE).boolOr(false),
        onWatch = isOnWatch(id),
        coverColor = colour(id.asObject(), COLOUR),
        trashedAtMillis = trashedAt(id.asObject()),
    )

    fun purge(id: NoteId) {
        if (knows(id)) set(id.asObject(), GONE, FieldValue.Bool(true))
    }

    // -------------------------------------------------------------- locks

    /** The vaults locked notes are locked with. What can be read here opens nothing: see [VaultInfo]. */
    val vaults: List<VaultInfo>
        get() = state.objectIds().filter { state.typeOf(it) == VAULT }.mapNotNull(::vaultAt)

    private fun vaultAt(id: ObjectId): VaultInfo? = state.field(id, SAYS).stringOrNull()
        ?.let { runCatching { NoteJson.decodeFromString(VaultInfo.serializer(), it) }.getOrNull() }
        ?.takeIf { it.isValid && vaultObject(it.id) == id }

    private fun vaultObject(id: String) = ObjectId("vault-$id")

    fun takeVault(info: VaultInfo) {
        val id = vaultObject(info.id)
        if (vaultAt(id)?.let { it >= info } == true) return
        create(id, VAULT)
        set(id, SAYS, FieldValue.Text(NoteJson.encodeToString(VaultInfo.serializer(), info)))
    }

    /** What [id] is locked with, or null when it is not. */
    fun lockOf(id: NoteId): NoteLockKey? {
        val (vault, salt) = state.field(id.asObject(), LOCK).stringOrNull()?.split(' ')?.takeIf { it.size == 2 } ?: return null
        return vaultAt(vaultObject(vault))?.let { NoteLockKey(it, salt) }
    }

    /**
     * What was done here about the lock of [id]. [lock] is null for a note that has no lock and never
     * had one, which says nothing: it may be one that has not heard of its lock.
     */
    fun takeLock(id: NoteId, lock: LockFile?) {
        if (lock == null || !knows(id) || isGone(id)) return
        if (!lock.inForce) return set(id.asObject(), LOCK, FieldValue.Absent)
        val key = lock.current ?: return
        takeVault(key.vault)
        set(id.asObject(), LOCK, FieldValue.Text("${key.vault.id} ${key.salt}"))
        // Or it would be back on the watch when the lock is taken off.
        if (state.field(id.asObject(), WATCH).boolOr(false)) set(id.asObject(), WATCH, FieldValue.Bool(false))
    }

    /** What a device that cannot open [id] is to show for it. */
    fun takeCard(manifest: NoteManifest) {
        val id = manifest.noteId
        if (lockOf(id) == null || (card(id)?.modifiedAtMillis ?: Long.MIN_VALUE) >= manifest.modifiedAtMillis) return
        val card = NoteManifest(
            noteId = id, title = manifest.title, canvasMode = manifest.canvasMode, createdAtMillis = manifest.createdAtMillis,
            modifiedAtMillis = manifest.modifiedAtMillis, pageCount = manifest.pageCount, strokeCount = manifest.strokeCount,
        )
        set(id.asObject(), CARD, FieldValue.Text(card.toJson().toString()))
    }

    fun card(id: NoteId): NoteManifest? = state.field(id.asObject(), CARD).stringOrNull()
        ?.let { runCatching { NoteManifest.fromJson(NoteJson.parseToJsonElement(it) as JsonObject) }.getOrNull() }
        ?.takeIf { it.noteId == id }

    /** An edit beats a deletion: the note was written in where the deletion had not been heard of. */
    fun revive(id: NoteId) = set(id.asObject(), GONE, FieldValue.Bool(false))

    // --------------------------------------------------------------

    private fun FolderId.asObject() = ObjectId(value)
    private fun NoteId.asObject() = ObjectId(value)
    private fun text(value: String?): FieldValue = value?.let(FieldValue::Text) ?: FieldValue.Absent
    private fun number(value: Long?): FieldValue = value?.let(FieldValue::Integer) ?: FieldValue.Absent
    private fun colour(id: ObjectId, field: String): ArgbColor? =
        state.field(id, field).stringOrNull()?.let { runCatching { ArgbColor.parse(it) }.getOrNull() }

    private companion object {
        const val FOLDER = "folder"
        const val NOTE = "note"
        const val NAME = "name"
        const val INSIDE = "in"
        const val ORDER = "place"
        const val COLOUR = "colour"
        const val CREATED = "created"
        const val TRASHED = "trashed"
        const val ICON = "icon"
        const val FAVOURITE = "favourite"
        const val WATCH = "watch"
        const val GONE = "gone"
        const val VAULT = "vault"
        const val SAYS = "says"
        const val LOCK = "lock"
        const val CARD = "card"
    }
}
