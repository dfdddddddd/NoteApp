package com.example.noteapp.ui.note.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.CanvasNavigation
import com.example.noteapp.core.canvas.Minimap
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.settings.SidebarSize
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.note.PageSurface
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * An overview of an unbounded canvas, and a way to jump around it.
 *
 * Offered only where it earns its place: the infinite canvas, which has no pages to list and where
 * it is genuinely possible to pan into empty space and lose your work. Paged notes get the
 * thumbnail sidebar instead, which can show page numbers and reorder them.
 */
@Composable
fun MinimapOverlay(
    layout: CanvasLayout,
    viewportState: CanvasViewportState,
    modifier: Modifier = Modifier,
) {
    val viewport = viewportState.viewport ?: return
    if (!Minimap.isUseful(layout, viewport, viewportState.widthPx, viewportState.heightPx)) return
    val content = layout.written ?: return
    val accent = MaterialTheme.colorScheme.primary
    val inkColour = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier.size(width = MINIMAP_WIDTH.dp, height = MINIMAP_HEIGHT.dp),
        shape = RoundedCornerShape(8.dp),
        color = appColors.card.copy(alpha = 0.94f),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
        shadowElevation = 3.dp,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(MINIMAP_HEIGHT.dp)
                // A picture to point at. "Fit" and "jump to content" go to the same places by name.
                .clearAndSetSemantics {}
                .pointerInput(layout, viewport) {
                    detectTapGestures { tap ->
                        val projection = Minimap.project(
                            Minimap.coverage(
                                layout,
                                viewport,
                                viewportState.widthPx,
                                viewportState.heightPx,
                            ),
                            size.width.toFloat(),
                            size.height.toFloat(),
                        )
                        viewportState.apply(layout) {
                            Minimap.viewportForTap(
                                tap.x,
                                tap.y,
                                projection,
                                it,
                                viewportState.widthPx,
                                viewportState.heightPx,
                            )
                        }
                    }
                },
        ) {
            val projection = Minimap.project(
                Minimap.coverage(layout, viewport, viewportState.widthPx, viewportState.heightPx),
                size.width,
                size.height,
            )

            // The ink, as a single block: at this scale individual strokes would be invisible, and
            // the question the minimap answers is "where is my work", not "what does it say".
            val inkRect = projection.toMinimapRect(content)
            drawRect(
                color = inkColour.copy(alpha = 0.3f),
                topLeft = Offset(inkRect.left, inkRect.top),
                size = Size(inkRect.width.coerceAtLeast(2f), inkRect.height.coerceAtLeast(2f)),
            )

            val box = projection.viewportBox(
                viewport,
                viewportState.widthPx,
                viewportState.heightPx,
            )
            drawRect(
                color = accent,
                topLeft = Offset(box.left, box.top),
                size = Size(box.width.coerceAtLeast(2f), box.height.coerceAtLeast(2f)),
                style = Stroke(width = 2f),
            )
        }
    }
}

/**
 * Zoom controls and the current percentage.
 *
 * Present because the gestures are not enough on their own: a mouse or trackpad has no pinch, a
 * zoom read-out is the only way to know you are at 100%, and "fit" is a destination rather than a
 * direction.
 */
