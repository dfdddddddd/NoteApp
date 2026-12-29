package com.example.noteapp.core.library

import app.cash.sqldelight.Query
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.TagId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.format.NoteManifest
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.oplog.FractionalIndex
import kotlin.random.Random
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import com.example.noteapp.core.library.db.Folder as FolderRow
import com.example.noteapp.core.library.db.Note as NoteRow
import com.example.noteapp.core.library.db.Tag as TagRow

/**
 * The library: folders, notes, tags, favourites and the trash.
 *
 * ## Index, not truth
 *
 * What a note is comes from its `manifest.json`; where it is - its folder, whether it is a favourite or
 * in the trash - is copied to `library.json` by [LibraryShelf]. The two make this database disposable: a
 * lost index is an inconvenience rather than data loss, and sync never has to reconcile database rows -
 * it reconciles note files and lets the index follow. That is also why the trash stores a timestamp
 * instead of moving files around: "deleted" is a property of a row, and the note's own directory
 * stays exactly where it is until the retention window closes.
 *
 * ## Sorting happens in Kotlin
 *
 * Rows are fetched by the indexed predicates that matter (folder, trashed, opened) and ordered in
 * memory. A personal library is hundreds or a few thousand notes per folder, so the cost is
 * irrelevant, and in exchange the five sort keys and two directions stay one tested comparator
 * instead of twenty hand-written SQL statements - and title sorting can use [NaturalOrder], which
 * SQLite cannot express.
 */
