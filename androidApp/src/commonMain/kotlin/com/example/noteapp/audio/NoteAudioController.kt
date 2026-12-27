package com.example.noteapp.audio

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.AudioMark
import com.example.noteapp.core.doc.AudioSync
import com.example.noteapp.core.doc.AudioTrack
import com.example.noteapp.core.doc.TimedStroke
import com.example.noteapp.core.doc.adoptPlacedRecordings
import com.example.noteapp.core.doc.audioMarkOf
import com.example.noteapp.core.doc.audioTracks
import com.example.noteapp.core.doc.beginAudioTrack
import com.example.noteapp.core.doc.deleteAudioTrack
import com.example.noteapp.core.doc.discardAudioTrack
import com.example.noteapp.core.doc.finishAudioTrack
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setAudioColor
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.language.appText
import com.example.noteapp.platform.File
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.asPath
import com.example.noteapp.platform.bytes
import com.example.noteapp.platform.deviceFiles
import com.example.noteapp.platform.isThere
import com.example.noteapp.platform.remove
import com.example.noteapp.platform.size
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the audio bar and the canvas need to know. */
data class AudioUiState(
    val recording: Boolean = false,
    val elapsedMillis: Long = 0L,
    val tracks: List<AudioTrack> = emptyList(),
    val selected: ObjectId? = null,
    val playing: Boolean = false,
    val positionMillis: Long = 0L,
    val durationMillis: Long = 0L,
    /** While on, writing that comes later in the recording than the playhead is hidden. */
    val replay: Boolean = false,
    /** Strokes the canvas should not draw right now (replay's "not written yet"). */
    val hiddenStrokes: Set<ObjectId> = emptySet(),
    /** Tapping writing jumps the recording to it; drawing is paused while this is on. */
    val tapToJump: Boolean = false,
    /** The floating player is folded to a small pill. UI only: it is not kept in the note. */
    val barCollapsed: Boolean = false,
    /** The [selected] recording is on a page and selected there, as a picture would be. */
    val selectedOnPage: Boolean = false,
    val message: String? = null,
) {
    val hasAudio: Boolean get() = tracks.isNotEmpty()

    /** The recording the player is on. */
    val track: AudioTrack? get() = tracks.firstOrNull { it.id == selected }

    /** The selected recording is on a page rather than only in this bar. */
    val isPlaced: Boolean get() = !recording && track?.placement != null

    /** The recordings that are on no page: this bar is the only way to them. */
    val loose: List<AudioTrack> get() = tracks.filter { it.placement == null }

    /**
     * Whether the player is shown. A recording on a page has its own play button there, so the
     * bar comes up for it only while it is selected or in use - as the menu does for a picture.
     */
    val showsBar: Boolean
        get() = recording || (track != null && (!isPlaced || selectedOnPage || playing || replay || tapToJump))
}

/**
 * Records audio while a note is written, and plays it back in step with the writing.
 *
 * Recording tells the ink committer where in the recording it is, so every stroke written meanwhile
 * is marked (see [AudioMark]); playback then goes the other way - tap writing to hear it, or replay
 * and watch the note write itself as the recording plays.
 *
 * One recording at a time, one playhead. It owns no thread: the screen calls [tick] while anything
 * is moving, which keeps this plain and testable.
 */
