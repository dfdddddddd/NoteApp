package com.example.noteapp.core.oplog

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.ObjectId

/**
 * Materialised document: a map of objects, each a map of last-writer-wins registers.
 *
 * ## Convergence
 *
 * [apply] is commutative, associative and idempotent over a set of operations. Concretely:
 *
 * * **Idempotent** - replaying an operation already applied changes nothing, because a write only
 *   lands when its [OpId] is strictly greater than the one already in the register. This is what
 *   lets a snapshot and a journal cover overlapping ranges, so a crash between writing a snapshot
 *   and trimming the journal is harmless.
 * * **Commutative** - the winner of two writes to one register is decided by comparing [OpId]s,
 *   not by arrival order. An operation that arrives before the create it depends on is kept
 *   against a placeholder node and adopted when the create turns up, so no causal delivery order
 *   is required of a transport.
 *
 * Together those mean any two devices holding the same set of operations materialise byte-identical
 * state. `DocumentStateConvergenceTest` checks it by applying thousands of random operations in
 * random permutations and comparing exports.
 *
 * ## Not thread-safe
 *
 * One note is mutated from one writer coroutine. Guarding every register write would add cost to
 * the pen-input path, which is the one place in this app latency is not allowed to grow.
 */
class DocumentState {

    /** A field's current winning value and the stamp that set it. */
    data class Register(val value: FieldValue, val stamp: OpId)

    /** Serialisation-facing view of one object. */
    data class ExportedObject(
        val type: String?,
        val typeStamp: OpId?,
        val fields: Map<String, Register>,
    )

    private class Node(
        var type: String? = null,
        var typeStamp: OpId? = null,
        val fields: MutableMap<String, Register> = LinkedHashMap(),
        /** [appliedOperations] when it was last changed; 0 for one read from a snapshot. */
        var changedAt: Long = 0L,
        /** The type it is counted under in [liveCounts], or null while it is not live. */
        var countedAs: String? = null,
    )

    private val nodes = LinkedHashMap<ObjectId, Node>()
    private val childrenByParent = LinkedHashMap<ObjectId, LinkedHashSet<ObjectId>>()

    /** The live children of one parent, in order. The lists are replaced, never changed. */
    private class Siblings(var all: List<ObjectId>) {
        val members = all.toHashSet()
        /** The same by type, for the types that have been asked for. */
        val ofType = HashMap<String, List<ObjectId>>()
    }

    private val siblings = HashMap<ObjectId, Siblings>()

    /** Children whose place among their [siblings] may no longer be right. */
    private val displaced = HashMap<ObjectId, HashSet<ObjectId>>()
    private val unsupportedById = LinkedHashMap<OpId, Operation.Unsupported>()
    private val lastSeen = HashMap<ActorId, Long>()
    private val liveCounts = HashMap<String, Int>()

    /** What was written to by the last changes, for [changedSince]: up to [MOST_REMEMBERED] of them. */
    private val recent = ArrayDeque<ObjectId>()
    private val recentAt = ArrayDeque<Long>()
    /** Of changes up to this one, [recent] may no longer know all. */
    private var forgottenUpTo = 0L

    /**
     * Sibling ordering: fractional index first, then [ObjectId].
     *
     * The id tie-break is what makes concurrent inserts safe. Two offline devices inserting at the
     * same position generate the same order key by design (see [FractionalIndex]); falling back to
     * the id means both still compute the same final sequence instead of disagreeing.
     *
     * Objects with no order key sort last, grouped deterministically.
     */
    private val siblingComparator = Comparator<ObjectId> { left, right ->
        val leftOrder = orderOf(left)
        val rightOrder = orderOf(right)
        when {
            leftOrder != null && rightOrder != null -> {
                val byOrder = leftOrder.compareTo(rightOrder)
                if (byOrder != 0) byOrder else left.value.compareTo(right.value)
            }
            leftOrder != null -> -1
            rightOrder != null -> 1
            else -> left.value.compareTo(right.value)
        }
    }

    /** Greatest [OpId] ever applied; the snapshot watermark and the clock both need it. */
    var highestOpId: OpId? = null
        private set

    /** Operations accepted, including ones that changed nothing. Diagnostics only. */
    var appliedOperations: Long = 0L
        private set

    val objectCount: Int get() = nodes.size

    /**
     * Operations this build could not interpret, in arrival order. The snapshot writer persists
     * them so that saving on an old build does not discard a newer build's work.
     */
    val unsupportedOperations: List<Operation.Unsupported> get() = unsupportedById.values.toList()

    // -----------------------------------------------------------------------
    // Reads
    // -----------------------------------------------------------------------

    /** True once a [Operation.CreateObject] for this id has been seen. */
    fun exists(target: ObjectId): Boolean = nodes[target]?.type != null

