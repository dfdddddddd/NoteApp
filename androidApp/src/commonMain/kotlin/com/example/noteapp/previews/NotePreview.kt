package com.example.noteapp.previews

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon

/** Where the library's rows get their pictures. Null where there are none, as in a test of a row. */
val LocalNotePreviews = staticCompositionLocalOf<NotePreviews?> { null }

/** A note's picture, sized by [modifier] and filled from the top of the page. Blank paper until it is there. */
@Composable
fun NotePreview(note: NoteEntry, spec: PreviewSpec, modifier: Modifier = Modifier) {
    val previews = LocalNotePreviews.current
    val lock = com.example.noteapp.ui.lock.LocalNoteLock.current
    val changes = lock?.changes?.collectAsState()
    val locked = remember(changes?.value, note.id) { lock?.isLocked(note.id) == true }
    val picture by produceState<ImageBitmap?>(previews?.atHand(note, spec), previews, note.id, note.modifiedAtMillis, spec, locked) {
        if (locked) value = null
        if (previews == null || locked) return@produceState
        previews.atHand(note, spec)?.let { value = it; return@produceState }
        if (value == null) value = previews.previous(note)
        previews.current(note, spec)?.let { value = it }
    }
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (spec.darkPaper) Color(0xFF1D1F25) else Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        if (locked) {
            AppIcon(Res.drawable.ic_lock, null, Modifier.align(Alignment.Center).fillMaxSize(0.4f), tint = if (spec.darkPaper) Color(0xFFB9BDC9) else Color(0xFF5B6170))
        } else picture?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        }
    }
}
