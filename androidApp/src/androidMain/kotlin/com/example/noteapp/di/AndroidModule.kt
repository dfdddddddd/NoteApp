package com.example.noteapp.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.example.noteapp.BuildConfig
import com.example.noteapp.audio.AudioControllerFactory
import com.example.noteapp.audio.MediaPlayerEngine
import com.example.noteapp.audio.MediaRecorderEngine
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.di.LIBRARY_DATABASE_FILE_NAME
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.recognition.HandwritingRecognizer
import com.example.noteapp.export.OriginalsMerger
import com.example.noteapp.export.PdfOriginalMerger
import com.example.noteapp.lock.FingerprintKeys
import com.example.noteapp.lock.FingerprintLock
import com.example.noteapp.lock.KeystoreCiphers
import com.example.noteapp.recognition.MlKitRecognizer
import com.example.noteapp.recognition.RecognitionModels
import com.example.noteapp.sync.CloudProviders
import com.example.noteapp.sync.DeviceConnection
import com.example.noteapp.sync.GoogleDriveProvider
import com.example.noteapp.sync.JavaNasLine
import com.example.noteapp.sync.NasProvider
import com.example.noteapp.sync.OneDriveProvider
import com.example.noteapp.together.DeviceFinder
import com.example.noteapp.together.DeviceHost
import com.example.noteapp.together.HostPlace
import com.example.noteapp.together.NetworkFinder
import com.example.noteapp.watch.DataLayerLine
import com.example.noteapp.watch.WatchDrawing
import com.example.noteapp.watch.WatchLookout
import com.example.noteapp.watch.WatchSender
import com.example.noteapp.watch.WatchWorker
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.util.concurrent.TimeUnit
import okio.Path.Companion.toPath
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.binds
import org.koin.dsl.module

/** What of [appModule] is Android's own. */
val androidModule: Module get() = module {
    includes(appModule)

    single {
        val context = androidContext()
        AppPlaces(
            cache = context.cacheDir.absolutePath.toPath(),
            kept = context.noBackupFilesDir.absolutePath.toPath(),
            asset = { name -> context.assets.open(name).use { it.readBytes() } },
        )
    }

    single { OriginalsMerger { marks, originals, output -> PdfOriginalMerger.merge(androidContext(), marks, originals, output) } }

    single {
        val context = androidContext()
        AudioControllerFactory(get<Clock>(), File(context.cacheDir, "recording"), { MediaRecorderEngine(context) }, { MediaPlayerEngine() })
    }

    single { MlKitRecognizer() } binds arrayOf(HandwritingRecognizer::class, RecognitionModels::class)

    single {
        HttpClient(OkHttp) {
            // A service may take its time over the last piece of a big file.
            engine { config { readTimeout(1, TimeUnit.MINUTES); writeTimeout(1, TimeUnit.MINUTES) } }
        }
    }

    single {
        val context = androidContext()
        val private = get<CoreConfig>().privateRoot
        fun providers(purpose: String) = listOf(
            GoogleDriveProvider(context, get(), get(), private, purpose),
            OneDriveProvider(context, BuildConfig.ONEDRIVE_CLIENT_ID, get(), get(), private, purpose),
            NasProvider(::JavaNasLine, get<com.example.noteapp.assistant.SecretKeeper>().named("nas$purpose"), get(), private / "nas$purpose-trial"),
        )
        CloudProviders(providers(""), backup = providers(CloudProviders.FOR_BACKUP))
    }

    single { DeviceConnection(androidContext()) }

    single { WatchSender(get(), DataLayerLine(androidContext()), WatchDrawing(get(), get()), get<NoteLocks>()::isLocked) }
    single {
        val context = androidContext()
        WatchLookout(get(), get(), get<AppTeardownScope>().scope) { WatchWorker.enqueue(context) }
    }

    single<HostPlace> {
        val context = androidContext()
        DeviceHost(get<AppTeardownScope>().scope) { DeviceHost.addressesOf(context) }
    }
    single<DeviceFinder> { NetworkFinder(androidContext(), get<AppTeardownScope>().scope) }
    single<com.example.noteapp.together.KeptSecret> {
        com.example.noteapp.sync.SecretInFile(File(androidContext().noBackupFilesDir, "together-password"), com.example.noteapp.sync.SecretBox("noteapp-together"))
    }
    single {
        com.example.noteapp.assistant.SecretKeeper { name -> com.example.noteapp.sync.SecretInFile(File(androidContext().noBackupFilesDir, name), com.example.noteapp.sync.SecretBox("noteapp-$name")) }
    }

    // Not in the library's folder, and not in a backup: the key it needs stays on this device.
    single<FingerprintLock> { FingerprintKeys(File(androidContext().noBackupFilesDir, "lock/fingerprint"), KeystoreCiphers()) }

    single<SqlDriver> {
        AndroidSqliteDriver(
            schema = LibraryDatabase.Schema,
            context = androidContext(),
            name = LIBRARY_DATABASE_FILE_NAME,
        )
    }
}
