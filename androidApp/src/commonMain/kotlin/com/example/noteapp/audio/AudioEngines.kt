package com.example.noteapp.audio

import com.example.noteapp.platform.File


/** Records the microphone to a file. Behind an interface because the framework recorder needs a device. */
interface AudioRecorderEngine {
    /** The kind of file it makes, as its name ends. */
    val extension: String get() = "ogg"

    /** Starts recording to [file]. Throws if the microphone cannot be opened. */
    fun start(file: File)

    /** Stops, and returns how long it recorded in milliseconds. Throws if nothing usable was recorded. */
    fun stop(): Long

    /** Milliseconds recorded so far; 0 when not recording. */
    val elapsedMillis: Long
}

/** Plays a recorded file, with a playhead that can be moved. */
interface AudioPlayerEngine {
    /** Loads [file]; false when it cannot be played. */
    fun load(file: File): Boolean
    fun play()
    fun pause()
    fun seekTo(millis: Long)
    val positionMillis: Long
    val durationMillis: Long
    val isPlaying: Boolean
    fun release()
}
