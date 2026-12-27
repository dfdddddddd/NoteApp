package com.example.noteapp.audio

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/**
 * [MediaRecorder] writing Opus in an Ogg container: speech at a small size (about 32 kbit/s, an
 * hour is under 15 MB), supported from Android 10, which is the app's minimum.
 *
 * **Never run on a device.** It is the framework's own recorder driven in the documented order; the
 * decisions around it are tested against a fake.
 */
class MediaRecorderEngine(private val context: Context) : AudioRecorderEngine {
    private var recorder: MediaRecorder? = null
    private var startedAt = 0L

    override fun start(file: File) {
        // The constructor that takes a context arrived with Android 12; this app runs from 10.
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(32_000)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
        } catch (error: Throwable) {
            runCatching { r.release() }
            throw error
        }
        recorder = r
        startedAt = SystemClock.elapsedRealtime()
    }

    override fun stop(): Long {
        val r = recorder ?: return 0L
        recorder = null
        val duration = SystemClock.elapsedRealtime() - startedAt
        try {
            r.stop()
        } finally {
            runCatching { r.release() }
        }
        return duration
    }

    override val elapsedMillis: Long
        get() = if (recorder == null) 0L else SystemClock.elapsedRealtime() - startedAt
}

/** [MediaPlayer] behind [AudioPlayerEngine]. Never run on a device. */
class MediaPlayerEngine : AudioPlayerEngine {
    private var player: MediaPlayer? = null

    override fun load(file: File): Boolean {
        release()
        return runCatching {
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
            }
        }.isSuccess
    }

    override fun play() { runCatching { player?.start() } }
    override fun pause() { runCatching { player?.pause() } }
    override fun seekTo(millis: Long) { runCatching { player?.seekTo(millis.toInt()) } }
    override val positionMillis: Long get() = runCatching { player?.currentPosition?.toLong() }.getOrNull() ?: 0L
    override val durationMillis: Long get() = runCatching { player?.duration?.toLong() }.getOrNull() ?: 0L
    override val isPlaying: Boolean get() = runCatching { player?.isPlaying }.getOrNull() == true

    override fun release() {
        runCatching { player?.release() }
        player = null
    }
}
