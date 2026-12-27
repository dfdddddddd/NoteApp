package com.example.noteapp.core.library

import com.example.noteapp.core.common.FolderId
import kotlinx.serialization.Serializable

/** What the headings in the library's list are made from. */
@Serializable
enum class NoteGrouping { DATE, FOLDER, NONE }

/** One heading in the library's list. The words are the screen's; this is what they stand for. */
sealed interface NoteGroupKey {
    data object Favourites : NoteGroupKey
    data object Today : NoteGroupKey
    data object ThisWeek : NoteGroupKey
    data object ThisMonth : NoteGroupKey
    data object Earlier : NoteGroupKey
    data class InFolder(val id: FolderId) : NoteGroupKey
    data object NoFolder : NoteGroupKey

    /** Notes under no particular heading: an ungrouped list. */
    data object Rest : NoteGroupKey
}

data class NoteGroup(val key: NoteGroupKey, val notes: List<NoteEntry>)

/**
 * Breaks an already sorted list of notes up under headings, without reordering inside any of them.
 *
 * Headings come in the order the sort first reaches them, so oldest-first puts "Earlier" at the
 * top without a second rule. Date headings follow the date the list is sorted by; a list sorted by
 * title or time spent has no date to break at, and stays whole. A favourite is listed once, at the
 * top, rather than twice.
 */
object LibraryGrouping {

    fun group(
        notes: List<NoteEntry>,
        grouping: NoteGrouping,
        sort: NoteSort,
        /** The local midnight today began at. Passed in, so nothing here knows about time zones. */
        startOfTodayMillis: Long,
        favouritesFirst: Boolean = true,
    ): List<NoteGroup> {
        if (notes.isEmpty()) return emptyList()
        val (favourites, others) = if (favouritesFirst) notes.partition { it.favourite } else emptyList<NoteEntry>() to notes
        val groups = LinkedHashMap<NoteGroupKey, MutableList<NoteEntry>>()
        for (note in others) groups.getOrPut(keyOf(note, grouping, sort, startOfTodayMillis)) { mutableListOf() } += note
        return buildList {
            if (favourites.isNotEmpty()) add(NoteGroup(NoteGroupKey.Favourites, favourites))
            for ((key, grouped) in groups) add(NoteGroup(key, grouped))
        }
    }

    private fun keyOf(note: NoteEntry, grouping: NoteGrouping, sort: NoteSort, today: Long): NoteGroupKey = when (grouping) {
        NoteGrouping.NONE -> NoteGroupKey.Rest
        NoteGrouping.FOLDER -> note.folderId?.let { NoteGroupKey.InFolder(it) } ?: NoteGroupKey.NoFolder
        NoteGrouping.DATE -> when (val date = dateOf(note, sort)) {
            null -> NoteGroupKey.Rest
            else -> when {
                date >= today -> NoteGroupKey.Today
                date >= today - 6 * DAY_MILLIS -> NoteGroupKey.ThisWeek
                date >= today - 29 * DAY_MILLIS -> NoteGroupKey.ThisMonth
                else -> NoteGroupKey.Earlier
            }
        }
    }

    /** The date a sort goes by, or null when it does not go by one. */
    fun dateOf(note: NoteEntry, sort: NoteSort): Long? = when (sort) {
        NoteSort.MODIFIED -> note.modifiedAtMillis
        NoteSort.CREATED -> note.createdAtMillis
        NoteSort.OPENED -> note.openedAtMillis ?: 0L
        NoteSort.TITLE, NoteSort.TOTAL_TIME -> null
    }

    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
}

/** One line of the folder tree. */
data class FolderNode(
    val folder: FolderEntry,
    /** 0 at the top level. */
    val depth: Int,
    /** Notes in it and in every folder below it. */
    val noteCount: Int,
    val hasChildren: Boolean,
)

/** The folders as a tree, flattened into the lines that show it. */
object FolderTree {

    /** The lines on screen: every top-level folder, and the children of those in [expanded]. */
    fun lines(folders: List<FolderEntry>, notes: List<NoteEntry>, expanded: Set<FolderId>): List<FolderNode> {
        val live = folders.filterNot { it.isTrashed }
        val ids = live.map { it.id }.toSet()
        val children = live.groupBy { folder -> folder.parentId?.takeIf { it in ids } }
            .mapValues { (_, siblings) -> siblings.sortedWith(compareBy({ it.orderKey }, { it.id.value })) }
        val own = notes.groupingBy { it.folderId }.eachCount()

        // A folder is never counted or listed twice, so two that hold each other cannot hang this.
        fun count(id: FolderId, seen: MutableSet<FolderId>): Int =
            if (!seen.add(id)) 0 else (own[id] ?: 0) + children[id].orEmpty().sumOf { count(it.id, seen) }

        val listed = mutableSetOf<FolderId>()
        val result = mutableListOf<FolderNode>()
        fun list(folder: FolderEntry, depth: Int) {
            if (!listed.add(folder.id)) return
            val below = children[folder.id].orEmpty()
            result += FolderNode(folder, depth, count(folder.id, mutableSetOf()), below.isNotEmpty())
            if (folder.id in expanded) below.forEach { list(it, depth + 1) }
        }
        children[null].orEmpty().forEach { list(it, 0) }
        return result
    }

    /** The folders directly in [parent], or at the top level when it is null, in their order. */
    fun inside(parent: FolderId?, folders: List<FolderEntry>): List<FolderEntry> {
        val live = folders.filterNot { it.isTrashed }
        val ids = live.mapTo(HashSet()) { it.id }
        return live.filter { folder -> folder.parentId?.takeIf { it in ids } == parent }
            .sortedWith(compareBy({ it.orderKey }, { it.id.value }))
    }

    /** When each folder last changed: itself, or a note anywhere below it. */
    fun changedAt(folders: List<FolderEntry>, notes: List<NoteEntry>): Map<FolderId, Long> {
        val changed = folders.associateTo(HashMap()) { it.id to it.modifiedAtMillis }
        val newest = notes.filter { it.folderId != null }.groupBy { it.folderId!! }.mapValues { (_, inIt) -> inIt.maxOf { it.modifiedAtMillis } }
        for ((folder, at) in newest) for (above in pathTo(folder, folders)) changed[above.id] = maxOf(changed.getValue(above.id), at)
        return changed
    }

    /** The folders from the top level down to [id], itself included. Empty when it is not there. */
    fun pathTo(id: FolderId, folders: List<FolderEntry>): List<FolderEntry> {
        val byId = folders.associateBy { it.id }
        val path = ArrayDeque<FolderEntry>()
        var at = byId[id]
        while (at != null && path.none { it.id == at!!.id }) {
            path.addFirst(at)
            at = at.parentId?.let { byId[it] }
        }
        return path.toList()
    }
}
