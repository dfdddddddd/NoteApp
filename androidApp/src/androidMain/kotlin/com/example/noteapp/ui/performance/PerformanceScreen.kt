package com.example.noteapp.ui.performance

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.AppInfo
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.InkSession
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.StrokeClipboard
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.note.canvas.CanvasSurface
import com.example.noteapp.ui.note.canvas.CanvasViewportState
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.ink.InkPictures
import com.example.noteapp.ui.system.HighRefreshRateEffect
import com.example.noteapp.ui.theme.appColors
import java.io.File
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

const val PERFORMANCE_START_TAG: String = "performance-start"
const val PERFORMANCE_REPORT_TAG: String = "performance-report"

private val PerformanceStep.label: StringResource
    get() = when (this) {
        PerformanceStep.MOVE_ALL -> Res.string.performance_step_move
        PerformanceStep.ZOOM -> Res.string.performance_step_zoom
        PerformanceStep.READ -> Res.string.performance_step_read
        PerformanceStep.WRITE -> Res.string.performance_step_write
    }

/** The test note, opened as an editor would open it, less everything that is not ink. */
private class Bench(val note: NoteStore.OpenNote, clock: Clock, val isOrdinary: Boolean) {
    val page = note.state.pages().first()
    val cache = PageInkCache(note)
    val committer = InkCommitter(note, cache)
    val pictures = InkPictures()
    val controller = InkController(InkSession(committer, cache, clock), cache, committer, pictures)
    val selection = SelectionSession(cache, committer, StrokeClipboard())
    val viewportState = CanvasViewportState()

    /** As in the editor: the layout reaches as far as the ink, and the canvas is told to look again. */
    var layout by mutableStateOf(layoutNow())
        private set
    var revision by mutableIntStateOf(0)
        private set

    init {
        controller.tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)
        controller.onCommitted = {
            layout = layoutNow()
            revision += 1
        }
    }

    val ink = checkNotNull(cache.contentBounds(page))

    private fun layoutNow(): CanvasLayout = CanvasLayout.of(
        CanvasMode.INFINITE_CANVAS, listOf(PageDescriptor(page, PageSize.DEFAULT, if (isOrdinary) BackgroundSpec.DOTTED_5MM else BackgroundSpec.BLANK)),
        contentBounds = cache.contentBounds(page),
    )
}

/**
 * Times the canvas with far more ink than anyone's note has, on the device it is run on: what it is
 * like there cannot be found out anywhere else. Opened by tapping the version in the settings seven
 * times, for it is of no use to anyone taking notes.
 */
