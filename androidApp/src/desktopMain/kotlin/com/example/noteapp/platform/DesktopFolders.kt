package com.example.noteapp.platform

import java.io.File
import javax.swing.filechooser.FileSystemView

val isWindows: Boolean = System.getProperty("os.name").startsWith("Windows")

/** Where the app keeps things on this computer, by the customs of Windows and of Linux. */
class DesktopFolders(
    private val isWindows: Boolean,
    private val home: File,
    private val environment: (String) -> String?,
    /** What Windows says the Documents folder is: it can have been moved, to another disk or to OneDrive. */
    private val windowsDocuments: () -> File? = { FileSystemView.getFileSystemView().defaultDirectory },
) {
    private fun named(variable: String, otherwise: String): File =
        environment(variable)?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isAbsolute } ?: File(home, otherwise)

    /** The notes: a folder that can be seen, copied and backed up. */
    val library: File get() = File(documents, "NoteApp")

    private val documents: File get() = if (isWindows) windowsDocuments() ?: File(home, "Documents") else linuxDocuments()

    /** The app's own memory: which language, which window, the list that search reads. */
    val kept: File get() = if (isWindows) File(named("APPDATA", "AppData/Roaming"), "NoteApp") else File(named("XDG_DATA_HOME", ".local/share"), "noteapp")

    /** Can be deleted at any time. */
    val cache: File get() = if (isWindows) File(named("LOCALAPPDATA", "AppData/Local"), "NoteApp/Cache") else File(named("XDG_CACHE_HOME", ".cache"), "noteapp")

    /** Desktops write it down in a file, in the language they were set up in: `XDG_DOCUMENTS_DIR="$HOME/Dokumenty"`. */
    private fun linuxDocuments(): File {
        val list = File(named("XDG_CONFIG_HOME", ".config"), "user-dirs.dirs")
        val said = runCatching { list.readLines() }.getOrDefault(emptyList())
            .firstOrNull { it.trim().startsWith("XDG_DOCUMENTS_DIR=") }
            ?.substringAfter('=')?.trim()?.trim('"')?.replace("\$HOME", home.path)
        return said?.let(::File)?.takeIf { it.isAbsolute && it != home } ?: File(home, "Documents")
    }

    companion object {
        fun ofThisComputer() = DesktopFolders(
            isWindows = com.example.noteapp.platform.isWindows,
            home = File(System.getProperty("user.home")),
            environment = System::getenv,
        )
    }
}
