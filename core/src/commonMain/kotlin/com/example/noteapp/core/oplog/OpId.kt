package com.example.noteapp.core.oplog

import com.example.noteapp.core.common.ActorId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Identity and causal stamp of a single operation: a Lamport counter plus the actor that issued it.
 *
 * Two properties matter.
 *
 * 1. **Unique.** An actor never reuses a counter value, so an [OpId] identifies exactly one
 *    operation forever. That is what makes replaying an operation idempotent, which in turn is
 *    what lets a snapshot and a journal overlap safely (see
 *    [com.example.noteapp.core.format.NoteStore]).
 * 2. **Totally ordered.** Comparing the counter and then the actor id gives a deterministic total
 *    order that every device computes identically. Last-writer-wins resolution in [DocumentState]
 *    is defined against this order, so two devices that have seen the same operations always
 *    agree on the result, whatever sequence they arrived in.
 *
 * The counter is *not* wall-clock time. Clocks on two tablets disagree, and a user who travels or
 * whose clock resets would otherwise see edits silently lose to older ones.
 */
@Serializable
data class OpId(
    @SerialName("l") val lamport: Long,
    @SerialName("a") val actor: ActorId,
) : Comparable<OpId> {

    init {
        require(lamport >= 0) { "lamport counter cannot be negative: $lamport" }
    }

    override fun compareTo(other: OpId): Int {
        val byCounter = lamport.compareTo(other.lamport)
        return if (byCounter != 0) byCounter else actor.compareTo(other.actor)
    }

    /** Compact text form, used in filenames and log messages. */
    fun encode(): String = "$lamport@${actor.value}"

    override fun toString(): String = encode()

    companion object {
        fun parse(text: String): OpId {
            val at = text.indexOf('@')
            require(at > 0 && at < text.length - 1) { "malformed OpId: '$text'" }
            val lamport = text.substring(0, at).toLongOrNull()
                ?: throw IllegalArgumentException("malformed OpId counter in '$text'")
            return OpId(lamport, ActorId(text.substring(at + 1)))
        }
    }
}

/**
 * Lamport clock for one actor.
 *
 * [tick] allocates the stamp for a new local operation; [observe] folds in a stamp seen from
 * elsewhere (loaded from a journal, or - from milestone 13 - received from a peer) so that the
 * next local operation sorts after everything already known.
 *
 * Not thread-safe by design: all mutation of one note is confined to that note's single writer
 * coroutine, so locking here would be dead weight on the pen-input path.
 */
class LamportClock(
    val actor: ActorId,
    initial: Long = 0,
) {
    private var counter: Long = initial

    init {
        require(initial >= 0) { "initial counter cannot be negative" }
    }

    val current: Long get() = counter

    fun tick(): OpId {
        counter += 1
        return OpId(counter, actor)
    }

    fun observe(id: OpId) {
        if (id.lamport > counter) counter = id.lamport
    }

    fun observeAll(ids: Iterable<OpId>) = ids.forEach(::observe)
}
