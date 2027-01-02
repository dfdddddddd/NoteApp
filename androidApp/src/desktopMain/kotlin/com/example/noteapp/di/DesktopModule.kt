package com.example.noteapp.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.noteapp.assistant.SecretKeeper
import com.example.noteapp.audio.AudioControllerFactory
import com.example.noteapp.audio.AudioPlayerEngine
import com.example.noteapp.audio.AudioRecorderEngine
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.di.LIBRARY_DATABASE_FILE_NAME
import com.example.noteapp.core.di.coreModule
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.platform.JvmNoteLock
import com.example.noteapp.core.platform.SystemClock
import com.example.noteapp.core.recognition.HandwritingRecognizer
import com.example.noteapp.core.recognition.RecognitionResult
import com.example.noteapp.core.recognition.StrokeGroup
import com.example.noteapp.core.settings.DeviceIdentity
import com.example.noteapp.core.storage.LibraryOwner
import com.example.noteapp.export.OriginalsMerger
import com.example.noteapp.export.PdfOriginalMerger
import com.example.noteapp.platform.DesktopFolders
import com.example.noteapp.platform.isWindows
import com.example.noteapp.recognition.RecognitionModels
import com.example.noteapp.sync.BrowserAnswer
import com.example.noteapp.sync.BrowserProvider
import com.example.noteapp.sync.CloudProviders
import com.example.noteapp.sync.DeviceConnection
import com.example.noteapp.sync.JavaNasLine
import com.example.noteapp.sync.KeptAccounts
import com.example.noteapp.sync.NasProvider
import com.example.noteapp.together.KeptSecret
import com.example.noteapp.together.DeviceHost
import com.example.noteapp.together.HostPlace
import com.example.noteapp.together.MeetingPlace
import com.example.noteapp.together.hostAddressesOfThisComputer
import com.example.noteapp.together.OwnServer
import com.example.noteapp.together.SecretInSealedFile
import com.example.noteapp.sync.NoSeal
import com.example.noteapp.sync.Registrations
import com.example.noteapp.sync.SignInDoors
import com.example.noteapp.sync.SignInServer
import com.example.noteapp.sync.WindowsSeal
import com.example.noteapp.sync.openInBrowser
import com.example.noteapp.sync.signInPage
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.util.Properties
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.binds
import org.koin.dsl.module

private val File.asPath get() = absolutePath.toPath()

/** Who uses the notes, for another NoteApp that finds the same folder: see [LibraryOwner]. */
private const val APP_ID = "com.example.noteapp.desktop"

/** Opens the library in [folders]. Before anything else of the app. */
fun startApp(folders: DesktopFolders): KoinApplication {
    val library = folders.library.asPath
    FileSystem.SYSTEM.createDirectories(library)
    runCatching { LibraryOwner(FileSystem.SYSTEM, library).take(APP_ID) }
    val app = startKoin {
        modules(
            coreModule(
                CoreConfig(
                    fileSystem = FileSystem.SYSTEM,
                    libraryRoot = library,
                    clock = SystemClock,
                    deflate = JavaDeflate,
                    noteLockFactory = ::JvmNoteLock,
                    privateRoot = folders.kept.asPath / "sync",
                    crypto = JavaCrypto,
                ),
            ),
            desktopModule(folders.kept.asPath, folders.cache.asPath),
        )
    }
    // Before any note is opened: a library copied from another device brings its name along.
    app.koin.get<DeviceIdentity>().confirm(app.koin.get())
    return app
}

/** What of [appModule] is the computer's own. */
fun desktopModule(kept: Path, cache: Path): Module = module {
    includes(appModule)

    single {
        AppPlaces(cache = cache, kept = kept, asset = { name ->
            checkNotNull(AppPlaces::class.java.classLoader.getResourceAsStream(name)) { "$name did not come with the app" }.use { it.readBytes() }
        })
    }

    single { OriginalsMerger { marks, originals, output -> PdfOriginalMerger.merge(marks, originals, output) } }

    single { AudioControllerFactory(get<Clock>(), (cache / "recording").toFile(), { NoRecorder }, { NoPlayer }) }

    single { NoHandwriting } binds arrayOf(HandwritingRecognizer::class, RecognitionModels::class)

    single { HttpClient(OkHttp) }

    single { Registrations.ofThisBuild((kept / "sync-setup").toFile()) }

    single {
        val accounts = KeptAccounts((kept / "accounts.json").toFile(), if (isWindows) WindowsSeal else NoSeal)
        val doors = SignInDoors { server, _, state -> BrowserAnswer(server.host, state, ::signInPage, ::openInBrowser) }
        CloudProviders(
            listOf(SignInServer.GOOGLE, SignInServer.MICROSOFT).map {
                BrowserProvider(it, get<Registrations>(), accounts, get(), get(), get<CoreConfig>().privateRoot, doors, JavaCrypto::randomBytes)
            } + NasProvider(::JavaNasLine, get<SecretKeeper>().named("nas"), get(), get<CoreConfig>().privateRoot / "nas-trial"),
        )
    }

    single { DeviceConnection() }

    single<KeptSecret> { SecretInSealedFile((kept / "together-password").toFile(), if (isWindows) WindowsSeal else NoSeal) }
    single { SecretKeeper { name -> SecretInSealedFile((kept / name).toFile(), if (isWindows) WindowsSeal else NoSeal) } }

    single<MeetingPlace> { OwnServer(get()) }
    // Apart from that one: it is on for a note, asks for no password, and ends with the note.
    single<HostPlace> { DeviceHost(get<AppTeardownScope>().scope, takesPortBack = !isWindows) { hostAddressesOfThisComputer() } }

    single<SqlDriver> {
        FileSystem.SYSTEM.createDirectories(kept)
        JdbcSqliteDriver("jdbc:sqlite:${kept / LIBRARY_DATABASE_FILE_NAME}", Properties(), LibraryDatabase.Schema)
    }
}

/** Google's reader of handwriting is only for phones and tablets. What they have read can be searched here. */
private object NoHandwriting : HandwritingRecognizer, RecognitionModels {
    override suspend fun isReady(language: String): Boolean = false
    override suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult? = null
    override suspend fun isDownloaded(tag: String): Boolean = false
    override suspend fun download(tag: String): Boolean = false
    override suspend fun delete(tag: String) = Unit
}

private object NoRecorder : AudioRecorderEngine {
    override fun start(file: File) = error("no recorder on a computer yet")
    override fun stop(): Long = error("not recording")
    override val elapsedMillis: Long = 0
}

private object NoPlayer : AudioPlayerEngine {
    override fun load(file: File): Boolean = false
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(millis: Long) = Unit
    override val positionMillis: Long = 0
    override val durationMillis: Long = 0
    override val isPlaying: Boolean = false
    override fun release() = Unit
}