class NoteAudioController(
    private val note: NoteStore.OpenNote,
    private val committer: InkCommitter,
    private val cache: PageInkCache,
    private val recorder: AudioRecorderEngine,
    private val player: AudioPlayerEngine,
    private val scratchDirectory: File,
    private val nowMillis: () -> Long,
    /** The file of a stored recording, for the player; null when it is not on disk. */
    private val assetFile: (String) -> File? = { name -> runCatching { note.assetPath(name).asFile() }.getOrNull() },
) {
    private val _state = MutableStateFlow(AudioUiState())
    val state: StateFlow<AudioUiState> = _state.asStateFlow()

    private var recordingTrack: ObjectId? = null
    private var scratch: File? = null
    private var timeline: List<TimedStroke> = emptyList()
    private var loaded: ObjectId? = null

    init {
        note.document.adoptPlacedRecordings()
        refreshTracks()
    }

    private fun update(change: (AudioUiState) -> AudioUiState) { _state.value = change(_state.value) }

    /**
     * Re-reads the note's recordings, for when they may have changed: the editor calls it after
     * every change to the document that did not come from here, an undo above all.
     */
    fun refreshTracks() {
        val tracks = note.withDocumentLock { note.state.audioTracks() }
        // Undone, or deleted in another pane: what was playing is not there any more.
        val gone = _state.value.selected?.let { id -> tracks.none { it.id == id } } == true
        if (gone) {
            pause()
            loaded = null
            update { it.copy(positionMillis = 0L, replay = false, hiddenStrokes = emptySet()) }
        }
        update { s ->
            val selected = s.selected?.takeIf { id -> tracks.any { it.id == id } } ?: (tracks.lastOrNull { it.placement == null } ?: tracks.lastOrNull())?.id
            s.copy(tracks = tracks, selected = selected, durationMillis = tracks.firstOrNull { it.id == selected }?.durationMillis ?: 0L)
        }
    }

    // ---- recording ---------------------------------------------------------------------------

    /** Starts recording. False (with a message) when it could not. The caller has the permission. */
    fun startRecording(): Boolean {
        if (_state.value.recording) return true
        pause()
        unsaved.toList().forEach(::store)
        val file = (scratchDirectory.asPath() / "recording-${nowMillis()}.${recorder.extension}").asFile().also { deviceFiles.createDirectories(scratchDirectory.asPath()) }
        val track = note.document.beginAudioTrack(nowMillis())
        try {
            recorder.start(file)
        } catch (error: Throwable) {
            note.document.discardAudioTrack(track)
            update { it.copy(message = appText(Res.string.audio_not_started, error.message ?: appText(Res.string.audio_no_microphone))) }
            return false
        }
        recordingTrack = track
        scratch = file
        committer.audioPosition = { AudioMark(track, recorder.elapsedMillis) }
        update { it.copy(recording = true, elapsedMillis = 0L, message = null) }
        return true
    }

    /** Stops recording and keeps it in the note. */
    fun stopRecording(): ObjectId? {
        val track = recordingTrack ?: return null
        val file = scratch
        recordingTrack = null
        scratch = null
        committer.audioPosition = null
        update { it.copy(recording = false, elapsedMillis = 0L) }
        val duration = try {
            recorder.stop().also { check(file != null && file.size() > 0L) { appText(Res.string.audio_nothing_recorded) } }
        } catch (error: Throwable) {
            note.document.discardAudioTrack(track)
            file?.remove()
            update { it.copy(message = appText(Res.string.audio_not_saved, error.message ?: appText(Res.string.error_unknown))) }
            return null
        }
        return track.takeIf { store(Unsaved(track, checkNotNull(file), duration)) }
    }

    /** A finished recording not in the note yet, because storing it failed. */
    private class Unsaved(val track: ObjectId, val file: File, val durationMillis: Long)

    private val unsaved = mutableListOf<Unsaved>()

    /** For tests: something going wrong between the recording ending and its being stored. */
    internal var beforeStoring: () -> Unit = {}

    /** Puts a finished recording into the note, or keeps it to try again: it cannot be made twice. */
    private fun store(recording: Unsaved): Boolean = try {
        beforeStoring()
        // The file first, the operation that names it second: a track never points at a file
        // that is not there.
        val asset = note.writeAsset(recording.file.bytes(), recorder.extension)
        note.document.finishAudioTrack(recording.track, asset, recording.durationMillis)
        unsaved -= recording
        recording.file.remove()
        refreshTracks()
        select(recording.track)
        update { it.copy(message = appText(Res.string.audio_saved)) }
        true
    } catch (error: Throwable) {
        if (recording !in unsaved) unsaved += recording
        update {
            it.copy(
                message = appText(Res.string.audio_not_saved_yet, error.message ?: appText(Res.string.error_unknown)),
            )
        }
        false
    }

    // ---- playback ----------------------------------------------------------------------------

    fun select(track: ObjectId) {
        if (_state.value.selected == track) return
        pause()
        loaded = null
        update { it.copy(selected = track, positionMillis = 0L, durationMillis = it.tracks.firstOrNull { t -> t.id == track }?.durationMillis ?: 0L, hiddenStrokes = emptySet()) }
    }

    private fun ensureLoaded(): Boolean {
        val id = _state.value.selected ?: return false
        if (loaded == id) return true
        val track = _state.value.tracks.firstOrNull { it.id == id } ?: return false
        val file = assetFile(track.asset)
        if (file == null || !file.isThere() || !player.load(file)) {
            update { it.copy(message = appText(Res.string.audio_unplayable)) }
            return false
        }
        loaded = id
        rebuildTimeline()
        return true
    }

    fun play() {
        if (_state.value.recording || !ensureLoaded()) return
        player.play()
        update { it.copy(playing = true) }
    }

    fun pause() {
        if (_state.value.playing) player.pause()
        update { it.copy(playing = false) }
    }

    fun seekTo(millis: Long) {
        if (!ensureLoaded()) return
        val target = millis.coerceIn(0L, _state.value.durationMillis.takeIf { it > 0 } ?: Long.MAX_VALUE)
        player.seekTo(target)
        update { it.copy(positionMillis = target) }
        updateHidden(target)
    }

    /** Moves the playhead to just before [mark], and plays: what tapping writing does. */
    fun jumpTo(mark: AudioMark?) {
        val track = mark?.track ?: return
        val target = AudioSync.seekFor(mark) ?: return
        if (_state.value.tracks.none { it.id == track }) return
        select(track)
        seekTo(target)
        play()
    }

    /** Called on a timer by the screen while recording or playing. */
    fun tick() {
        val s = _state.value
        if (s.recording) update { it.copy(elapsedMillis = recorder.elapsedMillis) }
        if (s.playing) {
            val position = player.positionMillis
            // The player stops itself at the end; the bar follows what it is actually doing.
            update { it.copy(positionMillis = position, playing = player.isPlaying) }
            updateHidden(position)
            if (!player.isPlaying) returnToLoose()
        }
    }

    // ---- replay and tapping writing ----------------------------------------------------------

    fun setReplay(on: Boolean) {
        if (on) rebuildTimeline()
        update { it.copy(replay = on) }
        updateHidden(_state.value.positionMillis)
    }

    fun setTapToJump(on: Boolean) {
        if (on) pause()
        update { it.copy(tapToJump = on) }
    }

    private fun rebuildTimeline() {
        val track = _state.value.selected ?: run { timeline = emptyList(); return }
        val marks = note.withDocumentLock {
            note.state.pages().flatMap { page -> note.state.strokesOn(page).map { it to note.state.audioMarkOf(it) } }
        }
        timeline = AudioSync.timeline(marks, track)
    }

    private fun updateHidden(position: Long) {
        val hidden = if (_state.value.replay) AudioSync.notYetWritten(timeline, position) else emptySet()
        if (hidden != _state.value.hiddenStrokes) update { it.copy(hiddenStrokes = hidden) }
    }

    /**
     * A tap at page point ([x], [y]) on [page]: if writing from the selected recording is there,
     * the recording jumps to it. True when something was hit, so the screen can take the tap.
     */
    fun tapped(page: ObjectId, x: Float, y: Float, radiusPoints: Float): Boolean {
        if (!_state.value.tapToJump) return false
        val candidates = note.withDocumentLock {
            note.state.strokesOn(page).mapNotNull { id ->
                val mark = note.state.audioMarkOf(id) ?: return@mapNotNull null
                cache.strokesInDrawOrder(page).firstOrNull { it.id == id }?.let { loadedStroke ->
                    Triple(id, mark, AudioSync.Polyline(loadedStroke.points.x, loadedStroke.points.y))
                }
            }
        }
        val hit = AudioSync.strokeNear(candidates.map { it.first to it.third }, x, y, radiusPoints) ?: return false
        jumpTo(candidates.first { it.first == hit }.second)
        return true
    }

    // ---- the recording as part of the note ---------------------------------------------------

    /**
     * Says which object on the page is selected, if any. Selecting a recording there makes it the
     * one the bar plays; letting go of it gives the bar back to a recording that has no other
     * place to be played from.
     */
    fun objectSelected(id: ObjectId?) {
        val s = _state.value
        val onPage = s.tracks.any { it.id == id && it.placement != null }
        if (onPage && id != null) select(id)
        if (onPage != s.selectedOnPage) update { it.copy(selectedOnPage = onPage) }
        if (!onPage) returnToLoose()
    }

    /** Back to a recording that is on no page, unless the one on a page is still in use. */
    private fun returnToLoose() {
        val s = _state.value
        if (!s.isPlaced || s.selectedOnPage || s.playing || s.replay || s.tapToJump) return
        s.loose.lastOrNull()?.let { select(it.id) }
    }

    /** Plays [track] from its button on the page, or pauses it if it is the one playing. */
    fun playPause(track: ObjectId) {
        if (_state.value.playing && _state.value.selected == track) {
            pause()
        } else {
            select(track)
            // Pressed again after it ran to the end: from the beginning, not from the end.
            if (_state.value.durationMillis > 0 && _state.value.positionMillis >= _state.value.durationMillis - END_SLACK_MILLIS) seekTo(0L)
            play()
        }
    }

    /** The next of the recordings that are on no page. */
    fun selectNextLoose() {
        val loose = _state.value.loose
        if (loose.isEmpty()) return
        val at = loose.indexOfFirst { it.id == _state.value.selected }
        select(loose[(at + 1) % loose.size].id)
    }

    fun setColor(color: com.example.noteapp.core.doc.ArgbColor?) {
        val id = _state.value.selected ?: return
        note.document.setAudioColor(id, color)
        refreshTracks()
    }

    /** Folds the bar to a pill or opens it again. On screen only: nothing is written to the note. */
    fun setCollapsed(collapsed: Boolean) = update { it.copy(barCollapsed = collapsed) }

    /** Deletes the recording in the bar. Undoable; the writing made during it stays. */
    fun deleteSelected() {
        val id = _state.value.selected ?: return
        pause()
        loaded = null
        note.document.deleteAudioTrack(id)
        refreshTracks()
        update { it.copy(positionMillis = 0L, replay = false, hiddenStrokes = emptySet()) }
    }

    fun dismissMessage() = update { it.copy(message = null) }

    /** The editor is closing: stop everything, keeping any recording in progress. */
    fun release() {
        if (_state.value.recording) stopRecording()
        unsaved.toList().forEach(::store)
        player.release()
        committer.audioPosition = null
    }

    private companion object {
        /** How near the end counts as finished: players stop a few milliseconds short. */
        const val END_SLACK_MILLIS = 150L
    }
}
