package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.common.NoteJson
import kotlinx.serialization.Serializable

/** Everything it takes to reach a NAS. Has the password in it, so it is only ever kept as a secret. */
@Serializable
data class NasAccount(
    val address: String,
    val folder: String,
    val user: String,
    val password: String,
    /** The fingerprint of a certificate the person has agreed to, though no authority stands for it. */
    val certificate: String? = null,
    /** Marks this device's unfinished files on the server. */
    val device: String = "",
) {
    fun toText(): String = NoteJson.encodeToString(serializer(), this)

    /** Without the password: this is what ends up in a log. */
    override fun toString(): String = "NasAccount($address, $folder)"

    companion object {
        fun from(text: String): NasAccount? = runCatching { NoteJson.decodeFromString(serializer(), text) }.getOrNull()
    }
}