@Composable
fun PerformanceScreen(
    clock: Clock,
    onBack: () -> Unit,
    onShare: (String) -> Unit,
    strokes: Int = HugeNote.STROKES,
    ordinary: Int = HugeNote.ORDINARY,
    /** How much of its time each step is given; less only in tests. */
    pace: Float = 1f,
    /** Where the notes are, which can be slower to write to than where the test note is. */
    library: File? = null,
    /** Where the notes are made and the saving is timed. */
    files: CoroutineDispatcher = Dispatchers.IO,
) {
    HighRefreshRateEffect()
    val view = LocalView.current
    val context = LocalContext.current
    val window = LocalActivity.current?.window
    val directory = remember { File(context.cacheDir, "performance") }
    fun refreshRate() = view.display?.refreshRate?.takeIf { it > 1f } ?: 60f

    var runs by remember { mutableIntStateOf(0) }
    var doing by remember { mutableStateOf<String?>(null) }
    var bench by remember { mutableStateOf<Bench?>(null) }
    var report by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(runs) {
        if (runs == 0) return@LaunchedEffect
        report = null
        try {
            val results = mutableListOf<PerformanceResult>()
            var size = IntSize.Zero
            val written = mutableListOf<Int>()
            for (isOrdinary in listOf(true, false)) {
                val made = withContext(files) {
                    val note = HugeNote.make(directory, clock, if (isOrdinary) ordinary else strokes) { done ->
                        ensureActive()
                        doing = appText(Res.string.performance_making, (done * 100).toInt())
                    }
                    Bench(note, clock, isOrdinary)
                }
                bench = made
                written += made.cache.strokesInDrawOrder(made.page).size
                while (!made.viewportState.isReady) withFrameNanos { }
                for (fromPictures in if (isOrdinary) listOf(true) else listOf(false, true)) for (step in PerformanceStep.entries) {
                    doing = appText(Res.string.performance_running, appText(step.label), results.size + 1, PerformanceStep.entries.size * 3)
                    results += made.time(step, fromPictures, view, window, refreshRate(), pace)
                }
                size = made.viewportState.sizePx
                bench = null
            }
            val saving = withContext(files) { listOf(directory, library).map { place -> place?.let(::timeSaving) } }
            report = reportOf(results, saving[0], saving[1], refreshRate(), size.width, size.height, written[0], written[1])
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report = appText(Res.string.performance_failed, e.message ?: e.javaClass.simpleName)
        } finally {
            doing = null
            bench = null
            withContext(NonCancellable + files) { directory.deleteRecursively() }
        }
    }

    val shown = bench
    if (shown != null) {
        // Another canvas for the other note.
        Box(Modifier.fillMaxSize()) { key(shown) {
            CanvasSurface(
                layout = shown.layout, controller = shown.controller, selection = shown.selection, viewportState = shown.viewportState,
                ruler = RulerState(), onRulerChange = {}, settings = AppSettings(), onMultiFingerTap = {}, onStylusCommand = {}, onGestureActive = {},
                documentRevision = shown.revision, modifier = Modifier.fillMaxSize(),
            ) }
            Surface(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
                shape = RoundedCornerShape(18.dp), color = appColors.card, shadowElevation = 4.dp,
            ) { Text(doing.orEmpty(), Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) }
        }
        return
    }

    Surface(color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), onBack)
                Text(stringResource(Res.string.performance), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            Surface(Modifier.fillMaxWidth().weight(1f, fill = false), shape = RoundedCornerShape(18.dp), color = appColors.card) {
                Text(
                    report ?: doing ?: stringResource(Res.string.performance_about, ordinary, strokes),
                    Modifier.verticalScroll(rememberScrollState()).padding(16.dp).testTag(PERFORMANCE_REPORT_TAG), style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (doing == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    stringResource(if (report == null) Res.string.performance_start else Res.string.performance_again), { runs += 1 },
                    Modifier.testTag(PERFORMANCE_START_TAG), active = report == null,
                )
                report?.let { text -> PillButton(stringResource(Res.string.action_share), { onShare(text) }, icon = Res.drawable.ic_share, active = true) }
            }
        }
    }
}

/** Runs one step and times its frames, after a moment for what came before it to come to rest. */
private suspend fun Bench.time(
    step: PerformanceStep, fromPictures: Boolean, view: View, window: Window?, refreshRate: Float, pace: Float,
): PerformanceResult {
    pictures.isEnabled = fromPictures
    fun look(done: Float) = viewportState.set(step.viewportAt(done, ink, viewportState.widthPx, viewportState.heightPx))
    val start = withFrameNanos { it }
    // Long enough for the pictures of this zoom to be there, as they are when someone has stopped.
    while (withFrameNanos { it } - start < WARM_UP_NANOS * pace) look(0f)

    val before = revision
    val frames = mutableListOf<Frame>()
    val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 0L) metrics.toFrame().let { synchronized(frames) { frames += it } }
    }
    val thread = HandlerThread("frames").apply { start() }
    val pen = if (step == PerformanceStep.WRITE) PerformancePen(view, viewportState.widthPx, viewportState.heightPx, pace) else null
    window?.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
    try {
        val began = withFrameNanos { it }
        val lasts = step.seconds * 1e9f * pace
        while (true) {
            val passed = withFrameNanos { it } - began
            if (passed >= lasts) break
            if (pen == null) look(passed / lasts) else pen.at(passed / 1e9f)
        }
    } finally {
        pen?.lift()
        window?.removeOnFrameMetricsAvailableListener(listener)
        thread.quitSafely()
    }
    check(pen == null || revision - before == pen.lifting.size) { "${pen?.lifting?.size} lines, ${revision - before} strokes" }
    val times = synchronized(frames) { FrameTimes.of(frames.toList(), (1e9f / refreshRate).toLong()) }
    return PerformanceResult(step, fromPictures, times, isOrdinary, pen?.let { Durations.of(it.lifting) })
}

