package com.example.noteapp.audio

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.platform.File

/** Builds a [NoteAudioController] over a note, with the device's recorder and player. */
class AudioControllerFactory(
    private val clock: Clock,
    /** A recording is written here while it runs and moved into the note when it stops. */
    private val scratchDirectory: File,
    private val recorder: () -> AudioRecorderEngine,
    private val player: () -> AudioPlayerEngine,
) {
    fun create(note: NoteStore.OpenNote, committer: InkCommitter, cache: PageInkCache): NoteAudioController =
        NoteAudioController(
            note = note,
            committer = committer,
            cache = cache,
            recorder = recorder(),
            player = player(),
            scratchDirectory = scratchDirectory,
            nowMillis = clock::nowMillis,
        )
}
