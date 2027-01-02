@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.DatabaseConfiguration
import com.example.noteapp.audio.ApplePlayer
import com.example.noteapp.audio.AppleRecorder
import com.example.noteapp.audio.AudioControllerFactory
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.di.LIBRARY_DATABASE_FILE_NAME
import com.example.noteapp.core.di.coreModule
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.platform.AppleClock
import com.example.noteapp.core.platform.AppleCrypto
import com.example.noteapp.core.platform.AppleDeflate
import com.example.noteapp.core.platform.AppleNoteLock
import com.example.noteapp.core.platform.SealedBoxes
import com.example.noteapp.core.recognition.HandwritingRecognizer
import com.example.noteapp.core.recognition.RecognitionResult
import com.example.noteapp.core.recognition.StrokeGroup
import com.example.noteapp.core.settings.DeviceIdentity
import com.example.noteapp.core.storage.LibraryOwner
import com.example.noteapp.export.AppleOriginalsMerger
import com.example.noteapp.export.OriginalsMerger
import com.example.noteapp.lock.AppleFingerprintKeys
import com.example.noteapp.lock.FingerprintLock
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.handwritingIsRead
import com.example.noteapp.recognition.InkReader
import com.example.noteapp.recognition.InkReaderRecognizer
import com.example.noteapp.recognition.RecognitionModels
import com.example.noteapp.sync.AppleNasLine
import com.example.noteapp.sync.AppleRegistrations
import com.example.noteapp.sync.AppleSignInDoor
import com.example.noteapp.sync.BrowserProvider
import com.example.noteapp.sync.CloudProviders
import com.example.noteapp.sync.DeviceConnection
import com.example.noteapp.sync.KeychainSecret
import com.example.noteapp.sync.KeychainSignIns
import com.example.noteapp.sync.NasProvider
import com.example.noteapp.sync.SignInDoors
import com.example.noteapp.sync.SignInServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.binds
import org.koin.dsl.module
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

/** Who uses the notes, for another NoteApp that finds the same folder: see [LibraryOwner]. */
private const val APP_ID = "com.example.noteapp.ios"

/** Where things are. [documents] is what the Files app shows as the folder of this app. */
class AppleFolders(val documents: Path, val kept: Path, val cache: Path) {
    val library: Path = documents / "Notes"
    val syncSetup: Path = documents / "Sync setup"

    companion object {
        fun ofThisDevice(): AppleFolders {
            fun place(which: NSSearchPathDirectory) = (NSSearchPathForDirectoriesInDomains(which, NSUserDomainMask, true).first() as String).toPath()
            return AppleFolders(place(NSDocumentDirectory), place(NSApplicationSupportDirectory) / "NoteApp", place(NSCachesDirectory) / "NoteApp")
        }
    }
}

/** Opens the library in [folders]. Before anything else of the app. */
fun startApp(folders: AppleFolders, boxes: SealedBoxes, reader: InkReader?): KoinApplication {
    handwritingIsRead = reader != null
    val files = FileSystem.SYSTEM
    for (folder in listOf(folders.library, folders.syncSetup, folders.kept, folders.cache)) files.createDirectories(folder)
    // What is there can be made again from the notes, or is about this device only. The notes themselves are backed up.
    NSURL.fileURLWithPath(folders.kept.toString()).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
    runCatching { LibraryOwner(files, folders.library).take(APP_ID) }
    val app = startKoin {
        modules(
            coreModule(
                CoreConfig(
                    fileSystem = files, libraryRoot = folders.library, clock = AppleClock, deflate = AppleDeflate,
                    noteLockFactory = ::AppleNoteLock, privateRoot = folders.kept / "sync", crypto = AppleCrypto(boxes),
                ),
            ),
            appleModule(folders, reader),
        )
    }
    // Before any note is opened: a library copied from another device brings its name along.
    app.koin.get<DeviceIdentity>().confirm(app.koin.get())
    return app
}

/** A file that came with the app. */
private fun inApp(name: String): Path? = NSBundle.mainBundle.resourcePath?.let { it.toPath() / name }?.takeIf(FileSystem.SYSTEM::exists)

/** What of [appModule] is Apple's own. */
fun appleModule(folders: AppleFolders, reader: InkReader?): Module = module {
    includes(appModule)

    single {
        AppPlaces(cache = folders.cache, kept = folders.kept, asset = { name ->
            FileSystem.SYSTEM.read(checkNotNull(inApp(name)) { "$name did not come with the app" }) { readByteArray() }
        })
    }

    single<OriginalsMerger> { AppleOriginalsMerger }

    single { AudioControllerFactory(get<Clock>(), (folders.cache / "recording").asFile(), ::AppleRecorder, ::ApplePlayer) }

    single { reader?.let { InkReaderRecognizer(it) } ?: NoHandwriting } binds arrayOf(HandwritingRecognizer::class, RecognitionModels::class)

    single { HttpClient(Darwin) }

    single {
        val registrations = AppleRegistrations(folders.syncSetup, inApp("app-config.properties")?.let { FileSystem.SYSTEM.read(it) { readUtf8() } })
        val config = get<CoreConfig>()
        val doors = SignInDoors(::AppleSignInDoor)
        CloudProviders(
            listOf(SignInServer.GOOGLE, SignInServer.MICROSOFT).map {
                BrowserProvider(it, registrations, KeychainSignIns, get(), get(), config.privateRoot, doors, config.crypto::randomBytes)
            } + NasProvider(::AppleNasLine, KeychainSecret("nas"), get(), config.privateRoot / "nas-trial"),
        )
    }

    single { DeviceConnection() }

    single<com.example.noteapp.together.KeptSecret> { com.example.noteapp.sync.KeychainSecret("together-password") }
    single { com.example.noteapp.assistant.SecretKeeper { com.example.noteapp.sync.KeychainSecret(it) } }

    single<FingerprintLock> { AppleFingerprintKeys(folders.kept / "lock" / "fingerprint") }

    single<SqlDriver> {
        NativeSqliteDriver(LibraryDatabase.Schema, LIBRARY_DATABASE_FILE_NAME, onConfiguration = { config: DatabaseConfiguration ->
            config.copy(extendedConfig = config.extendedConfig.copy(basePath = folders.kept.toString()))
        })
    }
}

/** For an app that was built without Google's reader. What other devices have read can be searched all the same. */
private object NoHandwriting : HandwritingRecognizer, RecognitionModels {
    override suspend fun isReady(language: String): Boolean = false
    override suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult? = null
    override suspend fun isDownloaded(tag: String): Boolean = false
    override suspend fun download(tag: String): Boolean = false
    override suspend fun delete(tag: String) = Unit
}
