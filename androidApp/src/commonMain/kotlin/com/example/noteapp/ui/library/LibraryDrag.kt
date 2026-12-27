package com.example.noteapp.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.example.noteapp.core.common.FolderId

/** Where notes being dragged can be dropped. */
sealed interface NoteDrop {
    data class Into(val folder: FolderId) : NoteDrop

    /** "All notes": out of whatever folder they are in. */
    data object OutOfFolders : NoteDrop
}

/**
 * Notes being carried to a folder.
 *
 * In window coordinates throughout, because the note starts in one list and the folder is in
 * another. The folders record where they are; what is under the finger is worked out from that.
 */
class LibraryDrag {
    private val targets = mutableStateMapOf<Pair<NoteDrop, String>, Rect>()

    /** How many notes are in hand; 0 when none are. */
    var count by mutableStateOf(0)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set

    val isDragging: Boolean get() = count > 0
    val over: NoteDrop? get() = if (isDragging) targets.entries.firstOrNull { it.value.contains(pointer) }?.key?.first else null

    /** [place] tells apart the places on screen that stand for the same folder. */
    fun record(target: NoteDrop, bounds: Rect, place: String = "") {
        targets[target to place] = bounds
    }

    fun forget(target: NoteDrop, place: String = "") {
        targets.remove(target to place)
    }

    fun move(notes: Int, to: Offset) {
        count = notes
        pointer = to
    }

    /** Ends the drag, answering what it was dropped on. */
    fun drop(): NoteDrop? = over.also { count = 0 }

    fun cancel() {
        count = 0
    }
}
