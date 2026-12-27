package com.example.noteapp.core.oplog

import com.example.noteapp.core.common.ActorId
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/**
 * What a copy of a note has seen: for each device, the last of its changes that is in it.
 *
 * One number a device is enough because a device's changes are numbered upwards and are only ever
 * passed on in order, so having the 40th means having the 39 before it. Whoever passes changes on
 * must keep that true; see `NoteSync`.
 */
@Serializable
@JvmInline
value class VersionVector(private val last: Map<ActorId, Long> = emptyMap()) {

    val isEmpty: Boolean get() = last.isEmpty()
    val actors: Set<ActorId> get() = last.keys

    operator fun get(actor: ActorId): Long = last[actor] ?: 0L

    fun covers(id: OpId): Boolean = id.lamport <= get(id.actor)

    /** Whether everything [other] has seen is in this too. */
    fun covers(other: VersionVector): Boolean = other.last.all { (actor, lamport) -> lamport <= get(actor) }

    /** What both together have seen. */
    operator fun plus(other: VersionVector): VersionVector {
        if (other.last.isEmpty()) return this
        val both = last.toMutableMap()
        for ((actor, lamport) in other.last) if (lamport > (both[actor] ?: 0L)) both[actor] = lamport
        return VersionVector(both)
    }

    /** The highest number any device has reached: where a clock has to go on from. */
    val highest: Long get() = last.values.maxOrNull() ?: 0L

    companion object {
        val NOTHING = VersionVector()
    }
}
