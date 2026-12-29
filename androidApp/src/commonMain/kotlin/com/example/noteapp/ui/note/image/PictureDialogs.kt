package com.example.noteapp.ui.note.image

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.noteapp.core.doc.CropFrame
import com.example.noteapp.core.doc.ImageCrop
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.toImageBitmap
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.system.KeepFullscreen
import org.jetbrains.compose.resources.stringResource

const val CROP_PICTURE_TAG: String = "crop-picture"
const val CROP_WHOLE_TAG: String = "crop-whole"
const val CROP_CANCEL_TAG: String = "crop-cancel"
const val CROP_DONE_TAG: String = "crop-done"
const val DESCRIBE_FIELD_TAG: String = "describe-field"
const val DESCRIBE_DONE_TAG: String = "describe-done"

/** Cutting the edges off a picture: the whole screen for it, as for a scanned page. */
@Composable
fun CropPictureDialog(crop: ImageCrop, quarters: Int, read: suspend () -> Bitmap?, onDone: (ImageCrop) -> Unit, onDismiss: () -> Unit) =
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepFullscreen()
        CropPicture(crop, quarters, read, onDone, onDismiss)
    }

/**
 * The whole picture, turned as it is on the page by [quarters], with a frame round what is to be left.
 *
 * [crop] and what [onDone] is handed are parts of the picture before the turn, as a note keeps them.
 */
@Composable
fun CropPicture(crop: ImageCrop, quarters: Int, read: suspend () -> Bitmap?, onDone: (ImageCrop) -> Unit, onCancel: () -> Unit) {
    var frame by remember { mutableStateOf(crop.turned(quarters)) }
    val picture by produceState<Result<Bitmap?>?>(null) { value = Result.success(read()) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Alignment.Center) {
                val shown = picture
                val bitmap = shown?.getOrNull()
                when {
                    shown == null -> CircularProgressIndicator()
                    bitmap == null -> Text(stringResource(Res.string.picture_unreadable))
                    else -> CropArea(bitmap, frame) { frame = it }
                }
            }
            FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(CROP_CANCEL_TAG)) { Text(stringResource(Res.string.action_cancel)) }
                OutlinedButton(onClick = { frame = ImageCrop.WHOLE }, enabled = !frame.isWhole, modifier = Modifier.testTag(CROP_WHOLE_TAG)) { Text(stringResource(Res.string.crop_whole)) }
                Box(Modifier.weight(1f))
                // Untouched, it is handed back as it came: turning there and back must not round it off.
                val part = if (frame == crop.turned(quarters)) crop else frame.turned(4 - quarters)
                Button(onClick = { onDone(part) }, enabled = picture?.getOrNull() != null, modifier = Modifier.testTag(CROP_DONE_TAG)) { Text(stringResource(Res.string.action_done)) }
            }
        }
    }
}

/** Where a picture sits when it is fitted into [space]. */
private fun fitted(picture: Bitmap, space: Size): Rect {
    val scale = minOf(space.width / picture.widthPx, space.height / picture.heightPx)
    val (width, height) = picture.widthPx * scale to picture.heightPx * scale
    return Rect(Offset((space.width - width) / 2f, (space.height - height) / 2f), Size(width, height))
}

@Composable
private fun CropArea(picture: Bitmap, frame: ImageCrop, onFrame: (ImageCrop) -> Unit) {
    val latest by rememberUpdatedState(frame)
    val report by rememberUpdatedState(onFrame)
    val density = LocalDensity.current
    val reach = with(density) { 44.dp.toPx() }
    val radius = with(density) { 11.dp.toPx() }
    val line = with(density) { 2.dp.toPx() }
    val accent = MaterialTheme.colorScheme.primary
    val image = remember(picture) { picture.toImageBitmap() }
    val spoken = stringResource(Res.string.crop_frame)
    Canvas(
        Modifier.fillMaxSize().testTag(CROP_PICTURE_TAG).semantics { contentDescription = spoken }
            // Not detectDragGestures: an edge follows the finger from the first move, without the touch slop. See ScanFlow.
            .pointerInput(picture) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val area = fitted(picture, Size(size.width.toFloat(), size.height.toFloat()))
                    if (area.width <= 0f || area.height <= 0f) return@awaitEachGesture
                    val from = latest
                    val grip = CropFrame.gripAt(
                        from, (down.position.x - area.left) / area.width, (down.position.y - area.top) / area.height,
                        reach / area.width, reach / area.height,
                    ) ?: return@awaitEachGesture
                    down.consume()
                    drag(down.id) { change ->
                        val moved = change.position - down.position
                        report(CropFrame.dragged(from, grip, moved.x / area.width, moved.y / area.height))
                        change.consume()
                    }
                }
            },
    ) {
        val area = fitted(picture, size)
        drawImage(image, dstOffset = IntOffset(area.left.toInt(), area.top.toInt()), dstSize = IntSize(area.width.toInt(), area.height.toInt()))
        val left = Rect(
            area.left + frame.left * area.width, area.top + frame.top * area.height,
            area.left + frame.right * area.width, area.top + frame.bottom * area.height,
        )
        clipRect(left.left, left.top, left.right, left.bottom, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.55f), area.topLeft, area.size) }
        drawRect(accent, left.topLeft, left.size, style = Stroke(line))
        for (corner in listOf(left.topLeft, left.topRight, left.bottomRight, left.bottomLeft)) {
            drawCircle(Color.White, radius + line / 2f, corner)
            drawCircle(accent, radius, corner, style = Stroke(line * 1.5f))
        }
    }
}

/** What is on a picture, in words: found by the search and read aloud. Leaving the field empty takes them away. */
@Composable
fun DescribePictureDialog(initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var words by remember { mutableStateOf(initial) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.describe_title)) },
        text = {
            OutlinedTextField(
                value = words,
                onValueChange = { words = it },
                label = { Text(stringResource(Res.string.describe_label)) },
                supportingText = { Text(stringResource(Res.string.describe_what_for)) },
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth().testTag(DESCRIBE_FIELD_TAG),
            )
        },
        confirmButton = { TextButton(onClick = { onDone(words.trim()) }, modifier = Modifier.testTag(DESCRIBE_DONE_TAG)) { Text(stringResource(Res.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