    fun typeOf(target: ObjectId): String? = nodes[target]?.type

    /** What [appliedOperations] was when [target] last changed, for whoever keeps something made from it. */
    fun lastChangeOf(target: ObjectId): Long = nodes[target]?.changedAt ?: 0L

    fun field(target: ObjectId, name: String): FieldValue? {
        val value = nodes[target]?.fields?.get(name)?.value
        return if (value is FieldValue.Absent) null else value
    }

    fun register(target: ObjectId, name: String): Register? = nodes[target]?.fields?.get(name)

    /** What [op] writes to, to tell whether applying it left a mark even where the value is the same. */
    internal fun registerOf(op: Operation): Any? = when (op) {
        is Operation.CreateObject -> nodes[op.target]?.let { it.typeStamp to op.fields.keys.map { name -> it.fields[name]?.stamp } }
        is Operation.SetField -> register(op.target, op.field)?.stamp
        is Operation.Unsupported -> op.id in unsupportedById
    }

    fun fieldNames(target: ObjectId): Set<String> = nodes[target]?.fields?.keys ?: emptySet()

    fun parentOf(target: ObjectId): ObjectId? = field(target, StructuralFields.PARENT).refOrNull()

    fun orderOf(target: ObjectId): FractionalIndex? =
        field(target, StructuralFields.ORDER).orderOrNull()

    fun isDeleted(target: ObjectId): Boolean =
        field(target, StructuralFields.DELETED).boolOr(false)

    /**
     * What has been written to since [appliedOperations] was [operations], or null when that is too
     * long ago to say. For whoever keeps something made from the document in step with it.
     */
    fun changedSince(operations: Long): Set<ObjectId>? {
        if (operations < forgottenUpTo) return null
        val changed = LinkedHashSet<ObjectId>()
        for (i in recent.indices.reversed()) {
            if (recentAt[i] <= operations) break
            changed += recent[i]
        }
        return changed
    }

    private fun changed(target: ObjectId, node: Node) {
        node.changedAt = appliedOperations
        if (recent.lastOrNull() == target) {
            recentAt[recentAt.lastIndex] = appliedOperations
            return
        }
        recent.addLast(target)
        recentAt.addLast(appliedOperations)
        if (recent.size > MOST_REMEMBERED) {
            recent.removeFirst()
            forgottenUpTo = recentAt.removeFirst()
        }
    }

    /**
     * Live children of [parent], in document order.
     *
     * Ordered by fractional index, then by [ObjectId] so that two actors who independently chose
     * the same position key still agree on the result. Objects whose create has not arrived, and
     * tombstoned ones, are left out. Kept per parent, and after a structural write only what was
     * written is put in its place again: this is asked for after every stroke of the pen, and
     * looking at each of the ten thousand already there took longer than a frame on a tablet.
     *
     * A list once returned never changes.
     */
    fun children(parent: ObjectId): List<ObjectId> = siblingsUnder(parent).all

    /** Those of the [children] that are of [type]. Asking for the few pictures costs nothing beside much ink. */
    fun children(parent: ObjectId, type: String): List<ObjectId> {
        val siblings = siblingsUnder(parent)
        return siblings.ofType.getOrPut(type) { siblings.all.filter { typeOf(it) == type } }
    }

    /** Those of the [children] that are of any of [types], in document order. */
    fun children(parent: ObjectId, types: Collection<String>): List<ObjectId> =
        types.flatMap { children(parent, it) }.sortedWith(siblingComparator)

    private fun siblingsUnder(parent: ObjectId): Siblings {
        val known = siblings[parent]
        val moved = displaced.remove(parent)
        if (known != null && moved == null) return known
        if (known == null || moved == null || moved.size > MOST_PUT_IN_PLACE) {
            val sorted = childrenByParent[parent]?.filter(::isLive)?.sortedWith(siblingComparator).orEmpty()
            return Siblings(sorted).also { siblings[parent] = it }
        }
        val bucket = childrenByParent[parent]
        val out = moved.filterTo(HashSet()) { it in known.members }
        val placed = moved.filter { bucket != null && it in bucket && isLive(it) }
        known.all = known.all.with(out, placed)
        for ((type, list) in known.ofType.toList()) {
            val ofThis = placed.filter { typeOf(it) == type }
            val outOfThis = out.filterTo(HashSet()) { typeOf(it) == type }
            if (ofThis.isNotEmpty() || outOfThis.isNotEmpty()) known.ofType[type] = list.with(outOfThis, ofThis)
        }
        known.members -= out
        known.members += placed
        return known
    }

