package com.example.noteapp.watch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a page is, for tests. */
const val PAGE_TAG: String = "page"

/** The pages of a note, one at a time. */
@Composable
internal fun NotePages(shelf: WatchShelf, note: WatchNote, version: Int, sharp: (File, PageView.Region) -> Bitmap?, onZoomed: (Boolean) -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    val index = at.coerceIn(0, maxOf(0, note.pages.size - 1))
    val page = note.pages.getOrNull(index)
    if (page == null) {
        Hint(stringResource(R.string.no_pages))
        return
    }
    val haptics = LocalHapticFeedback.current
    val count by rememberUpdatedState(note.pages.size)
    fun go(by: Int) {
        val to = (at.coerceAtMost(count - 1) + by).coerceIn(0, count - 1)
        if (to == at) return
        at = to
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    val description = stringResource(R.string.page_of, index + 1, note.pages.size)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val picture = remember(shelf, note.id, page.id, version) { shelf.picture(note.id, page.id) }
        Page(page, picture, description, sharp, onZoomed, onTurn = ::go)
        if (note.pages.size > 1) PageNumber(index + 1, note.pages.size)
    }
}

@Composable
private fun Page(
    page: WatchPage, picture: File?, description: String, sharp: (File, PageView.Region) -> Bitmap?,
    onZoomed: (Boolean) -> Unit, onTurn: (Int) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val screenPx = minOf(constraints.maxWidth, constraints.maxHeight).toFloat()
    val isRound = LocalConfiguration.current.isScreenRound
    // Not begun anew when only the picture has changed: whoever is reading keeps their place.
    val held = remember(page.id, page.widthPx, page.heightPx, page.pxPerPoint, screenPx) { mutableStateOf(PageView.whole(screenPx, isRound, page)) }
    var view by held
    val isWhole = view.isWhole
    val onTurnNow by rememberUpdatedState(onTurn)
    LaunchedEffect(isWhole) { onZoomed(!isWhole) }
    BackHandler(enabled = !isWhole) { view = view.whole() }

    val bezel = rememberBezelSteps(screenPx)
    val scope = rememberCoroutineScope()
    val gestures = Modifier
        .onRotaryScrollEvent { event ->
            val px = event.verticalScrollPixels
            if (view.isWhole) {
                val step = bezel.turned(px, event.uptimeMillis)
                if (step != 0) onTurnNow(step)
            } else {
                // A click of a bezel is a long way; seen going there, the eye does not lose the line.
                scope.launch {
                    var done = 0f
                    animate(0f, px, animationSpec = tween(CLICK_MILLIS)) { now, _ -> view = view.moved(0f, done - now); done = now }
                }
            }
            true
        }
        .requestFocusOnHierarchyActive()
        .focusable()
        .pointerInput(isWhole, held) {
            if (isWhole) detectTapGestures { view = view.zoomedTo(it.x, it.y) }
            else detectTapGestures(onDoubleTap = { view = view.whole() })
        }
        .pointerInput(isWhole, held) {
            if (isWhole) {
                var way = 0f
                detectVerticalDragGestures(onDragStart = { way = 0f }, onDragEnd = { if (abs(way) > screenPx / 8) onTurnNow(if (way < 0) 1 else -1) }) { change, dy ->
                    change.consume(); way += dy
                }
            } else {
                detectDragGestures { change, by -> change.consume(); view = view.moved(by.x, by.y) }
            }
        }

    if (picture == null) {
        Box(Modifier.fillMaxSize().then(gestures).testTag(PAGE_TAG).semantics { contentDescription = description }) { Hint(stringResource(R.string.on_its_way)) }
        return@BoxWithConstraints
    }
    val all by produceState<Pair<String, ImageBitmap>?>(null, page.id, picture) {
        value = withContext(Dispatchers.IO) { small(picture, view.whole().scale) }?.let { page.id to it }
    }
    val region = if (isWhole) null else view.region()
    val part by produceState<Part?>(null, page.id, picture, region) {
        // The part before is shown until the new one is there. Of another page, it is not.
        if (region == null || value?.picture != picture) value = null
        if (region != null) withContext(Dispatchers.IO) { sharp(picture, region) }?.let { value = Part(picture, region, it.asImageBitmap()) }
    }
    Canvas(Modifier.fillMaxSize().then(gestures).testTag(PAGE_TAG).semantics { contentDescription = description }) {
        all?.takeIf { it.first == page.id }?.let { (_, bitmap) -> draw(bitmap, view, PageView.Region(0, 0, page.widthPx, page.heightPx)) }
        part?.takeIf { it.picture == picture }?.let { draw(it.bitmap, view, it.region) }
    }
}

private class Part(val picture: File, val region: PageView.Region, val bitmap: ImageBitmap)

private fun DrawScope.draw(bitmap: ImageBitmap, view: PageView, region: PageView.Region) {
    val from = Offset(view.toScreenX(region.left.toFloat()), view.toScreenY(region.top.toFloat()))
    val to = Offset(view.toScreenX(region.right.toFloat()), view.toScreenY(region.bottom.toFloat()))
    drawImage(
        bitmap,
        dstOffset = IntOffset(from.x.roundToInt(), from.y.roundToInt()),
        dstSize = IntSize((to.x - from.x).roundToInt().coerceAtLeast(1), (to.y - from.y).roundToInt().coerceAtLeast(1)),
        filterQuality = FilterQuality.Medium,
    )
}

/** All of the picture, in no more detail than [scale] needs. Null when it cannot be read, or was taken off just now. */
private fun small(picture: File, scale: Float): ImageBitmap? {
    var sample = 1
    while (sample * 2 * scale <= 1f) sample *= 2
    return BitmapFactory.decodeFile(picture.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}

/** A part of the picture in full detail: all of a long note would not fit into a watch's memory. */
internal fun sharpPart(picture: File, region: PageView.Region): Bitmap? = try {
    @Suppress("DEPRECATION") // The one that takes its place is of Android 12, which Wear OS 3 does not have.
    val decoder = BitmapRegionDecoder.newInstance(picture.path, false)
    try {
        val within = Rect(region.left, region.top, region.right, region.bottom)
        if (within.intersect(0, 0, decoder.width, decoder.height)) decoder.decodeRegion(within, BitmapFactory.Options()) else null
    } finally {
        decoder.recycle()
    }
} catch (_: IOException) {
    null
}

/** Which page it is, for a moment after it has come. */
@Composable
private fun BoxScope.PageNumber(page: Int, of: Int) {
    var isShown by remember { mutableStateOf(true) }
    LaunchedEffect(page, of) { isShown = true; delay(NUMBER_MILLIS); isShown = false }
    AnimatedVisibility(isShown, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), enter = fadeIn(), exit = fadeOut()) {
        Text(
            "$page / $of",
            Modifier.background(Color.Black.copy(alpha = 0.75f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun Hint(text: String) = Box(Modifier.fillMaxSize().padding(horizontal = 32.dp), Alignment.Center) {
    Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
}

private const val CLICK_MILLIS = 120
private const val NUMBER_MILLIS = 1_500L