@Composable
fun ZoomControls(
    layout: CanvasLayout,
    viewportState: CanvasViewportState,
    modifier: Modifier = Modifier,
) {
    val viewport = viewportState.viewport ?: return

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = appColors.card.copy(alpha = 0.94f),
        shadowElevation = 3.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = {
                    viewportState.apply(layout) {
                        CanvasNavigation.zoomStep(
                            it,
                            layout,
                            viewportState.widthPx,
                            viewportState.heightPx,
                            1f / CanvasNavigation.ZOOM_STEP,
                        )
                    }
                },
                enabled = !viewport.zoomLocked && viewport.scale > viewport.limits.min,
            ) {
                // A minus against the plus beside it. A downward chevron reads as "collapse".
            Icon(
                painter = painterResource(Res.drawable.ic_action_zoom_out),
                contentDescription = stringResource(Res.string.zoom_out),
            )
            }
            TextButton(
                onClick = {
                    viewportState.apply(layout) {
                        CanvasNavigation.resetZoom(
                            it,
                            layout,
                            viewportState.widthPx,
                            viewportState.heightPx,
                        )
                    }
                },
                enabled = !viewport.zoomLocked,
            ) {
                Text("${viewport.percent}%", style = MaterialTheme.typography.labelMedium)
            }
            IconAction(
                if (viewport.zoomLocked) Res.drawable.ic_lock else Res.drawable.ic_lock_open,
                stringResource(Res.string.zoom_lock),
                { viewportState.lockZoom(!viewport.zoomLocked) }, active = viewport.zoomLocked,
            )
            IconButton(
                onClick = {
                    viewportState.apply(layout) {
                        CanvasNavigation.zoomStep(
                            it,
                            layout,
                            viewportState.widthPx,
                            viewportState.heightPx,
                        )
                    }
                },
                enabled = !viewport.zoomLocked && viewport.scale < viewport.limits.max,
            ) {
                AppIcon(Res.drawable.ic_add, stringResource(Res.string.zoom_in), tint = androidx.compose.material3.LocalContentColor.current)
            }
            TextButton(
                onClick = {
                    viewportState.apply(layout) {
                        CanvasNavigation.fitWidth(
                            layout,
                            viewportState.widthPx,
                            viewportState.heightPx,
                        )
                    }
                },
                enabled = !viewport.zoomLocked,
            ) {
                Text(stringResource(Res.string.zoom_fit), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * "Jump to content", offered only when the view is genuinely empty.
 *
 * On an unbounded canvas it is easy to pan into nothing and have no idea which way to go back, and
 * the answer has to be one tap. Hidden the rest of the time rather than greyed out: a button that
 * is almost always dead is worse than no button.
 */
@Composable
fun JumpToContentButton(
    layout: CanvasLayout,
    viewportState: CanvasViewportState,
    modifier: Modifier = Modifier,
) {
    val viewport = viewportState.viewport ?: return
    CanvasNavigation.jumpToContent(
        viewport,
        layout,
        viewportState.widthPx,
        viewportState.heightPx,
    ) ?: return

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 3.dp,
    ) {
        TextButton(
            onClick = {
                viewportState.apply(layout) {
                    CanvasNavigation.jumpToContent(
                        it,
                        layout,
                        viewportState.widthPx,
                        viewportState.heightPx,
                    )
                }
            },
        ) {
            // A map, not a map *pin*: this shows the overview of the canvas rather than
            // marking a place on it.
            Icon(
                painter = painterResource(Res.drawable.ic_overview_map),
                contentDescription = null,
            )
            Text("  " + stringResource(Res.string.jump_to_content), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** One page in the sidebar, drawn small. */
data class PageThumbnail(
    val id: com.example.noteapp.core.common.ObjectId,
    val index: Int,
    val size: PageSize,
    val background: BackgroundSpec,
)

/**
 * The page thumbnail sidebar from section 3.
 *
 * Each page is drawn with what is on it - ink, text, pictures, PDF - by [PageThumbnailRenderer],
 * which redraws a thumbnail only when its page changes and draws ink through the far-zoom level of
 * detail, so a 200-page note costs what its visible thumbnails cost. Without a renderer it falls
 * back to paper and ruling.
 */
@Composable
fun PageThumbnailSidebar(
    pages: List<PageThumbnail>,
    currentIndex: Int,
    invertPaperInDarkTheme: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Draws a page with its content; null shows paper and ruling only. */
    thumbnailOf: ((PageThumbnail, Int) -> Thumbnail?)? = null,
    /** Whether a page can be drawn without waiting for its files, and what gets it to where it can. Empty paper is shown until then. */
    isRead: (ObjectId) -> Boolean = { true },
    read: suspend (ObjectId) -> Unit = {},
    /** Moves with every edit, so thumbnails are asked again; collected here, not by the editor. */
    revision: kotlinx.coroutines.flow.StateFlow<Int>? = null,
    size: SidebarSize = SidebarSize.MEDIUM,
    twoColumns: Boolean = false,
    numbers: Boolean = true,
) {
    val edits by (revision ?: kotlinx.coroutines.flow.MutableStateFlow(0)).collectAsState()
    val thumbnailPx = with(androidx.compose.ui.platform.LocalDensity.current) { size.pictureWidth.roundToPx() }
    val columns = if (twoColumns) 2 else 1
    // Opened, or moved to another page from elsewhere, it shows the page being looked at.
    val list = rememberLazyGridState(initialFirstVisibleItemIndex = (currentIndex - 1).coerceAtLeast(0))
    androidx.compose.runtime.LaunchedEffect(currentIndex) {
        val visible = list.layoutInfo.visibleItemsInfo
        if (visible.isNotEmpty() && visible.none { it.index == currentIndex }) list.animateScrollToItem((currentIndex - 1).coerceAtLeast(0))
    }
    Surface(
        modifier = modifier.width((size.pictureWidth + 14.dp) * columns + 16.dp).fillMaxHeight(),
        color = appColors.ground,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = list,
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(pages, key = { it.id.value }) { page ->
                val selected = page.index == currentIndex
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .border(
                                width = 2.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .padding(5.dp)
                            .width(size.pictureWidth)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, appColors.line, RoundedCornerShape(6.dp))
                            .selectable(selected = selected, role = Role.Button) { onSelect(page.index) }
                            .semantics { contentDescription = appText(Res.string.page_n, page.index + 1) },
                    ) {
                        // Asked again on every edit; the renderer redraws only a page that changed.
                        // A thumbnail drawn while a picture or PDF page was still loading is asked
                        // for again shortly, a few times, until everything on it has arrived.
                        var retries by remember(page.id) { androidx.compose.runtime.mutableIntStateOf(0) }
                        var isHere by remember(page.id) { androidx.compose.runtime.mutableStateOf(isRead(page.id)) }
                        if (!isHere) androidx.compose.runtime.LaunchedEffect(page.id) { read(page.id); isHere = true }
                        val drawn = remember(page, edits, retries, thumbnailPx, isHere) { if (isHere) thumbnailOf?.invoke(page, thumbnailPx) else null }
                        androidx.compose.runtime.LaunchedEffect(drawn) {
                            if (drawn != null && !drawn.complete && retries < THUMBNAIL_RETRIES) {
                                kotlinx.coroutines.delay(THUMBNAIL_RETRY_MILLIS)
                                retries += 1
                            }
                        }
                        if (drawn != null) {
                            androidx.compose.foundation.Image(
                                bitmap = drawn.bitmap,
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(drawn.bitmap.width.toFloat() / drawn.bitmap.height)
                                    .testTag(thumbnailTag(page.index)),
                            )
                        } else {
                            PageSurface(
                                pageSize = page.size,
                                background = page.background,
                                invertPaperInDarkTheme = invertPaperInDarkTheme,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (numbers) Text(
                        text = "${page.index + 1}",
                        // The page above says it.
                        modifier = Modifier.clearAndSetSemantics {},
                        fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

private const val MINIMAP_WIDTH = 132
private const val MINIMAP_HEIGHT = 104

private val SidebarSize.pictureWidth
    get() = when (this) {
        SidebarSize.SMALL -> 60.dp
        SidebarSize.MEDIUM -> 86.dp
        SidebarSize.LARGE -> 128.dp
    }

private const val THUMBNAIL_RETRIES = 12
private const val THUMBNAIL_RETRY_MILLIS = 250L

/** The tag of the sidebar's thumbnail of the page at [index]. */
fun thumbnailTag(index: Int): String = "page-thumbnail-$index"