    /** A copy without [out], and with [placed] where they belong. Copying as such is nearly free. */
    private fun List<ObjectId>.with(out: Set<ObjectId>, placed: List<ObjectId>): List<ObjectId> {
        val copy = ArrayList<ObjectId>(size + placed.size)
        if (out.isEmpty()) copy.addAll(this) else filterTo(copy) { it !in out }
        for (child in placed) {
            val last = copy.lastOrNull()
            if (last == null || siblingComparator.compare(last, child) < 0) copy.add(child)
            else copy.add(-(copy.binarySearch(child, siblingComparator) + 1), child)
        }
        return copy
    }

    private fun isLive(target: ObjectId) = exists(target) && !isDeleted(target)

    /** Children including tombstones and not-yet-created placeholders. For GC and diagnostics. */
    fun allChildren(parent: ObjectId): List<ObjectId> {
        val bucket = childrenByParent[parent] ?: return emptyList()
        return bucket.toList().sortedWith(siblingComparator)
    }

    fun objectIds(): Set<ObjectId> = nodes.keys.toSet()

    /** How many objects of [type] there are, wherever they are, less the deleted ones. */
    fun countLive(type: String): Int = liveCounts[type] ?: 0

    private fun recount(node: Node) {
        val now = node.type?.takeIf { !node.fields[StructuralFields.DELETED]?.value.boolOr(false) }
        val before = node.countedAs
        if (now == before) return
        if (before != null) liveCounts[before] = countLive(before) - 1
        if (now != null) liveCounts[now] = countLive(now) + 1
        node.countedAs = now
    }

    fun export(): Map<ObjectId, ExportedObject> =
        nodes.entries.associate { (id, node) ->
            id to ExportedObject(node.type, node.typeStamp, node.fields.toMap())
        }

    /**
     * Order-independent fingerprint of the whole document.
     *
     * Used by tests to assert that two devices converged, and by the sync layer later on to decide
     * cheaply whether two copies differ at all.
     */
    fun contentHash(): Long {
        var hash = 0L
        for ((id, node) in nodes) {
            var objectHash = id.value.hashCode().toLong() * 31 + (node.type?.hashCode() ?: 0)
            for ((name, register) in node.fields) {
                // XOR so field iteration order cannot affect the result.
                objectHash = objectHash xor
                    (name.hashCode().toLong() * 1_000_003 +
                        register.value.hashCode().toLong() * 31 +
                        register.stamp.lamport * 7 +
                        register.stamp.actor.value.hashCode())
            }
            hash = hash xor objectHash
        }
        return hash
    }

    /**
     * The last change from each device that is in this document, as far as it can tell.
     *
     * Read back from a snapshot this can be lower than the truth, never higher: a change that was
     * since overwritten leaves no trace. Lower only means something is passed on twice.
     */
    fun versions(): VersionVector = VersionVector(lastSeen.toMap())

    /**
     * What has to be applied to a copy that has seen [after] to give it everything in this one, or
     * everything up to [upTo].
     *
     * Made from what is in force rather than from a log, so a line moved fifty times is sent once,
     * where it is now.
     */
    fun operationsBetween(after: VersionVector, upTo: VersionVector? = null): List<Operation> {
        fun wanted(id: OpId) = !after.covers(id) && (upTo == null || upTo.covers(id))
        val operations = mutableListOf<Operation>()
        for ((target, node) in nodes) {
            val type = node.type
            val created = node.typeStamp
            val creating = type != null && created != null && wanted(created)
            if (creating) {
                val with = node.fields.filterValues { it.stamp == created }.mapValues { it.value.value }
                operations += Operation.CreateObject(created!!, tx = null, target = target, type = type!!, fields = with)
            }
            for ((name, register) in node.fields) {
                if (creating && register.stamp == created) continue
                if (wanted(register.stamp)) {
                    operations += Operation.SetField(register.stamp, tx = null, target = target, field = name, value = register.value)
                }
            }
        }
        unsupportedById.values.filterTo(operations) { wanted(it.id) }
        return operations.sortedBy { it.id }
    }

    // -----------------------------------------------------------------------
    // Writes
    // -----------------------------------------------------------------------

    private fun seen(id: OpId) {
        val before = lastSeen[id.actor]
        if (before == null || id.lamport > before) lastSeen[id.actor] = id.lamport
    }

    /** Applies [op]. Returns true when it changed materialised state. */
    fun apply(op: Operation): Boolean {
        val current = highestOpId
        if (current == null || op.id > current) highestOpId = op.id
        appliedOperations += 1
        seen(op.id)

        return when (op) {
            is Operation.CreateObject -> applyCreate(op)
            is Operation.SetField -> write(op.target, op.field, op.value, op.id)
            is Operation.Unsupported -> {
                unsupportedById[op.id] = op
                false
            }
        }
    }

    fun applyAll(ops: Iterable<Operation>): Int = ops.count { apply(it) }