class LibraryRepository(
    private val database: LibraryDatabase,
    private val clock: Clock,
    private val random: Random = Random.Default,
    /** Told what is removed for good, so that sync can remove it elsewhere. */
    private val purges: PurgeLog? = null,
) {
    private val queries get() = database.libraryQueries

    // ------------------------------------------------------------------ folders

    fun createFolder(
        name: String,
        parentId: FolderId? = null,
        color: ArgbColor? = null,
    ): FolderEntry {
        val now = clock.nowMillis()
        val siblings = folders(parentId)
        // The wall clock is the ordinal here: monotonic, and it keeps folder keys short for the
        // same reason stroke keys are short. Folders and document objects never share a sibling
        // set, but using one scheme everywhere removes the chance of mixing them by accident.
        val orderKey = FractionalIndex.append(
            last = siblings.lastOrNull()?.orderKey?.let(::FractionalIndex),
            ordinal = now,
        ).key
        val entry = FolderEntry(
            id = Ids.folder(random),
            name = name,
            parentId = parentId,
            color = color,
            orderKey = orderKey,
            createdAtMillis = now,
            modifiedAtMillis = now,
        )
        upsertFolder(entry)
        return entry
    }

    fun upsertFolder(entry: FolderEntry) {
        queries.upsertFolder(
            id = entry.id.value,
            parentId = entry.parentId?.value,
            name = entry.name,
            colorHex = entry.color?.toHex(),
            orderKey = entry.orderKey,
            createdAt = entry.createdAtMillis,
            modifiedAt = entry.modifiedAtMillis,
            trashedAt = entry.trashedAtMillis,
        )
    }

    fun folder(id: FolderId): FolderEntry? =
        queries.folderById(id.value).executeAsOneOrNull()?.toEntry()

    /** Live child folders of [parentId], or the top level when it is null. */
    fun folders(parentId: FolderId? = null): List<FolderEntry> =
        if (parentId == null) {
            queries.rootFolders().executeAsList()
        } else {
            queries.childFolders(parentId.value).executeAsList()
        }.map { it.toEntry() }

    fun allFolders(): List<FolderEntry> = queries.allFolders().executeAsList().map { it.toEntry() }

    /** Folders currently in the trash, newest first. The list is short; see trashedNoteIds. */
    fun trashedFolders(): List<FolderEntry> =
        queries.trashedFolders().executeAsList().mapNotNull { folder(FolderId(it.id)) }

    fun renameFolder(id: FolderId, name: String) =
        queries.renameFolder(name, clock.nowMillis(), id.value)

    /** Colours a folder, or takes its colour away. */
    fun setFolderColor(id: FolderId, color: ArgbColor?) {
        val row = folder(id) ?: return
        upsertFolder(row.copy(color = color, modifiedAtMillis = clock.nowMillis()))
    }

    /** Moves a folder, choosing an order key that lands it at [targetIndex] among its new siblings. */
    fun moveFolder(id: FolderId, newParentId: FolderId?, targetIndex: Int) {
        // Into itself or its own subfolder would leave a loop reachable from nowhere.
        if (newParentId != null && newParentId in subtreeIncludingTrashed(id)) return
        val siblings = folders(newParentId).filterNot { it.id == id }
        val clamped = targetIndex.coerceIn(0, siblings.size)
        val before = siblings.getOrNull(clamped - 1)?.orderKey?.let(::FractionalIndex)
        val after = siblings.getOrNull(clamped)?.orderKey?.let(::FractionalIndex)
        queries.moveFolder(
            parentId = newParentId?.value,
            orderKey = FractionalIndex.between(before, after).key,
            modifiedAt = clock.nowMillis(),
            id = id.value,
        )
    }

    /**
     * Moves a folder to the trash, along with everything inside it.
     *
     * Descendants are trashed with the same timestamp so they expire together and "restore"
     * brings back the whole subtree rather than a folder full of holes.
     */
    fun trashFolder(id: FolderId): List<NoteId> {
        val now = clock.nowMillis()
        val trashedNotes = mutableListOf<NoteId>()
        for (folderId in subtreeOf(id)) {
            queries.trashFolder(now, now, folderId.value)
            for (note in queries.notesInFolder(folderId.value).executeAsList()) {
                queries.trashNote(now, now, note.id)
                trashedNotes += NoteId(note.id)
            }
        }
        return trashedNotes
    }

    /**
     * Restores a trashed folder and the subtree that was trashed with it.
     *
     * [trashFolder] stamps the whole subtree with one timestamp, and that stamp is what is matched
     * here: a child folder or a note the user had trashed *separately, earlier* keeps its own
     * stamp and stays in the trash, while everything that went out together comes back together.
     */
    fun restoreFolder(id: FolderId) {
        val stamp = queries.folderById(id.value).executeAsOneOrNull()?.trashedAt ?: return
        val now = clock.nowMillis()
        for (folderId in subtreeIncludingTrashed(id)) {
            val row = queries.folderById(folderId.value).executeAsOneOrNull() ?: continue
            if (folderId != id && row.trashedAt != stamp) continue
            queries.restoreFolder(now, folderId.value)
            for (note in queries.allNotesInFolder(folderId.value).executeAsList()) {
                if (note.trashedAt == stamp) queries.restoreNote(now, note.id)
            }
        }
        restoreFoldersAbove(folder(id)?.parentId)
        rehomeStrays()
    }

    /**
     * Moves to the top level every live note and folder whose folder is in the trash or gone.
     *
     * Nothing lists such a note: the library shows a folder's contents by opening the folder, and
     * that folder cannot be opened. Purging a folder something was restored from makes one; the
     * library also calls this at start, for any left by versions that did not.
     */
    fun rehomeStrays() {
        queries.rehomeStrayNotes()
        queries.rehomeStrayFolders()
    }

    /** [root] and the trashed folders under it, stopping at any that has been restored. */
    private fun trashedSubtreeOf(root: FolderId): List<FolderId> {
        val result = mutableListOf(root)
        var cursor = 0
        while (cursor < result.size) {
            queries.allChildFolders(result[cursor++].value).executeAsList()
                .filter { it.trashedAt != null }
                .forEach { result += FolderId(it.id) }
        }
        return result
    }

    private fun subtreeOf(root: FolderId): List<FolderId> {
        val result = mutableListOf(root)
        var cursor = 0
        while (cursor < result.size) {
            val current = result[cursor++]
            queries.childFolders(current.value).executeAsList().forEach {
                result += FolderId(it.id)
            }
        }
        return result
    }

    /** The subtree including trashed folders, which restore and purge both need to walk. */
    private fun subtreeIncludingTrashed(root: FolderId): List<FolderId> {
        val result = mutableListOf(root)
        var cursor = 0
        while (cursor < result.size) {
            val current = result[cursor++]
            queries.allChildFolders(current.value).executeAsList().forEach {
                result += FolderId(it.id)
            }
        }
        return result
    }

    // ------------------------------------------------------------------ notes

    fun upsertNote(entry: NoteEntry) = database.transaction {
        queries.upsertNote(
            id = entry.id.value,
            folderId = entry.folderId?.value,
            title = entry.title,
            canvasMode = entry.canvasMode.name,
            coverColorHex = entry.coverColor?.toHex(),
            favourite = if (entry.favourite) 1L else 0L,
            createdAt = entry.createdAtMillis,
            modifiedAt = entry.modifiedAtMillis,
            openedAt = entry.openedAtMillis,
            trashedAt = entry.trashedAtMillis,
            pageCount = entry.pageCount.toLong(),
            strokeCount = entry.strokeCount.toLong(),
            totalOpenMs = entry.totalOpenMillis,
            totalActiveMs = entry.totalActiveMillis,
            sessionCount = entry.sessionCount.toLong(),
            syncState = entry.syncState.name,
            locked = if (entry.locked) 1L else 0L,
        )
        setOnWatch(entry.id, entry.onWatch)
    }

    fun note(id: NoteId): NoteEntry? = queries.noteById(id.value).executeAsOneOrNull()?.let { it.toEntry(it.id in onWatch()) }

    /**
     * Indexes or refreshes a note from its manifest.
     *
     * Preserves the library-only facts the manifest knows nothing about - which folder the note
     * sits in, whether it is a favourite, its cover colour - so re-indexing after an edit never
     * silently moves a user's note back to the root.
     */
    fun registerNote(manifest: NoteManifest, folderId: FolderId? = null): NoteEntry = database.transactionWithResult {
        // One transaction: this reads the row and writes all of it back, and closing a note also
        // updates its time totals, from another thread, at the same moment.
        val existing = note(manifest.noteId)
        val entry = NoteEntry(
            id = manifest.noteId,
            title = manifest.title,
            canvasMode = manifest.canvasMode,
            folderId = existing?.folderId ?: folderId,
            coverColor = existing?.coverColor,
            favourite = existing?.favourite ?: false,
            createdAtMillis = manifest.createdAtMillis,
            modifiedAtMillis = manifest.modifiedAtMillis,
            openedAtMillis = existing?.openedAtMillis,
            trashedAtMillis = existing?.trashedAtMillis,
            pageCount = manifest.pageCount,
            strokeCount = manifest.strokeCount,
            totalOpenMillis = existing?.totalOpenMillis ?: 0L,
            totalActiveMillis = existing?.totalActiveMillis ?: 0L,
            sessionCount = existing?.sessionCount ?: 0,
            syncState = existing?.syncState ?: SyncState.LOCAL_ONLY,
            locked = existing?.locked ?: false,
            onWatch = existing?.onWatch ?: false,
        )
        upsertNote(entry)
        entry
    }

    fun notes(
        folderId: FolderId? = null,
        sort: NoteSort = NoteSort.MODIFIED,
        direction: SortDirection = SortDirection.DESCENDING,
    ): List<NoteEntry> {
        val rows = if (folderId == null) {
            queries.notesInRoot().executeAsList()
        } else {
            queries.notesInFolder(folderId.value).executeAsList()
        }
        return rows.toEntries().sortedBy(sort, direction)
    }

    fun allNotes(
        sort: NoteSort = NoteSort.MODIFIED,
        direction: SortDirection = SortDirection.DESCENDING,
    ): List<NoteEntry> =
        queries.allLiveNotes().executeAsList().toEntries().sortedBy(sort, direction)

    fun favourites(
        sort: NoteSort = NoteSort.MODIFIED,
        direction: SortDirection = SortDirection.DESCENDING,
    ): List<NoteEntry> =
        queries.favouriteNotes().executeAsList().toEntries().sortedBy(sort, direction)

    fun trashedNotes(): List<NoteEntry> =
        queries.trashedNoteIds().executeAsList().mapNotNull { note(NoteId(it)) }

    fun recentlyOpened(limit: Int = 12): List<NoteEntry> =
        queries.recentlyOpenedNoteIds(limit.toLong()).executeAsList()
            .mapNotNull { note(NoteId(it)) }

    fun markOpened(id: NoteId) = queries.touchNoteOpened(clock.nowMillis(), id.value)

    fun renameNote(id: NoteId, title: String) =
        queries.renameNote(title, clock.nowMillis(), id.value)

    fun setFavourite(id: NoteId, favourite: Boolean) =
        queries.setNoteFavourite(if (favourite) 1L else 0L, id.value)

    /**
     * Chooses a note for the watch, or takes it off. Kept as a hidden tag, like [token]: a column of its
     * own would raise the database's version, and an earlier build could then not open it.
     */
    fun setOnWatch(id: NoteId, onWatch: Boolean) {
        if (onWatch) {
            if (queries.tagById(WATCH_TAG).executeAsOneOrNull() == null) queries.upsertTag(WATCH_TAG, WATCH_TAG, null)
            queries.linkNoteTag(id.value, WATCH_TAG)
        } else {
            queries.unlinkNoteTag(id.value, WATCH_TAG)
        }
    }

    private fun onWatch(): Set<String> = queries.noteIdsWithTag(WATCH_TAG).executeAsList().toSet()

    private fun List<NoteRow>.toEntries(): List<NoteEntry> = if (isEmpty()) emptyList() else onWatch().let { chosen -> map { it.toEntry(it.id in chosen) } }

    fun setCoverColor(id: NoteId, color: ArgbColor?) =
        queries.setNoteCover(color?.toHex(), id.value)

    fun setSyncState(id: NoteId, state: SyncState) =
        queries.setNoteSyncState(state.name, id.value)

    fun setLocked(id: NoteId, locked: Boolean) =
        queries.setNoteLocked(if (locked) 1L else 0L, id.value)

    fun moveNote(id: NoteId, folderId: FolderId?) =
        queries.moveNoteToFolder(folderId?.value, id.value)

    fun updateTimeTotals(id: NoteId, openMillis: Long, activeMillis: Long, sessions: Int) =
        queries.updateNoteTimeTotals(openMillis, activeMillis, sessions.toLong(), id.value)

    fun trashNote(id: NoteId) {
        val now = clock.nowMillis()
        queries.trashNote(now, now, id.value)
    }

    /**
     * Brings a note back, to the folder it was in. If that folder is in the trash it comes back
     * too, holding only this note; if it is gone for good the note goes to the top level.
     */
    fun restoreNote(id: NoteId) {
        queries.restoreNote(clock.nowMillis(), id.value)
        restoreFoldersAbove(note(id)?.folderId)
        rehomeStrays()
    }

    /** Takes [folder] and the folders it sits in out of the trash, without the rest of what they held. */
    private fun restoreFoldersAbove(folder: FolderId?) {
        val seen = HashSet<FolderId>()
        var current = folder
        while (current != null && seen.add(current)) {
            val row = folder(current) ?: return
            if (row.isTrashed) queries.restoreFolder(clock.nowMillis(), current.value)
            current = row.parentId
        }
    }

    /** Says so whenever something about the notes may be different, whoever changed it. */
    val changes: Flow<Unit> = callbackFlow {
        val listener = Query.Listener { trySend(Unit) }
        val asked = listOf(queries.allLiveNotes(), queries.noteIdsWithTag(WATCH_TAG))
        asked.forEach { it.addListener(listener) }
        awaitClose { asked.forEach { it.removeListener(listener) } }
    }.conflate()

    /** Several changes as one, seen by nobody half-done. */
    fun <T> atOnce(block: () -> T): T = database.transactionWithResult { block() }

    /** Every folder, in the trash or not. */
    fun everyFolder(): List<FolderEntry> = allFolders() + trashedFolders()

    /** Every note, in the trash or not. */
    fun everyNote(): List<NoteEntry> = allNotes() + trashedNotes()

    /** Drops a folder that was removed for good on another device. */
    fun dropFolder(id: FolderId) = queries.deleteFolder(id.value)

    /**
     * Something to tell this database from one made anew after it was lost, which looks the same
     * and has none of the folders in it. Kept as a tag nobody sees: a table of its own would raise
     * the database's version, and an earlier build could then not open it.
     */
    var token: String?
        get() = hidden(TOKEN_TAG)
        set(value) = hide(TOKEN_TAG, value)

    /** The same for [LibraryShelf]. Apart from [token], as sync may be off, or turned off and on. */
    var shelfMark: String?
        get() = hidden(SHELF_TAG)
        set(value) = hide(SHELF_TAG, value)

    private fun hidden(tag: String): String? = queries.tagById(tag).executeAsOneOrNull()?.name
    private fun hide(tag: String, value: String?) {
        if (value == null) queries.deleteTag(tag) else queries.upsertTag(tag, value, null)
    }

    /** Removes the row outright. The caller must also delete the note's working directory. */
    fun deleteNoteRow(id: NoteId) {
        purges?.note(id)
        dropNote(id)
    }

    /** Drops a note that was removed for good on another device. */
    fun dropNote(id: NoteId) {
        queries.unlinkAllTagsOfNote(id.value)
        queries.deleteNote(id.value)
    }

    /**
     * Removes a trashed folder's rows for good: the trashed folders of the subtree and the trashed
     * notes in them. Anything in there that is *not* in the trash was restored by the user, and is
     * moved to the top level instead.
     *
     * Rows only, like [deleteNoteRow] and [purgeExpiredTrash]: the returned note ids are what the
     * caller reclaims directories for. Refused for a folder that is not in the trash, so the only
     * path here goes through the trash screen.
     */
    fun purgeFolder(
        id: FolderId,
        /** As in [purgeExpiredTrash]: reclaims a note's files before its row goes. */
        reclaimNote: (NoteId) -> Boolean = { true },
    ): PurgeResult {
        val row = queries.folderById(id.value).executeAsOneOrNull()
            ?: return PurgeResult(emptyList(), emptyList())
        if (row.trashedAt == null) return PurgeResult(emptyList(), emptyList())
        val folders = trashedSubtreeOf(id)
        val candidates = mutableListOf<NoteId>()
        for (folderId in folders) {
            for (note in queries.allNotesInFolder(folderId.value).executeAsList()) {
                if (note.trashedAt != null) candidates += NoteId(note.id)
            }
        }
        val notes = candidates.filter { reclaimNote(it) }
        notes.forEach { deleteNoteRow(it) }
        // A note whose files could not be reclaimed keeps its row; it stays visible in the trash
        // (the trash lists notes by their own trashed stamp, not through their folder).
        folders.forEach { purges?.folder(it); queries.deleteFolder(it.value) }
        rehomeStrays()
        return PurgeResult(notes, folders)
    }

    fun countLiveNotes(): Long = queries.countLiveNotes().executeAsOne()

    /**
     * Drops trash older than [retentionDays], the spec's 30-day window.
     *
     * Returns what it removed so the caller can reclaim the corresponding directories. Nothing is
     * deleted from disk here on purpose: a repository that quietly removed a user's files as a
     * side effect of a query would be far too easy to call by accident.
     */
    fun purgeExpiredTrash(
        retentionDays: Int = DEFAULT_TRASH_RETENTION_DAYS,
        /**
         * Reclaims a note's files, returning whether that succeeded. Called *before* the row is
         * removed: a row removed first would make the next launch's rescan re-register leftover
         * files as a live note, undoing the user's deletion of it. A note whose reclaim fails
         * keeps its row and is retried on the next purge.
         */
        reclaimNote: (NoteId) -> Boolean = { true },
    ): PurgeResult {
        val cutoff = clock.nowMillis() - retentionDays.toLong() * MILLIS_PER_DAY
        val candidates = queries.notesTrashedBefore(cutoff).executeAsList().map { NoteId(it.id) }
        val folders = queries.foldersTrashedBefore(cutoff).executeAsList().map { FolderId(it.id) }
        val notes = candidates.filter { reclaimNote(it) }
        notes.forEach { deleteNoteRow(it) }
        folders.forEach { purges?.folder(it); queries.deleteFolder(it.value) }
        rehomeStrays()
        return PurgeResult(notes, folders)
    }

    /** Rebuilds the index from note manifests read off disk. */
    fun rebuildFrom(manifests: List<NoteManifest>) {
        database.transaction {
            manifests.forEach { registerNote(it) }
        }
    }

    // ------------------------------------------------------------------ tags

    fun tags(): List<TagEntry> = queries.allTags().executeAsList().filter { it.id !in HIDDEN_TAGS }.map { it.toEntry() }

    fun createTag(name: String, color: ArgbColor? = null): TagEntry {
        val existing = queries.tagByName(name).executeAsOneOrNull()
        if (existing != null) return existing.toEntry()
        val entry = TagEntry(Ids.tag(random), name, color)
        queries.upsertTag(entry.id.value, entry.name, entry.color?.toHex())
        return entry
    }

    fun tagNote(noteId: NoteId, tagId: TagId) = queries.linkNoteTag(noteId.value, tagId.value)

    fun untagNote(noteId: NoteId, tagId: TagId) = queries.unlinkNoteTag(noteId.value, tagId.value)

    fun tagsOf(noteId: NoteId): List<TagEntry> =
        queries.tagsOfNote(noteId.value).executeAsList().filter { it.id !in HIDDEN_TAGS }.map { it.toEntry() }

    fun notesWithTag(tagId: TagId): List<NoteEntry> =
        queries.notesWithTag(tagId.value).executeAsList().toEntries()

    fun deleteTag(tagId: TagId) = queries.deleteTag(tagId.value)

    // ------------------------------------------------------------------ mapping

    private fun FolderRow.toEntry() = FolderEntry(
        id = FolderId(id),
        name = name,
        parentId = parentId?.let(::FolderId),
        color = colorHex?.let { runCatching { ArgbColor.parse(it) }.getOrNull() },
        orderKey = orderKey,
        createdAtMillis = createdAt,
        modifiedAtMillis = modifiedAt,
        trashedAtMillis = trashedAt,
    )

    private fun NoteRow.toEntry(onWatch: Boolean) = NoteEntry(
        id = NoteId(id),
        title = title,
        // A canvas mode written by a newer build degrades to paged rather than breaking the list.
        canvasMode = CanvasMode.entries.firstOrNull { it.name == canvasMode } ?: CanvasMode.PAGED,
        folderId = folderId?.let(::FolderId),
        coverColor = coverColorHex?.let { runCatching { ArgbColor.parse(it) }.getOrNull() },
        favourite = favourite != 0L,
        createdAtMillis = createdAt,
        modifiedAtMillis = modifiedAt,
        openedAtMillis = openedAt,
        trashedAtMillis = trashedAt,
        pageCount = pageCount.toInt(),
        strokeCount = strokeCount.toInt(),
        totalOpenMillis = totalOpenMs,
        totalActiveMillis = totalActiveMs,
        sessionCount = sessionCount.toInt(),
        syncState = SyncState.entries.firstOrNull { it.name == syncState } ?: SyncState.LOCAL_ONLY,
        locked = locked != 0L,
        onWatch = onWatch,
    )

    private fun TagRow.toEntry() = TagEntry(
        id = TagId(id),
        name = name,
        color = colorHex?.let { runCatching { ArgbColor.parse(it) }.getOrNull() },
    )

    companion object {
        private const val TOKEN_TAG = "sync-token"
        private const val SHELF_TAG = "shelf-mark"
        private const val WATCH_TAG = "show-on-watch"
        private val HIDDEN_TAGS = setOf(TOKEN_TAG, SHELF_TAG, WATCH_TAG)

        const val DEFAULT_TRASH_RETENTION_DAYS: Int = 30
        private const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000
    }
}

/** The library's five sort keys, in one place so the UI and the repository cannot disagree. */
fun List<NoteEntry>.sortedBy(sort: NoteSort, direction: SortDirection): List<NoteEntry> {
    val comparator: Comparator<NoteEntry> = when (sort) {
        NoteSort.TITLE -> Comparator { a, b -> NaturalOrder.compare(a.displayTitle(), b.displayTitle()) }
        NoteSort.CREATED -> compareBy { it.createdAtMillis }
        NoteSort.MODIFIED -> compareBy { it.modifiedAtMillis }
        // Never-opened notes sort as if opened at the epoch, so they collect at the "oldest" end.
        NoteSort.OPENED -> compareBy { it.openedAtMillis ?: 0L }
        NoteSort.TOTAL_TIME -> compareBy { it.totalOpenMillis }
    }
    // Stable tie-break, so repeated listings never reshuffle equal rows.
    val withTieBreak = comparator.thenBy { it.id.value }
    return if (direction == SortDirection.ASCENDING) {
        sortedWith(withTieBreak)
    } else {
        sortedWith(withTieBreak.reversed())
    }
}
