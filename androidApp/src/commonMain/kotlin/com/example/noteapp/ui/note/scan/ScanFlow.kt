package com.example.noteapp.ui.note.scan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.scan.ArgbImage
import com.example.noteapp.core.scan.Quad
import com.example.noteapp.core.scan.QuadEditing
import com.example.noteapp.core.scan.ScanFilter
import com.example.noteapp.core.scan.ScanPipeline
import com.example.noteapp.core.scan.ScanPoint
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.toImageBitmap
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

const val SCAN_CROP_TAG: String = "scan-crop"
const val SCAN_NEXT_TAG: String = "scan-next"
const val SCAN_BACK_TAG: String = "scan-back"
const val SCAN_CANCEL_TAG: String = "scan-cancel"
const val SCAN_INSERT_TAG: String = "scan-insert"
const val SCAN_AND_NEXT_TAG: String = "scan-and-next"
const val SCAN_FULL_PHOTO_TAG: String = "scan-full-photo"
const val SCAN_RESULT_TAG: String = "scan-result"
const val SCAN_ERROR_TAG: String = "scan-error"
fun scanFilterTag(filter: ScanFilter): String = "scan-filter-${filter.name}"

private class Loaded(val image: ArgbImage, val bitmap: Bitmap, val corners: Quad)

/**
 * Photograph in, finished page out: crop, then choose how it looks, then insert.
 *
 * Two steps because each wants the whole screen and a different control. Cropping is dragging four
 * corners over the photo; the result step is looking at a flattened page and choosing a filter,
 * which is only worth showing once the crop is right. [onInsert] is handed the encoded file and its
 * extension and is expected to put it on the page. [onInsertAndNext] is the same, and asks for another
 * photograph after it.
 */
@Composable
fun ScanFlow(
    photo: ByteArray,
    onInsert: (bytes: ByteArray, extension: String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onInsertAndNext: ((bytes: ByteArray, extension: String) -> Unit)? = null,
) {
    val loaded by produceState<Result<Loaded>?>(null, photo) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val image = ScanPhotos.decode(photo) ?: error("not a picture")
                Loaded(image, ScanPhotos.toBitmap(image), ScanPipeline.initialCorners(image))
            }
        }
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        val result = loaded
        when {
            result == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            result.isFailure -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(Res.string.scan_unreadable), modifier = Modifier.testTag(SCAN_ERROR_TAG))
                OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(SCAN_CANCEL_TAG)) { Text(stringResource(Res.string.action_close)) }
            }
            else -> ScanSteps(result.getOrThrow(), onInsert, onInsertAndNext, onCancel)
        }
    }
}

@Composable
private fun ScanSteps(
    loaded: Loaded,
    onInsert: (ByteArray, String) -> Unit,
    onInsertAndNext: ((ByteArray, String) -> Unit)?,
    onCancel: () -> Unit,
) {
    var corners by remember(loaded) { mutableStateOf(loaded.corners) }
    var cropping by remember(loaded) { mutableStateOf(true) }
    var filter by remember(loaded) { mutableStateOf(ScanFilter.DOCUMENT) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (cropping) {
                CropStep(loaded, corners) { corners = it }
            } else {
                ResultStep(loaded, corners, filter)
            }
        }
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!cropping) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in ScanFilter.entries) {
                        FilterChip(
                            selected = filter == option,
                            onClick = { filter = option },
                            label = { Text(label(option)) },
                            modifier = Modifier.testTag(scanFilterTag(option)),
                        )
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = if (cropping) onCancel else ({ cropping = true }),
                    modifier = Modifier.testTag(if (cropping) SCAN_CANCEL_TAG else SCAN_BACK_TAG),
                ) { Text(if (cropping) stringResource(Res.string.action_cancel) else stringResource(Res.string.action_back)) }
                if (cropping) {
                    OutlinedButton(
                        onClick = {
                            corners = Quad.ofFrame(loaded.image.width, loaded.image.height)
                        },
                        modifier = Modifier.testTag(SCAN_FULL_PHOTO_TAG),
                    ) { Text(stringResource(Res.string.scan_whole_photo)) }
                }
                Box(Modifier.weight(1f))
                if (cropping) {
                    Button(
                        onClick = { cropping = false },
                        enabled = QuadEditing.isUsable(corners, loaded.image.width.toFloat(), loaded.image.height.toFloat()),
                        modifier = Modifier.testTag(SCAN_NEXT_TAG),
                    ) { Text(stringResource(Res.string.action_next)) }
                } else {
                    InsertButtons(loaded, corners, filter, onInsert, onInsertAndNext)
                }
            }
        }
    }
}

private fun label(filter: ScanFilter): String = when (filter) {
    ScanFilter.ORIGINAL -> appText(Res.string.scan_original)
    ScanFilter.DOCUMENT -> appText(Res.string.scan_document)
    ScanFilter.BLACK_AND_WHITE -> appText(Res.string.scan_black_white)
}

