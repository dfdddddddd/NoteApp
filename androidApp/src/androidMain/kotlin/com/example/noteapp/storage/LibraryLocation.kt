package com.example.noteapp.storage

import android.content.Context
import android.os.Build
import android.os.Environment
import com.example.noteapp.core.storage.LibraryMigration
import com.example.noteapp.core.storage.LibraryOwner
import com.example.noteapp.core.storage.Place
import com.example.noteapp.core.storage.PlaceStatus
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import java.io.File

/**
 * Where the three possible libraries are on this device, and what the app can do with each now.
 *
 * Android is the only layer that knows any of this; what to *do* about it is
 * [com.example.noteapp.core.storage.LibraryPlacement]'s decision, so it can be tested without a phone.
 */
object LibraryLocation {
    /** The folder in Documents. Its contents are the library itself - `notes/`, `settings.json` - with nothing wrapped round them. */
    const val PUBLIC_FOLDER: String = "NoteApp"
    private const val LIBRARY_DIRECTORY = "library"

    private const val PREFERENCES = "storage"
    private const val KEY_LAST_PLACE = "lastPlace"
    private const val KEY_PUBLIC_DECLINED = "publicDeclined"

    /** Shared Documents are reachable by path only with "All files access", which exists from Android 11. */
    fun canOfferPublic(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun allFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    /** Opens this app's "All files access" switch, or the general list on a device without the direct page. */
    fun openAllFilesAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val direct = android.content.Intent(
            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            android.net.Uri.parse("package:${context.packageName}"),
        )
        runCatching { context.startActivity(direct) }.onFailure {
            runCatching {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    /** The ids NoteApp is installed under: each is an app of its own to Android. In the manifest's queries too. */
    private val RELATED = listOf("com.example.noteapp", "com.example.noteapp.debug")

    fun owner(context: Context): LibraryOwner? = path(context, Place.PUBLIC)?.let { LibraryOwner(FileSystem.SYSTEM, it) }

    /** The id of another app that may be using the notes in Documents. */
    fun usedByOther(context: Context): String? =
        owner(context)?.otherThan(context.packageName, usedBefore = lastUsed(context) == Place.PUBLIC, RELATED) { isInstalled(context, it) }

    private fun isInstalled(context: Context, app: String): Boolean? =
        if (runCatching { context.packageManager.getApplicationInfo(app, 0) }.isSuccess) true else if (app in RELATED) false else null

    /** What another app is called, with its version: two NoteApps look the same otherwise. */
    fun nameOf(context: Context, app: String): String = runCatching {
        val info = context.packageManager.getPackageInfo(app, 0)
        "${context.packageManager.getApplicationLabel(info.applicationInfo!!)} ${info.versionName}"
    }.getOrDefault(app)

    fun root(context: Context, place: Place): File? = when (place) {
        Place.PUBLIC -> File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), PUBLIC_FOLDER)
        Place.APP_EXTERNAL -> context.getExternalFilesDir(null)?.let { File(it, LIBRARY_DIRECTORY) }
        Place.INTERNAL -> File(context.filesDir, LIBRARY_DIRECTORY)
    }

    fun path(context: Context, place: Place): Path? = root(context, place)?.absolutePath?.toPath()

    /** A place can be used when the app can make the folder and write in it right now. */
    private fun usable(context: Context, place: Place): Boolean {
        if (place == Place.PUBLIC && !allFilesAccess()) return false
        val root = root(context, place) ?: return false
        if (place == Place.APP_EXTERNAL && Environment.getExternalStorageState(root) != Environment.MEDIA_MOUNTED) return false
        return runCatching { (root.isDirectory || root.mkdirs()) && root.canWrite() }.getOrDefault(false)
    }

    fun statuses(context: Context): List<PlaceStatus> {
        val migration = LibraryMigration(FileSystem.SYSTEM)
        return Place.entries.map { place ->
            val ok = usable(context, place)
            PlaceStatus(place, ok, ok && migration.hasLibrary(path(context, place)!!))
        }
    }

    // ------------------------------------------------------------------ what was decided before

    private fun prefs(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun lastUsed(context: Context): Place? =
        prefs(context).getString(KEY_LAST_PLACE, null)?.let { name -> Place.entries.firstOrNull { it.name == name } }

    fun recordUsed(context: Context, place: Place) {
        prefs(context).edit().putString(KEY_LAST_PLACE, place.name).apply()
    }

    fun publicDeclined(context: Context): Boolean = prefs(context).getBoolean(KEY_PUBLIC_DECLINED, false)

    fun setPublicDeclined(context: Context, declined: Boolean) {
        prefs(context).edit().putBoolean(KEY_PUBLIC_DECLINED, declined).apply()
    }
}