private fun FrameMetrics.toFrame(): Frame {
    val isTold = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    fun sum(vararg of: Int) = of.sumOf { getMetric(it).coerceAtLeast(0) }
    return Frame(
        total = getMetric(FrameMetrics.TOTAL_DURATION),
        allowed = if (isTold) getMetric(FrameMetrics.DEADLINE).coerceAtLeast(0) else 0,
        at = getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
        app = sum(FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION),
        drawing = sum(FrameMetrics.SYNC_DURATION, FrameMetrics.COMMAND_ISSUE_DURATION, FrameMetrics.SWAP_BUFFERS_DURATION),
        chip = if (isTold) getMetric(FrameMetrics.GPU_DURATION).coerceAtLeast(0) else 0,
    )
}

/** How long a new file the size of a stroke takes in [place]. Every lift of the pen waits for one, in the app's own storage if the notes are in Documents. */
private fun timeSaving(place: File): Durations? = runCatching {
    val folder = File(place, ".speed-test")
    val stroke = ByteArray(300) { it.toByte() }
    try {
        folder.mkdirs()
        Durations.of(List(30) { i ->
            val before = System.nanoTime()
            File(folder, "$i").writeBytes(stroke)
            System.nanoTime() - before
        })
    } finally {
        folder.deleteRecursively()
    }
}.getOrNull()

private fun reportOf(
    results: List<PerformanceResult>, saving: Durations?, savingNotes: Durations?, refreshRate: Float, widthPx: Int, heightPx: Int, ordinary: Int, strokes: Int,
): String = buildString {
    fun ms(value: Float) = String.format(Locale.ROOT, "%.1f", value)
    val device = Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + Build.MODEL
    appendLine(appText(Res.string.performance_device, device, Build.VERSION.RELEASE, widthPx, heightPx, refreshRate.roundToInt(), AppInfo.VERSION))
    appendLine(appText(Res.string.performance_explained, ms(1000f / refreshRate)))
    for (isOrdinary in listOf(true, false)) for (step in PerformanceStep.entries) {
        appendLine()
        if (step == PerformanceStep.entries.first()) {
            appendLine(if (isOrdinary) appText(Res.string.performance_ordinary, ordinary) else appText(Res.string.performance_huge, strokes))
            appendLine()
        }
        appendLine(appText(step.label))
        for (result in results.filter { it.step == step && it.isOrdinary == isOrdinary }) {
            val way = appText(if (result.fromPictures) Res.string.performance_pictures else Res.string.performance_every_stroke)
            val times = result.frames
            if (times == null) appendLine(appText(Res.string.performance_no_frames, way))
            else appendLine(appText(Res.string.performance_frames, way, times.rate.roundToInt(), ms(times.typical), ms(times.slow), ms(times.longest), (times.lateShare * 100).roundToInt()))
            if (times != null) appendLine(appText(Res.string.performance_parts, ms(times.app), ms(times.drawing), ms(times.chip)))
            result.lifting?.let { appendLine(appText(Res.string.performance_lifting, ms(it.typical), ms(it.longest))) }
        }
    }
    appendLine()
    savingNotes?.let { appendLine(appText(Res.string.performance_saving_notes, ms(it.typical), ms(it.longest))) }
    saving?.let { appendLine(appText(Res.string.performance_saving, ms(it.typical), ms(it.longest))) }
}.trim()

private const val WARM_UP_NANOS = 1_200_000_000L
