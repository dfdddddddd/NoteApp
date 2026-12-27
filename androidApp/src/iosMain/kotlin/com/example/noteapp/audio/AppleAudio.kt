@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.audio

import com.example.noteapp.core.audio.OggOpus
import com.example.noteapp.core.platform.toData
import com.example.noteapp.platform.File
import com.example.noteapp.platform.asPath
import com.example.noteapp.platform.bytes
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.AVEncoderBitRateKey
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.AVFAudio.setActive
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL

/** Records speech as AAC in an `.m4a`, which every Android and every computer plays. An hour is about 15 MB. */
class AppleRecorder : AudioRecorderEngine {
    override val extension: String = "m4a"
    private var recorder: AVAudioRecorder? = null
    private var watching: Any? = null

    override fun start(file: File) {
        val session = AVAudioSession.sharedInstance()
        check(session.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionCategoryOptionDefaultToSpeaker, null) && session.setActive(true, null)) { "the microphone is in use" }
        val how = mapOf<Any?, Any?>(AVFormatIDKey to kAudioFormatMPEG4AAC, AVSampleRateKey to 24_000.0, AVNumberOfChannelsKey to 1, AVEncoderBitRateKey to 32_000)
        val made = AVAudioRecorder(uRL = NSURL.fileURLWithPath(file.asPath().toString()), settings = how, error = null)
        if (!made.record()) { letGo(); error("the microphone did not start") }
        recorder = made
        // A call takes the microphone away. Afterwards the recording goes on, without the time in between.
        watching = NSNotificationCenter.defaultCenter.addObserverForName(AVAudioSessionInterruptionNotification, session, NSOperationQueue.mainQueue) { told ->
            val kind = (told?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedIntegerValue
            if (kind == AVAudioSessionInterruptionTypeEnded && recorder != null) { session.setActive(true, null); recorder?.record() }
        }
    }

    override fun stop(): Long {
        val made = recorder ?: return 0L
        val lasted = elapsedMillis
        recorder = null
        watching?.let(NSNotificationCenter.defaultCenter::removeObserver)
        watching = null
        made.stop()
        letGo()
        return lasted
    }

    /** What is in the file, not what the clock says: words written meanwhile are found by it. */
    override val elapsedMillis: Long get() = recorder?.let { (it.currentTime * 1000).toLong() } ?: 0L
}

/** Music that played before goes on. */
private fun letGo() { AVAudioSession.sharedInstance().setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null) }

class ApplePlayer : AudioPlayerEngine {
    private var player: AVAudioPlayer? = null

    override fun load(file: File): Boolean {
        release()
        val bytes = runCatching { file.bytes() }.getOrNull() ?: return false
        // Made on Android: not every iPad opens its box, but every one can play what is in it.
        val playable = if (OggOpus.isOgg(bytes)) OggOpus.toCaf(bytes) ?: return false else bytes
        val made = runCatching { AVAudioPlayer(data = playable.toData(), error = null) }.getOrNull() ?: return false
        // Whether it can sound at this moment is another matter: during a call it cannot, and afterwards it can.
        if (made.duration <= 0.0) return false
        made.prepareToPlay()
        player = made
        return true
    }

    override fun play() {
        // Heard even when the iPad is set to silent: somebody pressed Play.
        AVAudioSession.sharedInstance().run { setCategory(AVAudioSessionCategoryPlayback, null); setActive(true, null) }
        player?.play()
    }

    override fun pause() { player?.pause() }
    override fun seekTo(millis: Long) { player?.currentTime = millis / 1000.0 }
    override val positionMillis: Long get() = player?.let { (it.currentTime * 1000).toLong() } ?: 0L
    override val durationMillis: Long get() = player?.let { (it.duration * 1000).toLong() } ?: 0L
    override val isPlaying: Boolean get() = player?.playing == true

    override fun release() {
        val made = player ?: return
        player = null
        made.stop()
        letGo()
    }
}
