package com.example.noteapp.together

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LivePlans
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okio.FileSystem
import okio.Path

/** One secret text that the device keeps as safely as it can: the server's password. */
interface KeptSecret {
    fun get(): String?
    fun put(text: String?)
}

/**
 * [LivePlans], kept. On this device only and in no backup: an invitation is all somebody needs to read a note as it
 * is written.
 */
class TogetherBook(private val fileSystem: FileSystem, private val file: Path, private val secret: KeptSecret) {
    private val guard = Guard()
    private val state = MutableStateFlow(LivePlans.readFrom(fileSystem, file))
    val content: StateFlow<LivePlans> = state.asStateFlow()

    /** Null when there is none, and when it cannot be read or kept: then it is asked for again. */
    private var latest: String? = null
    var password: String
        get() = latest ?: runCatching { secret.get() }.getOrNull().orEmpty().also { latest = it }
        set(value) { latest = value; runCatching { secret.put(value.ifBlank { null }) } }

    fun update(change: (LivePlans) -> LivePlans) = guard.hold {
        val next = change(state.value)
        if (next != state.value) { state.value = next; next.writeTo(fileSystem, file) }
    }

    fun inviteFor(id: NoteId): LiveInvite? = state.value.invites[id.value]?.let(LiveInvite::parse)?.takeIf { it.noteId == id }
    fun keep(invite: LiveInvite) = update { it.copy(invites = it.invites + (invite.noteId.value to invite.text())) }
    fun forget(id: NoteId) = update { it.copy(invites = it.invites - id.value) }
}