@Composable
private fun InsertButtons(
    loaded: Loaded,
    corners: Quad,
    filter: ScanFilter,
    onInsert: (ByteArray, String) -> Unit,
    onInsertAndNext: ((ByteArray, String) -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    fun finish(then: (ByteArray, String) -> Unit) {
        working = true
        scope.launch {
            val encoded = withContext(Dispatchers.Default) {
                ScanPipeline.process(loaded.image, corners, filter)?.let { ScanPhotos.encode(it, filter) }
            }
            working = false
            if (encoded != null) then(encoded.first, encoded.second)
        }
    }
    if (onInsertAndNext != null) {
        OutlinedButton(enabled = !working, onClick = { finish(onInsertAndNext) }, modifier = Modifier.testTag(SCAN_AND_NEXT_TAG)) { Text(stringResource(Res.string.scan_next)) }
    }
    Button(enabled = !working, onClick = { finish(onInsert) }, modifier = Modifier.testTag(SCAN_INSERT_TAG)) { Text(stringResource(Res.string.action_insert)) }
}

/** Where a photo of [image] sits when fitted inside [box]: its scale and top-left offset. */
private class Fit(val scale: Float, val left: Float, val top: Float) {
    fun toScreen(p: ScanPoint) = Offset(left + p.x * scale, top + p.y * scale)
    fun toImage(o: Offset) = ScanPoint((o.x - left) / scale, (o.y - top) / scale)

    companion object {
        fun of(image: ArgbImage, box: IntSize): Fit {
            val scale = minOf(box.width.toFloat() / image.width, box.height.toFloat() / image.height)
                .takeIf { it.isFinite() && it > 0f } ?: 1f
            return Fit(
                scale,
                (box.width - image.width * scale) / 2f,
                (box.height - image.height * scale) / 2f,
            )
        }
    }
}

@Composable
private fun CropStep(loaded: Loaded, corners: Quad, onCorners: (Quad) -> Unit) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val latestCorners by rememberUpdatedState(corners)
    val latestBox by rememberUpdatedState(box)
    val reach = with(LocalDensity.current) { 44.dp.toPx() }
    val handleRadius = with(LocalDensity.current) { 11.dp.toPx() }
    val accent = MaterialTheme.colorScheme.primary
    val bitmap = remember(loaded) { loaded.bitmap.toImageBitmap() }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .testTag(SCAN_CROP_TAG)
            .onSizeChanged { box = it }
            // A raw gesture rather than detectDragGestures, for two reasons. A handle should answer
            // the moment the finger moves, and a drag gesture waits out the touch slop first - the
            // corner would trail the finger by the width of it. And the corner is *placed* at the
            // finger's position (plus where it was grabbed) instead of being nudged by deltas, so
            // several move events in one frame cannot be lost to a stale base.
            .pointerInput(loaded) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val fit = Fit.of(loaded.image, latestBox)
                    var dragged = latestCorners
                    val index = QuadEditing.cornerNear(
                        dragged, fit.toImage(down.position), reach / fit.scale,
                    ) ?: return@awaitEachGesture
                    val grabbed = dragged.corners[index]
                    val finger = fit.toImage(down.position)
                    val dx = grabbed.x - finger.x
                    val dy = grabbed.y - finger.y
                    down.consume()
                    drag(down.id) { change ->
                        val at = fit.toImage(change.position)
                        dragged = QuadEditing.moveCorner(
                            dragged, index, ScanPoint(at.x + dx, at.y + dy),
                            loaded.image.width.toFloat(), loaded.image.height.toFloat(),
                        )
                        onCorners(dragged)
                        change.consume()
                    }
                }
            },
    ) {
        val fit = Fit.of(loaded.image, box)
        drawImage(
            bitmap,
            dstOffset = androidx.compose.ui.unit.IntOffset(fit.left.toInt(), fit.top.toInt()),
            dstSize = IntSize((loaded.image.width * fit.scale).toInt(), (loaded.image.height * fit.scale).toInt()),
        )
        val points = corners.corners.map(fit::toScreen)
        for (i in points.indices) {
            drawLine(accent, points[i], points[(i + 1) % points.size], strokeWidth = 3f)
        }
        for (p in points) {
            drawCircle(Color.White, handleRadius + 2f, p)
            drawCircle(accent, handleRadius, p, style = Stroke(width = 4f))
        }
    }
}

@Composable
private fun ResultStep(loaded: Loaded, corners: Quad, filter: ScanFilter) {
    val result by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, loaded, corners, filter) {
        value = withContext(Dispatchers.Default) {
            ScanPipeline.process(loaded.image, corners, filter, maxEdge = PREVIEW_EDGE)
                ?.let { ScanPhotos.toBitmap(it).toImageBitmap() }
        }
    }
    Box(Modifier.fillMaxSize().padding(8.dp).testTag(SCAN_RESULT_TAG), Alignment.Center) {
        val bitmap = result
        if (bitmap == null) {
            CircularProgressIndicator()
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val scale = minOf(size.width / bitmap.width, size.height / bitmap.height)
                val w = bitmap.width * scale
                val h = bitmap.height * scale
                drawImage(
                    bitmap,
                    dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                    dstSize = IntSize(w.toInt(), h.toInt()),
                )
            }
        }
    }
}

/** The result preview is processed small: it is looked at on a screen, and the full size comes on Insert. */
private const val PREVIEW_EDGE = 1000