    private fun applyCreate(op: Operation.CreateObject): Boolean {
        val node = nodes.getOrPut(op.target) { Node() }
        var changed = false

        // Lowest stamp wins the type, so the outcome does not depend on arrival order even in
        // the pathological case of two creates for one id.
        val existingStamp = node.typeStamp
        if (existingStamp == null || op.id < existingStamp) {
            if (node.type != op.type) changed = true
            // Listed by its type already, under another one: rare enough to list all of them anew.
            if (node.type != null && node.type != op.type) node.fields[StructuralFields.PARENT]?.value?.refOrNull()?.let(siblings::remove)
            node.type = op.type
            recount(node)
            node.typeStamp = op.id
            // A placeholder becoming real changes what children() reports.
            node.fields[StructuralFields.PARENT]?.value?.refOrNull()?.let { displace(it, op.target) }
            changed(op.target, node)
        }

        for ((name, value) in op.fields) {
            if (write(op.target, name, value, op.id)) changed = true
        }
        return changed
    }

    private fun write(target: ObjectId, name: String, value: FieldValue, stamp: OpId): Boolean {
        val node = nodes.getOrPut(target) { Node() }
        val existing = node.fields[name]
        if (existing != null && existing.stamp >= stamp) return false

        node.fields[name] = Register(value, stamp)
        changed(target, node)
        onStructuralWrite(target, name, existing?.value, value)
        return existing == null || existing.value != value
    }

    /** Keeps the parent/child index and the sorted-children cache honest. */
    private fun onStructuralWrite(
        target: ObjectId,
        name: String,
        oldValue: FieldValue?,
        newValue: FieldValue,
    ) {
        when (name) {
            StructuralFields.PARENT -> {
                val oldParent = oldValue.refOrNull()
                val newParent = newValue.refOrNull()
                if (oldParent != null && oldParent != newParent) {
                    childrenByParent[oldParent]?.remove(target)
                    displace(oldParent, target)
                }
                if (newParent != null) {
                    childrenByParent.getOrPut(newParent) { LinkedHashSet() }.add(target)
                    displace(newParent, target)
                }
            }

            StructuralFields.ORDER, StructuralFields.DELETED -> {
                if (name == StructuralFields.DELETED) nodes[target]?.let(::recount)
                nodes[target]?.fields?.get(StructuralFields.PARENT)?.value?.refOrNull()
                    ?.let { displace(it, target) }
            }
        }
    }

    private fun displace(parent: ObjectId, child: ObjectId) {
        displaced.getOrPut(parent) { HashSet() }.add(child)
    }

    // -----------------------------------------------------------------------
    // Snapshot support
    // -----------------------------------------------------------------------

    /**
     * Rebuilds state from a snapshot. Replacing rather than merging, so this must be called on a
     * fresh instance before any [apply].
     */
    fun restore(
        objects: Map<ObjectId, ExportedObject>,
        unsupported: List<Operation.Unsupported> = emptyList(),
        highest: OpId? = null,
    ) {
        check(nodes.isEmpty() && unsupportedById.isEmpty()) {
            "restore() needs an empty DocumentState"
        }
        for ((id, exported) in objects) {
            val node = Node(exported.type, exported.typeStamp)
            node.fields.putAll(exported.fields)
            nodes[id] = node
            recount(node)
        }
        // Index after loading all nodes, so parent links to later entries still resolve.
        for ((id, node) in nodes) {
            node.fields[StructuralFields.PARENT]?.value?.refOrNull()?.let { parent ->
                childrenByParent.getOrPut(parent) { LinkedHashSet() }.add(id)
            }
        }
        siblings.clear()
        displaced.clear()
        unsupported.forEach { unsupportedById[it.id] = it }

        var max = highest
        for (node in nodes.values) {
            node.typeStamp?.let { if (max == null || it > max!!) max = it; seen(it) }
            for (register in node.fields.values) {
                seen(register.stamp)
                if (max == null || register.stamp > max!!) max = register.stamp
            }
        }
        for (op in unsupportedById.keys) {
            seen(op)
            if (max == null || op > max!!) max = op
        }
        highestOpId = max
    }

    companion object {
        /**
         * The document object itself: the implicit parent of top-level content and the holder of
         * note-wide properties (title, canvas mode, default page size).
         *
         * Having a real object id for the document rather than a `null` parent removes every
         * special case from the reducer - note properties are just fields, pages are just children.
         */
        val ROOT: ObjectId = ObjectId("ROOT000000000000")

        /** With more than this many children out of place, sorting them all is the quicker way. */
        private const val MOST_PUT_IN_PLACE = 64

        /** Enough for what is done between two frames; more than that is read anew. */
        private const val MOST_REMEMBERED = 256
    }
}
