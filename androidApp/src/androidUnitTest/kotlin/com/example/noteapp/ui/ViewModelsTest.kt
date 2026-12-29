package com.example.noteapp.ui

import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.di.coreModule
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.audioTracks
import com.example.noteapp.core.doc.audioTrackOf
import com.example.noteapp.core.doc.beginAudioTrack
import com.example.noteapp.core.doc.contentOf
import com.example.noteapp.core.doc.deleteAudioTrack
import com.example.noteapp.core.doc.finishAudioTrack
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.platform.JvmNoteLock
import com.example.noteapp.di.AppTeardownScope
import com.example.noteapp.di.androidModule
import com.example.noteapp.ui.library.LibraryViewModel
import com.example.noteapp.ui.note.NoteEditorViewModel
import java.io.File
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The library's and the editor's view models over the app's real object graph: real files in a
 * temporary folder, the index in memory. What is checked is what neither the core's tests nor a
 * widget's can see - what happens between them when something goes wrong.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class ViewModelsTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var directory: File
    private lateinit var koin: Koin
    private val models = ViewModelStore()
    private val root: Path get() = directory.toOkioPath()
    private val store: NoteStore get() = koin.get()
    private val repository: LibraryRepository get() = koin.get()
    private val sessions: NoteSessions get() = koin.get()

    @Before
    fun setUp() {
        directory = java.nio.file.Files.createTempDirectory("library").toFile()
        koin = koinApplication {
            allowOverride(true)
            androidContext(context)
            modules(
                coreModule(
                    CoreConfig(FileSystem.SYSTEM, root, Clock { System.currentTimeMillis() }, JavaDeflate, ::JvmNoteLock),
                ),
                androidModule,
                module { single<SqlDriver> { AndroidSqliteDriver(LibraryDatabase.Schema, context, null) } },
            )
        }.koin
    }

    @After
    fun tearDown() {
        models.clear()
        idle()
        koin.close()
        directory.deleteRecursively()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** View models work on background threads and report on the main one, so both have to turn. */
    private fun waitFor(what: String, timeoutMillis: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (true) {
            idle()
            if (condition()) return
            check(System.currentTimeMillis() < deadline) { "timed out waiting for: $what" }
            Thread.sleep(10)
        }
    }

    private inline fun <reified T : ViewModel> model(crossinline create: () -> T): T =
        ViewModelProvider(models, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: Class<V>): V = create() as V
        })[T::class.java]

    private fun library() = model {
        LibraryViewModel(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get())
    }.also { vm -> waitFor("the library to load") { !vm.state.value.loading } }

    private fun editor(id: NoteId) = model {
        NoteEditorViewModel(
            koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
            koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
            koin.get<AppTeardownScope>().scope, writing = koin.get(),
        )
    }.also { vm ->
        vm.open(id)
        waitFor("the note to open") { !vm.state.value.loading && vm.state.value.pages.isNotEmpty() }
    }

    private fun noteOnDisk(n: Int, title: String): NoteId {
        val id = NoteId("note00000000000$n")
        store.create(id, ActorId("actorAAAAAAA"), title).close()
        return id
    }

    private fun manifestOf(id: NoteId) = File(directory, "notes/${id.value}/manifest.json")

    // ---- the library ---------------------------------------------------------------------------

    @Test
    fun oneDamagedNoteDoesNotKeepTheOthersOutOfTheLibrary() {
        val damaged = noteOnDisk(1, "Damaged")
        val whole = noteOnDisk(2, "Whole")
        val alsoWhole = noteOnDisk(3, "Also whole")
        assertTrue(manifestOf(damaged).exists(), "the test does not know where a manifest is")
        manifestOf(damaged).writeText("{ not json")

        val vm = library()

        waitFor("both sound notes to be listed") { vm.state.value.notes.map { it.id }.toSet() == setOf(whole, alsoWhole) }
    }

    @Test
    fun anErrorIsStillThereAfterTheLibraryRefreshes() {
        val vm = library()
        vm.importPackage(Uri.parse("content://nowhere/at/all"), context.contentResolver)
        waitFor("the import to fail") { vm.state.value.message != null }
        val message = vm.state.value.message

        vm.refresh()
        noteOnDisk(4, "Later").let { repository.registerNote(store.readManifest(it)) }
        vm.refresh()
        waitFor("the refresh") { vm.state.value.notes.isNotEmpty() }

        assertEquals(message, vm.state.value.message)
    }

    @Test
    fun aSlowRefreshDoesNotPutBackAnOlderListOfNotes() {
        val real = koin.get<SqlDriver>()
        val hold = java.util.concurrent.atomic.AtomicBoolean(false)
        val held = java.util.concurrent.CountDownLatch(1)
        val letGo = java.util.concurrent.CountDownLatch(1)
        // Answers the library's next question at once, but hands the answer over only when let go.
        val slow = object : SqlDriver by real {
            override fun <R> executeQuery(
                identifier: Int?, sql: String, mapper: (app.cash.sqldelight.db.SqlCursor) -> app.cash.sqldelight.db.QueryResult<R>,
                parameters: Int, binders: (app.cash.sqldelight.db.SqlPreparedStatement.() -> Unit)?,
            ): app.cash.sqldelight.db.QueryResult<R> {
                val answer = real.executeQuery(identifier, sql, mapper, parameters, binders)
                val forTheLibrary = Throwable().stackTrace.any { "LibraryViewModel" in it.className }
                if (forTheLibrary && hold.compareAndSet(true, false)) {
                    held.countDown()
                    letGo.await(10, java.util.concurrent.TimeUnit.SECONDS)
                }
                return answer
            }
        }
        koin.loadModules(listOf(module { single<SqlDriver> { slow } }), allowOverride = true)
        val vm = library()
        hold.set(true)
        vm.refresh()
        waitFor("the first refresh to be under way") { held.count == 0L }
        noteOnDisk(4, "Later").let { repository.registerNote(store.readManifest(it)) }
        vm.refresh()
        waitFor("the second refresh") { vm.state.value.notes.isNotEmpty() }

        letGo.countDown()
        repeat(30) { idle(); Thread.sleep(10) }
        assertEquals(1, vm.state.value.notes.size)
    }

    /** The library's database, which stands still in whatever is asked from [method], until the latch is let go. */
    private fun standStillIn(method: String): java.util.concurrent.CountDownLatch {
        val real = koin.get<SqlDriver>()
        val letGo = java.util.concurrent.CountDownLatch(1)
        fun wait() {
            if (Throwable().stackTrace.any { "${it.className.substringAfterLast('.')}.${it.methodName}" == method }) letGo.await(30, java.util.concurrent.TimeUnit.SECONDS)
        }
        val slow = object : SqlDriver by real {
            override fun <R> executeQuery(
                identifier: Int?, sql: String, mapper: (app.cash.sqldelight.db.SqlCursor) -> app.cash.sqldelight.db.QueryResult<R>,
                parameters: Int, binders: (app.cash.sqldelight.db.SqlPreparedStatement.() -> Unit)?,
            ): app.cash.sqldelight.db.QueryResult<R> = real.executeQuery(identifier, sql, mapper, parameters, binders).also { wait() }

            override fun execute(
                identifier: Int?, sql: String, parameters: Int, binders: (app.cash.sqldelight.db.SqlPreparedStatement.() -> Unit)?,
            ): app.cash.sqldelight.db.QueryResult<Long> = real.execute(identifier, sql, parameters, binders).also { wait() }
        }
        koin.loadModules(listOf(module { single<SqlDriver> { slow } }), allowOverride = true)
        return letGo
    }

    private fun opened(vm: LibraryViewModel): List<NoteId> = mutableListOf<NoteId>().also { seen ->
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch { vm.openNote.collect { seen += it } }
    }

    @Test
    fun aStarIsShownBeforeItIsWrittenDownBesideTheNotes() {
        noteOnDisk(6, "Starred")
        val letGo = standStillIn("LibraryShelf.save")
        try {
            val vm = library()
            waitFor("the note") { vm.state.value.notes.isNotEmpty() }
            vm.toggleFavourite(vm.state.value.notes.single())
            waitFor("the star, with the folder of the notes being slow", 5_000) { vm.state.value.notes.single().favourite }
        } finally {
            letGo.countDown()
        }
    }

    @Test
    fun aNoteOpensAtOnceWhateverTheDatabaseIsDoing() {
        val id = noteOnDisk(6, "Tapped")
        val letGo = standStillIn("LibraryRepository.markOpened")
        try {
            val vm = library()
            waitFor("the note") { vm.state.value.notes.isNotEmpty() }
            val opened = opened(vm)
            vm.open(vm.state.value.notes.single())
            assertEquals(listOf(id), opened)
        } finally {
            letGo.countDown()
        }
    }

    @Test
    fun aNewNoteDoesNotWaitForTheLibraryToBeLookedThrough() {
        val letGo = standStillIn("LibraryRepository.purgeExpiredTrash")
        try {
            val vm = model {
                LibraryViewModel(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get())
            }
            val opened = opened(vm)
            repeat(20) { idle(); Thread.sleep(10) }
            vm.createNote("New", CanvasMode.PAGED, PageSize.DEFAULT, BackgroundSpec.BLANK)
            waitFor("the new note, just after the start", 5_000) { opened.isNotEmpty() }
        } finally {
            letGo.countDown()
        }
    }

    private fun packed(id: NoteId): Uri {
        val file = File(context.cacheDir, "sent.inknote").also { it.parentFile!!.mkdirs() }
        kotlinx.coroutines.runBlocking { sessions.packNote(id, file.toOkioPath()) }
        return Uri.fromFile(file).also { uri ->
            shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { file.inputStream() }
        }
    }

    @Test
    fun importingOverANoteThatCannotBeReadLeavesItAloneAndMakesACopy() {
        val id = noteOnDisk(5, "Mine")
        val vm = library()
        val uri = packed(id)
        // Reading it for search, and packing it, write the manifest as they let go of the note. The
        // reading may not even have begun, so it is waited for first.
        waitFor("the note to be read for search") { store.readSearchText(id) != null }
        waitFor("everything to have let go of the note") { kotlinx.coroutines.runBlocking { sessions.openNoteIds() }.isEmpty() }
        // It is read again when the settings arrive, and a reading that had begun mends the manifest as it ends.
        waitFor("nothing to mend it any more") {
            manifestOf(id).writeText("{ not json")
            Thread.sleep(150)
            manifestOf(id).readText() == "{ not json" && kotlinx.coroutines.runBlocking { sessions.openNoteIds() }.isEmpty()
        }

        vm.importPackage(uri, context.contentResolver)
        waitFor("a copy to arrive") { store.listNoteIds().size == 2 }
        waitFor("the import to finish") { vm.state.value.notes.any { it.id != id } }

        assertEquals("{ not json", manifestOf(id).readText(), "the damaged note was replaced")
    }

    @Test
    fun aFailedImportLeavesNothingInTheLibraryFolder() {
        val vm = library()
        val uri = Uri.parse("content://mail/broken.inknote")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { "not a note".byteInputStream() }
        val before = directory.walkTopDown().filter { it.isFile }.map { it.name }.toSet()

        vm.importPackage(uri, context.contentResolver)
        waitFor("the import to fail") { vm.state.value.message != null }

        val left = directory.walkTopDown().filter { it.isFile }.map { it.name }.toSet() - before
        assertTrue(left.none { "import" in it || it.endsWith(".inknote") }, "left behind: $left")
    }

    private fun libraryReading(sizes: List<Pair<Float, Float>>?) = model {
        LibraryViewModel(
            koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
            pdfImporter = { note -> com.example.noteapp.ui.note.pdf.PdfImporter(note, inspect = { sizes ?: error("damaged") }) },
        )
    }.also { vm -> waitFor("the library to load") { !vm.state.value.loading } }

    private fun pdfFile(text: String): Uri = Uri.parse("content://files/Lecture%203.pdf").also { uri ->
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { text.byteInputStream() }
    }

    @Test
    fun aPdfBecomesANoteWithoutAnEmptyPage() {
        val vm = libraryReading(listOf(595f to 842f, 960f to 540f))
        vm.createNoteFromPdf(pdfFile("%PDF-1.7 made"), context.contentResolver)
        waitFor("the note") { vm.state.value.notes.size == 1 }

        store.open(vm.state.value.notes.single().id, ActorId("actorAAAAAAA")).use { note ->
            val pages = note.state.pages()
            assertEquals(listOf(0, 1), pages.map { note.state.pdfPageOf(it)!!.index })
            assertEquals(listOf(595f, 960f), pages.map { note.state.pageSize(it).widthPoints })
            assertTrue(note.assetExists(note.state.pdfPageOf(pages[0])!!.asset))
        }
    }

    @Test
    fun aPdfThatCannotBeReadMakesNoNoteAndSaysWhy() {
        val vm = libraryReading(null)
        for (text in listOf("%PDF-1.7 broken", "not a pdf")) {
            vm.createNoteFromPdf(pdfFile(text), context.contentResolver)
            waitFor("the message") { vm.state.value.message != null }
            assertEquals(emptyList(), store.listNoteIds())
            vm.dismissMessage()
        }
        assertEquals(emptyList(), vm.state.value.notes)
    }

    /** Indexing reads the whole note first, which takes long enough for it to be thrown away. */
    @Test
    fun aNoteTrashedWhileItIsBeingIndexedIsNotFound() {
        val id = noteOnDisk(9, "Shopping")
        repository.registerNote(store.readManifest(id))
        val reading = java.util.concurrent.CountDownLatch(1)
        val trashed = java.util.concurrent.CountDownLatch(1)
        val slow = object : com.example.noteapp.core.recognition.HandwritingRecognizer by koin.get<com.example.noteapp.recognition.MlKitRecognizer>() {
            override suspend fun isReady(languageTag: String): Boolean {
                reading.countDown()
                trashed.await(10, java.util.concurrent.TimeUnit.SECONDS)
                return false
            }
        }
        val scope = koin.get<AppTeardownScope>().scope
        val search = com.example.noteapp.search.LibrarySearch(
            sessions, repository, store,
            com.example.noteapp.recognition.HandwritingService(store, slow, automatic = { true }, language = { "en" }),
            scope,
        )
        search.noteLeft(id)
        assertTrue(reading.await(10, java.util.concurrent.TimeUnit.SECONDS), "indexing never began")

        repository.trashNote(id)
        search.noteRemoved(id)
        trashed.countDown()
        kotlinx.coroutines.runBlocking { scope.coroutineContext[kotlinx.coroutines.Job]!!.children.forEach { it.join() } }

        assertEquals(emptyList(), search.search("shopping"))
    }

    @Test
    fun theListFollowsANoteThatIsRenamedWhileItIsOpenAndOneThatIsLeft() {
        val id = noteOnDisk(1, "Pages")
        repository.registerNote(store.readManifest(id))
        val other = noteOnDisk(2, "Another")
        val list = library()
        val shown = { list.state.value.notes.single { it.id == id }.let { it.title to it.pageCount } }
        assertEquals("Pages" to 1, shown())

        val note = editor(id)
        note.setTitle("Pages renamed")
        note.addPage()
        waitFor("the edits") { note.state.value.let { it.title == "Pages renamed" && it.pages.size == 2 } }
        note.fileInLibrary()
        waitFor("the open note's new name") { shown() == ("Pages renamed" to 2) }

        note.addPage()
        waitFor("the third page") { note.state.value.pages.size == 3 }
        note.open(other)
        waitFor("what was done before the note was left") { shown() == ("Pages renamed" to 3) }
    }

    // ---- finding handwriting -------------------------------------------------------------------

    /** Reads every line as "Hi", once the model is on the device. */
    private class Hi(var ready: Boolean = true) : com.example.noteapp.core.recognition.HandwritingRecognizer {
        @Volatile var lines = 0
        override suspend fun isReady(language: String) = ready
        override suspend fun recognise(group: com.example.noteapp.core.recognition.StrokeGroup, language: String) =
            com.example.noteapp.core.recognition.RecognitionResult("Hi").also { lines++ }
    }

    private class Models(val here: MutableSet<String> = mutableSetOf("en"), var works: Boolean = true) : com.example.noteapp.recognition.RecognitionModels {
        override suspend fun isDownloaded(tag: String) = tag in here
        override suspend fun download(tag: String) = works.also { if (it) here += tag }
        override suspend fun delete(tag: String) { here -= tag }
    }

    private fun withRecogniser(reader: Hi, models: Models = Models()) {
        koin.loadModules(
            listOf(
                module {
                    single {
                        val settings: com.example.noteapp.core.settings.SettingsStore = get()
                        com.example.noteapp.recognition.HandwritingService(
                            get(), reader, { !settings.current.readHandwritingOnlyWhenAsked }, { settings.current.recognitionLanguage },
                        )
                    }
                    single { com.example.noteapp.recognition.RecognitionModelState(models, get<AppTeardownScope>().scope) }
                    single {
                        com.example.noteapp.search.LibrarySearch(
                            get(), get(), get(), get(), get<AppTeardownScope>().scope, pauseBetweenRebuildsMs = 0,
                            restBeforeReadingMs = 50, readingChanged = get<com.example.noteapp.recognition.HandwritingReadiness>().state,
                        )
                    }
                },
            ),
            allowOverride = true,
        )
    }

    private val search: com.example.noteapp.search.LibrarySearch get() = koin.get()

    private fun NoteStore.OpenNote.write() {
        val points = com.example.noteapp.core.format.StrokePoints(floatArrayOf(100f, 104f), floatArrayOf(100f, 118f))
        com.example.noteapp.core.ink.InkCommitter(this, com.example.noteapp.core.ink.PageInkCache(this))
            .commitStroke(state.pages().first(), points, com.example.noteapp.core.doc.BrushSpec())
    }

    private fun handwritten(n: Int): NoteId = noteOnDisk(n, "Untitled").also { id ->
        withNote(id) { it.write() }
        repository.registerNote(store.readManifest(id))
    }

    /** The case from the tablet: write, leave the note open, and search. */
    @Test
    fun whatIsWrittenInANoteThatIsStillOpenIsFound() {
        withRecogniser(Hi())
        val id = noteOnDisk(1, "Untitled")
        repository.registerNote(store.readManifest(id))
        editor(id)
        assertEquals(emptyList(), search.search("hi"))
        withNote(id) { it.write() }
        waitFor("the writing to be read without the note being left") { search.search("hi").map { it.noteId } == listOf(id.value) }
        assertTrue(id in kotlinx.coroutines.runBlocking { sessions.openNoteIds() }, "the note is still open")
    }

    @Test
    fun handwritingFromBeforeTheModelArrivedIsReadWhenItDoes() {
        val reader = Hi(ready = false)
        val models = Models(here = mutableSetOf(), works = false)
        withRecogniser(reader, models)
        val id = handwritten(1)
        val vm = library()
        vm.startSearching()
        vm.setQuery("hi")
        waitFor("the missing model to be noticed") {
            vm.state.value.handwriting?.status == com.example.noteapp.recognition.HandwritingSearch.Status.NO_MODEL
        }
        waitFor("the note's text to be stored") { store.readSearchText(id) != null }
        assertEquals(emptyList(), vm.state.value.results)

        reader.ready = true
        models.works = true
        vm.downloadHandwritingModel()
        // Nothing about the note changed, and the query is not typed again.
        waitFor("the result to turn up by itself") { vm.state.value.results.map { it.noteId } == listOf(id.value) }
    }

    @Test
    fun whenOnlyAskedNothingIsReadUntilAsked() {
        val reader = Hi()
        withRecogniser(reader)
        koin.get<com.example.noteapp.core.settings.SettingsStore>().update { it.copy(readHandwritingOnlyWhenAsked = true) }
        val id = handwritten(1)
        val vm = editor(id)
        withNote(id) { it.write() }
        search.noteLeft(id)
        waitFor("the note's typed text to be stored") { store.readSearchText(id) != null && search.reading.value == 0 }
        assertEquals(0, reader.lines)

        vm.readHandwritingNow()
        waitFor("what was read to be said") { vm.state.value.message?.startsWith("Read:") == true }
        assertEquals("Read: Hi", vm.state.value.message)
        assertEquals(listOf(id.value), search.search("hi").map { it.noteId })
    }

    @Test
    fun askingWithNoModelToBeHadSaysSo() {
        withRecogniser(Hi(ready = false), Models(here = mutableSetOf(), works = false))
        val vm = editor(handwritten(1))
        vm.readHandwritingNow()
        waitFor("the failure to be said") { vm.state.value.message?.contains("could not be downloaded") == true }
    }

    private fun inkOf(id: NoteId) = withNote(id) { it.state.children(it.state.pages().first(), com.example.noteapp.core.doc.ObjectTypes.STROKE) }

    private fun NoteEditorViewModel.selectAllInk(id: NoteId) {
        waitFor("the page") { state.value.pages.isNotEmpty() && selection != null }
        selection!!.selectStrokes(state.value.pages.first().id, inkOf(id))
        assertEquals(1, selection!!.selectedIds.size)
    }

    @Test
    fun selectedWritingIsShownAsItWasReadAndTakesItsPlaceWhenAccepted() {
        withRecogniser(Hi())
        val id = handwritten(1)
        val vm = editor(id)
        vm.selectAllInk(id)
        vm.readWritingToType()
        waitFor("what was read") { vm.state.value.readWriting?.text == "Hi" }
        assertEquals(1, inkOf(id).size, "nothing changes before it is accepted")

        vm.typeWriting("Hi there", keep = false)
        waitFor("the box") { vm.textController?.selectedObjectId != null }
        assertEquals(null, vm.state.value.readWriting)
        assertEquals(0, inkOf(id).size)
        vm.undo()
        waitFor("one undo to bring the writing back") { inkOf(id).size == 1 }
    }

    @Test
    fun writingIsNotTypedWithoutAModelOrWhenLeft() {
        val models = Models(here = mutableSetOf(), works = false)
        withRecogniser(Hi(ready = false), models)
        val id = handwritten(1)
        val vm = editor(id)
        vm.selectAllInk(id)
        vm.readWritingToType()
        waitFor("the failure to be said") { vm.state.value.message?.contains("could not be downloaded") == true }
        assertEquals(null, vm.state.value.readWriting)
        models.works = true
        vm.readWritingToType()
        waitFor("what was read") { vm.state.value.readWriting != null }
        vm.leaveWriting()
        vm.typeWriting("Hi", keep = false)
        assertEquals(1, inkOf(id).size)
    }

    // ---- the editor ----------------------------------------------------------------------------

    /** What the editor has open, joined the way another pane showing the same note would. */
    private fun <T> withNote(id: NoteId, block: (NoteStore.OpenNote) -> T): T {
        val note = kotlinx.coroutines.runBlocking { sessions.acquire(id) }
        try {
            return note.withDocumentLock { block(note) }
        } finally {
            kotlinx.coroutines.runBlocking { sessions.release(id) }
        }
    }

    private fun twoBoxesOneLocked(id: NoteId) = withNote(id) { note ->
        val page = note.state.pages().first()
        note.document.addTextBox(page, RectPt(10f, 10f, 110f, 60f))
        val locked = note.document.addTextBox(page, RectPt(10f, 100f, 110f, 150f))
        note.document.setObjectLocked(locked, true)
        page to locked
    }

    private fun contents(id: NoteId) = withNote(id) { it.state.contentOf(it.state.pages().first()) }

    @Test
    fun clearingAPageWithSomethingLockedAsksFirst() {
        val id = noteOnDisk(6, "Locked")
        val vm = editor(id)
        val (page, _) = twoBoxesOneLocked(id)
        val before = contents(id)

        vm.clearPage(page)
        idle()

        assertEquals(NoteEditorViewModel.ClearPageQuestion(page, 1), vm.state.value.clearPageQuestion)
        assertEquals(before, contents(id), "something went before the question was answered")

        vm.dismissClearPageQuestion()
        idle()
        assertNull(vm.state.value.clearPageQuestion)
        assertEquals(before, contents(id))
    }

    @Test
    fun keepingLockedThingsClearsTheRest() {
        val id = noteOnDisk(6, "Locked")
        val vm = editor(id)
        val (page, locked) = twoBoxesOneLocked(id)

        vm.clearPage(page)
        vm.clearPage(page, includeLocked = false)

        waitFor("the page to be cleared") { contents(id) == listOf(locked) }
        assertNull(vm.state.value.clearPageQuestion)
    }

    @Test
    fun clearingEverythingTakesTheLockedThingToo() {
        val id = noteOnDisk(6, "Locked")
        val vm = editor(id)
        val (page, _) = twoBoxesOneLocked(id)

        vm.clearPage(page)
        vm.clearPage(page, includeLocked = true)

        waitFor("the page to be cleared") { contents(id).isEmpty() }
    }

    @Test
    fun aPageWithNothingLockedIsClearedWithoutAsking() {
        val id = noteOnDisk(6, "Plain")
        val vm = editor(id)
        val page = withNote(id) { note ->
            note.state.pages().first().also { note.document.addTextBox(it, RectPt(10f, 10f, 110f, 60f)) }
        }

        vm.clearPage(page)

        assertNull(vm.state.value.clearPageQuestion)
        waitFor("the page to be cleared") { contents(id).isEmpty() }
    }

    @Test
    fun undoingTheDeletionOfARecordingBringsItBackToTheBar() {
        val id = noteOnDisk(7, "Lecture")
        val vm = editor(id)
        val track = withNote(id) { note ->
            val track = note.document.beginAudioTrack(1L)
            note.document.finishAudioTrack(track, note.writeAsset("OggS".encodeToByteArray(), "ogg"), 1_000L)
            track
        }
        val audio = assertNotNull(vm.audio)
        waitFor("the recording to show") { audio.state.value.tracks.map { it.id } == listOf(track) }

        withNote(id) { it.document.deleteAudioTrack(track) }
        waitFor("it to go") { !audio.state.value.hasAudio }

        vm.undo()
        waitFor("undo to bring it back") { audio.state.value.hasAudio }
        assertEquals(1, withNote(id) { it.state.audioTracks().size })
    }

    private fun recordingIn(id: NoteId) = withNote(id) { note ->
        val track = note.document.beginAudioTrack(1L)
        note.document.finishAudioTrack(track, note.writeAsset("OggS".encodeToByteArray(), "ogg"), 1_000L)
        track
    }

    @Test
    fun aRecordingIsPutInViewSelectedCopiedPastedAndTakenOffLikeAPicture() {
        val id = noteOnDisk(7, "Lecture")
        val vm = editor(id)
        val track = recordingIn(id)
        val audio = assertNotNull(vm.audio)
        waitFor("the recording to show") { audio.state.value.tracks.map { it.id } == listOf(track) }
        val page = vm.state.value.pages.first().id

        vm.placeRecording(track, page, RectPt(100f, 100f, 200f, 260f))
        val placed = withNote(id) { it.state.audioTrackOf(track)!!.placement!! }
        assertEquals(page, placed.page)
        assertTrue(placed.x >= 100f && placed.x + placed.transform.width <= 200f, "not in view: ${placed.transform}")
        assertEquals(track, vm.textController!!.selectedObjectId)
        assertTrue(audio.state.value.selectedOnPage)

        assertNull(vm.copyPicture(track), "there is nothing to offer another app")
        assertTrue(vm.hasCopiedPicture && vm.hasCopiedRecording)
        assertTrue(vm.pasteCopiedPicture(page))
        assertEquals(2, withNote(id) { it.state.audioTracks().size })
        val copy = assertNotNull(vm.textController!!.selectedObjectId)
        assertTrue(copy != track)
        assertEquals(copy, audio.state.value.selected, "the bar follows what is selected on the page")

        vm.setStickyColor(copy, com.example.noteapp.core.doc.AudioColors.ALL[1])
        assertEquals(com.example.noteapp.core.doc.AudioColors.ALL[1], audio.state.value.track!!.color)
        vm.resetPictureSize(copy)
        assertEquals(168f, audio.state.value.track!!.placement!!.transform.width)

        vm.setObjectLocked(copy, true)
        vm.takeRecordingOffPage(copy)
        assertNotNull(withNote(id) { it.state.audioTrackOf(copy)!!.placement }, "it is locked")
        vm.setObjectLocked(copy, false)
        vm.takeRecordingOffPage(copy)
        assertNull(withNote(id) { it.state.audioTrackOf(copy)!!.placement })
        assertEquals(copy, audio.state.value.selected)
        assertTrue(audio.state.value.showsBar && !audio.state.value.isPlaced)

        vm.deleteObject(track)
        assertEquals(listOf(copy), withNote(id) { it.state.audioTracks() }.map { it.id })
        vm.undo()
        waitFor("undo to bring it back") { audio.state.value.tracks.size == 2 }
    }

    @Test
    fun closingATabWhileItsNoteIsOpeningLetsTheNoteGo() {
        val id = noteOnDisk(8, "Quick")
        repeat(20) {
            val vm = model {
                NoteEditorViewModel(
                    koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
                    koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
                    koin.get<AppTeardownScope>().scope,
                )
            }
            vm.open(id)
            idle()
            Thread.sleep(it % 5L)
            models.clear()
        }
        // Settled, not merely between two of them: an acquire still under way would show later.
        var quietSince = System.currentTimeMillis()
        waitFor("the note to be let go") {
            if (kotlinx.coroutines.runBlocking { sessions.openNoteIds() }.isNotEmpty()) quietSince = System.currentTimeMillis()
            System.currentTimeMillis() - quietSince > 300
        }
    }
}
