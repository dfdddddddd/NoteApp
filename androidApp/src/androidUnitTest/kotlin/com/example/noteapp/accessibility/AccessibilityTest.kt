package com.example.noteapp.accessibility

import kotlinx.coroutines.runBlocking
import com.example.noteapp.core.live.NoteRule
import com.example.noteapp.core.live.NoteAccess
import com.example.noteapp.core.live.DeviceMessage
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.noteapp.assistant.AssistantAbout
import com.example.noteapp.assistant.AssistantState
import com.example.noteapp.audio.AudioUiState
import com.example.noteapp.core.assistant.AssistantAnswer
import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.AssistantKind
import com.example.noteapp.core.assistant.AssistantMaterial
import com.example.noteapp.core.assistant.AssistantPlan
import com.example.noteapp.core.assistant.AssistantTask
import com.example.noteapp.core.assistant.AssistantTrouble
import com.example.noteapp.core.assistant.WordProblem
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.*
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.SelectionCoverage
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.core.math.MathLexer
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.MathSampleStore
import com.example.noteapp.core.math.NoteMaths
import com.example.noteapp.core.math.ReadSign
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.template.BuiltInTemplates
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.tools.*
import com.example.noteapp.core.tools.ToolbarPosition
import com.example.noteapp.core.workspace.*
import com.example.noteapp.ui.assistant.AssistantSettings
import com.example.noteapp.ui.assistant.AssistantSheetContent
import com.example.noteapp.ui.assistant.LocalAssistant
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.history.HistoryScreen
import com.example.noteapp.ui.history.HistoryViewModel
import com.example.noteapp.ui.library.*
import com.example.noteapp.ui.lock.*
import com.example.noteapp.ui.math.MathSamplesScreen
import com.example.noteapp.ui.math.MathSamplesViewModel
import com.example.noteapp.ui.math.MathsAsked
import com.example.noteapp.ui.math.MathsOfSelection
import com.example.noteapp.ui.math.MathsSheetContent
import com.example.noteapp.ui.math.MathsState
import com.example.noteapp.ui.math.mathsSignTag
import com.example.noteapp.ui.note.*
import com.example.noteapp.ui.note.audio.AudioActions
import com.example.noteapp.ui.note.audio.AudioBar
import com.example.noteapp.ui.note.scan.ScanFlow
import com.example.noteapp.ui.note.text.TextObjectMenu
import com.example.noteapp.ui.note.tools.*
import com.example.noteapp.ui.note.tools.TOOLBAR_HANDLE_TAG
import com.example.noteapp.ui.performance.PerformanceScreen
import com.example.noteapp.ui.settings.*
import com.example.noteapp.ui.stats.StatsContent
import com.example.noteapp.ui.stats.StatsPeriod
import com.example.noteapp.ui.storage.StorageGateContent
import com.example.noteapp.ui.theme.NoteAppTheme
import com.example.noteapp.ui.theme.appColors
import com.example.noteapp.ui.workspace.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every screen, sheet and menu, as [ScreenCheck] sees it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class EveryScreen(private val theme: ThemeMode, fontScale: Float, private val textColor: com.example.noteapp.core.doc.ArgbColor? = null) {
    init { RuntimeEnvironment.setFontScale(fontScale) }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val folder = TemporaryFolder()
    private val library = LibraryFixture(backups = listOf(com.example.noteapp.sync.FakeCloudProvider(com.example.noteapp.sync.MapStorage(), signedInAs = null)))
    private val lock = LockViewModel(library.koin.get(), random = kotlin.random.Random(3))
    private var shown by mutableStateOf<Pair<Int, @Composable () -> Unit>?>(null)
    private var count = 0
    private val isPhone get() = compose.activity.resources.configuration.screenWidthDp < 600

    @After fun close() = library.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(20_000) { library.idle(); condition() }

    private fun show(name: String? = null, content: @Composable () -> Unit) {
        if (count == 0) compose.setContent {
            NoteAppTheme(theme, dynamicColor = false, textColor = textColor) {
                CompositionLocalProvider(LocalNoteLock provides lock, LocalAssistant provides library.assistant) {
                    Surface(Modifier.fillMaxSize(), color = appColors.ground) { shown?.let { key(it.first) { it.second() } } }
                    LockDialogs(lock)
                }
            }
        }
        count += 1
        shown = count to content
        compose.waitForIdle()
        if (name != null) check(name)
    }

    private val found = mutableListOf<String>()

    private fun check(name: String, covered: Boolean = false) {
        ScreenCheck.name = javaClass.simpleName.removePrefix("Accessibility") + "-" + name.filter(Char::isLetter)
        found += ScreenCheck.problems(compose, covered).map { "$name | $it" }
        screens += 1
    }

    private var screens = 0

    /** All of them at once: one run says everything there is to put right. */
    private fun allIsWell(atLeast: Int) {
        assertTrue(screens >= atLeast, "only $screens screens were looked at")
        assertEquals("", found.joinToString("\n"))
    }

    private fun has(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun tap(tag: String) { compose.onNodeWithTag(tag, useUnmergedTree = false).performClick(); compose.waitForIdle(); library.idle(); compose.waitForIdle() }

    /** The same once more, without the menu that was open. */
    private fun again() { count += 1; shown = count to shown!!.second; compose.waitForIdle() }

    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }

    // ----------------------------------------------------------------

    @Test
    fun library() {
        val maths = library.folder("Maths")
        library.folder("Physics", maths)
        val one = library.note(1, "Forces"); library.note(2, "Shop", maths); val gone = library.note(3, "Old")
        library.repository.setFavourite(one, true)
        library.repository.trashNote(gone)
        show { LibraryScreen(library.viewModel, onOpenSettings = {}, onOpenInSplit = {}, openNotes = {}) }
        waitFor { !library.viewModel.state.value.loading }
        check("library")
        for (tag in listOf(LIBRARY_MENU_TAG, noteMenuTag(one), LIBRARY_PLACES_TAG)) if (has(tag)) {
            tap(tag); check("library: $tag", covered = tag == LIBRARY_PLACES_TAG); again()
        }
        if (has(SEARCH_OPEN_TAG)) { tap(SEARCH_OPEN_TAG); check("library: search") }
        show("new note") { NewNoteDialog(AppSettings(), {}) { _, _, _, _, _ -> } }
        val entry = FolderEntry(maths, "Maths")
        show("folder look") { FolderLookDialog(entry, null, emptyList(), {}, {}, {}) { _, _ -> } }
        show("prompt") { TextPromptDialog("Name", "Name", "Maths", {}) {} }
        show("folder menu") { FolderMenu(true, {}, entry, FolderActions({}, {}, {}, {}, {}, {})) }
        allIsWell(atLeast = 7)
    }

    @Test
    fun editor() {
        val id = library.note(1, "Forces") { note -> repeat(2) { note.document.addPage() } }
        val editor = library.editor(id)
        show {
            Column {
                Box(Modifier.weight(1f)) { NoteEditorScreen(editor, onBack = {}, showToolbar = false, openNotes = if (isPhone) ({}) else null) }
                EditorToolbar(editor, showUndo = !isPhone)
            }
        }
        waitFor { editor.state.value.pages.size == 3 }
        check("editor")
        val page = editor.state.value.pages.first().id
        val stroke = editor.inkController!!.committer.commitStroke(page, StrokePoints(FloatArray(20) { 100f + it * 3f }, FloatArray(20) { 100f }), BrushSpec.DEFAULT_BALLPOINT)!!
        editor.selectLasso(); editor.selection!!.selectStrokes(page, listOf(stroke))
        waitFor { editor.state.value.hasSelection }
        editor.copySelection(); compose.waitForIdle(); check("editor: selection")
        editor.clearSelection(); compose.waitForIdle(); check("editor: paste")
        editor.addTextBoxAt(page, 60f, 60f)
        waitFor { editor.state.value.editingText }
        editor.typeText("The law"); compose.waitForIdle(); check("editor: typing")
        editor.finder.open(0); compose.waitForIdle(); check("editor: find")
        editor.finder.setReplacing(true); compose.waitForIdle(); check("editor: replace")
        allIsWell(atLeast = 5)
    }

    @Test
    fun theToolbarThatIsMovedAbout() {
        val editor = library.editor(library.note(1, "Forces"))
        show { NoteEditorScreen(editor, onBack = {}, movableToolbar = true, openNotes = {}) }
        waitFor { editor.state.value.pages.isNotEmpty() }
        for (place in listOf(ToolbarPosition.BOTTOM, ToolbarPosition.LEFT, ToolbarPosition.FLOATING)) {
            editor.updateSettings { it.copy(toolbar = it.toolbar.at(place)) }
            compose.waitForIdle(); check("toolbar: $place")
        }
        tap(TOOLBAR_HANDLE_TAG); check("toolbar: places")
        allIsWell(atLeast = 4)
    }

    @Test
    fun sheets() {
        val black = ArgbColor(0xFF000000.toInt()); val recent = listOf(black, ArgbColor(0xFFCC2222.toInt()))
        show("note menu") { NoteMenu(true, true, 1, 3, false, false, true, false, true, true, {}) {} }
        show("insert menu") { InsertMenu(true, true, true, true, true, {}) {} }
        val pens = com.example.noteapp.core.tools.ToolPalette()
        show("pen") { PenSettingsSheet(pens.favourites[1], pens.favourites[1].brush, recent, true, com.example.noteapp.ui.note.tools.PenSheetActions(), {}) }
        show("presets") { com.example.noteapp.ui.note.tools.AllPresetsSheet(pens.withOnBar("default2", false), { it.brush }, com.example.noteapp.ui.note.tools.PresetActions(), {}) }
        show("size") { com.example.noteapp.ui.note.tools.SizeSheet(1, 1.6f, {}, {}) }
        show("colour") { ColorPickerSheet(black, recent, {}, {}) }
        show("eraser") { EraserSettingsSheet(EraserSettings(), {}, {}, {}) }
        show("shapes") { ShapeSettingsSheet(AppSettings(), {}, {}) }
        show("tape") { TapeSettingsSheet(TapeSettings(), recent, {}, {}, {}) }
        show("freehand tape") { TapeSettingsSheet(TapeSettings(shape = com.example.noteapp.core.tools.TapeShape.FREEHAND), recent, {}, {}, {}) }
        show("lasso") { LassoSettingsSheet(SelectionCoverage.entries.first(), {}, {}) }
        show("page setup") { PageSettingsSheet(PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK, {}, {}, {}, {}, {}) }
        show("canvas") { CanvasModeSheet(CanvasMode.PAGED, ScrollAxis.entries.first(), PageNavigation.CONTINUOUS_VERTICAL, 595f, 2, {}, {}, {}, {}, {}) }
        show("export") { ExportSheet(true, 6, 2, {}, {}, {}) }
        show("templates") { TemplatePickerSheet(BuiltInTemplates.ALL, {}, {}, {}, {}, {}) }
        show("table") { TableInsertSheet({ _, _ -> }, {}) }
        show("table options") { TableOptionsSheet(TableSpec.of(2, 3), false, {}, {}, {}, {}, {}) }
        show("table menu") { Column { TextObjectMenu(true, false, false, {}, {}, {}, {}, {}) } }
        show("picture menu") { Column { TextObjectMenu(false, false, false, {}, {}, {}, {}, {}, isImage = true, canAnchorToText = true) } }
        tap(com.example.noteapp.ui.note.text.MENU_MORE_TAG); check("picture menu: arrange")
        val cat = com.example.noteapp.graphics.decodePicture(ByteArrayOutputStream().also { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray())
        show { com.example.noteapp.ui.note.image.CropPicture(com.example.noteapp.core.doc.ImageCrop(right = 0.5f), 1, { cat }, {}, {}) }
        waitFor { has(com.example.noteapp.ui.note.image.CROP_PICTURE_TAG) }
        check("crop")
        show("describe") { com.example.noteapp.ui.note.image.DescribePictureDialog("", {}, {}) }
        show("sticky menu") { Column { TextObjectMenu(false, false, false, {}, {}, {}, {}, {}, stickyColor = recent[1]) } }
        show("group") { SelectionBar(3, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, objects = 2, onGroup = {}, onUngroup = {}) }
        show("type writing") { com.example.noteapp.ui.note.text.TypeWritingDialog("Buy milk\nand bread", 2, { _, _ -> }, {}) }
        show("clear page") { ClearPageDialog(2, {}, {}, {}) }
        val track = AudioTrack(ObjectId("trackAAAAAAAAAAA"), "a".repeat(64) + ".ogg", 125_000, 0)
        show("player") { Box { AudioBar(AudioUiState(tracks = listOf(track, track.copy(id = ObjectId("trackBBBBBBBBBBB"))), selected = track.id, durationMillis = 125_000), AudioActions()) } }
        show("recording") { Box { AudioBar(AudioUiState(recording = true, elapsedMillis = 65_000), AudioActions()) } }
        show("player folded") { Box { AudioBar(AudioUiState(tracks = listOf(track), selected = track.id, durationMillis = 125_000, barCollapsed = true), AudioActions()) } }
        show("conflict") { TextConflictNotice(TextConflict(ObjectId("a"), ObjectId("b"), "Here", "There"), {}) }
        val tabs = List(3) { Tab(TabId("tab$it"), NoteId("note00000000000$it"), "Note $it") }
        val leaf = Pane.Leaf(PaneId("pane"), tabs, tabs[0].id)
        val actions = TabStripActions({}, {}, {}, { _, _ -> }, { _, _ -> }, {}, {}, { true })
        show("tabs") { TabStrip(leaf, true, emptyList(), actions, remember { TabDragState() }, openNotes = OpenNotes(tabs)) }
        show("two panes") { SplitPaneLayout(SplitAxis.ROW, 0.5f, {}, { Box(it) }, { Box(it) }) }
        val ink = List(3) { InkStroke("s$it", FloatArray(9) { x -> 20f + it * 40 + x * 3 }, FloatArray(9) { y -> 20f + y * 4 }, LongArray(9)) }
        val signs = listOf(ReadSign(.99f, strokeIds = listOf("s0")), ReadSign(.99f, strokeIds = listOf("s1")), ReadSign(.5f, listOf("X", "\\times"), listOf("s2")))
        show("maths marks") { com.example.noteapp.ui.math.MathsMarksBar(listOf(false, false, true).map { listOf(com.example.noteapp.ui.math.MathsMark(com.example.noteapp.core.doc.RectPt(0f, 0f, 9f, 9f), it)) }, com.example.noteapp.core.settings.MathsMarkSettings(), {}, {}, {}) }
        tap(com.example.noteapp.ui.math.MATHS_MARKS_LOOK_TAG)
        check("maths marks look")
        show("angles in maths") { MathsSheetContent(MathsState(ink, MathReading("2+x", signs), busy = false, angleUse = com.example.noteapp.core.math.check.AngleUse.ELSEWHERE), { _, _ -> }, {}, {}, {}) }
        val note = library.note(90, "Together")
        show("write together") { com.example.noteapp.ui.together.TogetherSheet(library.together, note) {} }
        show("join") { com.example.noteapp.ui.together.JoinDialog(library.together, onDone = {}) }
        library.together.begin(note, "pc", "Anna", "")
        val devices: com.example.noteapp.together.DeviceService = library.koin.get()
        library.together.book.update { it.copy(devices = listOf(com.example.noteapp.core.live.KnownDevice("bentablet00000001", "Ben", "a".repeat(26)))) }
        fun withDevices(name: String, content: @androidx.compose.runtime.Composable () -> Unit) = show(name) {
            androidx.compose.runtime.CompositionLocalProvider(com.example.noteapp.ui.together.LocalDevices provides devices, com.example.noteapp.ui.together.LocalTogether provides library.together, content = content)
        }
        withDevices("written together") { com.example.noteapp.ui.together.TogetherSheet(library.together, note) {} }
        withDevices("devices") { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) { com.example.noteapp.ui.together.TogetherSettings() } }
        withDevices("add a device") { com.example.noteapp.ui.together.AddDeviceDialog(library.together, devices) {} }
        // Ben's tablet is here and looks round, and lets this device look round there.
        val lending: com.example.noteapp.together.LendingService = library.koin.get()
        val borrowing: com.example.noteapp.together.BorrowingService = library.koin.get()
        val ben = object : com.example.noteapp.together.DeviceTalk {
            override val deviceId = "bentablet00000001"
            override val server = "127.0.0.1:9"
            override suspend fun say(message: DeviceMessage) = Unit
        }
        devices.allow(ben.deviceId, NoteAccess.EDIT)
        runBlocking {
            lending.met(ben); lending.said(ben, DeviceMessage.Look); borrowing.met(ben)
            borrowing.said(ben, DeviceMessage.Access(NoteAccess.READ))
        }
        fun withNotes(name: String, content: @androidx.compose.runtime.Composable () -> Unit) = withDevices(name) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.example.noteapp.ui.together.LocalLending provides lending, com.example.noteapp.ui.together.LocalBorrowing provides borrowing, content = content,
            )
        }
        withNotes("devices: near") { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) { com.example.noteapp.ui.together.TogetherSettings() } }
        withNotes("visitors") { com.example.noteapp.ui.together.VisitorsButton() }
        tap(com.example.noteapp.ui.together.VISITORS_BUTTON_TAG); check("visitors: open")
        library.together.book.setRule(note, NoteRule(NoteRule.Who.CHOSEN))
        withNotes("who may edit") { com.example.noteapp.ui.together.RuleDialog(library.together, note) {} }
        borrowing.lookAt(ben.deviceId)
        runBlocking {
            borrowing.said(ben, DeviceMessage.Shelf(listOf(DeviceMessage.Shelf.Folder("f1", "Physics", null)), listOf(DeviceMessage.Shelf.Note("benote000001", "Optics", null, 1L, true), DeviceMessage.Shelf.Note("benote000002", "Waves", null, 1L, false))))
        }
        withNotes("browse") { com.example.noteapp.ui.together.BrowseScreen(borrowing, ben.deviceId) { error("not here yet") } }
        tap(com.example.noteapp.ui.together.BROWSE_NOTE_TAG + "Waves"); assertTrue(has(com.example.noteapp.ui.together.BROWSE_STATE_TAG)); check("browse: a note")
        show("maths") { MathsSheetContent(MathsState(ink, MathReading("2+x", signs), busy = false, corrected = 1), { _, _ -> }, {}, {}, {}) }
        tap(mathsSignTag(2)); check("maths: a sign")
        allIsWell(atLeast = 41)
    }

    @Test
    fun settings() {
        show { SettingsScreen(SettingsViewModel(library.settings), {}, models = { library.koin.get() }, sync = { library.koin.get() }, backup = { library.koin.get() }) }
        check("settings")
        for (section in SettingsSection.entries) {
            tap(settingsSectionTag(section)); check("settings: ${section.name}")
            if (isPhone) { back() }
        }
        allIsWell(atLeast = SettingsSection.entries.size + 1)
    }

    @Test
    fun otherScreens() {
        val id = library.note(1, "Forces")
        val koin = library.koin
        val past = HistoryViewModel(id, koin.get(), koin.get(), koin.get(), koin.get(), koin.get()) {}
        show { HistoryScreen(past, false, {}, {}) }
        waitFor { !past.state.value.loading }
        check("history")
        val day = 86_400_000L
        val times = com.example.noteapp.core.stats.StatsBuilder.build(
            listOf(com.example.noteapp.core.stats.NoteTime("1", "Maths", "School", listOf(com.example.noteapp.core.stats.TimeSession(day * 10, day * 10 + 80 * 60_000, 30 * 60_000)))), null,
            com.example.noteapp.core.stats.TimeStats.ZoneOffset { 0L },
        )
        show("time") { Column(Modifier.verticalScroll(rememberScrollState())) { StatsContent(StatsPeriod.ALL, times, false) {} } }
        val samples = MathSamplesViewModel(MathSampleStore(FileSystem.SYSTEM, File(folder.root, "samples").toOkioPath()))
        show { MathSamplesScreen(samples, {}, {}) }
        waitFor { !samples.state.value.loading }
        check("equations")
        val working = "2x=14\\\\x=1\\\\x(x-3)=0\\\\x=3"
        val signs = MathLexer.tokens(working).mapIndexed { i, token -> if (token.text == "\\\\") ReadSign(1f) else ReadSign(if (i == 8) 0.6f else 0.99f, listOf("7"), listOf("s$i")) }
        val ink = signs.indices.map { InkStroke("s$it", floatArrayOf(it * 10f, it * 10f + 6), floatArrayOf(it * 4f, it * 4f + 12), longArrayOf(0, 10)) }
        val maths = MathsOfSelection(CoroutineScope(Dispatchers.Unconfined), { _, _ -> MathReading(working, signs) }, object : MathsOfSelection.Kept { override fun load() = NoteMaths(); override fun save(maths: NoteMaths) = Unit }, Dispatchers.Unconfined, Dispatchers.Unconfined)
        maths.open(ink)
        for (asked in MathsAsked.entries) {
            maths.ask(asked)
            val state = maths.state.value!!
            show("maths ${asked.name}") { MathsSheetContent(state, { _, _ -> }, {}, {}, {}) }
        }
        val asked = AssistantState(AssistantAbout.PAGE, listOf(AssistantAbout.PAGE, AssistantAbout.NOTE), "api.anthropic.com", AssistantMaterial(text = "Forces are pushes and pulls. ".repeat(20)))
        show("assistant") { AssistantSheetContent(asked, {}, { _, _ -> }, {}, {}) }
        show("assistant answers") { AssistantSheetContent(asked.copy(asked = AssistantTask.QUESTIONS, answer = AssistantAnswer("What is it?\n$$ F = ma $$\n---\nForce", isDone = true, isCutOff = true)), {}, { _, _ -> }, {}, {}) }
        show("assistant fails") { AssistantSheetContent(asked.copy(asked = AssistantTask.SUMMARY, failed = AssistantFailed(AssistantTrouble.KEY, "invalid x-api-key")), {}, { _, _ -> }, {}, {}) }
        show("assistant solves") { AssistantSheetContent(asked.copy(about = AssistantAbout.PAGE, asked = AssistantTask.WORD_PROBLEM, answer = AssistantAnswer("", isDone = true), problem = WordProblem.read("LET\nx = her age\nEQUATIONS\n2x + 4 = 20\nFIND\nx")), {}, { _, _ -> }, {}, {}) }
        library.assistant.update { AssistantPlan(AssistantKind.OWN_COMPUTER, "192.168.1.20", ownModel = "llama") }
        show("assistant settings") { Column(Modifier.verticalScroll(rememberScrollState())) { AssistantSettings(library.assistant) } }
        library.assistant.add(com.example.noteapp.core.assistant.AssistantProvider("", "Mine", "https://ai.example.org/v1", model = "some"))
        library.assistant.setKey("k")
        show("provider settings") { Column(Modifier.verticalScroll(rememberScrollState())) { AssistantSettings(library.assistant) } }
        for (program in com.example.noteapp.ui.assistant.HelpProgram.entries) show("help ${program.title}") {
            Column(Modifier.verticalScroll(rememberScrollState())) { for (picture in com.example.noteapp.ui.assistant.HelpPicture.entries) com.example.noteapp.ui.assistant.HelpDrawing(picture, program) }
        }
        show("help") { com.example.noteapp.ui.assistant.OwnComputerHelp() }
        show("maths read by a model") { MathsSheetContent(MathsState(ink, MathReading(working, signs), busy = false, readBy = "192.168.1.20"), { _, _ -> }, {}, {}, {}, otherPlace = "192.168.1.20") }
        show("maths for a model") { MathsSheetContent(MathsState(ink, MathReading(working, signs), busy = false), { _, _ -> }, {}, {}, {}, otherPlace = "192.168.1.20") }
        show("speed test") { PerformanceScreen({ 0L }, {}, {}) }
        show("notes used elsewhere") { StorageGateContent(com.example.noteapp.storage.StorageStartup.State.UsedElsewhere("NoteApp 0.9.10-m14-tablet", false), {}, {}, {}) }
        show("storage") { StorageGateContent(com.example.noteapp.storage.StorageStartup.State.AwaitingChoice(com.example.noteapp.core.storage.Placement.NeedsAccess.Reason.OFFER, com.example.noteapp.core.storage.Place.APP_EXTERNAL), {}, {}, {}) }
        show("locked") { LockedPage("Diary", {}) }
        show("not here") { NotHerePage("Diary", false, {}) }
        val photo = ByteArrayOutputStream().also { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray()
        show { ScanFlow(photo, { _, _ -> }, {}) }
        waitFor { has(com.example.noteapp.ui.note.scan.SCAN_CANCEL_TAG) }
        check("scan")
        show {}
        lock.lock(id)
        compose.waitForIdle(); check("choose password")
        allIsWell(atLeast = 12)
    }
}

class AccessibilityTest : EveryScreen(ThemeMode.LIGHT, fontScale = 1f)

@Config(qualifiers = "+cs")
class AccessibilityInTheDarkTest : EveryScreen(ThemeMode.DARK, fontScale = 1f)

@Config(qualifiers = "cs-w390dp-h800dp-large-mdpi")
class AccessibilityOfLargeTextTest : EveryScreen(ThemeMode.LIGHT, fontScale = 2f)

/** A dark purple, which the dark theme has to make lighter, and a yellow, which the light one has to make darker. */
class AccessibilityOfPurpleTextInTheDarkTest : EveryScreen(ThemeMode.DARK, fontScale = 1f, textColor = com.example.noteapp.core.doc.ArgbColor.parse("#4A148C"))

class AccessibilityOfYellowTextTest : EveryScreen(ThemeMode.LIGHT, fontScale = 1f, textColor = com.example.noteapp.core.doc.ArgbColor.parse("#FFEB3B"))
