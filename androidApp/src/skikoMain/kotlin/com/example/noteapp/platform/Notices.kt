package com.example.noteapp.platform

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.delay

private class Notice(val text: String)

private var notice by mutableStateOf<Notice?>(null)
private val say: (String) -> Unit = { notice = Notice(it) }
private const val SHOWN_MILLIS = 3_500L

@Composable
actual fun rememberNotice(): (text: String) -> Unit = say

/** Shows what [rememberNotice] was told. Once in a window; above its dialogs, for it is asked after them. */
@Composable
fun NoticeHost() {
    val now = notice ?: return
    LaunchedEffect(now) {
        delay(SHOWN_MILLIS)
        if (notice === now) notice = null
    }
    Popup(Alignment.BottomCenter, IntOffset(0, -48)) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
            Text(now.text, Modifier.widthIn(max = 480.dp).padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
