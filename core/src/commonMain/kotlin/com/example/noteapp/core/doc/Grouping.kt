package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue

/**
 * Things that stay together: ink, pictures, boxes and tables that are moved as one.
 *
 * ## The group holds nothing
 *
 * A group is an object of its own on the page, and each of its members points at it with [Fields.GROUP]. The
 * members stay children of the page, in the stacking order they had. A version that knows nothing of groups
 * therefore shows, edits and exports all of it as before; only what it moves, it moves alone.
 *
 * It also settles what two devices do at once. Whoever writes a member's group last has it, and a group that was
 * dissolved on one device is dissolved on both, because every member asks whether its group is still there.
 *
 * ## Only moving is shared
 *
 * Turning or resizing a table or a page of text has no meaning, so a group with anything but ink in it is only
 * moved. What is locked stays where it is, also when the rest of its group goes.
 */
fun DocumentState.groupOf(member: ObjectId): ObjectId? {
    val group = (field(member, Fields.GROUP) as? FieldValue.Ref)?.value ?: return null
    return group.takeIf { typeOf(it) == ObjectTypes.GROUP && !isDeleted(it) && parentOf(it) == parentOf(member) }
}

/** Everything in the groups that [members] are in, themselves included, in draw order. */
fun DocumentState.wholeGroupsOf(members: Collection<ObjectId>): List<ObjectId> {
    val groups = members.mapNotNullTo(LinkedHashSet(), ::groupOf)
    if (groups.isEmpty()) return members.toList()
    val pages = groups.mapNotNullTo(LinkedHashSet(), ::parentOf)
    return (members + pages.flatMap(::children).filter { groupOf(it) in groups }).distinct()
}

/** What moves along when [moved] are moved: the rest of their groups, and the ink on a sticky note among those. */
fun DocumentState.carriedWith(moved: Collection<ObjectId>): Set<ObjectId> {
    if (moved.none { groupOf(it) != null }) return emptySet()
    val there = moved.toSet()
    val rest = wholeGroupsOf(moved).filter { it !in there && !isLocked(it) }
    return LinkedHashSet(rest).also { all ->
        rest.filter { stickyColorOf(it) != null }.forEach { all += inkAttachedTo(it) }
        all -= there
    }
}

/** What [things] would be made one group of: with the groups they are in, and without what is locked. */
private fun DocumentState.toGroup(page: ObjectId, things: Collection<ObjectId>): List<ObjectId> {
    val floating = floatingObjectsOn(page).toSet()
    return wholeGroupsOf(things).filter {
        !isLocked(it) && !isDeleted(it) && parentOf(it) == page && (typeOf(it) == ObjectTypes.STROKE || it in floating)
    }
}

/** Whether there is anything to group: two things at least, that are not one group already. */
fun DocumentState.canGroup(page: ObjectId, things: Collection<ObjectId>): Boolean {
    val all = toGroup(page, things)
    val groups = all.map(::groupOf).distinct()
    return all.size >= 2 && (groups.size > 1 || groups.single() == null)
}

/** Makes [things] one group. A group among them becomes part of it, so there are no groups in groups. */
fun NoteDocument.group(page: ObjectId, things: Collection<ObjectId>): ObjectId? {
    if (!state.canGroup(page, things)) return null
    val members = state.toGroup(page, things)
    val old = members.mapNotNullTo(LinkedHashSet(), state::groupOf)
    return edit("Group") {
        val group = create(type = ObjectTypes.GROUP, parent = page)
        members.forEach { set(it, Fields.GROUP, FieldValue.Ref(group)) }
        old.forEach { delete(it) }
        group
    }
}

/** Dissolves the groups that [members] are in. Nothing moves. False when they are in none. */
fun NoteDocument.ungroup(members: Collection<ObjectId>): Boolean {
    val groups = members.mapNotNullTo(LinkedHashSet(), state::groupOf)
    if (groups.isEmpty()) return false
    edit("Ungroup") { groups.forEach { delete(it) } }
    return true
}

/** Moves [things] by [dx] and [dy], and onto [page] if that is another one. What [moved] says goes the same way. */
internal fun NoteDocument.Editor.carry(things: Set<ObjectId>, dx: Float, dy: Float, moved: Collection<ObjectId>, page: ObjectId? = null) {
    if (things.isEmpty()) return
    val going = things + moved
    val shift = StrokeTransform.translate(dx, dy)
    if (page != null) going.mapNotNullTo(LinkedHashSet(), state::groupOf).forEach { setParent(it, page) }
    for (thing in things) {
        if (page != null) setParent(thing, page)
        if (dx == 0f && dy == 0f) continue
        if (state.typeOf(thing) == ObjectTypes.STROKE) {
            setSpec(thing, Fields.TRANSFORM, state.transformOf(thing).then(shift))
            state.boundsOf(thing)?.let { setSpec(thing, Fields.BOUNDS, shift.apply(it)) }
            // It has left the sticky note it was on, unless that comes along.
            if (state.attachedNoteOf(thing)?.let { it !in going } == true) clear(thing, Fields.ATTACHED_TO)
        } else {
            val at = state.transformOfObject(thing)
            setSpec(thing, Fields.TRANSFORM, at.copy(x = at.x + dx, y = at.y + dy))
            state.textAnchorOf(thing)?.let { setFloat(thing, Fields.TEXT_ANCHOR_DY, it.dy + dy) }
        }
    }
}
